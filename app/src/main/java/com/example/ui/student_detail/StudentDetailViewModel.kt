package com.example.ui.student_detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.BatchSyncStatus
import com.example.core.model.AttendanceSummary
import com.example.core.model.Exam
import com.example.core.model.ExamSummary
import com.example.core.model.Grade
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.Recitation
import com.example.core.model.RecitationSummary
import com.example.core.model.Student
import com.example.core.model.StudentMonthlyPerformance
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.ExamRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.HomeworkRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.MonthlyReportRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RecitationRepository
import com.example.data.repository.RepositoryProvider
import com.example.core.model.NotificationEvent
import com.example.data.repository.NotificationEventCreationResult
import com.example.data.repository.NotificationEventRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudentRepository
import io.github.jan.supabase.auth.auth
import com.example.util.DateUtils
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import android.content.Context
import java.time.YearMonth
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class StudentDetailTab(val titleAr: String) {
    OVERVIEW("نظرة عامة"),
    ATTENDANCE("الحضور"),
    RECITATIONS("التسميعات"),
    EXAMS("الامتحانات"),
    PAYMENTS("الدفع الشهري"),
    HOMEWORK("الواجبات"),
    MONTHLY_REPORT("التقرير الشهري"),
    YEAR_PROGRESS("تطور السنة")
}

data class StudentDetailUiState(
    val isLoading: Boolean = true,
    val student: Student? = null,
    val grade: Grade? = null,
    val group: com.example.core.model.Group? = null,
    val availableGroups: List<com.example.core.model.Group> = emptyList(),
    val formattedCreatedAt: String = "",
    val selectedTab: StudentDetailTab = StudentDetailTab.OVERVIEW,
    
    // Month/Year navigation for Attendance & Reports & Payments
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val monthNameAr: String = "",

    // Payment State
    val monthlyPayment: LessonPayment? = null,
    val isPaymentPaid: Boolean = false,
    val isTogglingPayment: Boolean = false,
    val defaultMonthlyFee: Double = 0.0,
    val studentPaymentHistory: List<LessonPayment> = emptyList(),
    val selectedPaymentYearFilter: Int? = null,

    // Attendance State
    val attendances: List<Attendance> = emptyList(),
    val attendanceSummary: AttendanceSummary = AttendanceSummary(),
    val showAttendanceDialog: Boolean = false,
    val attendanceToEdit: Attendance? = null,
    val attendanceToDelete: Attendance? = null,

    // Recitations State
    val recitations: List<Recitation> = emptyList(),
    val recitationSummary: RecitationSummary = RecitationSummary(),
    val showRecitationDialog: Boolean = false,
    val recitationToEdit: Recitation? = null,
    val recitationToDelete: Recitation? = null,
    val pendingRecitations: List<com.example.core.model.PendingRecitationNotificationDto> = emptyList(),
    val isLoadingPendingRecitations: Boolean = false,
    val pendingRecitationsError: String? = null,
    val approvingRecitationIds: Set<String> = emptySet(),
    val failedWorkerRecitationIds: Set<String> = emptySet(),

    // Exams State
    val exams: List<Exam> = emptyList(),
    val examSummary: ExamSummary = ExamSummary(),
    val showExamDialog: Boolean = false,
    val examToEdit: Exam? = null,
    val examToDelete: Exam? = null,

    // Homework State
    val homeworks: List<Homework> = emptyList(),
    val showHomeworkDialog: Boolean = false,
    val homeworkToEdit: Homework? = null,
    val homeworkToDelete: Homework? = null,

    // Overview / Global State
    val globalAttendances: List<Attendance> = emptyList(),
    val globalRecitations: List<Recitation> = emptyList(),
    val globalExams: List<Exam> = emptyList(),
    val globalHomeworks: List<Homework> = emptyList(),
    val globalAttendanceSummary: AttendanceSummary = AttendanceSummary(),
    
    // Monthly Report State
    val studentMonthlyPerformance: StudentMonthlyPerformance? = null,
    val teacherMonthlyNote: String = "",
    val isSavingReportNote: Boolean = false,

    // Full student record
    val allMonthlyReports: List<com.example.core.model.MonthlyReport> = emptyList(),
    val isRefreshingHistory: Boolean = false,
    val isHistoryIncomplete: Boolean = false,

    // Delete Student
    val showDeleteBottomSheet: Boolean = false,
    val error: String? = null,
    val isOfflineError: Boolean = false,
    val isSaving: Boolean = false
)

sealed class StudentDetailEvent {
    data object StudentDeleted : StudentDetailEvent()
    data class ShowMessage(val message: String) : StudentDetailEvent()
}

