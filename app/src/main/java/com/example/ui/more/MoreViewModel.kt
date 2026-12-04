package com.example.ui.more

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Grade
import com.example.data.SupabaseClientProvider
import com.example.data.repository.GradeRepository
import com.example.data.repository.NotificationPreferences
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.TeacherRepository
import com.example.data.repository.ThemeMode
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class MoreUiState(
    val teacherName: String = "",
    val teacherPhone: String? = null,
    val avatarUrl: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val grades: List<Grade> = emptyList(),
    val showThemeDialog: Boolean = false,
    val showEditProfileDialog: Boolean = false,
    val showAboutDialog: Boolean = false,
    val showLogoutDialog: Boolean = false,
    val isLoggingOut: Boolean = false,
    val logoutError: String? = null,
    val isTestingWaha: Boolean = false,
    val wahaTestResult: String? = null,
    val showWahaPairingDialog: Boolean = false,
    val isStartingWaha: Boolean = false,
    val wahaSessionStatus: String? = null,
    val wahaQrBase64: String? = null,
    val wahaConnectedPhone: String? = null,
    val wahaPairingError: String? = null,
    val isCheckingWahaStatus: Boolean = false,
    val isPollingWahaStatus: Boolean = false,
    val isPollingTimedOut: Boolean = false,
    val wahaStatusError: String? = null,
    val wahaDiagnosticSummary: String? = null,
    val wahaRequiresReauth: Boolean = false,
    val showWahaReauthConfirmDialog: Boolean = false,
    val isReinitializingWaha: Boolean = false,
    val selectedPairingTab: String = "CODE", // Default is "CODE" for 1-phone optimization
    val pairingPhoneNumber: String = "",
    val pairingCode: String? = null,
    val isRequestingPairingCode: Boolean = false,
    val pairingCodeError: String? = null,
    val isPairingCodeExpired: Boolean = false,
    val isSyncingWahaConfig: Boolean = false,
    val wahaSyncSuccessMessage: String? = null,
    val wahaSyncErrorMessage: String? = null,
    val defaultMonthlyFee: Double = 0.0,
    val notificationPrefs: NotificationPreferences = NotificationPreferences(),
    val showNotificationsDialog: Boolean = false,
    val showLanguageDialog: Boolean = false
)

private data class TeacherSettingsSnapshot(
    val teacherId: String?,
    val teacherName: String,
    val teacherPhone: String?,
    val avatarUrl: String?,
    val themeMode: ThemeMode,
    val grades: List<Grade>,
    val defaultMonthlyFee: Double,
    val notificationPrefs: NotificationPreferences
)

