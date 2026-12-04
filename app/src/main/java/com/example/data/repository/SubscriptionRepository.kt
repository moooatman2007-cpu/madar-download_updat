package com.example.data.repository

import com.example.core.model.SubscriptionPlan
import com.example.core.model.TeacherSubscription
import com.example.core.model.TeacherSubscriptionRequest

/**
 * Result of calling the submit_teacher_subscription_request RPC.
 */
data class SubmitSubscriptionResult(
    val success: Boolean,
    val requestId: String? = null,
    val status: String? = null,
    val durationDays: Int? = null,
    val price: Double? = null,
    val idempotentReplay: Boolean = false,
    val receiptDeliveryStatus: String? = null,
    val receiptReference: String? = null
)

/**
 * Parameters for sending a payment receipt directly to Manager WhatsApp via Edge Function + WAHA.
 */
data class ReceiptWhatsAppSendParams(
    val bytes: ByteArray,
    val fileName: String,
    val teacherId: String,
    val mimeType: String = "image/jpeg",
    val planId: String = "",
    val billingPeriod: String = "monthly",
    val payerPhone: String = "",
    val transferReference: String? = null,
    val idempotencyKey: String = ""
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReceiptWhatsAppSendParams) return false
        return bytes.contentEquals(other.bytes) &&
            fileName == other.fileName &&
            teacherId == other.teacherId &&
            mimeType == other.mimeType &&
            planId == other.planId &&
            billingPeriod == other.billingPeriod &&
            payerPhone == other.payerPhone &&
            transferReference == other.transferReference &&
            idempotencyKey == other.idempotencyKey
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + teacherId.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + planId.hashCode()
        result = 31 * result + billingPeriod.hashCode()
        result = 31 * result + payerPhone.hashCode()
        result = 31 * result + (transferReference?.hashCode() ?: 0)
        result = 31 * result + idempotencyKey.hashCode()
        return result
    }
}

interface SubscriptionRepository {

    /**
     * Fetch active subscription plans from `subscription_plans` table.
     * Excludes `center` plan (for independent teachers) and inactive plans.
     */
    suspend fun getPlans(): List<SubscriptionPlan>

    /**
     * Get the teacher's current active subscription (if any) from `teacher_subscriptions`.
     */
    suspend fun getCurrentSubscription(teacherId: String): TeacherSubscription?

    /**
     * Check if the teacher has a pending subscription request.
     */
    suspend fun getPendingRequest(teacherId: String): TeacherSubscriptionRequest?

    /**
     * Fetch all subscription requests for the teacher (history).
     */
    suspend fun getRequestHistory(teacherId: String): List<TeacherSubscriptionRequest>

    /**
     * Send a payment receipt image or PDF directly to Manager WhatsApp via the
     * authenticated `send-subscription-receipt` Edge Function (WAHA).
     * Returns a non-storage receipt delivery reference on success (never Base64 or a public URL).
     */
    suspend fun sendReceiptToWhatsApp(params: ReceiptWhatsAppSendParams): Result<String> =
        uploadReceipt(
            bytes = params.bytes,
            fileName = params.fileName,
            teacherId = params.teacherId,
            mimeType = params.mimeType
        )

    /**
     * Compatibility entry point delegating to direct WhatsApp delivery (never uses cloud storage).
     */
    suspend fun uploadReceipt(
        bytes: ByteArray,
        fileName: String,
        teacherId: String,
        mimeType: String = "image/jpeg"
    ): Result<String>

    /**
     * No-op for direct WhatsApp delivery (receipts are not stored in cloud buckets).
     */
    suspend fun deleteReceipt(receiptPath: String): Result<Unit> = Result.success(Unit)

    /**
     * Creates a paid WhatsApp receipt request and submits its media through one idempotent server flow.
     * Production implementations must persist the request before attempting provider delivery.
     */
    suspend fun submitSubscriptionRequestWithReceipt(
        params: ReceiptWhatsAppSendParams
    ): Result<SubmitSubscriptionResult> = submitSubscriptionRequest(
        planId = params.planId,
        billingPeriod = params.billingPeriod,
        paymentMethod = "vodafone_cash",
        payerPhone = params.payerPhone,
        transferReference = params.transferReference,
        receiptPath = "whatsapp://prepared",
        idempotencyKey = params.idempotencyKey
    )

    suspend fun submitSubscriptionRequest(
        planId: String,
        billingPeriod: String,
        paymentMethod: String,
        payerPhone: String,
        transferReference: String?,
        receiptPath: String,
        idempotencyKey: String
    ): Result<SubmitSubscriptionResult>
}
