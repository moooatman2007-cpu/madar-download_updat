package com.example.ui.payments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.PaymentTransaction
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth

data class PaymentCollectionRow(
    val student: Student,
    val gradeName: String,
    val groupName: String,
    val groupId: String?,
    val dueAmount: Double,
    val paidAmount: Double,
    val remainingAmount: Double
)

data class PaymentManagementUiState(
    val period: YearMonth = YearMonth.now(),
    val students: List<Student> = emptyList(),
    val grades: List<Grade> = emptyList(),
    val groups: List<Group> = emptyList(),
    val rows: List<PaymentCollectionRow> = emptyList(),
    val transactions: List<PaymentTransaction> = emptyList(),
    val defaultMonthlyFee: Double = 0.0,
    val selectedGradeId: String? = null,
    val selectedGroupId: String? = null,
    val showOverdueOnly: Boolean = false,
    val isLoading: Boolean = true,
    val isProcessing: Boolean = false,
    val processingGroupId: String? = null,
    val message: String? = null,
    val error: String? = null
) {
    val totalDue: Double get() = rows.sumOf { it.dueAmount }
    val totalCollected: Double get() = rows.sumOf { it.paidAmount }
    val totalRemaining: Double get() = rows.sumOf { it.remainingAmount }
    val overdueCount: Int get() = rows.count { it.remainingAmount > 0.0001 && it.dueAmount > 0.0 }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PaymentManagementViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository,
    private val settingsRepository: SettingsRepository = RepositoryProvider.settingsRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PaymentManagementUiState())
    val uiState: StateFlow<PaymentManagementUiState> = _uiState.asStateFlow()
    private val _period = MutableStateFlow(YearMonth.now())
    private var activeTeacherId: String? = null

    init {
        viewModelScope.launch {
            settingsRepository.getDefaultMonthlyFee().collect { fee ->
                _uiState.update { state ->
                    val safeFee = fee.coerceAtLeast(0.0)
                    state.copy(
                        defaultMonthlyFee = safeFee,
                        rows = state.rows.map { row ->
                            if (row.dueAmount <= 0.0 && row.paidAmount <= 0.0) {
                                row.copy(dueAmount = safeFee, remainingAmount = safeFee)
                            } else row
                        }
                    )
                }
            }
        }
        viewModelScope.launch {
            val teacher = runCatching { teacherRepository.fetchCurrentTeacher() }.getOrNull()
            activeTeacherId = teacher?.id?.takeIf { it.isNotBlank() }
                ?: SupabaseClientProvider.mockTeacherId?.takeIf { it.isNotBlank() }

            studentRepository.refreshStudents()
            gradeRepository.refreshGrades()
            activeTeacherId?.let { groupRepository.refreshGroups(it) }
            val groupsFlow = activeTeacherId?.let { groupId -> groupRepository.observeGroups(groupId) } ?: flowOf(emptyList())

            _period.flatMapLatest { period ->
                combine(
                    studentRepository.getStudents(),
                    gradeRepository.getGrades(),
                    groupsFlow,
                    paymentRepository.getMonthlyPayments(period.year, period.monthValue),
                    paymentRepository.observeTransactionsByMonth(period.year, period.monthValue)
                ) { students, grades, groups, payments, transactions ->
                    val activeStudents = students.filter { it.deletedAt == null }
                    val paymentMap = payments.associateBy { it.studentId }
                    val gradeMap = grades.associateBy { it.id }
                    val groupMap = groups.associateBy { it.id }
                    val fallbackFee = _uiState.value.defaultMonthlyFee
                    val rows = activeStudents.map { student ->
                        val payment = paymentMap[student.studentId]
                        val due = payment?.amount?.takeIf { it > 0.0 } ?: fallbackFee
                        val paid = payment?.paidAmount ?: if (payment?.isPaid == true) payment.amount else 0.0
                        PaymentCollectionRow(
                            student = student,
                            gradeName = gradeMap[student.gradeId]?.name ?: "صف غير محدد",
                            groupName = student.groupId?.let { groupMap[it]?.name } ?: "بدون مجموعة",
                            groupId = student.groupId,
                            dueAmount = due,
                            paidAmount = paid.coerceAtLeast(0.0),
                            remainingAmount = (due - paid).coerceAtLeast(0.0)
                        )
                    }.sortedWith(compareByDescending<PaymentCollectionRow> { it.remainingAmount }.thenBy { it.student.fullName })
                    PaymentManagementSnapshot(activeStudents, grades, groups, rows, transactions)
                }
            }.collect { snapshot ->
                _uiState.update { state ->
                    state.copy(
                        period = _period.value,
                        students = snapshot.students,
                        grades = snapshot.grades,
                        groups = snapshot.groups,
                        rows = snapshot.rows,
                        transactions = snapshot.transactions,
                        isLoading = false,
                        error = null
                    )
                }
            }
        }
    }

    private data class PaymentManagementSnapshot(
        val students: List<Student>,
        val grades: List<Grade>,
        val groups: List<Group>,
        val rows: List<PaymentCollectionRow>,
        val transactions: List<PaymentTransaction>
    )

    fun previousMonth() = moveMonth(-1)
    fun nextMonth() = moveMonth(1)

    private fun moveMonth(delta: Long) {
        val next = _period.value.plusMonths(delta)
        _period.value = next
        _uiState.update { it.copy(period = next, isLoading = true, message = null, error = null) }
    }

    fun selectGrade(gradeId: String?) {
        _uiState.update { it.copy(selectedGradeId = gradeId) }
    }

    fun selectGroup(groupId: String?) {
        _uiState.update { it.copy(selectedGroupId = groupId) }
    }

    fun toggleOverdueOnly() {
        _uiState.update { it.copy(showOverdueOnly = !it.showOverdueOnly) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, error = null) }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val studentsResult = studentRepository.refreshStudents()
            gradeRepository.refreshGrades()
            activeTeacherId?.let { groupRepository.refreshGroups(it) }
            val period = _period.value
            val paymentResult = paymentRepository.fetchMonthlyPaymentsResult(period.year, period.monthValue)
            val transactionResult = paymentRepository.fetchTransactionsByMonth(period.year, period.monthValue)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = if (studentsResult.isFailure || paymentResult.isFailure || transactionResult.isFailure)
                        "بعض البيانات لم تتحدث من الخادم؛ يتم عرض آخر بيانات محفوظة محليًا." else null
                )
            }
        }
    }

    fun updateMonthlyDue(row: PaymentCollectionRow, amount: Double) {
        if (_uiState.value.isProcessing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, message = null, error = null) }
            val period = _period.value
            val result = paymentRepository.updateMonthlyDue(row.student.studentId, period.year, period.monthValue, amount)
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    message = result.fold({ "تم تحديث قيمة الاشتراك للطالب ${row.student.fullName}." }, { null }),
                    error = result.exceptionOrNull()?.localizedMessage
                )
            }
        }
    }

    fun recordPayment(row: PaymentCollectionRow, amount: Double, method: String, note: String?) {
        if (_uiState.value.isProcessing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, message = null, error = null) }
            val period = _period.value
            val result = paymentRepository.recordPayment(
                studentId = row.student.studentId,
                year = period.year,
                month = period.monthValue,
                dueAmount = row.dueAmount,
                amount = amount,
                paymentMethod = method,
                note = note
            )
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    message = result.fold(
                        { "تم تسجيل دفعة ${money(amount)} للطالب ${row.student.fullName}." },
                        { null }
                    ),
                    error = result.exceptionOrNull()?.localizedMessage
                )
            }
        }
    }

    fun collectGroup(groupId: String?) {
        if (_uiState.value.processingGroupId != null) return
        val snapshot = _uiState.value
        val targets = snapshot.rows.filter { it.groupId == groupId && it.remainingAmount > 0.0001 }
        if (targets.isEmpty()) {
            _uiState.update { it.copy(message = "كل طلاب المجموعة مسددون بالفعل.", error = null) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(processingGroupId = groupId ?: "__ungrouped__", message = null, error = null) }
            val period = _period.value
            var successCount = 0
            var failedCount = 0
            var totalCollected = 0.0
            targets.forEach { row ->
                val result = paymentRepository.recordPayment(
                    studentId = row.student.studentId,
                    year = period.year,
                    month = period.monthValue,
                    dueAmount = row.dueAmount,
                    amount = row.remainingAmount,
                    paymentMethod = "cash",
                    note = "تحصيل جماعي للمجموعة"
                )
                if (result.isSuccess) {
                    successCount++
                    totalCollected += row.remainingAmount
                } else {
                    failedCount++
                }
            }
            val skippedPaid = snapshot.rows.count { it.groupId == groupId && it.remainingAmount <= 0.0001 }
            _uiState.update {
                it.copy(
                    processingGroupId = null,
                    message = "تم تحصيل ${money(totalCollected)} من $successCount طالب. تم استثناء $skippedPaid مسدد بالكامل.",
                    error = if (failedCount > 0) "تعذر تسجيل دفعات $failedCount طالب؛ راجع حالتهم وحاول مرة أخرى." else null
                )
            }
        }
    }

    private fun money(value: Double): String = "%.2f".format(java.util.Locale.US, value)
}
