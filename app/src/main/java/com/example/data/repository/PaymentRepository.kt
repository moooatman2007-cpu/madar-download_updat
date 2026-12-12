package com.example.data.repository

import com.example.core.model.ApplyGradeFeeResult
import com.example.core.model.EnsureDuesResult
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface PaymentRepository {
    fun getMonthlyPayments(year: Int, month: Int): Flow<List<LessonPayment>>
    suspend fun getMonthlyPaymentsList(year: Int, month: Int): List<LessonPayment>
    suspend fun fetchMonthlyPaymentsResult(year: Int, month: Int): Result<List<LessonPayment>> =
        runCatching { getMonthlyPaymentsList(year, month) }

    fun observeAllPaymentsForTeacher(): Flow<List<LessonPayment>> = flowOf(emptyList())

    fun observeGradeMonthlyFees(): Flow<List<GradeMonthlyFee>> = flowOf(emptyList())
    suspend fun fetchGradeMonthlyFeesResult(): Result<List<GradeMonthlyFee>> = Result.success(emptyList())
    suspend fun saveGradeMonthlyFee(gradeId: String, monthlyFee: Double): Result<GradeMonthlyFee> =
        Result.failure(UnsupportedOperationException("إعداد اشتراكات الصفوف غير مدعوم في هذا المستودع."))
    suspend fun retryGradeMonthlyFeeSync(gradeId: String): Result<GradeMonthlyFee> =
        Result.failure(UnsupportedOperationException("إعادة مزامنة اشتراك الصف غير مدعومة في هذا المستودع."))
    suspend fun applyGradeMonthlyFeeToPeriod(
        gradeId: String,
        year: Int,
        month: Int,
        monthlyFee: Double
    ): Result<ApplyGradeFeeResult> =
        Result.failure(UnsupportedOperationException("تطبيق اشتراك الصف غير مدعوم في هذا المستودع."))
    suspend fun ensureMonthlyDues(year: Int, month: Int): Result<EnsureDuesResult> =
        Result.success(EnsureDuesResult(year = year, month = month, createdCount = 0, isSyncedFromCloud = true))

    fun observePaymentsByStudent(studentId: String): Flow<List<LessonPayment>> = flowOf(emptyList())
    suspend fun getPaymentsForStudentHistory(studentId: String): List<LessonPayment> = emptyList()
    suspend fun fetchPaymentsForStudentHistoryResult(studentId: String): Result<List<LessonPayment>> =
        runCatching { getPaymentsForStudentHistory(studentId) }

    fun observeTransactionsByMonth(year: Int, month: Int): Flow<List<PaymentTransaction>> = flowOf(emptyList())
    suspend fun fetchTransactionsByMonth(year: Int, month: Int): Result<List<PaymentTransaction>> = Result.success(emptyList())
    fun observeTransactionsByStudent(studentId: String): Flow<List<PaymentTransaction>> = flowOf(emptyList())

    suspend fun getPaymentForStudent(studentId: String, year: Int, month: Int): LessonPayment?
    suspend fun fetchPaymentForStudentResult(studentId: String, year: Int, month: Int): Result<LessonPayment?> =
        runCatching { getPaymentForStudent(studentId, year, month) }

    suspend fun updateMonthlyDue(studentId: String, year: Int, month: Int, dueAmount: Double): Result<LessonPayment> =
        Result.failure(UnsupportedOperationException("تعديل قيمة الاشتراك غير مدعوم."))

    suspend fun recordPayment(
        studentId: String,
        year: Int,
        month: Int,
        dueAmount: Double,
        amount: Double,
        paymentMethod: String,
        note: String? = null
    ): Result<PaymentRecordResult> = Result.failure(UnsupportedOperationException("سجل الدفعات غير مدعوم في هذا المستودع."))

    suspend fun setPaymentStatus(studentId: String, year: Int, month: Int, isPaid: Boolean, amount: Double = 0.0): Result<LessonPayment>
    suspend fun togglePaymentStatus(studentId: String, year: Int, month: Int, amount: Double = 0.0): Result<LessonPayment>
}

