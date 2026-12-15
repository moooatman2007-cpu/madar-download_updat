package com.example.ui.diagnostics

import com.example.data.SupabaseClientProvider
import com.example.data.SupabaseConfigValidationResult
import com.example.data.SupabaseConfigValidator
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.repository.RepositoryProvider
import com.example.data.sync.NetworkStatusSnapshot
import com.example.data.sync.OutboxSyncErrorClassifier
import com.example.data.sync.SafeSupabaseLogger
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class DiagnosticCheckStatus(val labelAr: String) {
    OK("سليم"),
    WARNING("يحتاج مراجعة"),
    ERROR("خطأ"),
    NOT_APPLICABLE("غير متاح")
}

data class AuthDiagnosticState(
    val authServiceStatus: DiagnosticCheckStatus,
    val authServiceMessageAr: String,
    val hasStoredSession: Boolean,
    val isSessionValid: Boolean,
    val refreshIssueAr: String?,
    val httpStatus: Int? = null
)

data class DatabaseDiagnosticState(
    val status: DiagnosticCheckStatus,
    val messageAr: String,
    val httpStatus: Int? = null,
    val sqlState: String? = null,
    val rowCount: Int? = null
)

data class OfflineDiagnosticState(
    val pendingCount: Int,
    val failedCount: Int,
    val syncingCount: Int,
    val lastErrorSafeAr: String?,
    val isTeacherScoped: Boolean
)

data class ConnectionDiagnosticsReport(
    val checkedAtFormatted: String,
    val config: SupabaseConfigValidationResult,
    val network: NetworkStatusSnapshot,
    val auth: AuthDiagnosticState,
    val database: DatabaseDiagnosticState,
    val offline: OfflineDiagnosticState
)

interface DiagnosticsHttpProbe {
    suspend fun get(url: String, headers: Map<String, String>): ProbeHttpResponse
}

data class ProbeHttpResponse(
    val code: Int,
    val bodySnippet: String = "",
    val error: Throwable? = null
)

class OkHttpDiagnosticsProbe(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) : DiagnosticsHttpProbe {
    override suspend fun get(url: String, headers: Map<String, String>): ProbeHttpResponse =
        withContext(Dispatchers.IO) {
            try {
                val requestBuilder = Request.Builder().url(url).get()
                headers.forEach { (k, v) -> requestBuilder.header(k, v) }
                client.newCall(requestBuilder.build()).execute().use { response ->
                    val snippet = response.body?.string()?.take(400).orEmpty()
                    ProbeHttpResponse(code = response.code, bodySnippet = snippet)
                }
            } catch (e: Exception) {
                ProbeHttpResponse(code = -1, error = e)
            }
        }
}

/**
 * Strictly read-only diagnostic engine. Never executes INSERT, UPDATE, DELETE,
 * never logs or exposes API keys, JWTs, emails, phone numbers, or student data.
 */
