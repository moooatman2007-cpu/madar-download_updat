package com.example.data.repository

import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class MockPaymentRepository(
    initialPayments: List<LessonPayment> = emptyList()
) : PaymentRepository {

    private val payments = MutableStateFlow(initialPayments)
    private val transactions = MutableStateFlow<List<PaymentTransaction>>(emptyList())
    private val mutationMutex = Mutex()

    override fun getMonthlyPayments(year: Int, month: Int): Flow<List<LessonPayment>> {
        return payments.asStateFlow().map { list ->
            list.filter { it.year == year && it.month == month }
        }
    }

    override suspend fun getMonthlyPaymentsList(year: Int, month: Int): List<LessonPayment> {
        return payments.value.filter { it.year == year && it.month == month }
    }

    override fun observePaymentsByStudent(studentId: String): Flow<List<LessonPayment>> {
        return payments.asStateFlow().map { list ->
            list.filter { it.studentId == studentId }
                .sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
        }
    }

    override suspend fun getPaymentsForStudentHistory(studentId: String): List<LessonPayment> {
        return payments.value.filter { it.studentId == studentId }
            .sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
    }


    override fun observeTransactionsByMonth(year: Int, month: Int): Flow<List<PaymentTransaction>> =
        transactions.asStateFlow().map { list -> list.filter { it.year == year && it.month == month }.sortedByDescending { it.createdAt } }

    override suspend fun fetchTransactionsByMonth(year: Int, month: Int): Result<List<PaymentTransaction>> =
        Result.success(transactions.value.filter { it.year == year && it.month == month }.sortedByDescending { it.createdAt })

    override fun observeTransactionsByStudent(studentId: String): Flow<List<PaymentTransaction>> =
        transactions.asStateFlow().map { list -> list.filter { it.studentId == studentId }.sortedByDescending { it.createdAt } }

    override suspend fun updateMonthlyDue(studentId: String, year: Int, month: Int, dueAmount: Double): Result<LessonPayment> =
        mutationMutex.withLock {
            if (!dueAmount.isFinite() || dueAmount < 0.0) {
                return@withLock Result.failure(IllegalArgumentException("قيمة الاشتراك غير صحيحة."))
            }
            val current = getPaymentForStudent(studentId, year, month)
            val paid = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
            if (paid > dueAmount + 0.0001) {
                return@withLock Result.failure(IllegalArgumentException("قيمة الاشتراك أقل من المبلغ المحصل بالفعل."))
            }
            val updated = (current ?: LessonPayment(
                studentId = studentId,
                teacherId = "mock-teacher-id",
                year = year,
                month = month
            )).copy(
                amount = dueAmount,
                paidAmount = paid,
                isPaid = dueAmount > 0 && paid >= dueAmount - 0.0001,
                paidAt = if (dueAmount > 0 && paid >= dueAmount - 0.0001) current?.paidAt else null,
                updatedAt = System.currentTimeMillis()
            )
            payments.update { list ->
                list.filterNot { it.studentId == studentId && it.year == year && it.month == month } + updated
            }
            Result.success(updated)
        }

    override suspend fun recordPayment(
        studentId: String, year: Int, month: Int, dueAmount: Double, amount: Double,
        paymentMethod: String, note: String?
    ): Result<PaymentRecordResult> = mutationMutex.withLock {
        val current = getPaymentForStudent(studentId, year, month)
        val due = current?.amount?.takeIf { it > 0.0 } ?: dueAmount
        val paidBefore = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        val remaining = (due - paidBefore).coerceAtLeast(0.0)
        if (!due.isFinite() || !amount.isFinite() || due <= 0.0 || amount <= 0.0 ||
            amount > remaining + 0.0001 ||
            paymentMethod !in setOf("cash", "bank_transfer", "mobile_wallet", "other")
        ) {
            return@withLock Result.failure(IllegalArgumentException("مبلغ الدفعة أو طريقة الدفع غير صحيحة."))
        }
        val now = java.time.OffsetDateTime.now().toString()
        val id = UUID.randomUUID().toString()
        val transaction = PaymentTransaction(
            id, "mock-teacher-id", studentId, current?.paymentId, year, month,
            amount, paymentMethod, note, id, now
        )
        val updated = (current ?: LessonPayment(
            paymentId = UUID.randomUUID().toString(),
            studentId = studentId,
            teacherId = "mock-teacher-id",
            year = year,
            month = month,
            amount = due
        )).copy(
            amount = due,
            paidAmount = paidBefore + amount,
            isPaid = paidBefore + amount >= due - 0.0001,
            paidAt = if (paidBefore + amount >= due - 0.0001) now else null,
            updatedAt = System.currentTimeMillis()
        )
        payments.update { list ->
            list.filterNot { it.studentId == studentId && it.year == year && it.month == month } + updated
        }
        transactions.update { it + transaction }
        Result.success(PaymentRecordResult(updated, transaction))
    }

    override suspend fun getPaymentForStudent(studentId: String, year: Int, month: Int): LessonPayment? {
        return payments.value.find { it.studentId == studentId && it.year == year && it.month == month }
    }

    override suspend fun setPaymentStatus(
        studentId: String,
        year: Int,
        month: Int,
        isPaid: Boolean,
        amount: Double
    ): Result<LessonPayment> {
        val current = getPaymentForStudent(studentId, year, month)
        val due = amount.takeIf { it > 0.0 } ?: (current?.amount ?: 0.0)
        if (!due.isFinite() || due <= 0.0) {
            return Result.failure(IllegalArgumentException("حدد قيمة الاشتراك أولاً."))
        }
        val currentPaid = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        if (currentPaid > due + 0.0001) {
            return Result.failure(IllegalArgumentException("قيمة الاشتراك أقل من المبلغ المحصل بالفعل."))
        }
        if (!isPaid) {
            if (current?.isPaid == true || currentPaid > 0.0001) {
                return Result.failure(IllegalStateException("لا يمكن إلغاء تحصيل مسجل."))
            }
            return updateMonthlyDue(studentId, year, month, due)
        }

        // Persist a changed monthly due before collecting against it. This keeps the mock
        // contract aligned with the Room/Outbox repository and prevents stale-balance rejection.
        val dueResult = if (current == null || kotlin.math.abs(current.amount - due) > 0.0001) {
            updateMonthlyDue(studentId, year, month, due)
        } else {
            Result.success(current)
        }
        val duePayment = dueResult.getOrElse { return Result.failure(it) }
        val paidBefore = duePayment.paidAmount
        val remaining = (duePayment.amount - paidBefore).coerceAtLeast(0.0)
        if (remaining <= 0.0001) return Result.success(duePayment)
        return recordPayment(
            studentId = studentId,
            year = year,
            month = month,
            dueAmount = duePayment.amount,
            amount = remaining,
            paymentMethod = "cash",
            note = "تحصيل من شاشة بيانات الطالب"
        ).map { it.payment }
    }

    override suspend fun togglePaymentStatus(
        studentId: String,
        year: Int,
        month: Int,
        amount: Double
    ): Result<LessonPayment> {
        val current = getPaymentForStudent(studentId, year, month)
        if (current?.isPaid == true) {
            return Result.failure(IllegalStateException("لا يمكن إلغاء دفعة مسجلة."))
        }
        val due = amount.takeIf { it > 0.0 } ?: (current?.amount ?: 0.0)
        return setPaymentStatus(studentId, year, month, true, due)
    }

}
