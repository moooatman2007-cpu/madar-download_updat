package com.example.data.repository

import android.util.Log
import com.example.core.model.ApproveRecitationResultDto
import com.example.core.model.ManualNotificationResultDto
import com.example.core.model.ManualNotificationDeliveryStatusDto
import com.example.core.model.ManualNotificationBatchRequestDto
import com.example.core.model.NotificationEvent
import com.example.core.model.PendingRecitationNotificationDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

private val ALLOWED_MANUAL_NOTIFICATION_EVENT_TYPES = setOf(
    "ABSENCE",
    "HOMEWORK",
    "RECITATION",
    "EXAM",
    "MONTHLY_REPORT"
)

fun buildNotificationWorkerRequest(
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
    val builder = Request.Builder()
        .url(workerUrl)
        .post(requestBody)
        .header("Authorization", "Bearer $accessToken")
        .header("Accept", "application/json")
    if (publishableKey.isNotBlank()) {
        builder.header("apikey", publishableKey)
    }
    return builder.build()
}

fun sanitizeNotificationWorkerErrorBody(rawBody: String, maxLength: Int = 500): String {
    if (rawBody.isBlank()) return ""
    var sanitized = rawBody
        .replace(Regex("""Bearer\s+[A-Za-z0-9\-._~+/]+=*""", RegexOption.IGNORE_CASE), "Bearer [REDACTED]")
        .replace(Regex("""eyJ[A-Za-z0-9_-]+(?:\.[A-Za-z0-9_-]+){1,2}"""), "[REDACTED]")
        .replace(Regex("""sb_(?:publishable|secret)_[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE), "[REDACTED]")
    if (sanitized.length > maxLength) {
        sanitized = sanitized.take(maxLength)
    }
    return sanitized
}

private val manualNotificationRpcJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

internal fun decodeManualNotificationRpcResult(rawJson: String): ManualNotificationResultDto {
    val trimmed = rawJson.trim()
    if (trimmed.isBlank()) {
        throw IllegalStateException("استجابة فارغة من خادم الإشعارات")
    }
    return when (val element = manualNotificationRpcJson.parseToJsonElement(trimmed)) {
        is JsonObject -> manualNotificationRpcJson.decodeFromJsonElement(
            ManualNotificationResultDto.serializer(),
            element
        )
        is JsonArray -> {
            if (element.isEmpty()) {
                throw IllegalStateException("استجابة خادم الإشعارات فارغة")
            }
            if (element.size > 1) {
                throw IllegalStateException("استجابة خادم الإشعارات تحتوي على أكثر من نتيجة")
            }
            val firstObj = element.first() as? JsonObject
                ?: throw IllegalStateException("عنصر الاستجابة من خادم الإشعارات ليس كائن JSON صالحًا")
            manualNotificationRpcJson.decodeFromJsonElement(
                ManualNotificationResultDto.serializer(),
                firstObj
            )
        }
        else -> throw IllegalStateException("استجابة خادم الإشعارات ليست كائن JSON صالحًا")
    }
}

internal fun mapManualNotificationDto(dto: ManualNotificationResultDto): ManualNotificationRequestResult {
    val validEventId = dto.normalizedEventId
    val status = dto.status?.trim()
    if (!dto.ok) {
        val reason = dto.error?.takeIf { it.isNotBlank() }
            ?: dto.message?.takeIf { it.isNotBlank() }
            ?: status?.takeIf { it.isNotBlank() }
            ?: "فشل تسجيل طلب إشعار واتساب"
        return ManualNotificationRequestResult.Failed(
            error = IllegalStateException(reason),
            message = reason,
            status = status
        )
    }
    if (dto.alreadySent) {
        return ManualNotificationRequestResult.AlreadySent(
            eventId = validEventId.orEmpty(),
            status = status
        )
    }
    if (validEventId == null) {
        val reason = dto.error?.takeIf { it.isNotBlank() }
            ?: dto.message?.takeIf { it.isNotBlank() }
            ?: "استجابة خادم الإشعارات غير مكتملة: معرف الحدث (event_id) مفقود"
        return ManualNotificationRequestResult.Failed(
            error = IllegalStateException(reason),
            message = reason,
            status = status
        )
    }
    if (dto.idempotent) {
        return ManualNotificationRequestResult.Idempotent(
            eventId = validEventId,
            status = status,
            manualRetry = dto.manualRetry
        )
    }
    return ManualNotificationRequestResult.Requested(
        eventId = validEventId,
        status = status,
        manualRetry = dto.manualRetry
    )
}

internal fun parseNotificationWorkerResponse(bodyStr: String): NotificationWorkerResult {
    return try {
        val json = JSONObject(bodyStr)
        val ok = json.optBoolean("ok", false)
        if (!ok) {
            val errMessage = json.optString("error", "خطأ غير معروف في المعالج")
            return NotificationWorkerResult.Error(
                IOException(errMessage),
                "فشل معالج الإشعارات: $errMessage"
            )
        }

        val summary = json.optJSONObject("summary")
            ?: return NotificationWorkerResult.Error(
                IOException("استجابة معالج الإشعارات مفقودة (summary مفقود)"),
                "استجابة غير مكتملة من معالج الإشعارات (ملخص التنفيذ مفقود)"
            )

        val eventTypes = arrayOf("ABSENCE", "HOMEWORK", "RECITATION", "EXAM", "MONTHLY_REPORT")
        var totalClaimedCount = 0
        var totalSuccessCount = 0
        var totalFailedCount = 0
        var processedCount = 0
        var processedSuccessCount = 0
        val failureDetails = mutableListOf<String>()

        for (type in eventTypes) {
            val typeObj = summary.optJSONObject(type) ?: continue
            totalClaimedCount += typeObj.optInt("claimedCount", 0)
            totalSuccessCount += typeObj.optInt("successCount", 0)
            totalFailedCount += typeObj.optInt("failedCount", 0)

            val typeErr = typeObj.optString("error", "")
            if (typeErr.isNotBlank()) {
                failureDetails.add("$type: $typeErr")
            }

            val processedArray = typeObj.optJSONArray("processed")
            if (processedArray != null) {
                for (i in 0 until processedArray.length()) {
                    processedCount++
                    val item = processedArray.optJSONObject(i)
                    val outcome = item?.optJSONObject("outcome")
                    if (outcome != null) {
                        val success = outcome.optBoolean("success", false)
                        if (success) {
                            processedSuccessCount++
                        } else {
                            val err = outcome.optString("error", "فشل إرسال الإشعار")
                            failureDetails.add("$type: $err")
                        }
                    } else if (item?.optBoolean("success", false) == true) {
                        processedSuccessCount++
                    } else {
                        failureDetails.add("$type: نتيجة معالجة غير مكتملة")
                    }
                }
            }
        }

        if (failureDetails.isNotEmpty() || totalFailedCount > 0) {
            val detailMsg = failureDetails.joinToString("; ")
                .ifBlank { "تعذر إرسال $totalFailedCount رسالة واتساب" }
            return NotificationWorkerResult.Error(
                IOException("فشل إرسال بعض رسائل واتساب: $detailMsg"),
                "فشل الإرسال: $detailMsg"
            )
        }

        if (totalClaimedCount == 0 && processedCount == 0) {
            return NotificationWorkerResult.NoEligibleEvents(
                message = "لم يعثر العامل على حدث مؤهل للمعالجة",
                detailsJson = bodyStr
            )
        }

        val effectiveSuccessCount = maxOf(totalSuccessCount, processedSuccessCount)
        if (effectiveSuccessCount <= 0) {
            return NotificationWorkerResult.Error(
                IOException("تم سحب $totalClaimedCount حدث دون أي نجاح مؤكد"),
                "فشل الإرسال: لم ينجح إرسال أي رسالة واتساب"
            )
        }

        NotificationWorkerResult.Success(
            message = "تم إرسال الرسالة بنجاح ($effectiveSuccessCount)",
            detailsJson = bodyStr,
            claimedCount = totalClaimedCount,
            successCount = effectiveSuccessCount,
            failedCount = totalFailedCount
        )
    } catch (e: Exception) {
        NotificationWorkerResult.Error(
            e,
            "فشل تحليل استجابة معالج الإشعارات: ${e.message ?: "خطأ غير معروف"}"
        )
    }
}

/**
 * Production implementation of NotificationEventRepository communicating directly
 * with Supabase PostgREST for inserting PENDING events, requesting manual WhatsApp
 * notifications via RPC, and invoking the notification worker Edge Function.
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
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val publishableKeyProvider: () -> String = {
        try {
            com.example.BuildConfig.SUPABASE_PUBLISHABLE_KEY
        } catch (_: Exception) {
            ""
        }
    }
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

        try {
            // Production blocks direct INSERTs into notification-event tables.
            // Use the authorized, idempotent RPC used by the Reports flow.
            val requestKey = "android:${event.eventType.name}:${event.sourceId}"
            val result = requestManualNotification(
                eventType = event.eventType.name,
                sourceId = event.sourceId,
                requestKey = requestKey
            )
            if (result.isFailure) {
                val error = result.exceptionOrNull()
                    ?: IllegalStateException("فشل طلب إشعار واتساب")
                return@withContext NotificationEventCreationResult.Failed(
                    error = error,
                    message = "فشل طلب إشعار واتساب: ${error.message ?: "خطأ غير معروف"}"
                )
            }

            when (val requested = result.getOrThrow()) {
                is ManualNotificationRequestResult.Requested,
                is ManualNotificationRequestResult.Idempotent ->
                    NotificationEventCreationResult.Created(event)
                is ManualNotificationRequestResult.AlreadySent ->
                    NotificationEventCreationResult.AlreadyExists(
                        sourceId = event.sourceId,
                        eventType = event.eventType
                    )
                is ManualNotificationRequestResult.Failed ->
                    NotificationEventCreationResult.Failed(
                        error = requested.error,
                        message = requested.message
                    )
            }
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

    override suspend fun requestManualNotification(
        eventType: String,
        sourceId: String,
        requestKey: String
    ): Result<ManualNotificationRequestResult> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val normalizedType = eventType.trim().uppercase()
        if (normalizedType !in ALLOWED_MANUAL_NOTIFICATION_EVENT_TYPES) {
            return@withContext Result.failure(IllegalArgumentException("نوع إشعار غير صالح: $eventType"))
        }
        val cleanSourceId = sourceId.trim()
        val cleanRequestKey = requestKey.trim()
        if (cleanSourceId.isBlank() || cleanRequestKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("معرف السجل المصدر ومفتاح الطلب مطلوبان."))
        }

        try {
            val params = buildJsonObject {
                put("p_event_type", normalizedType)
                put("p_source_id", cleanSourceId)
                put("p_request_key", cleanRequestKey)
            }
            val rpcResult = client.postgrest
                .rpc("request_manual_whatsapp_notification", parameters = params)

            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء إرسال طلب إشعار واتساب."))
            }

            val response = decodeManualNotificationRpcResult(rpcResult.data)
            Result.success(mapManualNotificationDto(response))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseNotifRepo", "requestManualNotification failed: ${e.message}", e)
            Result.failure(Exception("فشل طلب إشعار واتساب: ${e.message ?: "خطأ غير معروف"}", e))
        }
    }


    override suspend fun requestManualNotificationBatch(
        items: List<ManualNotificationSourceRef>,
        requestKeyPrefix: String
    ): Result<ManualNotificationBatchRequestDto> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val uniqueItems = items
            .filter { it.eventType.trim().isNotBlank() && it.sourceId.trim().isNotBlank() }
            .distinctBy { "${it.eventType.trim().uppercase()}:${it.sourceId.trim()}" }
        if (uniqueItems.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("لا توجد مستلمين صالحين لتسجيل الدفعة."))
        }
        if (uniqueItems.size > 500) {
            return@withContext Result.failure(IllegalArgumentException("لا يمكن تسجيل أكثر من 500 إشعار في الدفعة الواحدة."))
        }

        try {
            val params = buildJsonObject {
                put("p_items", JsonArray(uniqueItems.map { item ->
                    buildJsonObject {
                        put("event_type", item.eventType.trim().uppercase())
                        put("source_id", item.sourceId.trim())
                    }
                }))
            }
            val response = client.postgrest.rpc(
                "request_manual_whatsapp_notification_batch_v1",
                parameters = params
            ).decodeSingle<ManualNotificationBatchRequestDto>()

            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء تسجيل دفعة إشعارات واتساب."))
            }
            if (response.totalCount != uniqueItems.size || response.items.size != uniqueItems.size) {
                return@withContext Result.failure(
                    IllegalStateException("استجابة تسجيل الدفعة غير مكتملة: تم تسجيل ${response.totalCount} من ${uniqueItems.size} مستلم.")
                )
            }
            if (response.failedCount > 0) {
                return@withContext Result.failure(
                    IllegalStateException("تعذر تسجيل الدفعة بالكامل؛ عدد الحالات الفاشلة: ${response.failedCount}")
                )
            }
            Result.success(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseNotifRepo", "requestManualNotificationBatch failed: ${e.message}", e)
            Result.failure(Exception("فشل تسجيل دفعة إشعارات واتساب بالكامل: ${e.message ?: "خطأ غير معروف"}", e))
        }
    }

    override suspend fun getManualNotificationDeliveryStatus(
        items: List<ManualNotificationSourceRef>
    ): Result<ManualNotificationDeliveryStatusDto> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        val uniqueItems = items
            .filter { it.eventType.trim().isNotBlank() && it.sourceId.trim().isNotBlank() }
            .distinctBy { "${it.eventType.trim().uppercase()}:${it.sourceId.trim()}" }
        if (uniqueItems.isEmpty()) {
            return@withContext Result.success(ManualNotificationDeliveryStatusDto())
        }
        if (uniqueItems.size > 500) {
            return@withContext Result.failure(IllegalArgumentException("لا يمكن التحقق من أكثر من 500 إشعار في الدفعة الواحدة."))
        }

        try {
            val params = buildJsonObject {
                put("p_items", JsonArray(uniqueItems.map { item ->
                    buildJsonObject {
                        put("event_type", item.eventType.trim().uppercase())
                        put("source_id", item.sourceId.trim())
                    }
                }))
            }
            val response = client.postgrest.rpc(
                "get_manual_whatsapp_delivery_status",
                parameters = params
            ).decodeSingle<ManualNotificationDeliveryStatusDto>()

            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء التحقق من وصول إشعارات واتساب."))
            }
            Result.success(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SupabaseNotifRepo", "getManualNotificationDeliveryStatus failed: ${e.message}", e)
            Result.failure(Exception("تعذر التحقق من وصول إشعارات واتساب: ${e.message ?: "خطأ غير معروف"}", e))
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
        if (workerUrl.isBlank() || workerUrl.contains("placeholder")) {
            return@withContext NotificationWorkerResult.Skipped("بيئة اختبار أو رابط غير مهيأ")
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

        val publishableKey = publishableKeyProvider().trim()
        if (publishableKey.isBlank() || publishableKey.contains("placeholder", ignoreCase = true)) {
            val mockId = SupabaseClientProvider.mockTeacherId
            return@withContext if (mockId != null && com.example.BuildConfig.DEBUG) {
                NotificationWorkerResult.Skipped("مفتاح Supabase العام غير مهيأ في بيئة الاختبار")
            } else {
                NotificationWorkerResult.Error(
                    IllegalStateException("SUPABASE_PUBLISHABLE_KEY مفقود أو غير صالح"),
                    "إعدادات الاتصال بمعالج الإشعارات غير مكتملة (مفتاح Supabase مفقود)."
                )
            }
        }
        if (publishableKey.startsWith("sb_secret_", ignoreCase = true) ||
            publishableKey.contains("service_role", ignoreCase = true)
        ) {
            return@withContext NotificationWorkerResult.Error(
                SecurityException("ممنوع استخدام Service Role Key داخل تطبيق Android"),
                "إعدادات أمان غير صالحة: لا يُسمح باستخدام مفتاح خادم سري في التطبيق."
            )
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
                    parseNotificationWorkerResponse(bodyStr)
                } else {
                    val statusCode = response.code
                    val requestId = response.header("x-request-id") ?: "none"
                    val cfRay = response.header("cf-ray") ?: "none"
                    val sbErrorCode = response.header("sb-error-code") ?: "none"
                    val sanitizedBody = sanitizeNotificationWorkerErrorBody(bodyStr)
                    val projectRef = try {
                        workerUrl.substringAfter("https://").substringBefore(".supabase.co")
                    } catch (_: Exception) {
                        "unknown"
                    }
                    Log.e(
                        "SupabaseNotifRepo",
                        "Notification worker failed: status=$statusCode, url=$workerUrl, projectRef=$projectRef, requestId=$requestId, cfRay=$cfRay, sbErrorCode=$sbErrorCode, body=$sanitizedBody"
                    )
                    NotificationWorkerResult.Error(
                        IOException("HTTP $statusCode: $sanitizedBody"),
                        "فشل تشغيل معالج الإشعارات (رمز الخطأ: $statusCode)"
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