class StudentDetailViewModel(
    savedStateHandle: SavedStateHandle? = null,
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val attendanceRepository: AttendanceRepository = RepositoryProvider.attendanceRepository,
    private val recitationRepository: RecitationRepository = RepositoryProvider.recitationRepository,
    private val examRepository: ExamRepository = RepositoryProvider.examRepository,
    private val monthlyReportRepository: MonthlyReportRepository = RepositoryProvider.monthlyReportRepository,
    private val homeworkRepository: HomeworkRepository = RepositoryProvider.homeworkRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val notificationEventRepository: NotificationEventRepository = RepositoryProvider.notificationEventRepository,
    private val settingsRepository: SettingsRepository = RepositoryProvider.settingsRepository
) : ViewModel() {

    private val studentIdArg: String? = savedStateHandle?.get<String>("studentId")

    private val _uiState = MutableStateFlow(StudentDetailUiState())
    val uiState: StateFlow<StudentDetailUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<StudentDetailEvent>()
    val events: SharedFlow<StudentDetailEvent> = _events.asSharedFlow()

    private var loadStudentJob: Job? = null
    private var refreshJob: Job? = null
    private var globalDataJob: Job? = null
    private var paymentHistoryJob: Job? = null
    private var settingsJob: Job? = null

    init {
        updateMonthName()
        studentIdArg?.let { loadStudent(it) }
    }

    private fun getArabicMonthName(month: Int): String {
        return when (month) {
            1 -> "يناير"
            2 -> "فبراير"
            3 -> "مارس"
            4 -> "أبريل"
            5 -> "مايو"
            6 -> "يونيو"
            7 -> "يوليو"
            8 -> "أغسطس"
            9 -> "سبتمبر"
            10 -> "أكتوبر"
            11 -> "نوفمبر"
            12 -> "ديسمبر"
            else -> "الشهر $month"
        }
    }

    private fun updateMonthName() {
        val monthStr = getArabicMonthName(_uiState.value.selectedMonth)
        _uiState.update { it.copy(monthNameAr = "$monthStr ${_uiState.value.selectedYear}") }
    }

    fun selectTab(tab: StudentDetailTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == StudentDetailTab.RECITATIONS) {
            loadPendingRecitations()
        }
    }

    fun navigateMonth(delta: Int) {
        val currentMonth = _uiState.value.selectedMonth
        val currentYear = _uiState.value.selectedYear

        var newMonth = currentMonth + delta
        var newYear = currentYear

        if (newMonth > 12) {
            newMonth = 1
            newYear += 1
        } else if (newMonth < 1) {
            newMonth = 12
            newYear -= 1
        }

        _uiState.update {
            it.copy(
                selectedMonth = newMonth,
                selectedYear = newYear
            )
        }
        updateMonthName()
        refreshCurrentTabData()
    }

    fun setMonthYear(month: Int, year: Int) {
        _uiState.update {
            it.copy(
                selectedMonth = month.coerceIn(1, 12),
                selectedYear = year
            )
        }
        updateMonthName()
        refreshCurrentTabData()
    }

    fun loadStudent(studentId: String) {
        loadStudentJob?.cancel()
        refreshJob?.cancel()
        loadStudentJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, isOfflineError = false) }
            val studentResult = studentRepository.fetchStudentById(studentId)
            if (studentResult.isFailure) {
                val err = studentResult.exceptionOrNull()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isOfflineError = err?.isOfflineOrNetworkError() == true,
                        error = err?.toArabicErrorMessage() ?: "تعذر تحميل بيانات الطالب من السيرفر."
                    )
                }
                return@launch
            }
            val student = studentResult.getOrNull()
            if (student != null) {
                val grade = gradeRepository.getGradeById(student.gradeId)
                val teacherId = student.teacherId ?: ""
                if (teacherId.isNotBlank()) {
                    groupRepository.refreshGroups(teacherId)
                }
                val group = student.groupId?.let { groupId ->
                    try {
                        groupRepository.fetchGroupById(teacherId, groupId).getOrNull()
                            ?: groupRepository.getGroupById(teacherId, groupId)
                    } catch (_: Exception) {
                        null
                    }
                }
                
                // Fetch available groups
                val availableGroups = try {
                    groupRepository.observeGroupsByGrade(teacherId, student.gradeId).first()
                } catch (_: Exception) {
                    emptyList()
                }

                val dateFormat = SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("ar"))
                val formattedDate = dateFormat.format(Date(student.createdAt))

                _uiState.update {
                    it.copy(
                        student = student,
                        grade = grade,
                        group = group,
                        availableGroups = availableGroups,
                        formattedCreatedAt = formattedDate,
                        isOfflineError = false,
                        error = null
                    )
                }
                
                // The student flows below read the local cache only, so pull the full history once.
                launch { refreshFullHistory(studentId) }

                // Observe default monthly fee setting
                settingsJob?.cancel()
                settingsJob = launch {
                    settingsRepository.getDefaultMonthlyFee().collectLatest { fee ->
                        _uiState.update { it.copy(defaultMonthlyFee = fee.coerceAtLeast(0.0)) }
                    }
                }

                // Observe student's payment history (sorted newest-first)
                paymentHistoryJob?.cancel()
                paymentHistoryJob = launch {
                    paymentRepository.observePaymentsByStudent(studentId).collectLatest { history ->
                        val sortedHistory = history.sortedWith(
                            compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month }
                        )
                        _uiState.update { state ->
                            val currentMonthRecord = sortedHistory.firstOrNull {
                                it.year == state.selectedYear && it.month == state.selectedMonth
                            }
                            state.copy(
                                studentPaymentHistory = sortedHistory,
                                monthlyPayment = if (state.isTogglingPayment) state.monthlyPayment else (currentMonthRecord ?: state.monthlyPayment),
                                isPaymentPaid = if (state.isTogglingPayment) state.isPaymentPaid else (currentMonthRecord?.isPaid ?: state.isPaymentPaid)
                            )
                        }
                    }
                }

                // Load global data for overview and populate monthly slices from in-memory session state
                globalDataJob?.cancel()
                var isInitialLoad = true
                globalDataJob = launch {
                    combine(
                        attendanceRepository.getAttendanceForStudent(studentId),
                        recitationRepository.getRecitationsForStudent(studentId),
                        examRepository.getExamsForStudent(studentId),
                        homeworkRepository.getHomeworkForStudent(studentId)
                    ) { attendanceList, recitationList, examList, homeworkList ->
                        val summary = AttendanceSummary(
                            totalDays = attendanceList.size,
                            presentCount = attendanceList.count { it.status == AttendanceStatus.PRESENT },
                            absentCount = attendanceList.count { it.status == AttendanceStatus.ABSENT },
                            lateCount = attendanceList.count { it.status == AttendanceStatus.LATE },
                            excusedCount = attendanceList.count { it.status == AttendanceStatus.EXCUSED },
                            attendanceRate = if (attendanceList.isNotEmpty()) (attendanceList.count { it.status == AttendanceStatus.PRESENT }.toFloat() / attendanceList.size) * 100f else 0f
                        )
                        val sortedAtt = attendanceList.sortedByDescending { a -> a.date }
                        val sortedRec = recitationList.sortedByDescending { r -> r.date }
                        val sortedEx = examList.sortedByDescending { e -> e.date }
                        val sortedHw = homeworkList.sortedByDescending { h -> h.date }

                        StudentCombinedData(
                            sortedAtt = sortedAtt,
                            attendanceSummary = summary,
                            sortedRec = sortedRec,
                            sortedEx = sortedEx,
                            sortedHw = sortedHw
                        )
                    }.collectLatest { data ->
                        if (studentId != _uiState.value.student?.studentId) return@collectLatest

                        val allAtt = data.sortedAtt
                        val allRec = data.sortedRec
                        val allEx = data.sortedEx
                        val allHw = data.sortedHw

                        var targetYear = _uiState.value.selectedYear
                        var targetMonth = _uiState.value.selectedMonth
                        if (isInitialLoad) {
                            val allDates = (allAtt.map { it.date } + allRec.map { it.date } + allEx.map { it.date } + allHw.map { it.date }).filter { it.length >= 7 }
                            val latestDate = allDates.maxOrNull()
                            if (latestDate != null) {
                                val curPeriod = String.format(Locale.US, "%04d-%02d", targetYear, targetMonth)
                                val hasDataInCurrent = allAtt.any { it.date.startsWith(curPeriod) } ||
                                        allRec.any { it.date.startsWith(curPeriod) } ||
                                        allEx.any { it.date.startsWith(curPeriod) } ||
                                        allHw.any { it.date.startsWith(curPeriod) }
                                if (!hasDataInCurrent) {
                                    try {
                                        val parts = latestDate.split("-")
                                        if (parts.size >= 2) {
                                            targetYear = parts[0].toInt()
                                            targetMonth = parts[1].toInt().coerceIn(1, 12)
                                        }
                                    } catch (_: Exception) {}
                                }
                            }
                        }

                        _uiState.update {
                            it.copy(
                                selectedYear = targetYear,
                                selectedMonth = targetMonth,
                                globalAttendances = allAtt,
                                globalAttendanceSummary = data.attendanceSummary,
                                globalRecitations = allRec,
                                globalExams = allEx,
                                globalHomeworks = allHw
                            )
                        }
                        updateMonthName()
                        updateMonthlySlices()

                        if (isInitialLoad) {
                            _uiState.update { it.copy(isLoading = false) }
                            refreshCurrentTabData()
                            isInitialLoad = false
                        }
                    }
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isOfflineError = false,
                        error = "عذراً، لم يتم العثور على بيانات الطالب."
                    )
                }
            }
        }
    }

    private suspend fun refreshFullHistory(studentId: String) {
        _uiState.update { it.copy(isRefreshingHistory = true, isHistoryIncomplete = false) }
        coroutineScope {
            val results = listOf(
                async { attendanceRepository.refreshAttendanceForStudent(studentId).isSuccess },
                async { examRepository.refreshExamsForStudent(studentId).isSuccess },
                async { recitationRepository.refreshRecitationsForStudent(studentId).isSuccess },
                async { homeworkRepository.refreshHomeworkForStudent(studentId).isSuccess },
                async { paymentRepository.fetchPaymentsForStudentHistoryResult(studentId).isSuccess },
                async {
                    val reports = monthlyReportRepository.fetchReportsForStudentResult(studentId)
                    reports.getOrNull()?.let { list ->
                        _uiState.update { it.copy(allMonthlyReports = list) }
                    }
                    reports.isSuccess
                }
            ).awaitAll()
            _uiState.update {
                it.copy(isRefreshingHistory = false, isHistoryIncomplete = results.any { ok -> !ok })
            }
        }
    }

    private fun updateMonthlySlices() {
        val year = _uiState.value.selectedYear
        val month = _uiState.value.selectedMonth
        val globalAtt = _uiState.value.globalAttendances
        val globalRec = _uiState.value.globalRecitations
        val globalEx = _uiState.value.globalExams
        val globalHw = _uiState.value.globalHomeworks

        val dateRange = DateUtils.getMonthDateRange(year, month)
        val startDate = dateRange.startDate
        val endDate = dateRange.endDate

        val monthlyAtt = globalAtt.filter { it.date >= startDate && it.date <= endDate }
        val attSummary = AttendanceSummary(
            totalDays = monthlyAtt.size,
            presentCount = monthlyAtt.count { it.status == AttendanceStatus.PRESENT },
            absentCount = monthlyAtt.count { it.status == AttendanceStatus.ABSENT },
            lateCount = monthlyAtt.count { it.status == AttendanceStatus.LATE },
            excusedCount = monthlyAtt.count { it.status == AttendanceStatus.EXCUSED },
            attendanceRate = if (monthlyAtt.isNotEmpty()) (monthlyAtt.count { it.status == AttendanceStatus.PRESENT }.toFloat() / monthlyAtt.size) * 100f else 0f
        )

        val monthlyRec = globalRec.filter { it.date >= startDate && it.date <= endDate }
        val recSummary = if (monthlyRec.isEmpty()) {
            RecitationSummary()
        } else {
            val totalCount = monthlyRec.size
            val avgScore = monthlyRec.map { it.score }.average()
            val avgMaxScore = monthlyRec.map { it.maxScore }.average()
            val avgPct = monthlyRec.map { (it.score / it.maxScore) * 100.0 }.average().toFloat()
            RecitationSummary(
                totalCount = totalCount,
                averageScore = avgScore,
                averageMaxScore = avgMaxScore,
                averagePercentage = avgPct
            )
        }

        val monthlyEx = globalEx.filter { it.date >= startDate && it.date <= endDate }
        val exSummary = if (monthlyEx.isEmpty()) {
            ExamSummary()
        } else {
            val totalCount = monthlyEx.size
            val avgScore = monthlyEx.map { it.score }.average()
            val percentages = monthlyEx.map { (it.score / it.maxScore) * 100.0 }
            val avgPct = percentages.average().toFloat()
            val highestPct = percentages.maxOrNull()?.toFloat() ?: 0f
            val lowestPct = percentages.minOrNull()?.toFloat() ?: 0f
            ExamSummary(
                totalCount = totalCount,
                averageScore = avgScore,
                averagePercentage = avgPct,
                highestPercentage = highestPct,
                lowestPercentage = lowestPct
            )
        }

        val monthlyHw = globalHw.filter { it.date >= startDate && it.date <= endDate }

        _uiState.update { state ->
            state.copy(
                attendances = monthlyAtt,
                attendanceSummary = attSummary,
                recitations = monthlyRec,
                recitationSummary = recSummary,
                exams = monthlyEx,
                examSummary = exSummary,
                homeworks = monthlyHw
            )
        }
    }

    private fun refreshCurrentTabData() {
        val studentId = _uiState.value.student?.studentId ?: return
        val year = _uiState.value.selectedYear
        val month = _uiState.value.selectedMonth

        updateMonthlySlices()

        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            coroutineScope {
                // Load Monthly Performance & Report
                launch {
                    try {
                        val performance = monthlyReportRepository.getStudentMonthlyPerformance(studentId, year, month)
                        _uiState.update {
                            it.copy(
                                studentMonthlyPerformance = performance,
                                teacherMonthlyNote = performance?.teacherNote ?: ""
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }

                // Load Monthly Payment & refresh history
                launch {
                    try {
                        val paymentResult = paymentRepository.fetchPaymentForStudentResult(studentId, year, month)
                        val historyResult = paymentRepository.fetchPaymentsForStudentHistoryResult(studentId)
                        val payment = paymentResult.getOrNull()
                        val history = historyResult.getOrNull()
                        _uiState.update { state ->
                            val mergedHistory = if (!history.isNullOrEmpty()) history else state.studentPaymentHistory
                            state.copy(
                                monthlyPayment = if (paymentResult.isSuccess) payment else state.monthlyPayment,
                                isPaymentPaid = if (paymentResult.isSuccess) (payment?.isPaid ?: false) else state.isPaymentPaid,
                                studentPaymentHistory = mergedHistory
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun setPaymentYearFilter(year: Int?) {
        _uiState.update { it.copy(selectedPaymentYearFilter = year) }
    }

    fun toggleMonthlyPayment() {
        val currentState = _uiState.value
        if (currentState.isTogglingPayment) return
        // A recorded payment cannot be reversed through this legacy toggle action.
        // Any correction must use an explicit adjustment workflow.
        if (currentState.isPaymentPaid || currentState.monthlyPayment?.isPaid == true) return

        val studentId = currentState.student?.studentId ?: return
        val year = currentState.selectedYear
        val month = currentState.selectedMonth
        val oldPayment = currentState.monthlyPayment
        val oldIsPaid = currentState.isPaymentPaid
        val targetAmount = oldPayment?.amount?.takeIf { it > 0.0 } ?: _uiState.value.defaultMonthlyFee
        val newIsPaid = !oldIsPaid

        _uiState.update { it.copy(isTogglingPayment = true) }

        viewModelScope.launch {
            try {
                val result = paymentRepository.togglePaymentStatus(studentId, year, month, amount = targetAmount)
                if (result.isSuccess) {
                    val updatedPayment = result.getOrNull()
                    val updatedHistory = paymentRepository.fetchPaymentsForStudentHistoryResult(studentId).getOrDefault(emptyList())
                    _uiState.update { state ->
                        val mergedHistory = mergePaymentIntoHistory(
                            base = if (updatedHistory.isNotEmpty()) updatedHistory else state.studentPaymentHistory,
                            updated = updatedPayment
                        )
                        state.copy(
                            monthlyPayment = updatedPayment,
                            isPaymentPaid = updatedPayment?.isPaid ?: newIsPaid,
                            isTogglingPayment = false,
                            studentPaymentHistory = mergedHistory
                        )
                    }
                    val statusStr = if (updatedPayment?.isPaid == true) "مدفوع" else "غير مدفوع"
                    _events.emit(StudentDetailEvent.ShowMessage("تم تحديث حالة الدفع إلى $statusStr"))
                } else {
                    _uiState.update { it.copy(isTogglingPayment = false) }
                    val errorMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "فشل تحديث حالة الدفع"
                    _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _uiState.update { it.copy(isTogglingPayment = false) }
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isTogglingPayment = false) }
                _events.emit(StudentDetailEvent.ShowMessage(e.toArabicErrorMessage()))
            }
        }
    }

    fun saveMonthlyPayment(
        year: Int = _uiState.value.selectedYear,
        month: Int = _uiState.value.selectedMonth,
        isPaid: Boolean,
        amount: Double
    ) {
        if (_uiState.value.isTogglingPayment) return
        val studentId = _uiState.value.student?.studentId ?: return
        val safeAmount = amount.takeIf { it.isFinite() }?.coerceAtLeast(0.0)
            ?: run {
                viewModelScope.launch {
                    _events.emit(StudentDetailEvent.ShowMessage("قيمة الاشتراك غير صحيحة."))
                }
                return
            }
        val wasPaid = _uiState.value.monthlyPayment?.isPaid ?: _uiState.value.isPaymentPaid
        val shouldRecordReceipt = isPaid && !wasPaid

        _uiState.update { it.copy(isTogglingPayment = true) }

        viewModelScope.launch {
            try {
                // Editing the monthly due must never manufacture a receipt. A receipt is
                // created only when the user explicitly changes an unpaid month to paid.
                val result = if (shouldRecordReceipt) {
                    paymentRepository.setPaymentStatus(
                        studentId = studentId,
                        year = year,
                        month = month,
                        isPaid = true,
                        amount = safeAmount
                    )
                } else {
                    paymentRepository.updateMonthlyDue(
                        studentId = studentId,
                        year = year,
                        month = month,
                        dueAmount = safeAmount
                    )
                }
                if (result.isSuccess) {
                    val updatedPayment = result.getOrNull()
                    val updatedHistory = paymentRepository.fetchPaymentsForStudentHistoryResult(studentId).getOrDefault(emptyList())
                    _uiState.update { state ->
                        val isSelectedMonth = (year == state.selectedYear && month == state.selectedMonth)
                        val mergedHistory = mergePaymentIntoHistory(
                            base = if (updatedHistory.isNotEmpty()) updatedHistory else state.studentPaymentHistory,
                            updated = updatedPayment
                        )
                        state.copy(
                            monthlyPayment = if (isSelectedMonth) updatedPayment else state.monthlyPayment,
                            isPaymentPaid = if (isSelectedMonth) (updatedPayment?.isPaid ?: false) else state.isPaymentPaid,
                            isTogglingPayment = false,
                            studentPaymentHistory = mergedHistory
                        )
                    }
                    val statusStr = if (updatedPayment?.isPaid == true) "مدفوع" else "غير مدفوع"
                    _events.emit(StudentDetailEvent.ShowMessage("تم حفظ المستحق الشهري بنجاح ($statusStr)."))
                } else {
                    _uiState.update { it.copy(isTogglingPayment = false) }
                    val errorMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "فشل حفظ سجل الدفع"
                    _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _uiState.update { it.copy(isTogglingPayment = false) }
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isTogglingPayment = false) }
                _events.emit(StudentDetailEvent.ShowMessage(e.toArabicErrorMessage()))
            }
        }
    }


    private fun mergePaymentIntoHistory(
        base: List<LessonPayment>,
        updated: LessonPayment?
    ): List<LessonPayment> {
        val list = if (updated == null) {
            base
        } else {
            val withoutTarget = base.filterNot { it.year == updated.year && it.month == updated.month }
            withoutTarget + updated
        }
        return list.sortedWith(compareByDescending<LessonPayment> { it.year }.thenByDescending { it.month })
    }

    // ===================================
    // ATTENDANCE ACTIONS
    // ===================================

    fun openAddAttendanceDialog(date: String? = null) {
        val targetDate = date ?: run {
            val cal = Calendar.getInstance()
            val maxDay = YearMonth.of(_uiState.value.selectedYear, _uiState.value.selectedMonth).lengthOfMonth()
            String.format(
                Locale.US,
                "%04d-%02d-%02d",
                _uiState.value.selectedYear,
                _uiState.value.selectedMonth,
                cal.get(Calendar.DAY_OF_MONTH).coerceIn(1, maxDay)
            )
        }
        val existing = _uiState.value.attendances.find { it.date == targetDate }
        _uiState.update {
            it.copy(
                showAttendanceDialog = true,
                attendanceToEdit = existing ?: Attendance(
                    attendanceId = "",
                    studentId = it.student?.studentId ?: "",
                    date = targetDate,
                    status = AttendanceStatus.PRESENT
                )
            )
        }
    }

    fun openEditAttendanceDialog(attendance: Attendance) {
        _uiState.update {
            it.copy(
                showAttendanceDialog = true,
                attendanceToEdit = attendance
            )
        }
    }

    fun closeAttendanceDialog() {
        _uiState.update {
            it.copy(
                showAttendanceDialog = false,
                attendanceToEdit = null
            )
        }
    }

    fun saveAttendance(date: String, status: AttendanceStatus, note: String?) {
        if (_uiState.value.isSaving) return
        val studentId = _uiState.value.student?.studentId ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                val result = attendanceRepository.recordOrUpdateAttendance(
                    studentId = studentId,
                    date = date,
                    status = status,
                    note = note
                )
                if (result.isSuccess) {
                    closeAttendanceDialog()
                    _events.emit(StudentDetailEvent.ShowMessage("تم تسجيل الحضور بنجاح"))
                    refreshCurrentTabData()
                } else {
                    val errorMsg = result.exceptionOrNull()?.message ?: "تعذر تسجيل الحضور"
                    _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun confirmDeleteAttendance(attendance: Attendance) {
        _uiState.update { it.copy(attendanceToDelete = attendance) }
    }

    fun dismissDeleteAttendance() {
        _uiState.update { it.copy(attendanceToDelete = null) }
    }

    fun deleteAttendance() {
        if (_uiState.value.isSaving) return
        val att = _uiState.value.attendanceToDelete ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                val result = attendanceRepository.deleteAttendance(att.attendanceId)
                if (result.isSuccess) {
                    dismissDeleteAttendance()
                    _events.emit(StudentDetailEvent.ShowMessage("تم حذف سجل الحضور"))
                    refreshCurrentTabData()
                } else {
                    val errMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "تعذر حذف سجل الحضور"
                    _events.emit(StudentDetailEvent.ShowMessage(errMsg))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage(e.toArabicErrorMessage()))
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    // ===================================
    // RECITATION ACTIONS
    // ===================================

    fun openAddRecitationDialog() {
        _uiState.update {
            it.copy(
                showRecitationDialog = true,
                recitationToEdit = null
            )
        }
    }

    fun openEditRecitationDialog(recitation: Recitation) {
        _uiState.update {
            it.copy(
                showRecitationDialog = true,
                recitationToEdit = recitation
            )
        }
    }

    fun closeRecitationDialog() {
        _uiState.update {
            it.copy(
                showRecitationDialog = false,
                recitationToEdit = null
            )
        }
    }

    fun saveRecitation(
        title: String,
        content: String,
        date: String,
        score: Double,
        maxScore: Double,
        note: String?
    ) {
        if (_uiState.value.isSaving) return
        val studentId = _uiState.value.student?.studentId ?: return
        val currentEdit = _uiState.value.recitationToEdit

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                if (currentEdit == null) {
                    val result = recitationRepository.addRecitation(
                        studentId = studentId,
                        date = date,
                        title = title,
                        content = content,
                        score = score,
                        maxScore = maxScore,
                        note = note
                    )
                    if (result.isSuccess) {
                        closeRecitationDialog()
                        _events.emit(StudentDetailEvent.ShowMessage("تمت إضافة التسميع بنجاح"))
                        refreshCurrentTabData()
                    } else {
                        _events.emit(StudentDetailEvent.ShowMessage(result.exceptionOrNull()?.message ?: "حدث خطأ في حفظ التسميع"))
                    }
                } else {
                    val result = recitationRepository.updateRecitation(
                        currentEdit.copy(
                            title = title,
                            content = content,
                            date = date,
                            score = score,
                            maxScore = maxScore,
                            note = note
                        )
                    )
                    if (result.isSuccess) {
                        closeRecitationDialog()
                        _events.emit(StudentDetailEvent.ShowMessage("تم تعديل التسميع بنجاح"))
                        refreshCurrentTabData()
                    } else {
                        _events.emit(StudentDetailEvent.ShowMessage(result.exceptionOrNull()?.message ?: "حدث خطأ في حفظ التسميع"))
                    }
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun confirmDeleteRecitation(recitation: Recitation) {
        _uiState.update { it.copy(recitationToDelete = recitation) }
    }

    fun dismissDeleteRecitation() {
        _uiState.update { it.copy(recitationToDelete = null) }
    }

    fun deleteRecitation() {
        if (_uiState.value.isSaving) return
        val rec = _uiState.value.recitationToDelete ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                val result = recitationRepository.deleteRecitation(rec.recitationId)
                if (result.isSuccess) {
                    dismissDeleteRecitation()
                    _events.emit(StudentDetailEvent.ShowMessage("تم حذف التسميع بنجاح"))
                    refreshCurrentTabData()
                } else {
                    val errMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "تعذر حذف التسميع"
                    _events.emit(StudentDetailEvent.ShowMessage(errMsg))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage(e.toArabicErrorMessage()))
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun loadPendingRecitations() {
        val currentStudentId = _uiState.value.student?.studentId ?: studentIdArg ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPendingRecitations = true, pendingRecitationsError = null) }
            val result = notificationEventRepository.getPendingRecitations()
            result.fold(
                onSuccess = { allPending ->
                    // Strict filtering: ONLY items matching the current student
                    val studentPending = allPending.filter { it.studentId == currentStudentId }
                    _uiState.update {
                        it.copy(
                            pendingRecitations = studentPending,
                            isLoadingPendingRecitations = false,
                            pendingRecitationsError = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoadingPendingRecitations = false,
                            pendingRecitationsError = error.message ?: "فشل جلب قائمة التسميعات المنتظرة"
                        )
                    }
                }
            )
        }
    }

    fun approveRecitationNotification(recitationId: String) {
        // Debounce / in-flight protection
        val currentApproving = _uiState.value.approvingRecitationIds
        if (currentApproving.contains(recitationId)) return

        _uiState.update {
            it.copy(
                approvingRecitationIds = it.approvingRecitationIds + recitationId,
                failedWorkerRecitationIds = it.failedWorkerRecitationIds - recitationId
            )
        }

        viewModelScope.launch {
            try {
                val approvalResult = notificationEventRepository.approveRecitation(recitationId)
                if (approvalResult.isSuccess) {
                    val approval = approvalResult.getOrThrow()
                    val isAlreadyApproved = approval is com.example.data.repository.ApproveRecitationResult.AlreadyApproved

                    // Update UI state: remove approved recitation from pending list
                    _uiState.update { state ->
                        state.copy(
                            pendingRecitations = state.pendingRecitations.filterNot { it.recitationId == recitationId }
                        )
                    }

                    // Trigger notification worker after successful approval
                    val workerResult = notificationEventRepository.triggerNotificationWorker("RECITATION")
                    when (workerResult) {
                        is com.example.data.repository.NotificationWorkerResult.Success -> {
                            val msg = if (isAlreadyApproved) {
                                "تم اعتماد التسميع مسبقاً وإرسال الإشعار بنجاح ✅"
                            } else {
                                "تم اعتماد التسميع وإرسال الإشعار بنجاح ✅"
                            }
                            _events.emit(StudentDetailEvent.ShowMessage(msg))
                        }
                        is com.example.data.repository.NotificationWorkerResult.NoEligibleEvents -> {
                            _events.emit(StudentDetailEvent.ShowMessage("تم حفظ الاعتماد، ولم يعثر العامل على حدث مؤهل حاليًا: ${workerResult.message}"))
                        }
                        is com.example.data.repository.NotificationWorkerResult.Skipped -> {
                            _events.emit(StudentDetailEvent.ShowMessage("تم اعتماد التسميع بنجاح ✅"))
                        }
                        is com.example.data.repository.NotificationWorkerResult.Error -> {
                            _uiState.update { it.copy(failedWorkerRecitationIds = it.failedWorkerRecitationIds + recitationId) }
                            _events.emit(StudentDetailEvent.ShowMessage("تم حفظ الاعتماد بنجاح، لكن تعذر بدء الإرسال التلقائي: ${workerResult.message}"))
                        }
                    }
                } else {
                    val errMsg = approvalResult.exceptionOrNull()?.message ?: "فشل اعتماد التسميع"
                    _events.emit(StudentDetailEvent.ShowMessage("فشل الاعتماد: $errMsg"))
                }
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage("خطأ أثناء الاعتماد: ${e.message}"))
            } finally {
                _uiState.update { it.copy(approvingRecitationIds = it.approvingRecitationIds - recitationId) }
            }
        }
    }

    fun retryRecitationWorker(recitationId: String) {
        val currentApproving = _uiState.value.approvingRecitationIds
        if (currentApproving.contains(recitationId)) return

        _uiState.update { it.copy(approvingRecitationIds = it.approvingRecitationIds + recitationId) }

        viewModelScope.launch {
            try {
                val workerResult = notificationEventRepository.triggerNotificationWorker("RECITATION")
                when (workerResult) {
                    is com.example.data.repository.NotificationWorkerResult.Success -> {
                        _uiState.update { it.copy(failedWorkerRecitationIds = it.failedWorkerRecitationIds - recitationId) }
                        _events.emit(StudentDetailEvent.ShowMessage("تمت إعادة تشغيل معالج الإرسال وإرسال الرسالة بنجاح ✅"))
                    }
                    is com.example.data.repository.NotificationWorkerResult.NoEligibleEvents -> {
                        _events.emit(StudentDetailEvent.ShowMessage("لم يعثر العامل على حدث مؤهل حاليًا: ${workerResult.message}"))
                    }
                    is com.example.data.repository.NotificationWorkerResult.Skipped -> {
                        _uiState.update { it.copy(failedWorkerRecitationIds = it.failedWorkerRecitationIds - recitationId) }
                        _events.emit(StudentDetailEvent.ShowMessage("تم استئناف المعالجة"))
                    }
                    is com.example.data.repository.NotificationWorkerResult.Error -> {
                        _events.emit(StudentDetailEvent.ShowMessage("فشلت إعادة محاولة الإرسال: ${workerResult.message}"))
                    }
                }
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage("خطأ أثناء تشغيل المعالج: ${e.message}"))
            } finally {
                _uiState.update { it.copy(approvingRecitationIds = it.approvingRecitationIds - recitationId) }
            }
        }
    }

    // ===================================
    // EXAM ACTIONS
    // ===================================

    fun openAddExamDialog() {
        _uiState.update {
            it.copy(
                showExamDialog = true,
                examToEdit = null
            )
        }
    }

    fun openEditExamDialog(exam: Exam) {
        _uiState.update {
            it.copy(
                showExamDialog = true,
                examToEdit = exam
            )
        }
    }

    fun closeExamDialog() {
        _uiState.update {
            it.copy(
                showExamDialog = false,
                examToEdit = null
            )
        }
    }

    fun saveExam(
        examName: String,
        subject: String?,
        date: String,
        score: Double,
        maxScore: Double,
        note: String?
    ) {
        if (_uiState.value.isSaving) return
        val studentId = _uiState.value.student?.studentId ?: return
        val currentEdit = _uiState.value.examToEdit

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                if (currentEdit == null) {
                    val result = examRepository.addExam(
                        studentId = studentId,
                        date = date,
                        examName = examName,
                        subject = subject,
                        score = score,
                        maxScore = maxScore,
                        note = note
                    )
                    if (result.isSuccess) {
                        closeExamDialog()
                        val syncRes = result.getOrNull()
                        if (syncRes?.syncStatus == BatchSyncStatus.SAVED_TO_CLOUD) {
                            val exam = syncRes.data
                            val examId = exam?.examId ?: ""
                            val teacherId = _uiState.value.student?.teacherId ?: com.example.data.SupabaseClientProvider.mockTeacherId ?: com.example.data.SupabaseClientProvider.client.auth.currentUserOrNull()?.id ?: ""
                            if (examId.isNotBlank() && teacherId.isNotBlank()) {
                                try {
                                    val event = NotificationEvent.Exam(
                                        teacherId = teacherId,
                                        studentId = studentId,
                                        examId = examId
                                    )
                                    val creationRes = notificationEventRepository.createNotificationEvent(event)
                                    if (creationRes is NotificationEventCreationResult.Created || creationRes is NotificationEventCreationResult.AlreadyExists) {
                                        notificationEventRepository.triggerNotificationWorker("EXAM")
                                    }
                                } catch (e: Exception) {
                                    android.util.Log.e("StudentDetailViewModel", "Failed to create exam notification: ${e.javaClass.simpleName}")
                                }
                            }
                        }
                        _events.emit(StudentDetailEvent.ShowMessage("تمت إضافة الامتحان بنجاح"))
                        refreshCurrentTabData()
                    } else {
                        _events.emit(StudentDetailEvent.ShowMessage(result.exceptionOrNull()?.message ?: "حدث خطأ في حفظ الامتحان"))
                    }
                } else {
                    val result = examRepository.updateExam(
                        currentEdit.copy(
                            examName = examName,
                            subject = subject,
                            date = date,
                            score = score,
                            maxScore = maxScore,
                            note = note
                        )
                    )
                    if (result.isSuccess) {
                        closeExamDialog()
                        _events.emit(StudentDetailEvent.ShowMessage("تم تعديل الامتحان بنجاح"))
                        refreshCurrentTabData()
                    } else {
                        _events.emit(StudentDetailEvent.ShowMessage(result.exceptionOrNull()?.message ?: "حدث خطأ في حفظ الامتحان"))
                    }
                }
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun confirmDeleteExam(exam: Exam) {
        _uiState.update { it.copy(examToDelete = exam) }
    }

    fun dismissDeleteExam() {
        _uiState.update { it.copy(examToDelete = null) }
    }

    fun deleteExam() {
        if (_uiState.value.isSaving) return
        val ex = _uiState.value.examToDelete ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                val result = examRepository.deleteExam(ex.examId)
                if (result.isSuccess) {
                    dismissDeleteExam()
                    _events.emit(StudentDetailEvent.ShowMessage("تم حذف الامتحان بنجاح"))
                    refreshCurrentTabData()
                } else {
                    val errMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "تعذر حذف الامتحان"
                    _events.emit(StudentDetailEvent.ShowMessage(errMsg))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage(e.toArabicErrorMessage()))
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    // ===================================
    // MONTHLY REPORT ACTIONS
    // ===================================

    fun onTeacherReportNoteChange(note: String) {
        _uiState.update { it.copy(teacherMonthlyNote = note) }
    }

    fun saveMonthlyReportNote() {
        val studentId = _uiState.value.student?.studentId ?: return
        val year = _uiState.value.selectedYear
        val month = _uiState.value.selectedMonth
        val note = _uiState.value.teacherMonthlyNote

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingReportNote = true) }
            val result = monthlyReportRepository.saveOrUpdateMonthlyReport(
                studentId = studentId,
                year = year,
                month = month,
                teacherNote = note
            )
            _uiState.update { it.copy(isSavingReportNote = false) }
            if (result.isSuccess) {
                _events.emit(StudentDetailEvent.ShowMessage("تم حفظ التقرير الشهري وملاحظات المدرس بنجاح"))
                monthlyReportRepository.fetchReportsForStudentResult(studentId).getOrNull()?.let { list ->
                    _uiState.update { it.copy(allMonthlyReports = list) }
                }
                refreshCurrentTabData()
            } else {
                val errorMsg = result.exceptionOrNull()?.message ?: "تعذر حفظ التقرير الشهري"
                _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
            }
        }
    }

    fun generateAndPreviewMonthlyReportPdf(context: Context) {
        val student = _uiState.value.student ?: return
        val performance = _uiState.value.studentMonthlyPerformance
        val year = _uiState.value.selectedYear
        val month = _uiState.value.selectedMonth
        val monthName = _uiState.value.monthNameAr

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingReportNote = true) }
            try {
                val pdfData = com.example.util.MonthlyReportPdfData(
                    student = student,
                    month = month,
                    year = year,
                    monthNameAr = monthName,
                    attendanceRate = performance?.attendanceSummary?.attendanceRate ?: 0f,
                    attendancePresent = performance?.attendanceSummary?.presentCount ?: 0,
                    attendanceAbsent = performance?.attendanceSummary?.absentCount ?: 0,
                    attendanceTotal = (performance?.attendanceSummary?.presentCount ?: 0) + (performance?.attendanceSummary?.absentCount ?: 0),
                    absenceList = _uiState.value.attendances.filter { it.status == com.example.core.model.AttendanceStatus.ABSENT },
                    recitationAverage = performance?.recitationSummary?.averagePercentage,
                    recitationCount = performance?.recitationSummary?.totalCount ?: 0,
                    recitationList = _uiState.value.recitations,
                    examAverage = performance?.examSummary?.averagePercentage,
                    examCount = performance?.examSummary?.totalCount ?: 0,
                    examList = _uiState.value.exams,
                    teacherNote = _uiState.value.teacherMonthlyNote.ifBlank { performance?.teacherNote }
                )

                val file = com.example.util.MonthlyReportPdfExporter.generateMonthlyReportPdf(context, pdfData)
                if (file != null && file.exists()) {
                    com.example.util.MonthlyReportPdfExporter.openPdf(context, file)
                    _events.emit(StudentDetailEvent.ShowMessage("تم تجهيز وفتح معاينة التقرير الشهري PDF 📄"))
                } else {
                    _events.emit(StudentDetailEvent.ShowMessage("تعذر إنشاء ملف PDF للتقرير الشهري"))
                }
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage("حدث خطأ أثناء إنشاء PDF: ${e.message}"))
            } finally {
                _uiState.update { it.copy(isSavingReportNote = false) }
            }
        }
    }

    // ===================================
    // HOMEWORK ACTIONS
    // ===================================

    fun openAddHomeworkDialog() {
        _uiState.update {
            it.copy(
                showHomeworkDialog = true,
                homeworkToEdit = null
            )
        }
    }

    fun openEditHomeworkDialog(homework: Homework) {
        _uiState.update {
            it.copy(
                showHomeworkDialog = true,
                homeworkToEdit = homework
            )
        }
    }

    fun closeHomeworkDialog() {
        _uiState.update {
            it.copy(
                showHomeworkDialog = false,
                homeworkToEdit = null
            )
        }
    }

    fun saveHomework(
        date: String,
        title: String,
        status: HomeworkStatus,
        note: String?
    ) {
        if (_uiState.value.isSaving) return
        val studentId = _uiState.value.student?.studentId ?: return
        val editingHomework = _uiState.value.homeworkToEdit

        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                if (editingHomework != null) {
                    val result = homeworkRepository.updateHomework(
                        editingHomework.copy(
                            date = date,
                            title = title,
                            status = status,
                            note = note
                        )
                    )
                    if (result.isSuccess) {
                        closeHomeworkDialog()
                        _events.emit(StudentDetailEvent.ShowMessage("تم حفظ الواجب بنجاح"))
                        refreshCurrentTabData()
                    } else {
                        val errorMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "فشل حفظ الواجب"
                        _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
                    }
                } else {
                    val result = homeworkRepository.addHomework(
                        studentId = studentId,
                        date = date,
                        title = title,
                        status = status,
                        note = note
                    )
                    if (result.isSuccess) {
                        closeHomeworkDialog()
                        _events.emit(StudentDetailEvent.ShowMessage("تم حفظ الواجب بنجاح"))
                        refreshCurrentTabData()
                    } else {
                        val errorMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "فشل حفظ الواجب"
                        _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage(e.toArabicErrorMessage()))
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun confirmDeleteHomework(homework: Homework) {
        _uiState.update { it.copy(homeworkToDelete = homework) }
    }

    fun dismissDeleteHomework() {
        _uiState.update { it.copy(homeworkToDelete = null) }
    }

    fun deleteHomework() {
        if (_uiState.value.isSaving) return
        val homework = _uiState.value.homeworkToDelete ?: return
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                val result = homeworkRepository.deleteHomework(homework.homeworkId)
                if (result.isSuccess) {
                    dismissDeleteHomework()
                    _events.emit(StudentDetailEvent.ShowMessage("تم حذف الواجب بنجاح"))
                    refreshCurrentTabData()
                } else {
                    val errorMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "فشل حذف الواجب"
                    _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(StudentDetailEvent.ShowMessage(e.toArabicErrorMessage()))
            } finally {
                _uiState.update { it.copy(isSaving = false) }
            }
        }
    }

    // ===================================
    // DELETE STUDENT
    // ===================================

    fun openDeleteBottomSheet() {
        _uiState.update { it.copy(showDeleteBottomSheet = true) }
    }

    fun closeDeleteBottomSheet() {
        _uiState.update { it.copy(showDeleteBottomSheet = false) }
    }

    fun deleteStudent() {
        val studentId = _uiState.value.student?.studentId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(showDeleteBottomSheet = false, isLoading = true) }
            val result = studentRepository.deleteStudent(studentId)
            if (result.isSuccess) {
                _events.emit(StudentDetailEvent.ShowMessage("تم حذف الطالب بنجاح"))
                _events.emit(StudentDetailEvent.StudentDeleted)
            } else {
                _uiState.update { it.copy(isLoading = false) }
                val errorMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "فشل حذف الطالب"
                _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
            }
        }
    }

    fun assignGroup(groupId: String?) {
        val studentId = _uiState.value.student?.studentId ?: return
        val teacherId = _uiState.value.student?.teacherId ?: return
        
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            val result = groupRepository.assignStudentToGroup(teacherId, studentId, groupId)
            if (result.isSuccess) {
                loadStudent(studentId)
                _events.emit(StudentDetailEvent.ShowMessage("تم تحديث مجموعة الطالب"))
            } else {
                val errorMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "فشل تحديث مجموعة الطالب"
                _events.emit(StudentDetailEvent.ShowMessage(errorMsg))
            }
            _uiState.update { it.copy(isSaving = false) }
        }
    }
}

data class StudentCombinedData(
    val sortedAtt: List<Attendance>,
    val attendanceSummary: AttendanceSummary,
    val sortedRec: List<Recitation>,
    val sortedEx: List<Exam>,
    val sortedHw: List<Homework>
)

