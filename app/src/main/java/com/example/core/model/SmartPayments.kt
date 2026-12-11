package com.example.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SmartPaymentCollectionRow(
    @SerialName("monthly_payment_id") val monthlyPaymentId: String? = null,
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("student_id") val studentId: String = "",
    @SerialName("full_name") val fullName: String = "",
    @SerialName("student_code") val studentCode: String = "",
    @SerialName("grade_id") val gradeId: String = "",
    @SerialName("grade_name") val gradeName: String = "",
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("group_name") val groupName: String? = null,
    @SerialName("year") val year: Int = 0,
    @SerialName("month") val month: Int = 0,
    @SerialName("due_amount") val dueAmount: Double = 0.0,
    @SerialName("paid_amount") val paidAmount: Double = 0.0,
    @SerialName("remaining_amount") val remainingAmount: Double = 0.0,
    @SerialName("payment_status") val paymentStatus: String = "UNPAID",
    @SerialName("is_overdue") val isOverdue: Boolean = false,
    @SerialName("transaction_count") val transactionCount: Int = 0,
    @SerialName("transaction_total") val transactionTotal: Double = 0.0,
    @SerialName("has_ledger_mismatch") val hasLedgerMismatch: Boolean = false,
    @SerialName("has_legacy_status_mismatch") val hasLegacyStatusMismatch: Boolean = false
) {
    val hasDue: Boolean get() = dueAmount > 0.0
}

@Serializable
data class PaymentReceipt(
    @SerialName("transaction_id") val transactionId: String,
    @SerialName("collection_batch_id") val collectionBatchId: String? = null,
    @SerialName("receipt_number") val receiptNumber: String,
    @SerialName("teacher_id") val teacherId: String,
    @SerialName("student_id") val studentId: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("student_code") val studentCode: String = "",
    @SerialName("grade_id") val gradeId: String = "",
    @SerialName("grade_name") val gradeName: String = "",
    @SerialName("group_id") val groupId: String? = null,
    @SerialName("group_name") val groupName: String? = null,
    @SerialName("year") val year: Int,
    @SerialName("month") val month: Int,
    @SerialName("due_amount") val dueAmount: Double,
    @SerialName("transaction_amount") val transactionAmount: Double,
    @SerialName("total_paid_to_date") val totalPaidToDate: Double,
    @SerialName("current_remaining_amount") val currentRemainingAmount: Double,
    @SerialName("balance_after") val balanceAfter: Double,
    @SerialName("payment_method") val paymentMethod: String,
    @SerialName("note") val note: String? = null,
    @SerialName("paid_at") val paidAt: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("is_pending_sync") val isPendingSync: Boolean = false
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
data class PaymentBatchItem(
    @SerialName("student_id") val studentId: String,
    @SerialName("transaction_id") val transactionId: String,
    @SerialName("idempotency_key") val idempotencyKey: String,
    @SerialName("due_amount") val dueAmount: Double,
    @SerialName("amount") val amount: Double,
    @SerialName("payment_method") val paymentMethod: String,
    @SerialName("note") val note: String? = null
)

@Serializable
data class RecordLessonPaymentBatchRequest(
    @SerialName("p_batch_id") val batchId: String,
    @SerialName("p_teacher_id") val teacherId: String,
    @SerialName("p_group_id") val groupId: String,
    @SerialName("p_year") val year: Int,
    @SerialName("p_month") val month: Int,
    @SerialName("p_items") val items: List<PaymentBatchItem>
)

@Serializable
data class PaymentDueItem(
    @SerialName("student_id") val studentId: String,
    @SerialName("due_amount") val dueAmount: Double
)

@Serializable
data class SetMonthlyPaymentDuesRequest(
    @SerialName("p_teacher_id") val teacherId: String,
    @SerialName("p_group_id") val groupId: String,
    @SerialName("p_year") val year: Int,
    @SerialName("p_month") val month: Int,
    @SerialName("p_items") val items: List<PaymentDueItem>
)
