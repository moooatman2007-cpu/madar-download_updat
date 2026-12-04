package com.example.data.repository

import com.example.BuildConfig
import com.example.core.model.SubscriptionPlan
import com.example.core.model.TeacherSubscription
import com.example.core.model.TeacherSubscriptionRequest
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.util.ReceiptFileProcessor
import com.example.util.isOfflineOrNetworkError
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

class SupabaseSubscriptionRepository(
    private val client: SupabaseClient = SupabaseClientProvider.client,
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val accessTokenProvider: () -> String? = {
        try { client.auth.currentAccessTokenOrNull() } catch (_: Exception) { null }
    },
    private val publishableKeyProvider: () -> String = {
        try { BuildConfig.SUPABASE_PUBLISHABLE_KEY } catch (_: Exception) { "" }
    },
    private val edgeFunctionUrlProvider: (String) -> String = { fn ->
        SupabaseClientProvider.getEdgeFunctionUrl(fn)
    },
    private val httpClient: OkHttpClient = defaultReceiptHttpClient,
    private val sessionActiveChecker: (String) -> Boolean = { teacherId ->
        AccountSessionManager.isSessionActive(teacherId)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val uploadTimeoutMs: Long = 45_000L
) : SubscriptionRepository {

    companion object {
        const val SEND_RECEIPT_FUNCTION_NAME = "send-subscription-receipt"

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val defaultReceiptHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(45, TimeUnit.SECONDS)
                .build()
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun resolveActiveTeacherId(): String? {
        val teacherId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        return if (sessionActiveChecker(teacherId)) teacherId else null
    }

    private fun resolveAuthorizedTeacherId(requestedTeacherId: String): String? {
        if (requestedTeacherId.isBlank()) return null
        val activeId = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        if (activeId != requestedTeacherId) return null
        return if (sessionActiveChecker(activeId)) activeId else null
    }

    private fun isStillAuthorized(teacherId: String): Boolean =
        sessionActiveChecker(teacherId) && teacherIdProvider() == teacherId

    override suspend fun getPlans(): List<SubscriptionPlan> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: throw IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً.")

        val plans = client.postgrest["subscription_plans"]
            .select {
                filter {
                    eq("is_active", true)
                    neq("code", "center")
                }
            }
            .decodeList<SubscriptionPlan>()

        if (!isStillAuthorized(teacherId)) {
            throw IllegalStateException("انتهت الجلسة أثناء جلب الباقات.")
        }
        plans
    }

    override suspend fun getCurrentSubscription(teacherId: String): TeacherSubscription? =
        withContext(ioDispatcher) {
            val authorizedId = resolveAuthorizedTeacherId(teacherId)
                ?: throw IllegalStateException("غير مصرح أو انتهت الجلسة.")

            val sub = client.postgrest["teacher_subscriptions"]
                .select {
                    filter {
                        eq("teacher_id", authorizedId)
                    }
                    order("created_at", Order.DESCENDING)
                    limit(1)
                }
                .decodeSingleOrNull<TeacherSubscription>()

            if (!isStillAuthorized(authorizedId)) {
                throw IllegalStateException("انتهت الجلسة أثناء جلب حالة الاشتراك.")
            }
            sub
        }

    override suspend fun getPendingRequest(teacherId: String): TeacherSubscriptionRequest? =
        withContext(ioDispatcher) {
            val authorizedId = resolveAuthorizedTeacherId(teacherId)
                ?: throw IllegalStateException("غير مصرح أو انتهت الجلسة.")

            val req = client.postgrest["teacher_subscription_requests"]
                .select {
                    filter {
                        eq("teacher_id", authorizedId)
                        eq("status", "pending")
                    }
                    order("created_at", Order.DESCENDING)
                    limit(1)
                }
                .decodeSingleOrNull<TeacherSubscriptionRequest>()

            if (!isStillAuthorized(authorizedId)) {
                throw IllegalStateException("انتهت الجلسة أثناء جلب طلب الاشتراك.")
            }
            req
        }

    override suspend fun getRequestHistory(teacherId: String): List<TeacherSubscriptionRequest> =
        withContext(ioDispatcher) {
            val authorizedId = resolveAuthorizedTeacherId(teacherId)
                ?: throw IllegalStateException("غير مصرح أو انتهت الجلسة.")

            val history = client.postgrest["teacher_subscription_requests"]
                .select {
                    filter {
                        eq("teacher_id", authorizedId)
                    }
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<TeacherSubscriptionRequest>()

            if (!isStillAuthorized(authorizedId)) {
                throw IllegalStateException("انتهت الجلسة أثناء جلب سجل طلبات الاشتراك.")
            }
            history
        }

    /**
     * A paid receipt must not be sent before a subscription request exists.
     * This legacy method is intentionally blocked; use submitSubscriptionRequestWithReceipt.
     */
    override suspend fun sendReceiptToWhatsApp(params: ReceiptWhatsAppSendParams): Result<String> =
        Result.failure(IllegalStateException("أرسل طلب الاشتراك مع الإيصال في خطوة واحدة."))

    /**
     * The UI's "prepare receipt" step performs local validation only.
     * No network request or WAHA message is sent here.
     */
    override suspend fun uploadReceipt(
        bytes: ByteArray,
        fileName: String,
        teacherId: String,
        mimeType: String
    ): Result<String> = withContext(ioDispatcher) {
        if (resolveAuthorizedTeacherId(teacherId) == null) {
            return@withContext Result.failure(IllegalStateException("غير مصرح أو انتهت الجلسة."))
        }
        if (bytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("ملف الإيصال فارغ."))
        }
        if (bytes.size > ReceiptFileProcessor.MAX_UPLOAD_BYTES) {
            return@withContext Result.failure(IllegalArgumentException("حجم الإيصال يتجاوز الحد المسموح به (5 ميجابايت)."))
        }
        val declaredMime = when (mimeType.lowercase().trim()) {
            "image/jpg", ReceiptFileProcessor.MIME_JPEG -> ReceiptFileProcessor.MIME_JPEG
            ReceiptFileProcessor.MIME_PNG -> ReceiptFileProcessor.MIME_PNG
            ReceiptFileProcessor.MIME_WEBP -> ReceiptFileProcessor.MIME_WEBP
            ReceiptFileProcessor.MIME_PDF -> ReceiptFileProcessor.MIME_PDF
            else -> null
        }
        val detectedMime = ReceiptFileProcessor.detectMimeTypeFromBytes(bytes)
        if (declaredMime == null || detectedMime == null || declaredMime != detectedMime) {
            return@withContext Result.failure(
                IllegalArgumentException("محتوى الإيصال لا يطابق نوع الملف المحدد.")
            )
        }
        Result.success("whatsapp://prepared")
    }

    /**
     * Server-side flow: create/replay the idempotent request, atomically claim delivery,
     * send to the admin WAHA session, and only return success after persisting the provider message ID.
     */
    override suspend fun submitSubscriptionRequestWithReceipt(
        params: ReceiptWhatsAppSendParams
    ): Result<SubmitSubscriptionResult> = withContext(ioDispatcher) {
        val authorizedTeacherId = resolveAuthorizedTeacherId(params.teacherId)
            ?: return@withContext Result.failure(IllegalStateException("غير مصرح أو انتهت الجلسة."))
        if (params.bytes.isEmpty() || params.bytes.size > ReceiptFileProcessor.MAX_UPLOAD_BYTES) {
            return@withContext Result.failure(IllegalArgumentException("ملف الإيصال فارغ أو يتجاوز 5 ميجابايت."))
        }
        val normalizedMime = when (params.mimeType.lowercase().trim()) {
            "image/jpg", ReceiptFileProcessor.MIME_JPEG -> ReceiptFileProcessor.MIME_JPEG
            ReceiptFileProcessor.MIME_PNG -> ReceiptFileProcessor.MIME_PNG
            ReceiptFileProcessor.MIME_WEBP -> ReceiptFileProcessor.MIME_WEBP
            ReceiptFileProcessor.MIME_PDF -> ReceiptFileProcessor.MIME_PDF
            else -> return@withContext Result.failure(IllegalArgumentException("نوع ملف الإيصال غير مدعوم."))
        }
        if (ReceiptFileProcessor.detectMimeTypeFromBytes(params.bytes) != normalizedMime) {
            return@withContext Result.failure(IllegalArgumentException("محتوى الإيصال لا يطابق نوع الملف المحدد."))
        }
        if (params.planId.isBlank() || params.idempotencyKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("بيانات طلب الاشتراك غير مكتملة."))
        }
        if (params.billingPeriod != "monthly" && params.billingPeriod != "annual") {
            return@withContext Result.failure(IllegalArgumentException("مدة الاشتراك غير صالحة."))
        }

        val token = accessTokenProvider()?.trim()
        if (token.isNullOrBlank()) {
            return@withContext Result.failure(
                IllegalStateException("انتهت جلسة تسجيل الدخول. يرجى تسجيل الدخول مرة أخرى.")
            )
        }
        val endpointUrl = edgeFunctionUrlProvider(SEND_RECEIPT_FUNCTION_NAME).trim()
        if (endpointUrl.isBlank() || endpointUrl.contains("placeholder", ignoreCase = true)) {
            return@withContext Result.failure(
                IllegalStateException("خدمة إرسال الإيصال غير مهيأة في إعدادات التطبيق.")
            )
        }
        val safeFileName = params.fileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "receipt" }
        val payload = buildJsonObject {
            put("planId", params.planId)
            put("billingPeriod", params.billingPeriod)
            put("paymentMethod", "vodafone_cash")
            put("payerPhone", params.payerPhone.trim())
            params.transferReference?.trim()?.takeIf { it.isNotEmpty() }?.let {
                put("transferReference", it)
            }
            put("idempotencyKey", params.idempotencyKey.trim())
            put("fileName", safeFileName)
            put("mimeType", normalizedMime)
            put("fileBase64", ReceiptFileProcessor.encodeBase64(params.bytes))
        }.toString()

        val requestBuilder = Request.Builder()
            .url(endpointUrl)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
        publishableKeyProvider().trim().takeIf { it.isNotEmpty() }?.let {
            requestBuilder.header("apikey", it)
        }

        try {
            withTimeout(uploadTimeoutMs) {
                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val responseBody = response.body?.string().orEmpty()
                    if (!isStillAuthorized(authorizedTeacherId)) {
                        return@withTimeout Result.failure(
                            IllegalStateException("انتهت جلسة تسجيل الدخول أثناء إرسال طلب الاشتراك.")
                        )
                    }
                    val parsed = try {
                        if (responseBody.isNotBlank()) json.parseToJsonElement(responseBody).jsonObject else null
                    } catch (_: Exception) {
                        null
                    }
                    val success = parsed?.get("success")?.jsonPrimitive?.booleanOrNull == true
                    val serverMessage = parsed?.get("message")?.jsonPrimitive?.contentOrNull
                        ?: parsed?.get("error")?.jsonPrimitive?.contentOrNull
                    if (!response.isSuccessful || !success) {
                        return@withTimeout Result.failure(
                            Exception(mapEdgeReceiptError(response.code, serverMessage))
                        )
                    }

                    val requestId = parsed?.get("requestId")?.jsonPrimitive?.contentOrNull
                        ?: parsed?.get("request_id")?.jsonPrimitive?.contentOrNull
                    val status = parsed?.get("status")?.jsonPrimitive?.contentOrNull
                    val deliveryStatus = parsed?.get("receiptDeliveryStatus")?.jsonPrimitive?.contentOrNull
                        ?: parsed?.get("receipt_delivery_status")?.jsonPrimitive?.contentOrNull
                    val receiptReference = parsed?.get("receiptReference")?.jsonPrimitive?.contentOrNull
                        ?: parsed?.get("receipt_delivery_reference")?.jsonPrimitive?.contentOrNull
                    if (requestId.isNullOrBlank() || deliveryStatus != "sent" || receiptReference.isNullOrBlank()) {
                        return@withTimeout Result.failure(
                            Exception("تم تسجيل الطلب لكن لم يؤكد الخادم تسليم الإيصال. أعد المحاولة بنفس الطلب.")
                        )
                    }
                    val days = parsed?.get("durationDays")?.jsonPrimitive?.int
                        ?: parsed?.get("duration_days")?.jsonPrimitive?.int
                    val price = parsed?.get("price")?.jsonPrimitive?.double
                    Result.success(
                        SubmitSubscriptionResult(
                            success = true,
                            requestId = requestId,
                            status = status,
                            durationDays = days,
                            price = price,
                            idempotentReplay = parsed?.get("duplicatePrevented")?.jsonPrimitive?.booleanOrNull == true,
                            receiptDeliveryStatus = deliveryStatus,
                            receiptReference = receiptReference
                        )
                    )
                }
            }
        } catch (_: TimeoutCancellationException) {
            Result.failure(
                Exception("انتهت مهلة الاتصال. أعد المحاولة بنفس الطلب لتجنب تكرار إنشاء الطلب أو إرسال الإيصال.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(mapUploadExceptionToArabic(e), e))
        }
    }

    override suspend fun deleteReceipt(receiptPath: String): Result<Unit> = Result.success(Unit)

    @Serializable
    private data class SubscriptionRpcParams(
        @SerialName("p_plan_id") val planId: String,
        @SerialName("p_billing_period") val billingPeriod: String,
        @SerialName("p_payment_method") val paymentMethod: String,
        @SerialName("p_payer_phone") val payerPhone: String,
        // No default value so kotlinx.serialization explicitly sends `"p_transfer_reference": null`
        @SerialName("p_transfer_reference") val transferReference: String?,
        @SerialName("p_receipt_path") val receiptPath: String,
        @SerialName("p_idempotency_key") val idempotencyKey: String
    )

    override suspend fun submitSubscriptionRequest(
        planId: String,
        billingPeriod: String,
        paymentMethod: String,
        payerPhone: String,
        transferReference: String?,
        receiptPath: String,
        idempotencyKey: String
    ): Result<SubmitSubscriptionResult> = withContext(ioDispatcher) {
        val teacherId = resolveActiveTeacherId()
            ?: return@withContext Result.failure(IllegalStateException("انتهت الجلسة، يرجى تسجيل الدخول أولاً."))

        try {
            val normalizedRef = transferReference?.trim()?.ifBlank { null }
            val params = SubscriptionRpcParams(
                planId = planId,
                billingPeriod = billingPeriod,
                paymentMethod = paymentMethod,
                payerPhone = payerPhone,
                transferReference = normalizedRef,
                receiptPath = receiptPath,
                idempotencyKey = idempotencyKey
            )
            val response = client.postgrest.rpc(
                function = "submit_teacher_subscription_request",
                parameters = params
            )
            if (!isStillAuthorized(teacherId)) {
                return@withContext Result.failure(IllegalStateException("انتهت الجلسة أثناء إرسال طلب الاشتراك."))
            }
            val responseText = response.data
            val jsonObj = json.parseToJsonElement(responseText).jsonObject
            val success = jsonObj["success"]?.jsonPrimitive?.boolean ?: false
            val requestId = jsonObj["request_id"]?.jsonPrimitive?.content
            val status = jsonObj["status"]?.jsonPrimitive?.content
            val durationDays = try {
                jsonObj["duration_days"]?.jsonPrimitive?.int
            } catch (_: Exception) { null }
            val price = try {
                jsonObj["price"]?.jsonPrimitive?.double
            } catch (_: Exception) { null }
            val idempotentReplay = try {
                jsonObj["idempotent_replay"]?.jsonPrimitive?.boolean ?: false
            } catch (_: Exception) { false }
            val rpcError = try {
                jsonObj["error"]?.jsonPrimitive?.content ?: jsonObj["message"]?.jsonPrimitive?.content
            } catch (_: Exception) { null }

            if (!success) {
                return@withContext Result.failure(
                    Exception(rpcError?.takeIf { it.isNotBlank() } ?: "فشل تسجيل طلب الاشتراك على الخادم.")
                )
            }

            Result.success(
                SubmitSubscriptionResult(
                    success = success,
                    requestId = requestId,
                    status = status,
                    durationDays = durationDays,
                    price = price,
                    idempotentReplay = idempotentReplay
                )
            )
        } catch (_: TimeoutCancellationException) {
            Result.failure(Exception("انتهت مهلة الاتصال بالخادم أثناء إرسال الطلب. يرجى إعادة المحاولة."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rawMsg = e.message.orEmpty()
            val userMsg = when {
                rawMsg.contains("pending_request_exists", ignoreCase = true) ->
                    "يوجد لديك طلب اشتراك قيد المراجعة بالفعل."
                rawMsg.contains("plan_not_found", ignoreCase = true) ->
                    "الباقة المطلوبة غير متاحة."
                rawMsg.contains("center_plan_not_allowed", ignoreCase = true) ->
                    "باقة المركز غير متاحة للمدرس المستقل."
                rawMsg.contains("teacher_not_active", ignoreCase = true) ->
                    "حسابك غير نشط. يرجى التواصل مع الدعم."
                rawMsg.contains("receipt_not_found", ignoreCase = true) ->
                    "دالة تسجيل الاشتراك على الخادم ما زالت تتطلب مسار تخزين قديم (receipt_not_found). يرجى تحديث الدالة لتقبل الإرسال عبر واتساب."
                rawMsg.contains("teacher_in_organization", ignoreCase = true) ->
                    "أنت مسجل في مؤسسة. يرجى استخدام نظام اشتراكات المؤسسة."
                rawMsg.contains("idempotency", ignoreCase = true) ->
                    "بيانات الطلب تختلف عن الطلب السابق بنفس المعرف."
                rawMsg.contains("transfer_reference", ignoreCase = true) ||
                    rawMsg.contains("23502", ignoreCase = true) ->
                    "الخادم يطلب رقم العملية حاليًا، يرجى تحديث قاعدة البيانات لدعم تركه اختيارياً."
                e.isOfflineOrNetworkError() ->
                    "لا يوجد اتصال بالإنترنت، تعذر إرسال طلب الاشتراك. يرجى المحاولة عند عودة الاتصال."
                else -> "فشل إرسال طلب الاشتراك. يرجى المحاولة مرة أخرى."
            }
            Result.failure(Exception(userMsg))
        }
    }

    private fun mapEdgeReceiptError(statusCode: Int, serverMessage: String?): String {
        val cleanServerMsg = serverMessage?.trim()?.takeIf { it.isNotBlank() }
        return when (statusCode) {
            401, 403 -> cleanServerMsg ?: "غير مصرح بإرسال الإيصال. يرجى إعادة تسجيل الدخول والمحاولة مرة أخرى."
            409 -> cleanServerMsg ?: "جاري إرسال هذا الإيصال بالفعل، يرجى الانتظار."
            413 -> cleanServerMsg ?: "حجم الإيصال يتجاوز الحد المسموح به (5 ميجابايت)."
            415 -> cleanServerMsg ?: "صيغة الملف غير مدعومة. يرجى اختيار صورة JPG/PNG/WEBP أو ملف PDF."
            502, 503 -> cleanServerMsg ?: "تعذر توصيل الإيصال إلى واتساب الإدارة حالياً. يرجى إعادة المحاولة."
            else -> cleanServerMsg ?: "تعذر إرسال الإيصال إلى واتساب الإدارة. يرجى المحاولة مرة أخرى."
        }
    }

    private fun mapUploadExceptionToArabic(e: Throwable): String {
        if (e.isOfflineOrNetworkError()) {
            return "لا يوجد اتصال بالإنترنت، تعذر إرسال الإيصال إلى واتساب الإدارة. يرجى التحقق من الشبكة والمحاولة مرة أخرى."
        }
        return "تعذر إرسال الإيصال إلى واتساب الإدارة. يرجى المحاولة مرة أخرى."
    }
}