@OptIn(ExperimentalCoroutinesApi::class)
class MoreViewModel(
    private val settingsRepository: SettingsRepository = RepositoryProvider.settingsRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val runInitialCheck: Boolean = true,
    edgeFunctionUrl: String? = null,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    private val maxPollAttempts: Int = DEFAULT_MAX_POLL_ATTEMPTS
) : ViewModel() {

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS: Long = 3_000L
        const val DEFAULT_MAX_POLL_ATTEMPTS: Int = 50
        private const val MAX_CONSECUTIVE_POLL_ERRORS: Int = 3

        val defaultOkHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()
        }
    }

    private val _uiState = MutableStateFlow(MoreUiState())
    val uiState: StateFlow<MoreUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var startWahaJob: Job? = null
    private var pairingJob: Job? = null
    private var immediateCheckJob: Job? = null
    private val statusCheckMutex = Mutex()
    private val operationGeneration = AtomicLong(0L)
    @Volatile
    private var activeTeacherId: String? = null
    private var pollingAttemptCount = 0
    private var consecutivePollErrors = 0
    // In-memory only reference to pairing code copied to clipboard (never logged/persisted)
    private var lastCopiedPairingCode: String? = null

    private val wahaSessionUrl: String by lazy {
        edgeFunctionUrl?.takeIf { it.isNotBlank() }
            ?: SupabaseClientProvider.getEdgeFunctionUrl("waha-session")
    }

    init {
        loadData()
    }

    private fun resolveTeacherId(): String? {
        return activeTeacherId?.takeIf { it.isNotBlank() }
            ?: SupabaseClientProvider.mockTeacherId?.takeIf { it.isNotBlank() }
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    }

    private fun isResponseValidForSession(
        resJson: JSONObject?,
        expectedTeacherId: String?,
        requestGen: Long
    ): Boolean {
        if (requestGen != operationGeneration.get()) return false
        val currentTeacherId = resolveTeacherId()
        if (expectedTeacherId != null && currentTeacherId != null && expectedTeacherId != currentTeacherId) {
            return false
        }
        val respSessionName = resJson?.optString("session_name", "")
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        if (respSessionName != null && expectedTeacherId != null && respSessionName != "teacher_$expectedTeacherId") {
            return false
        }
        return true
    }

    private fun loadData() {
        viewModelScope.launch {
            val teacher = teacherRepository.fetchCurrentTeacher()
            if (!teacher?.id.isNullOrBlank()) {
                activeTeacherId = teacher?.id
            }
            (gradeRepository as? com.example.data.repository.SupabaseGradeRepository)?.fetchGrades()
            if (runInitialCheck) {
                fetchWahaStatus()
            }
        }

        viewModelScope.launch {
            combine(
                teacherRepository.getCurrentTeacher(),
                settingsRepository.getThemeMode(),
                gradeRepository.getGrades(),
                settingsRepository.getDefaultMonthlyFee(),
                settingsRepository.getNotificationPreferences()
            ) { teacher, theme, grades, defaultFee, notifPrefs ->
                val name = teacher?.fullName?.ifBlank { null } ?: teacher?.email ?: ""
                val phone = teacher?.phoneNumber?.ifBlank { null }
                TeacherSettingsSnapshot(
                    teacherId = teacher?.id,
                    teacherName = name,
                    teacherPhone = phone,
                    avatarUrl = teacher?.avatarUrl,
                    themeMode = theme,
                    grades = grades.sortedBy { it.displayOrder },
                    defaultMonthlyFee = defaultFee,
                    notificationPrefs = notifPrefs
                )
            }.collect { snapshot ->
                val previousTeacherId = activeTeacherId
                val incomingTeacherId = snapshot.teacherId?.takeIf { it.isNotBlank() }
                val switchedTeacher = previousTeacherId != null &&
                    incomingTeacherId != null &&
                    previousTeacherId != incomingTeacherId
                if (incomingTeacherId != null) {
                    activeTeacherId = incomingTeacherId
                }
                if (switchedTeacher) {
                    operationGeneration.incrementAndGet()
                    startWahaJob?.cancel()
                    pairingJob?.cancel()
                    immediateCheckJob?.cancel()
                    stopWahaPolling()
                    lastCopiedPairingCode = null
                }
                _uiState.update { current ->
                    val base = if (switchedTeacher) {
                        current.copy(
                            showWahaPairingDialog = false,
                            isStartingWaha = false,
                            wahaSessionStatus = null,
                            wahaQrBase64 = null,
                            wahaConnectedPhone = null,
                            wahaPairingError = null,
                            isCheckingWahaStatus = false,
                            isPollingWahaStatus = false,
                            isPollingTimedOut = false,
                            wahaStatusError = null,
                            wahaDiagnosticSummary = null,
                            wahaRequiresReauth = false,
                            showWahaReauthConfirmDialog = false,
                            isReinitializingWaha = false,
                            pairingCode = null,
                            isRequestingPairingCode = false,
                            pairingCodeError = null,
                            isPairingCodeExpired = false,
                            wahaSyncSuccessMessage = null,
                            wahaSyncErrorMessage = null
                        )
                    } else {
                        current
                    }
                    base.copy(
                        teacherName = snapshot.teacherName,
                        teacherPhone = snapshot.teacherPhone,
                        avatarUrl = snapshot.avatarUrl,
                        themeMode = snapshot.themeMode,
                        grades = snapshot.grades,
                        defaultMonthlyFee = snapshot.defaultMonthlyFee,
                        notificationPrefs = snapshot.notificationPrefs
                    )
                }
            }
        }
    }

    private suspend fun fetchWahaStatus() {
        pollWahaStatusInternal(
            expectedGen = operationGeneration.get(),
            expectedTeacherId = resolveTeacherId(),
            allowQrFetch = false
        )
    }

    fun openThemeDialog() {
        _uiState.update { it.copy(showThemeDialog = true) }
    }

    fun closeThemeDialog() {
        _uiState.update { it.copy(showThemeDialog = false) }
    }

    fun selectTheme(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
            closeThemeDialog()
        }
    }

    fun openEditProfileDialog() {
        _uiState.update { it.copy(showEditProfileDialog = true) }
    }

    fun closeEditProfileDialog() {
        _uiState.update { it.copy(showEditProfileDialog = false) }
    }

    fun updateTeacherName(newName: String) {
        viewModelScope.launch {
            if (newName.isNotBlank()) {
                val currentTeacher = teacherRepository.fetchCurrentTeacher()
                teacherRepository.updateTeacherProfile(
                    fullName = newName.trim(),
                    phoneNumber = currentTeacher?.phoneNumber,
                    subject = currentTeacher?.subject,
                    centerName = currentTeacher?.centerName,
                    avatarUrl = currentTeacher?.avatarUrl
                )
            }
            closeEditProfileDialog()
        }
    }

    fun openAboutDialog() {
        _uiState.update { it.copy(showAboutDialog = true) }
    }

    fun closeAboutDialog() {
        _uiState.update { it.copy(showAboutDialog = false) }
    }

    fun openNotificationsDialog() {
        _uiState.update { it.copy(showNotificationsDialog = true) }
    }

    fun closeNotificationsDialog() {
        _uiState.update { it.copy(showNotificationsDialog = false) }
    }

    fun saveNotificationAndFeeSettings(prefs: NotificationPreferences, defaultFee: Double) {
        viewModelScope.launch {
            settingsRepository.setNotificationPreferences(prefs)
            settingsRepository.setDefaultMonthlyFee(defaultFee.coerceAtLeast(0.0))
            closeNotificationsDialog()
        }
    }

    fun openLanguageDialog() {
        _uiState.update { it.copy(showLanguageDialog = true) }
    }

    fun closeLanguageDialog() {
        _uiState.update { it.copy(showLanguageDialog = false) }
    }

    fun openLogoutDialog() {
        _uiState.update {
            it.copy(
                showLogoutDialog = true,
                logoutError = null
            )
        }
    }

    fun closeLogoutDialog() {
        _uiState.update {
            it.copy(
                showLogoutDialog = false,
                logoutError = null
            )
        }
    }

    fun performLogout(onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoggingOut = true, logoutError = null) }
            operationGeneration.incrementAndGet()
            startWahaJob?.cancel()
            pairingJob?.cancel()
            immediateCheckJob?.cancel()
            stopWahaPolling()
            val result = com.example.data.auth.AccountSessionManager.logout()
            if (result.isSuccess) {
                activeTeacherId = null
                lastCopiedPairingCode = null
                _uiState.update {
                    it.copy(
                        isLoggingOut = false,
                        showLogoutDialog = false,
                        showWahaPairingDialog = false,
                        wahaSessionStatus = null,
                        wahaConnectedPhone = null,
                        wahaQrBase64 = null,
                        pairingCode = null,
                        wahaDiagnosticSummary = null,
                        wahaRequiresReauth = false,
                        showWahaReauthConfirmDialog = false,
                        isReinitializingWaha = false
                    )
                }
                onSuccess()
            } else {
                val errorMsg = result.exceptionOrNull()?.localizedMessage
                    ?: "حدث خطأ أثناء تسجيل الخروج، يرجى المحاولة مرة أخرى."
                _uiState.update {
                    it.copy(
                        isLoggingOut = false,
                        logoutError = errorMsg
                    )
                }
            }
        }
    }

    fun testWahaConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingWaha = true, wahaTestResult = null) }
            try {
                val token = SupabaseClientProvider.client.auth.currentAccessTokenOrNull()
                if (token.isNullOrBlank()) {
                    _uiState.update {
                        it.copy(
                            isTestingWaha = false,
                            wahaTestResult = "انتهت جلسة تسجيل الدخول. يرجى تسجيل الدخول مرة أخرى."
                        )
                    }
                    return@launch
                }

                val jsonObject = JSONObject()
                jsonObject.put("action", "TEST_WAHA_CONNECTION")
                val bodyString = jsonObject.toString()

                val requestBody = bodyString.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

                val requestBuilder = Request.Builder()
                    .url(wahaSessionUrl)
                    .post(requestBody)
                    .header("Authorization", "Bearer $token")

                val startTime = System.currentTimeMillis()
                val response = withContext(ioDispatcher) {
                    okHttpClient.newCall(requestBuilder.build()).execute()
                }
                val latencyMs = System.currentTimeMillis() - startTime

                response.use { res ->
                    val code = res.code
                    val responseStr = res.body?.string() ?: ""
                    if (com.example.BuildConfig.DEBUG) android.util.Log.d("WahaTest", "Raw response: $responseStr (code: $code)")

                    var resJson: JSONObject? = null
                    try {
                        resJson = JSONObject(responseStr)
                    } catch (_: Exception) {
                        // JSON parsing failed
                    }

                    val reachable = if (resJson != null) {
                        resJson.optBoolean("reachable", true)
                    } else {
                        true
                    }

                    val statusVal = if (resJson != null && resJson.has("status") && !resJson.isNull("status")) {
                        resJson.optInt("status")
                    } else {
                        code
                    }

                    val success = if (resJson != null && resJson.has("success")) {
                        resJson.optBoolean("success", false)
                    } else {
                        res.isSuccessful
                    }

                    val jsonLatency = if (resJson != null && resJson.has("latency_ms")) {
                        resJson.optLong("latency_ms", latencyMs)
                    } else {
                        latencyMs
                    }

                    val sessionExists = if (resJson != null && resJson.has("session_exists")) {
                        resJson.optBoolean("session_exists", statusVal != 404)
                    } else {
                        statusVal != 404
                    }

                    val sessionStatus = resJson?.optString("session_status", if (statusVal == 404) "NOT_FOUND" else "UNKNOWN") ?: "UNKNOWN"
                    val rawSessionStatus = resJson?.optString("raw_session_status", "")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val wahaVersion = resJson?.optString("waha_version", "")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val wahaEngine = resJson?.optString("waha_engine", "")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val wahaHttpStatus = resJson?.optInt("waha_http_status", 0)?.takeIf { it > 0 }
                    val diagObj = resJson?.optJSONObject("diagnostic")
                    val failureReason = diagObj?.optString("failure_reason", "")
                        ?.takeIf { it.isNotBlank() && it != "null" }

                    val isConnected = if (resJson != null && resJson.has("whatsapp_connected")) {
                        resJson.optBoolean("whatsapp_connected", false)
                    } else {
                        sessionStatus == "WORKING" || sessionStatus == "CONNECTED"
                    }

                    val resultText = buildString {
                        append("WhatsApp Server Connection Test\n\n")
                        append("reachable: $reachable\n")
                        append("session_exists: $sessionExists\n")
                        append("status: $statusVal\n")
                        if (wahaHttpStatus != null) append("waha_http_status: $wahaHttpStatus\n")
                        append("session_status: $sessionStatus\n")
                        if (rawSessionStatus != null) append("raw_session_status: $rawSessionStatus\n")
                        if (wahaEngine != null) append("waha_engine: $wahaEngine\n")
                        if (wahaVersion != null) append("waha_version: $wahaVersion\n")
                        if (failureReason != null) append("failure_reason: $failureReason\n")
                        append("whatsapp_connected: $isConnected\n")
                        append("latency_ms: ${jsonLatency}ms\n")
                        append("success: $success")

                        if (!reachable) {
                            append("\n\nتعذر الوصول إلى خادم WAHA. يرجى التحقق من عمل السيرفر والمفتاح.")
                        } else if (!sessionExists) {
                            append("\n\nخادم WhatsApp متصل وجاهز للعمل ✓\n(الجلسة غير موجودة بعد - يمكنك الضغط على 'ربط WhatsApp' لبدء الربط).")
                        } else if (isConnected) {
                            append("\n\nجلسة WhatsApp متصلة وتعمل بنجاح ✓")
                        } else {
                            append("\n\nالخادم متصل، وحالة الجلسة: $sessionStatus")
                        }
                    }

                    _uiState.update {
                        it.copy(isTestingWaha = false, wahaTestResult = resultText)
                    }
                }
            } catch (e: java.net.SocketTimeoutException) {
                _uiState.update {
                    it.copy(
                        isTestingWaha = false,
                        wahaTestResult = buildString {
                            append("WhatsApp Server Connection Test\n\n")
                            append("reachable: false\n")
                            append("status: 0\n")
                            append("latency_ms: 0ms\n")
                            append("success: false")
                        }
                    )
                }
            } catch (e: java.io.IOException) {
                _uiState.update {
                    it.copy(
                        isTestingWaha = false,
                        wahaTestResult = buildString {
                            append("WhatsApp Server Connection Test\n\n")
                            append("reachable: false\n")
                            append("status: 0\n")
                            append("latency_ms: 0ms\n")
                            append("success: false")
                        }
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isTestingWaha = false,
                        wahaTestResult = buildString {
                            append("WhatsApp Server Connection Test\n\n")
                            append("reachable: false\n")
                            append("status: 0\n")
                            append("latency_ms: 0ms\n")
                            append("success: false")
                        }
                    )
                }
            }
        }
    }

    fun dismissWahaTestResult() {
        _uiState.update { it.copy(wahaTestResult = null, isTestingWaha = false) }
    }

    fun openWahaPairingDialog() {
        val initialPhone = _uiState.value.teacherPhone ?: _uiState.value.pairingPhoneNumber
        _uiState.update {
            it.copy(
                showWahaPairingDialog = true,
                wahaPairingError = null,
                wahaStatusError = null,
                wahaDiagnosticSummary = null,
                wahaRequiresReauth = false,
                showWahaReauthConfirmDialog = false,
                isReinitializingWaha = false,
                isPollingTimedOut = false,
                wahaSyncSuccessMessage = null,
                wahaSyncErrorMessage = null,
                selectedPairingTab = "CODE",
                pairingPhoneNumber = initialPhone,
                pairingCode = null,
                isRequestingPairingCode = false,
                pairingCodeError = null,
                isPairingCodeExpired = false
            )
        }

        // Always verify live status against server instead of trusting stale local state
        checkStatusImmediately(resumePollingIfWaiting = false)
    }

    fun syncWahaConfig() {
        if (_uiState.value.isSyncingWahaConfig) return // Prevent repeated clicks

        viewModelScope.launch {
            val reqGen = operationGeneration.get()
            val expectedTeacherId = resolveTeacherId()
            _uiState.update {
                it.copy(
                    isSyncingWahaConfig = true,
                    wahaSyncSuccessMessage = null,
                    wahaSyncErrorMessage = null
                )
            }

            try {
                val token = SupabaseClientProvider.client.auth.currentAccessTokenOrNull()

                val jsonObject = JSONObject().apply { put("action", "START") }
                val requestBody = jsonObject.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

                val requestBuilder = Request.Builder()
                    .url(wahaSessionUrl)
                    .post(requestBody)

                if (!token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }

                val response = withContext(ioDispatcher) {
                    okHttpClient.newCall(requestBuilder.build()).execute()
                }

                response.use { res ->
                    val responseStr = res.body?.string() ?: ""
                    val resJson = try {
                        if (responseStr.isNotBlank()) JSONObject(responseStr) else null
                    } catch (_: Exception) {
                        null
                    }

                    if (!isResponseValidForSession(resJson, expectedTeacherId, reqGen)) {
                        _uiState.update { it.copy(isSyncingWahaConfig = false) }
                        return@launch
                    }

                    if (!res.isSuccessful) {
                        val errorMsg = resJson?.optString("message")?.takeIf { it.isNotBlank() }
                            ?: "فشل مزامنة إعدادات WhatsApp (رمز الخطأ: ${res.code})"
                        _uiState.update {
                            it.copy(
                                isSyncingWahaConfig = false,
                                wahaSyncErrorMessage = errorMsg
                            )
                        }
                        return@launch
                    }

                    val success = resJson?.optBoolean("success", false) ?: false
                    if (success) {
                        val normalizedStatus = WahaSessionNormalizer.extractStatusFromJson(resJson)
                        val connectedPhone = resJson?.optString("connected_phone", "")
                            ?.takeIf { it.isNotBlank() && it != "null" }

                        _uiState.update {
                            it.copy(
                                isSyncingWahaConfig = false,
                                wahaSyncSuccessMessage = "تمت مزامنة إعدادات WhatsApp بنجاح",
                                wahaSessionStatus = normalizedStatus ?: it.wahaSessionStatus,
                                wahaConnectedPhone = if (WahaSessionNormalizer.isConnected(normalizedStatus)) {
                                    connectedPhone ?: it.wahaConnectedPhone
                                } else null,
                                wahaStatusError = null
                            )
                        }
                        if (WahaSessionNormalizer.isConnected(normalizedStatus)) {
                            stopWahaPolling()
                        }
                    } else {
                        val errorMsg = resJson?.optString("message")?.takeIf { it.isNotBlank() }
                            ?: "تعذر مزامنة إعدادات WhatsApp"
                        _uiState.update {
                            it.copy(
                                isSyncingWahaConfig = false,
                                wahaSyncErrorMessage = errorMsg
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSyncingWahaConfig = false,
                        wahaSyncErrorMessage = e.localizedMessage ?: "حدث خطأ أثناء الاتصال بالخادم"
                    )
                }
            }
        }
    }

    fun dismissWahaSyncStatus() {
        _uiState.update {
            it.copy(
                wahaSyncSuccessMessage = null,
                wahaSyncErrorMessage = null
            )
        }
    }

    fun closeWahaPairingDialog() {
        stopWahaPolling()
        startWahaJob?.cancel()
        immediateCheckJob?.cancel()
        _uiState.update {
            it.copy(
                showWahaPairingDialog = false,
                isPollingWahaStatus = false
            )
        }
    }

    fun startWaha() {
        if (_uiState.value.isStartingWaha || _uiState.value.isReinitializingWaha || startWahaJob?.isActive == true) return
        stopWahaPolling()
        val reqGen = operationGeneration.incrementAndGet()
        val expectedTeacherId = resolveTeacherId()
        val stateBefore = _uiState.value.wahaSessionStatus

        if (com.example.BuildConfig.DEBUG) {
            android.util.Log.d(
                "WahaSession",
                "[START] Phase: DISPATCH_REQUEST | Action: START | StateBefore: $stateBefore"
            )
        }

        _uiState.update {
            it.copy(
                isStartingWaha = true,
                wahaPairingError = null,
                wahaStatusError = null,
                wahaDiagnosticSummary = null,
                wahaRequiresReauth = false,
                isPollingTimedOut = false
            )
        }

        startWahaJob = viewModelScope.launch {
            try {
                val token = SupabaseClientProvider.client.auth.currentAccessTokenOrNull()

                val jsonObject = JSONObject().apply { put("action", "START") }
                val requestBody = jsonObject.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

                val requestBuilder = Request.Builder()
                    .url(wahaSessionUrl)
                    .post(requestBody)

                if (!token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }

                val response = withContext(ioDispatcher) {
                    okHttpClient.newCall(requestBuilder.build()).execute()
                }

                response.use { res ->
                    val responseStr = res.body?.string() ?: ""
                    val resJson = try {
                        if (responseStr.isNotBlank()) JSONObject(responseStr) else null
                    } catch (_: Exception) {
                        null
                    }

                    if (!isResponseValidForSession(resJson, expectedTeacherId, reqGen)) {
                        if (com.example.BuildConfig.DEBUG) {
                            android.util.Log.w(
                                "WahaSession",
                                "[START] Phase: REJECTED_STALE_SESSION | Gen: $reqGen != ${operationGeneration.get()} or teacher mismatch"
                            )
                        }
                        return@launch
                    }

                    if (!res.isSuccessful) {
                        val serverMsg = resJson?.optString("message")?.takeIf { it.isNotBlank() && it != "null" }
                        val extractedStatus = WahaSessionNormalizer.extractStatusFromJson(resJson)
                        val diagSummary = WahaSessionNormalizer.extractDiagnosticSummary(resJson)
                        val requiresReauth = resJson?.optBoolean("requires_reauth", false) == true
                        val errStatus = when {
                            res.code == 401 || res.code == 403 -> WahaSessionNormalizer.STATUS_UNAUTHORIZED
                            res.code == 409 -> null
                            extractedStatus != null -> extractedStatus
                            else -> WahaSessionNormalizer.STATUS_FAILED
                        }

                        if (com.example.BuildConfig.DEBUG) {
                            android.util.Log.e(
                                "WahaSession",
                                "[START] Phase: HTTP_ERROR | HTTP: ${res.code} | ExtractedError: ${serverMsg ?: "empty"} | StateBefore: $stateBefore | StateAfter: ${errStatus ?: stateBefore} | RequiresReauth: $requiresReauth"
                            )
                        }

                        _uiState.update { current ->
                            current.copy(
                                isStartingWaha = false,
                                wahaSessionStatus = if (errStatus != null && (extractedStatus != null ||
                                        res.code == 401 ||
                                        res.code == 403 ||
                                        WahaSessionNormalizer.isConnected(current.wahaSessionStatus) ||
                                        current.wahaSessionStatus == null)
                                ) {
                                    errStatus
                                } else {
                                    current.wahaSessionStatus
                                },
                                wahaPairingError = serverMsg ?: "تعذر الاتصال بخادم واتساب حالياً. يرجى التحقق من الاتصال بالإنترنت.",
                                wahaDiagnosticSummary = diagSummary,
                                wahaRequiresReauth = requiresReauth
                            )
                        }
                        return@launch
                    }

                    val success = resJson?.optBoolean("success", false) ?: false
                    if (!success) {
                        val msg = resJson?.optString("message", "تعذر الاتصال بخدمة واتساب")
                            ?: "تعذر الاتصال بخدمة واتساب"
                        val extractedErrStatus = WahaSessionNormalizer.extractStatusFromJson(resJson)
                        val diagSummary = WahaSessionNormalizer.extractDiagnosticSummary(resJson)
                        val requiresReauth = resJson?.optBoolean("requires_reauth", false) == true
                        val isQrPending = msg.contains("not available yet", ignoreCase = true) ||
                            msg.contains("QR code is not available", ignoreCase = true) ||
                            msg.contains("جاري تجهيز", ignoreCase = true) ||
                            msg.contains("started but QR", ignoreCase = true) ||
                            extractedErrStatus == WahaSessionNormalizer.STATUS_STARTING

                        if (isQrPending) {
                            val waitingStatus = if (extractedErrStatus == WahaSessionNormalizer.STATUS_STARTING) {
                                WahaSessionNormalizer.STATUS_STARTING
                            } else {
                                WahaSessionNormalizer.STATUS_SCAN_QR_CODE
                            }

                            if (com.example.BuildConfig.DEBUG) {
                                android.util.Log.d(
                                    "WahaSession",
                                    "[START] Phase: QR_PENDING | HTTP: ${res.code} | Message: $msg | StateBefore: $stateBefore | StateAfter: $waitingStatus"
                                )
                            }

                            _uiState.update {
                                it.copy(
                                    isStartingWaha = false,
                                    wahaSessionStatus = waitingStatus,
                                    wahaPairingError = null,
                                    wahaStatusError = null,
                                    wahaDiagnosticSummary = null,
                                    wahaRequiresReauth = false
                                )
                            }
                            startWahaPolling()
                            return@launch
                        }

                        val errStatus = extractedErrStatus ?: WahaSessionNormalizer.STATUS_FAILED
                        val isUnknownFutureStatus = extractedErrStatus != null &&
                            !WahaSessionNormalizer.isKnownStatus(extractedErrStatus)

                        if (com.example.BuildConfig.DEBUG) {
                            android.util.Log.e(
                                "WahaSession",
                                "[START] Phase: WAHA_REJECTED | HTTP: ${res.code} | ExtractedError: $msg | StateBefore: $stateBefore | StateAfter: $errStatus"
                            )
                        }

                        _uiState.update {
                            it.copy(
                                isStartingWaha = false,
                                wahaSessionStatus = errStatus,
                                wahaConnectedPhone = null,
                                wahaPairingError = msg,
                                wahaDiagnosticSummary = diagSummary,
                                wahaRequiresReauth = if (isUnknownFutureStatus) false else requiresReauth
                            )
                        }
                        return@launch
                    }

                    val normalizedStatus = WahaSessionNormalizer.extractStatusFromJson(
                        resJson,
                        defaultIfConnected = WahaSessionNormalizer.STATUS_CONNECTED
                    ) ?: WahaSessionNormalizer.STATUS_SCAN_QR_CODE
                    val connectedPhone = resJson?.optString("connected_phone", "")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val qrData = extractQrData(resJson)

                    if (com.example.BuildConfig.DEBUG) {
                        android.util.Log.d(
                            "WahaSession",
                            "[START] Phase: SUCCESS | HTTP: ${res.code} | StateBefore: $stateBefore | StateAfter: $normalizedStatus | HasQr: ${qrData != null}"
                        )
                    }

                    if (WahaSessionNormalizer.isConnected(normalizedStatus)) {
                        _uiState.update {
                            it.copy(
                                isStartingWaha = false,
                                wahaSessionStatus = WahaSessionNormalizer.STATUS_CONNECTED,
                                wahaConnectedPhone = connectedPhone ?: it.wahaConnectedPhone,
                                wahaQrBase64 = null,
                                pairingCode = null,
                                isPairingCodeExpired = false,
                                isPollingTimedOut = false,
                                wahaPairingError = null,
                                pairingCodeError = null,
                                wahaStatusError = null,
                                wahaDiagnosticSummary = null,
                                wahaRequiresReauth = false,
                                showWahaReauthConfirmDialog = false
                            )
                        }
                        stopWahaPolling()
                        refreshTeacherSessionSilently()
                    } else if (WahaSessionNormalizer.isWaitingForPairing(normalizedStatus)) {
                        _uiState.update {
                            it.copy(
                                isStartingWaha = false,
                                wahaSessionStatus = normalizedStatus,
                                wahaConnectedPhone = null,
                                wahaQrBase64 = qrData ?: it.wahaQrBase64,
                                wahaPairingError = null,
                                wahaStatusError = null
                            )
                        }
                        startWahaPolling()
                    } else {
                        _uiState.update {
                            it.copy(
                                isStartingWaha = false,
                                wahaSessionStatus = normalizedStatus,
                                wahaConnectedPhone = null,
                                wahaQrBase64 = qrData
                            )
                        }
                        stopWahaPolling()
                    }
                }
            } catch (e: java.io.IOException) {
                if (reqGen != operationGeneration.get()) return@launch
                if (com.example.BuildConfig.DEBUG) {
                    android.util.Log.e(
                        "WahaSession",
                        "[START] Phase: NETWORK_EXCEPTION | Error: ${e.javaClass.simpleName}: ${e.message} | StateBefore: $stateBefore | StateAfter: NETWORK_ERROR"
                    )
                }
                _uiState.update { current ->
                    current.copy(
                        isStartingWaha = false,
                        wahaSessionStatus = if (WahaSessionNormalizer.isConnected(current.wahaSessionStatus) || current.wahaSessionStatus == null) {
                            WahaSessionNormalizer.STATUS_NETWORK_ERROR
                        } else {
                            current.wahaSessionStatus
                        },
                        wahaPairingError = "تعذر الاتصال بالخادم. يرجى التحقق من اتصال الإنترنت."
                    )
                }
            } catch (e: Exception) {
                if (reqGen != operationGeneration.get()) return@launch
                if (com.example.BuildConfig.DEBUG) {
                    android.util.Log.e(
                        "WahaSession",
                        "[START] Phase: UNEXPECTED_EXCEPTION | Error: ${e.javaClass.simpleName}: ${e.message} | StateBefore: $stateBefore | StateAfter: FAILED"
                    )
                }
                _uiState.update { current ->
                    current.copy(
                        isStartingWaha = false,
                        wahaSessionStatus = if (WahaSessionNormalizer.isConnected(current.wahaSessionStatus) || current.wahaSessionStatus == null) {
                            WahaSessionNormalizer.STATUS_FAILED
                        } else {
                            current.wahaSessionStatus
                        },
                        wahaPairingError = "حدث خطأ غير متوقع: ${e.localizedMessage ?: "خطأ بالاتصال"}"
                    )
                }
            }
        }
    }

    private fun extractQrData(resJson: JSONObject?): String? {
        if (resJson == null || !resJson.has("qr") || resJson.isNull("qr")) return null
        val qrObj = resJson.optJSONObject("qr")
        val raw = if (qrObj != null) {
            qrObj.optString("data", qrObj.optString("qr", ""))
        } else {
            resJson.optString("qr", "")
        }
        return raw.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun refreshTeacherSessionSilently() {
        viewModelScope.launch {
            try {
                teacherRepository.fetchCurrentTeacher()
            } catch (_: Exception) {
                // Keep live WAHA connected state; teacher profile refresh is best-effort
            }
        }
    }

    fun startWahaPolling() {
        if (pollingJob?.isActive == true) return
        val startGen = operationGeneration.get()
        val expectedTeacherId = resolveTeacherId()
        pollingAttemptCount = 0
        consecutivePollErrors = 0
        _uiState.update {
            it.copy(
                isPollingWahaStatus = true,
                isPollingTimedOut = false
            )
        }
        pollingJob = viewModelScope.launch {
            try {
                while (isActive && pollingAttemptCount < maxPollAttempts) {
                    kotlinx.coroutines.delay(pollIntervalMs)
                    if (!isActive || startGen != operationGeneration.get()) break
                    pollingAttemptCount++
                    pollWahaStatusInternal(
                        expectedGen = startGen,
                        expectedTeacherId = expectedTeacherId,
                        allowQrFetch = true
                    )
                    val currentStatus = _uiState.value.wahaSessionStatus
                    if (WahaSessionNormalizer.isConnected(currentStatus) ||
                        currentStatus == WahaSessionNormalizer.STATUS_FAILED ||
                        currentStatus == WahaSessionNormalizer.STATUS_UNAUTHORIZED
                    ) {
                        break
                    }
                    if (consecutivePollErrors >= MAX_CONSECUTIVE_POLL_ERRORS) {
                        _uiState.update {
                            it.copy(
                                wahaPairingError = it.wahaStatusError
                                    ?: "تعذر التحقق من حالة واتساب. تحقق من الإنترنت وأعد المحاولة."
                            )
                        }
                        break
                    }
                }
                if (pollingAttemptCount >= maxPollAttempts &&
                    isActive &&
                    startGen == operationGeneration.get() &&
                    !WahaSessionNormalizer.isConnected(_uiState.value.wahaSessionStatus)
                ) {
                    _uiState.update { current ->
                        val hasActiveCode = !current.pairingCode.isNullOrBlank()
                        current.copy(
                            isPollingWahaStatus = false,
                            isPollingTimedOut = true,
                            isPairingCodeExpired = hasActiveCode || current.isPairingCodeExpired,
                            pairingCodeError = if (hasActiveCode) "انتهت صلاحية الكود" else current.pairingCodeError,
                            wahaPairingError = if (!hasActiveCode && current.selectedPairingTab == "QR") {
                                "انتهت مهلة انتظار مسح رمز QR. يمكنك متابعة الفحص أو تحديث الرمز."
                            } else {
                                current.wahaPairingError
                            }
                        )
                    }
                }
            } finally {
                if (startGen == operationGeneration.get()) {
                    _uiState.update { it.copy(isPollingWahaStatus = false) }
                }
            }
        }
    }

    fun checkStatusImmediately(resumePollingIfWaiting: Boolean = true) {
        immediateCheckJob?.cancel()
        val reqGen = operationGeneration.get()
        val expectedTeacherId = resolveTeacherId()
        immediateCheckJob = viewModelScope.launch {
            _uiState.update { it.copy(isCheckingWahaStatus = true) }
            try {
                pollWahaStatusInternal(
                    expectedGen = reqGen,
                    expectedTeacherId = expectedTeacherId,
                    allowQrFetch = _uiState.value.showWahaPairingDialog && _uiState.value.selectedPairingTab == "QR"
                )
                if (reqGen == operationGeneration.get()) {
                    val state = _uiState.value
                    val currentStatus = state.wahaSessionStatus
                    val shouldResume = resumePollingIfWaiting &&
                        !WahaSessionNormalizer.isConnected(currentStatus) &&
                        !WahaSessionNormalizer.isError(currentStatus) &&
                        !WahaSessionNormalizer.isStoppedOrDisconnectedState(currentStatus) &&
                        (WahaSessionNormalizer.isWaitingForPairing(currentStatus) ||
                            (!state.pairingCode.isNullOrBlank() && !state.isPairingCodeExpired))
                    if (shouldResume && pollingJob?.isActive != true) {
                        startWahaPolling()
                    }
                }
            } finally {
                _uiState.update { it.copy(isCheckingWahaStatus = false) }
            }
        }
    }

    fun onScreenResumed() {
        val dialogOpen = _uiState.value.showWahaPairingDialog
        checkStatusImmediately(resumePollingIfWaiting = dialogOpen)
    }

    fun onScreenStopped() {
        stopWahaPolling()
    }

    fun continueWahaPolling() {
        _uiState.update {
            it.copy(
                isPollingTimedOut = false,
                wahaPairingError = null,
                wahaStatusError = null
            )
        }
        checkStatusImmediately(resumePollingIfWaiting = true)
    }

    fun stopWahaPolling() {
        pollingJob?.cancel()
        pollingJob = null
        pollingAttemptCount = 0
        consecutivePollErrors = 0
        _uiState.update { it.copy(isPollingWahaStatus = false) }
    }

    fun recordPairingCodeCopied(code: String) {
        lastCopiedPairingCode = code
    }

    fun shouldClearClipboard(currentClipText: String?): Boolean {
        val target = lastCopiedPairingCode
        if (!target.isNullOrBlank() && currentClipText == target) {
            lastCopiedPairingCode = null
            return true
        }
        return false
    }

    fun requestNewPairingCode() {
        stopWahaPolling()
        _uiState.update {
            it.copy(
                pairingCode = null,
                isPairingCodeExpired = false,
                isPollingTimedOut = false,
                pairingCodeError = null,
                wahaStatusError = null
            )
        }
        requestPairingCode()
    }

    private suspend fun pollWahaStatusInternal(
        expectedGen: Long,
        expectedTeacherId: String?,
        allowQrFetch: Boolean
    ) {
        statusCheckMutex.withLock {
            if (expectedGen != operationGeneration.get()) return
            try {
                val token = SupabaseClientProvider.client.auth.currentAccessTokenOrNull()

                val snapshot = _uiState.value
                val shouldFetchMissingQr = allowQrFetch &&
                    snapshot.showWahaPairingDialog &&
                    snapshot.selectedPairingTab == "QR" &&
                    snapshot.wahaQrBase64.isNullOrBlank() &&
                    !WahaSessionNormalizer.isConnected(snapshot.wahaSessionStatus)

                val action = if (shouldFetchMissingQr) "GET_QR" else "TEST_WAHA_CONNECTION"
                val jsonObject = JSONObject().apply { put("action", action) }
                val requestBody = jsonObject.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

                val requestBuilder = Request.Builder()
                    .url(wahaSessionUrl)
                    .post(requestBody)

                if (!token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }

                val response = withContext(ioDispatcher) {
                    okHttpClient.newCall(requestBuilder.build()).execute()
                }

                response.use { res ->
                    val responseStr = res.body?.string() ?: ""
                    val resJson = try {
                        if (responseStr.isNotBlank()) JSONObject(responseStr) else null
                    } catch (_: Exception) {
                        null
                    }

                    if (!isResponseValidForSession(resJson, expectedTeacherId, expectedGen)) {
                        return
                    }

                    if (!res.isSuccessful) {
                        val isAuthErr = res.code == 401 || res.code == 403
                        val errStatus = if (isAuthErr) {
                            WahaSessionNormalizer.STATUS_UNAUTHORIZED
                        } else {
                            WahaSessionNormalizer.STATUS_NETWORK_ERROR
                        }
                        val errMsg = resJson?.optString("message")?.takeIf { it.isNotBlank() && it != "null" }
                            ?: if (isAuthErr) {
                                "انتهت جلسة تسجيل الدخول. يرجى تسجيل الدخول مرة أخرى."
                            } else {
                                "تعذر التحقق من حالة واتساب (رمز الخطأ: ${res.code})"
                            }
                        consecutivePollErrors++
                        _uiState.update { current ->
                            current.copy(
                                wahaSessionStatus = if (isAuthErr ||
                                    WahaSessionNormalizer.isConnected(current.wahaSessionStatus) ||
                                    current.wahaSessionStatus == null
                                ) {
                                    errStatus
                                } else {
                                    current.wahaSessionStatus
                                },
                                wahaConnectedPhone = if (isAuthErr) null else current.wahaConnectedPhone,
                                wahaStatusError = errMsg,
                                wahaPairingError = if (isAuthErr) errMsg else current.wahaPairingError
                            )
                        }
                        if (isAuthErr) {
                            stopWahaPolling()
                        }
                        return
                    }

                    if (resJson == null) return

                    val normalizedStatus = WahaSessionNormalizer.extractStatusFromJson(
                        resJson = resJson,
                        defaultIfConnected = WahaSessionNormalizer.STATUS_CONNECTED
                    ) ?: return

                    val connectedPhone = resJson.optString("connected_phone", "")
                        .takeIf { it.isNotBlank() && it != "null" }
                    val qrData = extractQrData(resJson)

                    if (com.example.BuildConfig.DEBUG) {
                        android.util.Log.d(
                            "WahaSession",
                            "[POLL] Action: $action | HTTP: ${res.code} | NormalizedStatus: $normalizedStatus | HasPhone: ${!connectedPhone.isNullOrBlank()} | HasQr: ${qrData != null}"
                        )
                    }

                    val diagSummary = WahaSessionNormalizer.extractDiagnosticSummary(resJson)
                    val requiresReauth = resJson?.optBoolean("requires_reauth", false) == true

                    when {
                        normalizedStatus == WahaSessionNormalizer.STATUS_NETWORK_ERROR -> {
                            consecutivePollErrors++
                            val msg = resJson.optString("message").takeIf { it.isNotBlank() && it != "null" }
                                ?: "تعذر الوصول إلى خادم واتساب. يرجى التحقق من اتصال الإنترنت."
                            _uiState.update { current ->
                                current.copy(
                                    wahaSessionStatus = if (WahaSessionNormalizer.isConnected(current.wahaSessionStatus) || current.wahaSessionStatus == null) {
                                        WahaSessionNormalizer.STATUS_NETWORK_ERROR
                                    } else {
                                        current.wahaSessionStatus
                                    },
                                    wahaStatusError = msg,
                                    wahaDiagnosticSummary = diagSummary ?: current.wahaDiagnosticSummary
                                )
                            }
                        }

                        normalizedStatus == WahaSessionNormalizer.STATUS_UNAUTHORIZED -> {
                            consecutivePollErrors = 0
                            val msg = "انتهت جلسة تسجيل الدخول. يرجى تسجيل الدخول مرة أخرى."
                            _uiState.update {
                                it.copy(
                                    wahaSessionStatus = WahaSessionNormalizer.STATUS_UNAUTHORIZED,
                                    wahaConnectedPhone = null,
                                    wahaStatusError = msg,
                                    wahaPairingError = msg,
                                    wahaDiagnosticSummary = diagSummary,
                                    wahaRequiresReauth = requiresReauth
                                )
                            }
                            stopWahaPolling()
                        }

                        normalizedStatus == WahaSessionNormalizer.STATUS_FAILED -> {
                            consecutivePollErrors = 0
                            val msg = resJson.optString("message").takeIf { it.isNotBlank() && it != "null" }
                                ?: "فشلت جلسة واتساب. يرجى المحاولة مرة أخرى."
                            _uiState.update {
                                it.copy(
                                    wahaSessionStatus = WahaSessionNormalizer.STATUS_FAILED,
                                    wahaConnectedPhone = null,
                                    wahaStatusError = msg,
                                    wahaPairingError = msg,
                                    wahaDiagnosticSummary = diagSummary,
                                    wahaRequiresReauth = requiresReauth
                                )
                            }
                            stopWahaPolling()
                        }

                        WahaSessionNormalizer.isConnected(normalizedStatus) -> {
                            consecutivePollErrors = 0
                            val wasConnected = WahaSessionNormalizer.isConnected(_uiState.value.wahaSessionStatus)
                            _uiState.update {
                                it.copy(
                                    wahaSessionStatus = WahaSessionNormalizer.STATUS_CONNECTED,
                                    wahaConnectedPhone = connectedPhone ?: it.wahaConnectedPhone,
                                    wahaQrBase64 = null,
                                    pairingCode = null,
                                    isPairingCodeExpired = false,
                                    isPollingTimedOut = false,
                                    pairingCodeError = null,
                                    wahaPairingError = null,
                                    wahaStatusError = null,
                                    wahaDiagnosticSummary = null,
                                    wahaRequiresReauth = false,
                                    showWahaReauthConfirmDialog = false
                                )
                            }
                            stopWahaPolling()
                            if (!wasConnected) {
                                refreshTeacherSessionSilently()
                            }
                        }

                        WahaSessionNormalizer.isWaitingForPairing(normalizedStatus) -> {
                            consecutivePollErrors = 0
                            _uiState.update {
                                it.copy(
                                    wahaSessionStatus = normalizedStatus,
                                    wahaConnectedPhone = null,
                                    wahaQrBase64 = qrData ?: it.wahaQrBase64,
                                    wahaStatusError = null,
                                    wahaPairingError = null,
                                    wahaDiagnosticSummary = null,
                                    wahaRequiresReauth = false
                                )
                            }
                        }

                        else -> {
                            // STOPPED / DISCONNECTED / NOT_FOUND or unknown future WAHA status
                            consecutivePollErrors = 0
                            val isUnknownFuture = !WahaSessionNormalizer.isKnownStatus(normalizedStatus)
                            val serverMsg = if (isUnknownFuture) {
                                resJson.optString("message").takeIf { it.isNotBlank() && it != "null" }
                            } else {
                                null
                            }
                            _uiState.update {
                                it.copy(
                                    wahaSessionStatus = normalizedStatus,
                                    wahaConnectedPhone = null,
                                    wahaQrBase64 = null,
                                    wahaStatusError = serverMsg,
                                    wahaDiagnosticSummary = if (isUnknownFuture) diagSummary else null,
                                    wahaRequiresReauth = false
                                )
                            }
                            if (isUnknownFuture) {
                                stopWahaPolling()
                            }
                        }
                    }
                }
            } catch (e: java.io.IOException) {
                if (expectedGen != operationGeneration.get()) return
                consecutivePollErrors++
                val msg = "تعذر الاتصال بالخادم. يرجى التحقق من اتصال الإنترنت."
                _uiState.update { current ->
                    current.copy(
                        wahaSessionStatus = if (WahaSessionNormalizer.isConnected(current.wahaSessionStatus) || current.wahaSessionStatus == null) {
                            WahaSessionNormalizer.STATUS_NETWORK_ERROR
                        } else {
                            current.wahaSessionStatus
                        },
                        wahaStatusError = msg
                    )
                }
            } catch (e: Exception) {
                if (expectedGen != operationGeneration.get()) return
                consecutivePollErrors++
                val msg = "تعذر التحقق من حالة واتساب حالياً."
                _uiState.update { current ->
                    current.copy(
                        wahaSessionStatus = if (WahaSessionNormalizer.isConnected(current.wahaSessionStatus) || current.wahaSessionStatus == null) {
                            WahaSessionNormalizer.STATUS_NETWORK_ERROR
                        } else {
                            current.wahaSessionStatus
                        },
                        wahaStatusError = msg
                    )
                }
            }
        }
    }

    fun logoutWaha() {
        startWahaJob?.cancel()
        pairingJob?.cancel()
        immediateCheckJob?.cancel()
        stopWahaPolling()
        val reqGen = operationGeneration.incrementAndGet()
        val expectedTeacherId = resolveTeacherId()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isStartingWaha = true,
                    wahaPairingError = null,
                    wahaStatusError = null
                )
            }
            try {
                val token = SupabaseClientProvider.client.auth.currentAccessTokenOrNull()

                val jsonObject = JSONObject().apply { put("action", "LOGOUT") }
                val requestBody = jsonObject.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

                val requestBuilder = Request.Builder()
                    .url(wahaSessionUrl)
                    .post(requestBody)

                if (!token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }

                val response = withContext(ioDispatcher) {
                    okHttpClient.newCall(requestBuilder.build()).execute()
                }

                response.use { res ->
                    val responseStr = res.body?.string() ?: ""
                    val resJson = try {
                        if (responseStr.isNotBlank()) JSONObject(responseStr) else null
                    } catch (_: Exception) {
                        null
                    }

                    if (!isResponseValidForSession(resJson, expectedTeacherId, reqGen)) {
                        return@launch
                    }

                    if (res.isSuccessful && resJson?.optBoolean("success", false) == true) {
                        _uiState.update {
                            it.copy(
                                isStartingWaha = false,
                                wahaSessionStatus = WahaSessionNormalizer.STATUS_DISCONNECTED,
                                wahaConnectedPhone = null,
                                wahaQrBase64 = null,
                                pairingCode = null,
                                isPairingCodeExpired = false,
                                isPollingTimedOut = false,
                                wahaPairingError = null,
                                wahaStatusError = null,
                                wahaDiagnosticSummary = null,
                                wahaRequiresReauth = false,
                                showWahaReauthConfirmDialog = false,
                                isReinitializingWaha = false
                            )
                        }
                        stopWahaPolling()
                        refreshTeacherSessionSilently()
                        return@launch
                    }

                    _uiState.update {
                        it.copy(
                            isStartingWaha = false,
                            wahaPairingError = "تعذر قطع اتصال واتساب."
                        )
                    }
                }
            } catch (e: Exception) {
                if (reqGen != operationGeneration.get()) return@launch
                _uiState.update {
                    it.copy(
                        isStartingWaha = false,
                        wahaPairingError = "حدث خطأ غير متوقع أثناء قطع الاتصال."
                    )
                }
            }
        }
    }

    fun selectPairingTab(tab: String) {
        _uiState.update {
            it.copy(
                selectedPairingTab = tab,
                pairingCodeError = null,
                wahaPairingError = null,
                wahaStatusError = null
            )
        }
        val state = _uiState.value
        if (tab == "QR" &&
            state.showWahaPairingDialog &&
            !WahaSessionNormalizer.isConnected(state.wahaSessionStatus)
        ) {
            if (state.wahaQrBase64.isNullOrBlank() && !state.isStartingWaha) {
                startWaha()
            } else if (WahaSessionNormalizer.isWaitingForPairing(state.wahaSessionStatus) &&
                pollingJob?.isActive != true
            ) {
                startWahaPolling()
            }
        }
    }

    fun onPairingPhoneNumberChange(num: String) {
        val normalized = com.example.util.PhoneUtil.normalizeDigits(num)
        val clean = normalized.replace(Regex("[^0-9]"), "")
        _uiState.update { it.copy(pairingPhoneNumber = clean, pairingCodeError = null) }
    }

    fun requestPairingCode() {
        if (_uiState.value.isRequestingPairingCode || pairingJob?.isActive == true) {
            return
        }

        val phoneNumber = _uiState.value.pairingPhoneNumber
        if (phoneNumber.isBlank()) {
            _uiState.update { it.copy(pairingCodeError = "يرجى إدخال رقم الهاتف أولاً.") }
            return
        }

        val formattedPhone = com.example.util.PhoneUtil.formatForWhatsApp(phoneNumber)
        if (formattedPhone.length < 8) {
            _uiState.update { it.copy(pairingCodeError = "رقم الهاتف غير صالح. يرجى إدخال رقم هاتف صحيح مع رمز الدولة (مثال: 201012345678).") }
            return
        }

        stopWahaPolling()
        val reqGen = operationGeneration.incrementAndGet()
        val expectedTeacherId = resolveTeacherId()
        val stateBefore = _uiState.value.wahaSessionStatus

        if (com.example.BuildConfig.DEBUG) {
            android.util.Log.d(
                "WahaSession",
                "[PAIRING_CODE] Phase: DISPATCH_REQUEST | Action: REQUEST_PAIRING_CODE | StateBefore: $stateBefore"
            )
        }

        _uiState.update {
            it.copy(
                isRequestingPairingCode = true,
                pairingCodeError = null,
                wahaPairingError = null,
                wahaStatusError = null,
                wahaDiagnosticSummary = null,
                wahaRequiresReauth = false,
                isPollingTimedOut = false,
                isPairingCodeExpired = false,
                pairingCode = null
            )
        }

        pairingJob = viewModelScope.launch {
            try {
                val token = SupabaseClientProvider.client.auth.currentAccessTokenOrNull()

                val jsonObject = JSONObject().apply {
                    put("action", "REQUEST_PAIRING_CODE")
                    put("phoneNumber", formattedPhone)
                }
                val requestBody = jsonObject.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

                val requestBuilder = Request.Builder()
                    .url(wahaSessionUrl)
                    .post(requestBody)

                if (!token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }

                val response = withContext(ioDispatcher) {
                    okHttpClient.newCall(requestBuilder.build()).execute()
                }

                response.use { res ->
                    val responseStr = res.body?.string() ?: ""
                    val resJson = try {
                        if (responseStr.isNotBlank()) JSONObject(responseStr) else null
                    } catch (_: Exception) {
                        null
                    }

                    if (!isResponseValidForSession(resJson, expectedTeacherId, reqGen)) {
                        if (com.example.BuildConfig.DEBUG) {
                            android.util.Log.w(
                                "WahaSession",
                                "[PAIRING_CODE] Phase: REJECTED_STALE_SESSION | Gen: $reqGen != ${operationGeneration.get()} or teacher mismatch"
                            )
                        }
                        return@launch
                    }

                    if (!res.isSuccessful) {
                        val code = res.code
                        val serverMsg = resJson?.optString("message")?.takeIf { it.isNotBlank() && it != "null" }
                        val wahaResp = resJson?.optJSONObject("waha_response")
                        val wahaArrayMsg = wahaResp?.optJSONArray("message")?.let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.joinToString(", ").takeIf { it.isNotBlank() }
                        }
                        val wahaExcMsg = wahaResp?.optJSONObject("exception")?.optString("message")?.takeIf { it.isNotBlank() }
                        val wahaDetail = wahaResp?.optString("detail")?.takeIf { it.isNotBlank() }
                        val wahaRawStr = if (wahaResp == null) resJson?.optString("waha_response")?.takeIf { it.isNotBlank() && it != "null" } else null

                        val wahaMsg = wahaResp?.optString("message")?.takeIf { it.isNotBlank() }
                            ?: wahaArrayMsg
                            ?: wahaExcMsg
                            ?: wahaDetail
                            ?: wahaResp?.optString("error")?.takeIf { it.isNotBlank() }
                            ?: wahaRawStr

                        val errorDescription = when {
                            !serverMsg.isNullOrBlank() -> serverMsg
                            !wahaMsg.isNullOrBlank() -> "خادم واتساب: $wahaMsg"
                            code == 401 -> "غير مصرح بالدخول. يرجى تسجيل الدخول مرة أخرى."
                            code == 404 -> "خادم واتساب غير متوفر حالياً."
                            code == 502 -> "تعذر التواصل مع خادم واتساب (502 Bad Gateway)."
                            code == 503 -> "خادم واتساب قيد التهيئة حالياً. يرجى إعادة المحاولة."
                            code == 504 -> "انتهت مهلة الاتصال بخادم واتساب."
                            else -> "فشل طلب كود الربط. رمز الخطأ: $code"
                        }

                        val reportedErrStatus = WahaSessionNormalizer.extractStatusFromJson(resJson)
                        val diagSummary = WahaSessionNormalizer.extractDiagnosticSummary(resJson)
                        val requiresReauth = resJson?.optBoolean("requires_reauth", false) == true

                        if (com.example.BuildConfig.DEBUG) {
                            android.util.Log.e(
                                "WahaSession",
                                "[PAIRING_CODE] Phase: HTTP_ERROR | HTTP: $code | ExtractedError: $errorDescription | StateBefore: $stateBefore | StateAfter: ${reportedErrStatus ?: _uiState.value.wahaSessionStatus} | RequiresReauth: $requiresReauth"
                            )
                        }

                        _uiState.update { current ->
                            current.copy(
                                isRequestingPairingCode = false,
                                wahaSessionStatus = reportedErrStatus ?: current.wahaSessionStatus,
                                pairingCodeError = errorDescription,
                                wahaDiagnosticSummary = diagSummary,
                                wahaRequiresReauth = requiresReauth
                            )
                        }
                        return@launch
                    }

                    val success = resJson?.optBoolean("success", false) ?: false
                    if (!success) {
                        val msg = resJson?.optString("message")?.takeIf { it.isNotBlank() } ?: "فشل جلب كود الربط"
                        val diagSummary = WahaSessionNormalizer.extractDiagnosticSummary(resJson)
                        val requiresReauth = resJson?.optBoolean("requires_reauth", false) == true
                        _uiState.update {
                            it.copy(
                                isRequestingPairingCode = false,
                                pairingCodeError = msg,
                                wahaDiagnosticSummary = diagSummary,
                                wahaRequiresReauth = requiresReauth
                            )
                        }
                        return@launch
                    }

                    val alreadyConnected = resJson?.optBoolean("alreadyConnected", false) ?: false
                    val normalizedStatus = WahaSessionNormalizer.extractStatusFromJson(resJson)
                    if (alreadyConnected || WahaSessionNormalizer.isConnected(normalizedStatus)) {
                        val connectedPhone = resJson?.optString("connected_phone")
                            ?.takeIf { it.isNotBlank() && it != "null" }
                        stopWahaPolling()
                        _uiState.update {
                            it.copy(
                                isRequestingPairingCode = false,
                                pairingCode = null,
                                wahaSessionStatus = WahaSessionNormalizer.STATUS_CONNECTED,
                                wahaConnectedPhone = connectedPhone ?: it.wahaConnectedPhone,
                                wahaQrBase64 = null,
                                isPairingCodeExpired = false,
                                isPollingTimedOut = false,
                                pairingCodeError = null,
                                wahaStatusError = null,
                                wahaDiagnosticSummary = null,
                                wahaRequiresReauth = false,
                                showWahaReauthConfirmDialog = false
                            )
                        }
                        refreshTeacherSessionSilently()
                        return@launch
                    }

                    var code = resJson?.optString("code", "")?.trim() ?: ""
                    if (code.isEmpty()) {
                        code = resJson?.optJSONObject("data")?.optString("code", "")?.trim() ?: ""
                    }
                    if (code.isEmpty()) {
                        code = resJson?.optJSONObject("waha_response")?.optString("code", "")?.trim() ?: ""
                    }
                    if (code.isEmpty()) {
                        code = resJson?.optString("pairingCode", "")?.trim() ?: ""
                    }

                    if (code.isBlank()) {
                        _uiState.update {
                            it.copy(
                                isRequestingPairingCode = false,
                                pairingCode = null,
                                pairingCodeError = "لم يتم استلام كود ربط صالح من الخادم."
                            )
                        }
                        return@launch
                    }

                    lastCopiedPairingCode = code
                    _uiState.update {
                        it.copy(
                            isRequestingPairingCode = false,
                            pairingCode = code,
                            isPairingCodeExpired = false,
                            isPollingTimedOut = false,
                            wahaStatusError = null,
                            wahaPairingError = null,
                            wahaSessionStatus = normalizedStatus ?: WahaSessionNormalizer.STATUS_SCAN_QR_CODE
                        )
                    }

                    if (com.example.BuildConfig.DEBUG) {
                        android.util.Log.d(
                            "WahaSession",
                            "[PAIRING_CODE] Phase: SUCCESS | CodeReceived: true | StateBefore: $stateBefore | StateAfter: ${normalizedStatus ?: WahaSessionNormalizer.STATUS_SCAN_QR_CODE}"
                        )
                    }

                    startWahaPolling()
                }
            } catch (e: java.io.IOException) {
                if (reqGen != operationGeneration.get()) return@launch
                if (com.example.BuildConfig.DEBUG) {
                    android.util.Log.e(
                        "WahaSession",
                        "[PAIRING_CODE] Phase: NETWORK_EXCEPTION | Error: ${e.javaClass.simpleName}: ${e.message} | StateBefore: $stateBefore"
                    )
                }
                _uiState.update {
                    it.copy(
                        isRequestingPairingCode = false,
                        pairingCodeError = "فشل الاتصال بالخادم. يرجى التحقق من الاتصال بالإنترنت."
                    )
                }
            } catch (e: Exception) {
                if (reqGen != operationGeneration.get()) return@launch
                if (com.example.BuildConfig.DEBUG) {
                    android.util.Log.e(
                        "WahaSession",
                        "[PAIRING_CODE] Phase: UNEXPECTED_EXCEPTION | Error: ${e.javaClass.simpleName}: ${e.message} | StateBefore: $stateBefore"
                    )
                }
                _uiState.update {
                    it.copy(
                        isRequestingPairingCode = false,
                        pairingCodeError = "حدث خطأ غير متوقع: ${e.localizedMessage ?: "خطأ داخلي"}"
                    )
                }
            }
        }
    }

    fun requestWahaReauthConfirmation() {
        _uiState.update { it.copy(showWahaReauthConfirmDialog = true) }
    }

    fun dismissWahaReauthConfirmation() {
        _uiState.update { it.copy(showWahaReauthConfirmDialog = false) }
    }

    fun confirmWahaReauthAndRestart() {
        if (_uiState.value.isReinitializingWaha) return
        startWahaJob?.cancel()
        pairingJob?.cancel()
        immediateCheckJob?.cancel()
        stopWahaPolling()
        val reqGen = operationGeneration.incrementAndGet()
        val expectedTeacherId = resolveTeacherId()

        _uiState.update {
            it.copy(
                showWahaReauthConfirmDialog = false,
                isReinitializingWaha = true,
                isStartingWaha = true,
                wahaPairingError = null,
                wahaStatusError = null,
                pairingCodeError = null,
                pairingCode = null,
                isPairingCodeExpired = false,
                isPollingTimedOut = false
            )
        }

        startWahaJob = viewModelScope.launch {
            try {
                val token = SupabaseClientProvider.client.auth.currentAccessTokenOrNull()
                val jsonObject = JSONObject().apply {
                    put("action", "REINIT_AFTER_CONFIRMATION")
                    put("confirm_logout", true)
                }
                val requestBody = jsonObject.toString().toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
                val requestBuilder = Request.Builder()
                    .url(wahaSessionUrl)
                    .post(requestBody)
                if (!token.isNullOrBlank()) {
                    requestBuilder.header("Authorization", "Bearer $token")
                }

                val response = withContext(ioDispatcher) {
                    okHttpClient.newCall(requestBuilder.build()).execute()
                }

                response.use { res ->
                    val responseStr = res.body?.string() ?: ""
                    val resJson = try {
                        if (responseStr.isNotBlank()) JSONObject(responseStr) else null
                    } catch (_: Exception) {
                        null
                    }

                    if (!isResponseValidForSession(resJson, expectedTeacherId, reqGen)) {
                        _uiState.update { it.copy(isReinitializingWaha = false, isStartingWaha = false) }
                        return@launch
                    }

                    val diagSummary = WahaSessionNormalizer.extractDiagnosticSummary(resJson)

                    if (!res.isSuccessful || resJson?.optBoolean("success", false) != true) {
                        val errMsg = resJson?.optString("message")?.takeIf { it.isNotBlank() && it != "null" }
                            ?: "تعذر فصل الجلسة وإعادة تهيئتها (رمز الخطأ: ${res.code})"
                        val errStatus = WahaSessionNormalizer.extractStatusFromJson(resJson)
                            ?: WahaSessionNormalizer.STATUS_FAILED
                        _uiState.update {
                            it.copy(
                                isReinitializingWaha = false,
                                isStartingWaha = false,
                                wahaSessionStatus = errStatus,
                                wahaConnectedPhone = null,
                                wahaQrBase64 = null,
                                wahaPairingError = errMsg,
                                wahaDiagnosticSummary = diagSummary ?: it.wahaDiagnosticSummary
                            )
                        }
                        return@launch
                    }

                    val normalizedStatus = WahaSessionNormalizer.extractStatusFromJson(resJson)
                        ?: WahaSessionNormalizer.STATUS_SCAN_QR_CODE
                    val qrData = extractQrData(resJson)

                    if (WahaSessionNormalizer.isConnected(normalizedStatus)) {
                        val connectedPhone = resJson.optString("connected_phone", "")
                            .takeIf { it.isNotBlank() && it != "null" }
                        _uiState.update {
                            it.copy(
                                isReinitializingWaha = false,
                                isStartingWaha = false,
                                wahaSessionStatus = WahaSessionNormalizer.STATUS_CONNECTED,
                                wahaConnectedPhone = connectedPhone,
                                wahaQrBase64 = null,
                                wahaPairingError = null,
                                wahaStatusError = null,
                                wahaDiagnosticSummary = null,
                                wahaRequiresReauth = false
                            )
                        }
                        refreshTeacherSessionSilently()
                    } else {
                        _uiState.update {
                            it.copy(
                                isReinitializingWaha = false,
                                isStartingWaha = false,
                                wahaSessionStatus = normalizedStatus,
                                wahaConnectedPhone = null,
                                wahaQrBase64 = qrData,
                                wahaPairingError = null,
                                wahaStatusError = null,
                                wahaDiagnosticSummary = null,
                                wahaRequiresReauth = false
                            )
                        }
                        if (WahaSessionNormalizer.isWaitingForPairing(normalizedStatus)) {
                            startWahaPolling()
                        }
                    }
                }
            } catch (e: java.io.IOException) {
                if (reqGen != operationGeneration.get()) return@launch
                _uiState.update {
                    it.copy(
                        isReinitializingWaha = false,
                        isStartingWaha = false,
                        wahaPairingError = "تعذر الاتصال بالخادم أثناء إعادة التهيئة."
                    )
                }
            } catch (e: Exception) {
                if (reqGen != operationGeneration.get()) return@launch
                _uiState.update {
                    it.copy(
                        isReinitializingWaha = false,
                        isStartingWaha = false,
                        wahaPairingError = "حدث خطأ غير متوقع أثناء إعادة التهيئة: ${e.localizedMessage ?: "خطأ"}"
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        operationGeneration.incrementAndGet()
        startWahaJob?.cancel()
        pairingJob?.cancel()
        immediateCheckJob?.cancel()
        stopWahaPolling()
    }
}
