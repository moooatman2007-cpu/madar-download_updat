package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseLessonPaymentDto(
    @SerialName("id") val id: String? = null,
    @SerialName("teacher_id") val teacherId: String? = null,
    @SerialName("student_id") val studentId: String,
    @SerialName("year") val year: Int,
    @SerialName("month") val month: Int,
    @SerialName("amount") val amount: Double = 0.0,
    @SerialName("is_paid") val isPaid: Boolean = false,
    @SerialName("paid_at") val paidAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("paid_amount") val paidAmount: Double = if (isPaid) amount else 0.0
) {
    fun toLessonPayment(): LessonPayment = LessonPayment(
        paymentId = id ?: "",
        studentId = studentId,
        teacherId = teacherId ?: "",
        year = year,
        month = month,
        amount = amount,
        paidAmount = paidAmount,
        isPaid = isPaid,
        paidAt = paidAt,
        createdAt = parseIsoToMillis(createdAt),
        updatedAt = parseIsoToMillis(updatedAt)
    )
}

@Serializable
data class UpsertLessonPaymentRequest(
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("student_id") val studentId: String,
    @SerialName("year") val year: Int,
    @SerialName("month") val month: Int,
    @SerialName("amount") val amount: Double,
    @SerialName("is_paid") val isPaid: Boolean,
    @SerialName("paid_at") val paidAt: String? = null,
    @SerialName("paid_amount") val paidAmount: Double = if (isPaid) amount else 0.0
)

@Serializable
data class RecordLessonPaymentRequest(
    @SerialName("p_transaction_id") val transactionId: String,
    @SerialName("p_idempotency_key") val idempotencyKey: String,
    @SerialName("p_teacher_id") val teacherId: String,
    @SerialName("p_student_id") val studentId: String,
    @SerialName("p_year") val year: Int,
    @SerialName("p_month") val month: Int,
    @SerialName("p_due_amount") val dueAmount: Double,
    @SerialName("p_amount") val amount: Double,
    @SerialName("p_payment_method") val paymentMethod: String,
    @SerialName("p_note") val note: String? = null
)

@Serializable
data class SupabasePaymentTransactionDto(
    @SerialName("id") val id: String,
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("student_id") val studentId: String,
    @SerialName("monthly_payment_id") val monthlyPaymentId: String? = null,
    @SerialName("year") val year: Int,
    @SerialName("month") val month: Int,
    @SerialName("amount") val amount: Double,
    @SerialName("payment_method") val paymentMethod: String,
    @SerialName("note") val note: String? = null,
    @SerialName("idempotency_key") val idempotencyKey: String,
    @SerialName("paid_at") val paidAt: String,
    @SerialName("created_at") val createdAt: String
) {
    fun toDomain() = PaymentTransaction(
        transactionId = id,
        teacherId = teacherId,
        studentId = studentId,
        monthlyPaymentId = monthlyPaymentId,
        year = year,
        month = month,
        amount = amount,
        paymentMethod = paymentMethod,
        note = note,
        idempotencyKey = idempotencyKey,
        paidAt = paidAt,
        createdAt = parseIsoToMillis(createdAt)
    )
}

@Serializable
data class RecordLessonPaymentRpcResponse(
    @SerialName("transaction") val transaction: SupabasePaymentTransactionDto,
    @SerialName("payment") val payment: SupabaseLessonPaymentDto
)

data class PaymentTransaction(
    val transactionId: String,
    val teacherId: String,
    val studentId: String,
    val monthlyPaymentId: String? = null,
    val year: Int,
    val month: Int,
    val amount: Double,
    val paymentMethod: String,
    val note: String? = null,
    val idempotencyKey: String,
    val paidAt: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** True when this immutable transaction still has a pending Outbox operation. */
    val isPendingSync: Boolean = false
)

data class PaymentRecordResult(
    val payment: LessonPayment,
    val transaction: PaymentTransaction,
    /** True while the immutable transaction is waiting in the local Outbox for remote sync. */
    val isPendingSync: Boolean = false
)

data class LessonPayment(
    val paymentId: String = "",
    val studentId: String,
    val teacherId: String = "",
    val year: Int,
    val month: Int,
    val amount: Double = 0.0,
    val isPaid: Boolean = false,
    val paidAt: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val paidAmount: Double = if (isPaid) amount else 0.0
) {
    val remainingAmount: Double get() = (amount - paidAmount).coerceAtLeast(0.0)
    val isPartiallyPaid: Boolean get() = paidAmount > 0.0 && remainingAmount > 0.0
    val paymentStatus: String
        get() = when {
            isPaid || (amount > 0.0 && remainingAmount <= 0.0001) -> "PAID"
            paidAmount > 0.0001 -> "PARTIAL"
            else -> "UNPAID"
        }
}

private fun parseIsoToMillis(isoString: String?): Long {
    if (isoString.isNullOrBlank()) return System.currentTimeMillis()
    return try {
        java.time.OffsetDateTime.parse(isoString).toInstant().toEpochMilli()
    } catch (_: Exception) {
        try {
            java.time.Instant.parse(isoString).toEpochMilli()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }
}
