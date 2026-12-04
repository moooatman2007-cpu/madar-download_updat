package com.example.data.repository

import android.util.Log
import com.example.BuildConfig
import com.example.core.model.AbsenceNotificationEventInsertDto
import com.example.core.model.ApproveRecitationResultDto
import com.example.core.model.ExamNotificationEventInsertDto
import com.example.core.model.HomeworkNotificationEventInsertDto
import com.example.core.model.MonthlyReportNotificationEventInsertDto
import com.example.core.model.NotificationEvent
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.RecitationNotificationEventInsertDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Redacts credential-shaped values before writing an Edge Function error body to Logcat.
 */
internal fun sanitizeNotificationWorkerErrorBody(body: String): String {
    return body
        .replace(Regex("""(?i)Bearer\s+\S+"""), "Bearer [REDACTED]")
        .replace(Regex("""eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+"""), "[JWT_REDACTED]")
        .replace(Regex("""sb_(?:publishable|secret)_[A-Za-z0-9_-]+"""), "[SUPABASE_KEY_REDACTED]")
        .take(600)
}

/**
 * Uses the teacher's JWT for user identity and the project's publishable key
 * in the dedicated apikey header, matching Supabase's current client invocation pattern.
 */
internal fun buildNotificationWorkerRequest(
    workerUrl: String,
    accessToken: String,
    publishableKey: String,
    eventType: String?
): Request {
    val payloadObj = JSONObject().apply {
        if (!eventType.isNullOrBlank()) {
            put("event_type", eventType.trim())
        }
    }
    val requestBody = payloadObj.toString()
        .toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())

    return Request.Builder()
        .url(workerUrl)
        .post(requestBody)
        .header("Authorization", "Bearer $accessToken")
        .header("apikey", publishableKey)
        .header("Accept", "application/json")
        .build()
}

/**
 * Production implementation of NotificationEventRepository communicating directly
 * with Supabase PostgREST for inserting PENDING events.
 */