class ConnectionDiagnosticsEngine(
    private val httpProbe: DiagnosticsHttpProbe = OkHttpDiagnosticsProbe(),
    private val configProvider: () -> SupabaseConfigValidationResult = { SupabaseClientProvider.validateConfig() },
    private val baseUrlProvider: () -> String = { SupabaseClientProvider.baseUrl },
    private val publishableKeyProvider: () -> String = { SupabaseClientProvider.getPublishableKey() },
    private val networkSnapshotProvider: () -> NetworkStatusSnapshot = {
        RepositoryProvider.networkMonitor?.currentSnapshot()
            ?: NetworkStatusSnapshot(isNetworkAvailable = false, isInternetValidated = false)
    },
    private val currentUserIdProvider: () -> String? = {
        try {
            SupabaseClientProvider.getClientOrNull()?.auth?.currentUserOrNull()?.id
                ?: AccountSessionManager.getActiveTeacherId()
        } catch (_: Exception) {
            null
        }
    },
    private val hasStoredSessionProvider: () -> Boolean = {
        try {
            SupabaseClientProvider.getClientOrNull()?.auth?.currentSessionOrNull() != null
        } catch (_: Exception) {
            false
        }
    },
    private val accessTokenProvider: () -> String? = {
        try {
            SupabaseClientProvider.getClientOrNull()?.auth?.currentAccessTokenOrNull()
        } catch (_: Exception) {
            null
        }
    },
    private val isSessionExpiredProvider: () -> Boolean = {
        try {
            val session = SupabaseClientProvider.getClientOrNull()?.auth?.currentSessionOrNull()
            if (session == null) true
            else session.expiresAt.toEpochMilliseconds() <= System.currentTimeMillis()
        } catch (_: Exception) {
            true
        }
    },
    private val offlineStateProvider: suspend (String?) -> OfflineDiagnosticState = { teacherId ->
        loadOfflineStateForTeacher(teacherId)
    }
) {

    suspend fun runDiagnostics(): ConnectionDiagnosticsReport = withContext(Dispatchers.IO) {
        val checkedAt = formatter.format(Instant.now().atZone(ZoneId.systemDefault()))
        val config = configProvider()
        val network = networkSnapshotProvider()
        val userId = currentUserIdProvider()?.takeIf { it.isNotBlank() }
        val offline = offlineStateProvider(userId)

        if (!config.isValid) {
            return@withContext ConnectionDiagnosticsReport(
                checkedAtFormatted = checkedAt,
                config = config,
                network = network,
                auth = AuthDiagnosticState(
                    authServiceStatus = DiagnosticCheckStatus.ERROR,
                    authServiceMessageAr = "تم إيقاف فحص Auth لأن إعدادات التطبيق غير مكتملة أو غير صالحة.",
                    hasStoredSession = false,
                    isSessionValid = false,
                    refreshIssueAr = null
                ),
                database = DatabaseDiagnosticState(
                    status = DiagnosticCheckStatus.ERROR,
                    messageAr = "تم إيقاف فحص قاعدة البيانات لأن إعدادات الاتصال غير مكتملة."
                ),
                offline = offline
            )
        }

        val baseUrl = baseUrlProvider().trimEnd('/')
        val publishableKey = publishableKeyProvider()
        val hasSession = hasStoredSessionProvider()
        val sessionExpired = isSessionExpiredProvider()
        val accessToken = accessTokenProvider()?.takeIf { it.isNotBlank() }

        // 1. Read-only Auth Health check
        val authRes = httpProbe.get(
            url = "$baseUrl/auth/v1/health",
            headers = mapOf("apikey" to publishableKey)
        )
        val authState = classifyAuthHealth(authRes, hasSession, sessionExpired)

        // 2. Read-only PostgREST SELECT on teachers filtered by currentUser.id with limit(1)
        val dbState = if (userId.isNullOrBlank() || accessToken.isNullOrBlank()) {
            DatabaseDiagnosticState(
                status = DiagnosticCheckStatus.NOT_APPLICABLE,
                messageAr = "سجّل الدخول أولًا لإجراء فحص قراءة سجل المدرس الحالي عبر PostgREST."
            )
        } else {
            val selectUrl = "$baseUrl/rest/v1/teachers?id=eq.$userId&select=id,account_status&limit=1"
            val dbRes = httpProbe.get(
                url = selectUrl,
                headers = mapOf(
                    "apikey" to publishableKey,
                    "Authorization" to "Bearer $accessToken",
                    "Accept" to "application/json"
                )
            )
            classifyDatabaseSelect(dbRes)
        }

        ConnectionDiagnosticsReport(
            checkedAtFormatted = checkedAt,
            config = config,
            network = network,
            auth = authState,
            database = dbState,
            offline = offline
        )
    }

    internal fun classifyAuthHealth(
        response: ProbeHttpResponse,
        hasSession: Boolean,
        sessionExpired: Boolean
    ): AuthDiagnosticState {
        if (response.error != null) {
            SafeSupabaseLogger.logError("ConnectionDiagnostics", "auth_health", response.error)
            return AuthDiagnosticState(
                authServiceStatus = DiagnosticCheckStatus.ERROR,
                authServiceMessageAr = "تعذر الوصول إلى خدمة Supabase Auth. تحقق من الاتصال بالإنترنت.",
                hasStoredSession = hasSession,
                isSessionValid = hasSession && !sessionExpired,
                refreshIssueAr = null
            )
        }
        val status = when (response.code) {
            in 200..299 -> DiagnosticCheckStatus.OK to "خدمة Supabase Auth تستجيب بشكل طبيعي."
            401 -> DiagnosticCheckStatus.ERROR to "خدمة Auth رفضت الطلب (401). تحقق من صحة Publishable Key."
            429 -> DiagnosticCheckStatus.WARNING to "تم تجاوز حد الطلبات لخدمة Auth (429)."
            in 500..599 -> DiagnosticCheckStatus.ERROR to "خطأ داخلي في خدمة Auth (${response.code})."
            else -> DiagnosticCheckStatus.WARNING to "استجابة غير متوقعة من خدمة Auth (${response.code})."
        }
        val refreshIssue = if (hasSession && sessionExpired) {
            "انتهت صلاحية الجلسة الحالية ويلزم تجديدها أو إعادة تسجيل الدخول."
        } else null
        return AuthDiagnosticState(
            authServiceStatus = status.first,
            authServiceMessageAr = status.second,
            hasStoredSession = hasSession,
            isSessionValid = hasSession && !sessionExpired,
            refreshIssueAr = refreshIssue,
            httpStatus = response.code
        )
    }

    internal fun classifyDatabaseSelect(response: ProbeHttpResponse): DatabaseDiagnosticState {
        if (response.error != null) {
            SafeSupabaseLogger.logError("ConnectionDiagnostics", "teachers_select", response.error)
            return DatabaseDiagnosticState(
                status = DiagnosticCheckStatus.ERROR,
                messageAr = "فشل الاتصال بقاعدة البيانات (تعذر الوصول إلى خادم PostgREST)."
            )
        }
        val sqlState = SafeSupabaseLogger.extractSqlState(response.bodySnippet)
        return when (response.code) {
            in 200..299 -> {
                val trimmed = response.bodySnippet.trim()
                val isEmptyArray = trimmed == "[]" || trimmed.isBlank()
                if (isEmptyArray) {
                    DatabaseDiagnosticState(
                        status = DiagnosticCheckStatus.WARNING,
                        messageAr = "اتصال PostgREST ناجح، لكن لم يُعثر على سجل مدرس مطابق (صفر صفوف أو سياسة RLS تمنع العرض).",
                        httpStatus = response.code,
                        sqlState = sqlState,
                        rowCount = 0
                    )
                } else {
                    DatabaseDiagnosticState(
                        status = DiagnosticCheckStatus.OK,
                        messageAr = "اتصال قاعدة البيانات سليم وتمت قراءة سجل المدرس المصرح به بنجاح (قراءة فقط).",
                        httpStatus = response.code,
                        sqlState = sqlState,
                        rowCount = 1
                    )
                }
            }
            401 -> DatabaseDiagnosticState(
                status = DiagnosticCheckStatus.ERROR,
                messageAr = "انتهت الجلسة أو تم رفض التوكن (401). يرجى تسجيل الدخول مرة أخرى.",
                httpStatus = 401,
                sqlState = sqlState
            )
            403 -> DatabaseDiagnosticState(
                status = DiagnosticCheckStatus.ERROR,
                messageAr = "رفض الخادم القراءة بسبب الصلاحيات أو سياسة RLS (403).",
                httpStatus = 403,
                sqlState = sqlState
            )
            404 -> DatabaseDiagnosticState(
                status = DiagnosticCheckStatus.ERROR,
                messageAr = "الجدول أو المسار غير متوافق أو غير موجود (404).",
                httpStatus = 404,
                sqlState = sqlState
            )
            429 -> DatabaseDiagnosticState(
                status = DiagnosticCheckStatus.WARNING,
                messageAr = "تم تجاوز حد الطلبات مؤقتًا (429). حاول بعد قليل.",
                httpStatus = 429,
                sqlState = sqlState
            )
            in 500..599 -> DatabaseDiagnosticState(
                status = DiagnosticCheckStatus.ERROR,
                messageAr = "خطأ داخلي في خادم قاعدة البيانات (${response.code}).",
                httpStatus = response.code,
                sqlState = sqlState
            )
            else -> {
                val msg = if (sqlState == "42703" || sqlState == "42P01") {
                    "جدول أو عمود غير متوافق في قاعدة البيانات ($sqlState)."
                } else {
                    "استجابة غير متوقعة من قاعدة البيانات (${response.code})."
                }
                DatabaseDiagnosticState(
                    status = DiagnosticCheckStatus.ERROR,
                    messageAr = msg,
                    httpStatus = response.code,
                    sqlState = sqlState
                )
            }
        }
    }

    companion object {
        private val formatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy/MM/dd hh:mm:ss a", Locale.forLanguageTag("ar"))

        private suspend fun loadOfflineStateForTeacher(teacherId: String?): OfflineDiagnosticState {
            if (teacherId.isNullOrBlank()) {
                return OfflineDiagnosticState(
                    pendingCount = 0,
                    failedCount = 0,
                    syncingCount = 0,
                    lastErrorSafeAr = null,
                    isTeacherScoped = true
                )
            }
            return runCatching {
                val dao = DatabaseProvider.getDatabase().outboxDao()
                val ops = dao.observeUnsyncedOperationsForTeacher(teacherId).first()
                val pending = ops.count { it.status.equals("PENDING", ignoreCase = true) }
                val syncing = ops.count { it.status.equals("SYNCING", ignoreCase = true) }
                val failedOps = ops.filter { it.status.equals("FAILED", ignoreCase = true) }
                val lastSafeError = failedOps.firstOrNull()?.let {
                    OutboxSyncErrorClassifier.classify(it.lastError, it.retryCount).messageAr
                }
                OfflineDiagnosticState(
                    pendingCount = pending,
                    failedCount = failedOps.size,
                    syncingCount = syncing,
                    lastErrorSafeAr = lastSafeError,
                    isTeacherScoped = true
                )
            }.getOrDefault(
                OfflineDiagnosticState(
                    pendingCount = 0,
                    failedCount = 0,
                    syncingCount = 0,
                    lastErrorSafeAr = null,
                    isTeacherScoped = true
                )
            )
        }
    }
}
