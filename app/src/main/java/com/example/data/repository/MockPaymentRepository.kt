package com.example.data.repository

import com.example.core.model.ApplyGradeFeeResult
import com.example.core.model.EnsureDuesResult
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class MockPaymentRepository(
    initialPayments: List<LessonPayment> = emptyList(),
    initialGradeFees: List<GradeMonthlyFee> = emptyList(),
    private val studentRepository: StudentRepository? = null,
    private val teacherIdProvider: () -> String = {
        AccountSessionManager.getActiveTeacherId()?.takeIf { it.isNotBlank() }
            ?: SupabaseClientProvider.mockTeacherId?.takeIf { it.isNotBlank() }
            ?: "mock-teacher-id"
    }
) : PaymentRepository {

    private val payments = MutableStateFlow(initialPayments)
    private val transactions = MutableStateFlow<List<PaymentTransaction>>(emptyList())
    private val gradeFees = MutableStateFlow(initialGradeFees)
    private val mutationMutex = Mutex()

    private fun currentTeacherId(): String = teacherIdProvider()

    override fun getMonthlyPayments(year: Int, month: Int): Flow<List<LessonPayment>> {
        return payments.asStateFlow().map { list ->
            val tId = currentTeacherId()
            list.filter {
                it.year == year && it.month == month &&
                    (it.teacherId.isBlank() || it.teacherId == tId || tId == "mock-teacher-id")
            }
        }
    }

    override suspend fun getMonthlyPaymentsList(year: Int, month: Int): List<LessonPayment> {
        val tId = currentTeacherId()
        return payments.value.filter {
            it.year == year && it.month == month &&
                (it.teacherId.isBlank() || it.teacherId == tId || tId == "mock-teacher-id")
        }
    }

    override fun observeAllPaymentsForTeacher(): Flow<List<LessonPayment>> {
        return payments.asStateFlow().map { list ->
            val tId = currentTeacherId()
            list.filter { it.teacherId.isBlank() || it.teacherId == tId || tId == "mock-teacher-id" }
        }
    }

    override fun observeGradeMonthlyFees(): Flow<List<GradeMonthlyFee>> {
        return gradeFees.asStateFlow().map { list ->
            val tId = currentTeacherId()
            list.filter { it.teacherId == tId }
        }
    }

    override suspend fun fetchGradeMonthlyFeesResult(): Result<List<GradeMonthlyFee>> {
        val tId = currentTeacherId()
        return Result.success(gradeFees.value.filter { it.teacherId == tId })
    }

    private fun saveGradeMonthlyFeeLocked(gradeId: String, monthlyFee: Double): Result<GradeMonthlyFee> {
        if (gradeId.isBlank()) {
            return Result.failure(IllegalArgumentException("يرجى اختيار الصف الدراسي."))
        }
        if (!monthlyFee.isFinite() || monthlyFee < 0.0 || monthlyFee > 9_999_999_999.99) {
            return Result.failure(IllegalArgumentException("قيمة الاشتراك غير صالحة."))
        }
        val tId = currentTeacherId()
        val now = System.currentTimeMillis()
        val existing = gradeFees.value.firstOrNull { it.teacherId == tId && it.gradeId == gradeId }
        val saved = GradeMonthlyFee(
            teacherId = tId,
            gradeId = gradeId,
            organizationId = existing?.organizationId,
            monthlyFee = monthlyFee,
            syncStatus = GradeMonthlyFeeSyncStatus.SYNCED,
            lastError = null,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        gradeFees.update { list ->
            list.filterNot { it.teacherId == tId && it.gradeId == gradeId } + saved
        }
        return Result.success(saved)
    }

    override suspend fun saveGradeMonthlyFee(gradeId: String, monthlyFee: Double): Result<GradeMonthlyFee> =
        mutationMutex.withLock {
            saveGradeMonthlyFeeLocked(gradeId, monthlyFee)
        }

    override suspend fun retryGradeMonthlyFeeSync(gradeId: String): Result<GradeMonthlyFee> {
        val tId = currentTeacherId()
        val existing = gradeFees.value.firstOrNull { it.teacherId == tId && it.gradeId == gradeId }
            ?: return Result.failure(IllegalStateException("لا توجد قيمة محفوظة لهذا الصف."))
        return saveGradeMonthlyFee(gradeId, existing.monthlyFee)
    }

    override suspend fun applyGradeMonthlyFeeToPeriod(
        gradeId: String,
        year: Int,
        month: Int,
        monthlyFee: Double
    ): Result<ApplyGradeFeeResult> = mutationMutex.withLock {
        if (gradeId.isBlank()) {
            return@withLock Result.failure(IllegalArgumentException("يرجى اختيار الصف الدراسي."))
        }
        if (!monthlyFee.isFinite() || monthlyFee < 0.0 || monthlyFee > 9_999_999_999.99) {
            return@withLock Result.failure(IllegalArgumentException("قيمة الاشتراك غير صالحة."))
        }

        val tId = currentTeacherId()
        val students = studentRepository?.getStudents()?.first().orEmpty()
            .filter { it.gradeId == gradeId && it.deletedAt == null && (it.teacherId.isNullOrBlank() || it.teacherId == tId || tId == "mock-teacher-id") }

        val currentPayments = payments.value.filter { it.year == year && it.month == month && (it.teacherId.isBlank() || it.teacherId == tId || tId == "mock-teacher-id") }
        val paymentMap = currentPayments.associateBy { it.studentId }
        for (st in students) {
            val p = paymentMap[st.studentId]
            val paid = p?.paidAmount ?: if (p?.isPaid == true) p.amount else 0.0
            if (paid > monthlyFee + 0.0001) {
                return@withLock Result.failure(IllegalArgumentException("لا يمكن جعل اشتراك الصف أقل من مبلغ تم تحصيله بالفعل من الطالب ${st.fullName}."))
            }
        }

        val feeResult = saveGradeMonthlyFeeLocked(gradeId, monthlyFee)
        if (feeResult.isFailure) return@withLock Result.failure(feeResult.exceptionOrNull()!!)

        var created = 0
        var updated = 0
        var retained = 0
        val now = System.currentTimeMillis()
        val updatedPayments = mutableListOf<LessonPayment>()

        for (st in students) {
            val existing = paymentMap[st.studentId]
            if (existing == null) {
                if (monthlyFee > 0.0) {
                    updatedPayments += LessonPayment(
                        paymentId = UUID.randomUUID().toString(),
                        studentId = st.studentId,
                        teacherId = tId,
                        year = year,
                        month = month,
                        amount = monthlyFee,
                        paidAmount = 0.0,
                        isPaid = false,
                        createdAt = now,
                        updatedAt = now
                    )
                    created++
                }
            } else {
                val paid = existing.paidAmount ?: if (existing.isPaid) existing.amount else 0.0
                val isPaid = paid >= monthlyFee - 0.0001 && monthlyFee > 0.0
                val changed = kotlin.math.abs(existing.amount - monthlyFee) > 0.0001 || existing.isPaid != isPaid
                updatedPayments += existing.copy(
                    amount = monthlyFee,
                    paidAmount = paid,
                    isPaid = isPaid,
                    paidAt = if (isPaid) existing.paidAt else null,
                    updatedAt = now
                )
                if (changed) updated++ else retained++
            }
        }

        payments.update { list ->
            val untouched = list.filterNot { p -> p.year == year && p.month == month && students.any { it.studentId == p.studentId } }
            untouched + updatedPayments
        }

        Result.success(ApplyGradeFeeResult(year, month, created, updated, retained, true))
    }

    override suspend fun ensureMonthlyDues(year: Int, month: Int): Result<EnsureDuesResult> =
        mutationMutex.withLock {
            val tId = currentTeacherId()
            val feeMap = gradeFees.value
                .filter { it.teacherId == tId && it.monthlyFee > 0.0 }
                .associateBy { it.gradeId }
            if (feeMap.isEmpty() || studentRepository == null) {
                return@withLock Result.success(EnsureDuesResult(year = year, month = month, createdCount = 0, isSyncedFromCloud = true))
            }
            val activeStudents = studentRepository.getStudents().first()
                .filter {
                    it.deletedAt == null &&
                        (it.teacherId.isNullOrBlank() || it.teacherId == tId || tId == "mock-teacher-id")
                }
            var created = 0
            val existingKeys = payments.value
                .filter { it.year == year && it.month == month && (it.teacherId.isBlank() || it.teacherId == tId || tId == "mock-teacher-id") }
                .map { it.studentId }
                .toSet()
            val toInsert = mutableListOf<LessonPayment>()
            val now = System.currentTimeMillis()
            for (student in activeStudents) {
                if (student.studentId in existingKeys) continue
                val gradeFee = feeMap[student.gradeId]?.monthlyFee ?: continue
                if (gradeFee <= 0.0) continue
                toInsert += LessonPayment(
                    paymentId = UUID.randomUUID().toString(),
                    studentId = student.studentId,
                    teacherId = tId,
                    year = year,
                    month = month,
                    amount = gradeFee,
                    paidAmount = 0.0,
                    isPaid = false,
                    paidAt = null,
                    createdAt = now,
                    updatedAt = now
                )
                created++
            }
            if (toInsert.isNotEmpty()) {
                payments.update { it + toInsert }
            }
            Result.success(EnsureDuesResult(year = year, month = month, createdCount = created, isSyncedFromCloud = true))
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
        val due = dueAmount
        val paidBefore = current?.paidAmount ?: if (current?.isPaid == true) current.amount else 0.0
        val remaining = (due - paidBefore).coerceAtLeast(0.0)
        if (!due.isFinite() || !amount.isFinite() || due <= 0.0 || due > 9_999_999_999.99 ||
            amount <= 0.0 || amount > 9_999_999_999.99 || (note?.length ?: 0) > 500 ||
            paidBefore > due + 0.0001 || amount > remaining + 0.0001 ||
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
        val remaining = (due - currentPaid).coerceAtLeast(0.0)
        if (remaining <= 0.0001) {
            return Result.success(current ?: return Result.failure(IllegalStateException("تعذر قراءة سجل التحصيل.")))
        }
        // The transaction carries the new due amount, keeping one atomic Outbox operation.
        return recordPayment(
            studentId = studentId,
            year = year,
            month = month,
            dueAmount = due,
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