class SupabaseNotificationEventRepository(
    private val client: SupabaseClient = SupabaseClientProvider.client,
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : NotificationEventRepository {

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    override suspend fun createNotificationEvent(
        event: NotificationEvent
    ): NotificationEventCreationResult = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext NotificationEventCreationResult.Failed(
                error = IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."),
                message = "انتهت الجلسة، يرجى تسجيل الدخول أولاً."
            )

        val targetTable = event.eventType.tableName

        try {
            when (event) {
                is NotificationEvent.Absence -> {
                    val dto = AbsenceNotificationEventInsertDto(
                        id = event.id,
                        teacherId = teacherId,
                        studentId = event.studentId,
                        attendanceId = event.attendanceId,
                        status = "PENDING",
                        attempts = 0
                    )
                    client.postgrest[targetTable].insert(dto)
                }
                is NotificationEvent.Recitation -> {
                    val dto = RecitationNotificationEventInsertDto(
                        id = event.id,
                        teacherId = teacherId,
                        studentId = event.studentId,
                        recitationId = event.recitationId,
                        status = "PENDING",
                        attempts = 0
                    )
                    client.postgrest[targetTable].insert(dto)
                }
                is NotificationEvent.Homework -> {
                    val dto = HomeworkNotificationEventInsertDto(
                        id = event.id,
                        teacherId = teacherId,
                        studentId = event.studentId,
                        homeworkId = event.homeworkId,
                        status = "PENDING",
                        attempts = 0
                    )
                    client.postgrest[targetTable].insert(dto)
                }
                is NotificationEvent.Exam -> {
                    val dto = ExamNotificationEventInsertDto(
                        id = event.id,
                        teacherId = teacherId,
                        studentId = event.studentId,
                        examId = event.examId,
                        status = "PENDING",
                        attempts = 0
                    )
                    client.postgrest[targetTable].insert(dto)
                }
                is NotificationEvent.MonthlyReport -> {
                    val dto = MonthlyReportNotificationEventInsertDto(
                        id = event.id,
                        teacherId = teacherId,
                        studentId = event.studentId,
                        monthlyReportId = event.monthlyReportId,
                        status = "PENDING",
                        attempts = 0
                    )
                    client.postgrest[targetTable].insert(dto)
                }
            }

            if (!isStillAuthorized(teacherId)) {
                return@withContext NotificationEventCreationResult.Failed(
                    error = IllegalStateException("انتهت الجلسة أثناء إنشاء حدث الإشعار."),
                    message = "انتهت الجلسة أثناء إنشاء حدث الإشعار."
                )
            }

            NotificationEventCreationResult.Created(event)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: ""
            val isDuplicate = msg.contains("23505", ignoreCase = true) ||
                msg.contains("duplicate key", ignoreCase = true) ||
                msg.contains("unique constraint", ignoreCase = true) ||
                msg.contains("already exists", ignoreCase = true) ||
                msg.contains("409", ignoreCase = true)

            if (isDuplicate) {
                NotificationEventCreationResult.AlreadyExists(
                    sourceId = event.sourceId,
                    eventType = event.eventType
                )
            } else {
                NotificationEventCreationResult.Failed(
                    error = e,
                    message = "فشل إنشاء حدث الإشعار: ${e.message ?: "خطأ غير معروف"}"
                )
            }
        }
    }

    override suspend fun getPendingRecitations(): Result<List<PendingRecitationNotificationDto>> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val response = client.postgrest.rpc("get_pending_recitation_notifications")
                .decodeList<PendingRecitationNotificationDto>()
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء جلب التسميعات المنتظرة."))
            }
            Result.success(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseNotifRepo", "getPendingRecitations failed: ${e.message}", e)
            Result.failure(Exception("فشل جلب قائمة التسميعات المنتظرة: ${e.message}", e))
        }
    }

    override suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val params = buildJsonObject { put("p_recitation_id", recitationId) }
            val response = client.postgrest.rpc("approve_recitation_notification", parameters = params)
                .decodeSingle<ApproveRecitationResultDto>()

            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء اعتماد التسميع."))
            }

            val retRecitationId = response.recitationId
            val retEventId = response.eventId

            if (retRecitationId.isNullOrBlank() || retEventId.isNullOrBlank()) {
                return@withContext Result.failure(Exception(response.status ?: "استجابة اعتماد التسميع غير مكتملة (معرف الحدث أو التسميع مفقود)"))
            }

            if (retRecitationId != recitationId) {
                return@withContext Result.failure(Exception("عدم تطابق في معرف التسميع المسترجع من الخادم"))
            }

            if (response.alreadyApproved) {
                Result.success(
                    ApproveRecitationResult.AlreadyApproved(
                        retEventId,
                        retRecitationId
                    )
                )
            } else if (response.success) {
                Result.success(
                    ApproveRecitationResult.Success(
                        retEventId,
                        retRecitationId
                    )
                )
            } else {
                Result.failure(Exception(response.status ?: "فشل اعتماد التسميع"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseNotifRepo", "approveRecitation failed: ${e.message}", e)
            Result.failure(Exception("فشل اعتماد التسميع: ${e.message}", e))
        }
    }

    override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext NotificationWorkerResult.Error(
                IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."),
                "انتهت جلسة تسجيل الدخول أو لا يوجد رمز تفويض صالح؛ يرجى إعادة تسجيل الدخول لتشغيل الإشعارات."
            )

        val workerUrl = SupabaseClientProvider.getEdgeFunctionUrl("studentmanager-notification-worker")
        if (workerUrl.isBlank() || workerUrl.contains("placeholder", ignoreCase = true)) {
            return@withContext NotificationWorkerResult.Skipped("بيئة اختبار أو رابط غير مهيأ")
        }

        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
        if (
            publishableKey.isBlank() ||
            publishableKey.contains("placeholder", ignoreCase = true) ||
            publishableKey.startsWith("sb_secret_", ignoreCase = true)
        ) {
            return@withContext NotificationWorkerResult.Error(
                IllegalStateException("Supabase publishable key is missing or invalid"),
                "إعدادات الاتصال بخادم Supabase غير مكتملة؛ تعذر تشغيل معالج الإشعارات."
            )
        }

        val token = try {
            client.auth.currentAccessTokenOrNull()
        } catch (_: Exception) {
            null
        }

        if (token.isNullOrBlank()) {
            val mockId = SupabaseClientProvider.mockTeacherId
            return@withContext if (mockId != null && com.example.BuildConfig.DEBUG) {
                NotificationWorkerResult.Skipped("جلسة تجريبية محلية (Mock Teacher) دون جلسة Supabase Auth فعلية")
            } else {
                NotificationWorkerResult.Error(
                    IllegalStateException("لم يتم العثور على رمز تسجيل دخول صالح للمعلم"),
                    "انتهت جلسة تسجيل الدخول أو لا يوجد رمز تفويض صالح؛ يرجى إعادة تسجيل الدخول لتشغيل الإشعارات."
                )
            }
        }

        try {
            val request = buildNotificationWorkerRequest(
                workerUrl = workerUrl,
                accessToken = token,
                publishableKey = publishableKey,
                eventType = eventType
            )

            workerHttpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string() ?: ""
                if (!isStillAuthorized(teacherId)) {
                    return@withContext NotificationWorkerResult.Error(
                        IllegalStateException("انتهت الجلسة أثناء تشغيل معالج الإشعارات."),
                        "انتهت جلسة تسجيل الدخول أثناء تنفيذ العملية."
                    )
                }
                if (response.isSuccessful) {
                    try {
                        val json = JSONObject(bodyStr)
                        val ok = json.optBoolean("ok", false)
                        if (!ok) {
                            val errMessage = json.optString("error", "خطأ غير معروف في المعالج")
                            return@withContext NotificationWorkerResult.Error(
                                IOException(errMessage),
                                "فشل معالج الإشعارات: $errMessage"
                            )
                        }

                        val summary = json.optJSONObject("summary")
                        if (summary == null) {
                            return@withContext NotificationWorkerResult.Error(
                                IOException("استجابة معالج الإشعارات مفقودة (summary مفقود)"),
                                "استجابة غير مكتملة من معالج الإشعارات (ملخص التنفيذ مفقود)"
                            )
                        }

                        val eventTypes = arrayOf("ABSENCE", "HOMEWORK", "RECITATION", "EXAM", "MONTHLY_REPORT")
                        var hasFailure = false
                        val failureDetails = mutableListOf<String>()

                        for (type in eventTypes) {
                            val typeObj = summary.optJSONObject(type)
                            if (typeObj != null) {
                                val typeErr = typeObj.optString("error", "")
                                if (typeErr.isNotBlank()) {
                                    hasFailure = true
                                    failureDetails.add("$type: $typeErr")
                                }
                                val processedArray = typeObj.optJSONArray("processed")
                                if (processedArray != null) {
                                    for (i in 0 until processedArray.length()) {
                                        val item = processedArray.optJSONObject(i)
                                        val outcome = item?.optJSONObject("outcome")
                                        if (outcome != null) {
                                            val success = outcome.optBoolean("success", false)
                                            if (!success) {
                                                hasFailure = true
                                                val err = outcome.optString("error", "فشل إرسال الإشعار")
                                                failureDetails.add("$type item: $err")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (hasFailure) {
                            val detailMsg = failureDetails.joinToString("; ")
                            return@withContext NotificationWorkerResult.Error(
                                IOException("فشل إرسال بعض رسائل واتساب: $detailMsg"),
                                "تم تشغيل المعالج ولكن تعذر إرسال بعض رسائل واتساب: $detailMsg"
                            )
                        }

                        NotificationWorkerResult.Success("تم تشغيل معالج الإشعارات بنجاح", bodyStr)
                    } catch (e: Exception) {
                        return@withContext NotificationWorkerResult.Error(
                            e,
                            "فشل تحليل استجابة معالج الإشعارات: ${e.message ?: "خطأ غير معروف"}"
                        )
                    }
                } else {
                    val requestId = response.header("sb-request-id")
                        ?: response.header("x-request-id")
                        ?: response.header("cf-ray")
                    val sbErrorCode = response.header("sb-error-code")
                    val safeBody = sanitizeNotificationWorkerErrorBody(bodyStr)
                    val endpoint = response.request.url.let { url ->
                        "${url.scheme}://${url.host}${url.encodedPath}"
                    }
                    val diagnostic = buildString {
                        append("HTTP ${response.code}; endpoint=$endpoint")
                        if (!sbErrorCode.isNullOrBlank()) append("; sb-error-code=$sbErrorCode")
                        if (!requestId.isNullOrBlank()) append("; request-id=$requestId")
                        if (safeBody.isNotBlank()) append("; response-body=$safeBody")
                    }
                    Log.e("SupabaseNotifRepo", "Notification worker request failed: $diagnostic")

                    val requestSuffix = if (!requestId.isNullOrBlank()) {
                        " (Request ID: $requestId)"
                    } else {
                        ""
                    }
                    NotificationWorkerResult.Error(
                        IOException(diagnostic),
                        "فشل تشغيل معالج الإشعارات (رمز الخطأ: ${response.code})$requestSuffix"
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            NotificationWorkerResult.Error(e, "انتهت مهلة الاتصال بمعالج الإشعارات (تجاوزت المهلة 130 ثانية)")
        } catch (e: java.net.UnknownHostException) {
            NotificationWorkerResult.Error(e, "تعذر الوصول لخادم الإشعارات؛ يرجى التحقق من اتصال الإنترنت")
        } catch (e: IOException) {
            NotificationWorkerResult.Error(e, "خطأ في اتصال الشبكة أثناء استدعاء معالج الإشعارات: ${e.message ?: "خطأ غير معروف"}")
        } catch (e: Exception) {
            NotificationWorkerResult.Error(e, "تعذر الاتصال بمعالج الإشعارات: ${e.message ?: "خطأ غير معروف"}")
        }
    }

    companion object {
        private val workerHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(130, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()
        }
    }
}
