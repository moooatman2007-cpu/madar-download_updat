package com.example.data.repository

import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.UUID

class MockPaymentRepository(
    initialPayments: List<LessonPayment> = emptyList()
) : PaymentRepository {

    private val payments = MutableStateFlow(initialPayments)
    private val transactions = MutableStateFlow<List<PaymentTransaction>>(emptyList())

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

    override suspend fun updateMonthlyDue(studentId: String, year: Int, month: Int, dueAmount: Double): Result<LessonPayment> {
        if (dueAmount < 0.0) return Result.failure(IllegalArgumentException("قيمة الاشتراك لا يمكن أن تكون سالبة."))
        val current = getPaymentForStudent(studentId, year, month)
        val paid = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        if (paid > dueAmount + 0.0001) return Result.failure(IllegalArgumentException("قيمة الاشتراك أقل من المبلغ المحصل بالفعل."))
        val updated = (current ?: LessonPayment(studentId = studentId, teacherId = "mock-teacher-id", year = year, month = month))
            .copy(amount = dueAmount, paidAmount = paid, isPaid = dueAmount > 0 && paid >= dueAmount - 0.0001, updatedAt = System.currentTimeMillis())
        payments.update { list -> list.filterNot { it.studentId == studentId && it.year == year && it.month == month } + updated }
        return Result.success(updated)
    }

    override suspend fun recordPayment(
        studentId: String, year: Int, month: Int, dueAmount: Double, amount: Double,
        paymentMethod: String, note: String?
    ): Result<PaymentRecordResult> {
        val current = getPaymentForStudent(studentId, year, month)
        val due = current?.amount?.takeIf { it > 0.0 } ?: dueAmount
        val paidBefore = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        val remaining = (due - paidBefore).coerceAtLeast(0.0)
        if (due <= 0.0 || amount <= 0.0 || amount > remaining + 0.0001 || paymentMethod !in setOf("cash", "bank_transfer", "mobile_wallet", "other")) {
            return Result.failure(IllegalArgumentException("مبلغ الدفعة أو طريقة الدفع غير صحيحة."))
        }
        val now = java.time.OffsetDateTime.now().toString()
        val id = UUID.randomUUID().toString()
        val transaction = PaymentTransaction(id, "mock-teacher-id", studentId, current?.paymentId, year, month, amount, paymentMethod, note, id, now)
        val updated = (current ?: LessonPayment(paymentId = UUID.randomUUID().toString(), studentId = studentId, teacherId = "mock-teacher-id", year = year, month = month, amount = due))
            .copy(amount = due, paidAmount = paidBefore + amount, isPaid = paidBefore + amount >= due - 0.0001, paidAt = if (paidBefore + amount >= due - 0.0001) now else null, updatedAt = System.currentTimeMillis())
        payments.update { list -> list.filterNot { it.studentId == studentId && it.year == year && it.month == month } + updated }
        transactions.update { it + transaction }
        return Result.success(PaymentRecordResult(updated, transaction))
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
        var updatedPayment: LessonPayment? = null
        payments.update { currentList ->
            val existingIndex = currentList.indexOfFirst {
                it.studentId == studentId && it.year == year && it.month == month
            }
            val mutableList = currentList.toMutableList()
            if (existingIndex >= 0) {
                val old = mutableList[existingIndex]
                val updated = old.copy(
                    isPaid = isPaid,
                    amount = if (amount > 0) amount else old.amount,
                    paidAt = if (isPaid) java.time.OffsetDateTime.now().toString() else null,
                    updatedAt = System.currentTimeMillis()
                )
                mutableList[existingIndex] = updated
                updatedPayment = updated
            } else {
                val newPayment = LessonPayment(
                    paymentId = UUID.randomUUID().toString(),
                    studentId = studentId,
                    teacherId = "mock-teacher-id",
                    year = year,
                    month = month,
                    amount = amount,
                    isPaid = isPaid,
                    paidAt = if (isPaid) java.time.OffsetDateTime.now().toString() else null,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
                mutableList.add(newPayment)
                updatedPayment = newPayment
            }
            mutableList
        }
        return Result.success(updatedPayment!!)
    }

    override suspend fun togglePaymentStatus(
        studentId: String,
        year: Int,
        month: Int,
        amount: Double
    ): Result<LessonPayment> {
        val existing = getPaymentForStudent(studentId, year, month)
        val newStatus = !(existing?.isPaid ?: false)
        return setPaymentStatus(studentId, year, month, newStatus, amount)
    }
}
