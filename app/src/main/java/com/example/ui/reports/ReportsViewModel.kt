package com.example.ui.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.*
import com.example.data.repository.*
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate

private data class BaseFilterParams(
    val tab: ReportsTab,
    val isMonthlyReportMode: Boolean,
    val quickActionScope: QuickActionScope,
    val date: LocalDate,
    val start: LocalDate,
    val end: LocalDate,
    val month: Int,
    val year: Int,
    val monthlyGradeFilterId: String?,
    val monthlyGroupFilterId: String?,
    val studentId: String?,
    val gradeId: String?,
    val groupId: String?,
    val groupReportMode: GroupReportMode,
    val topStudentsMode: TopStudentsMode
)

private data class RepoSnapshot(
    val students: List<Student>,
    val grades: List<Grade>,
    val groups: List<Group>,
    val attendance: List<Attendance>,
    val recitations: List<Recitation>,
    val exams: List<Exam>,
    val homework: List<Homework>
)

private data class UiOverlayState(
    val isLoading: Boolean,
    val loadError: Pair<String?, Boolean>,
    val activeQuickAction: QuickActionType?,
    val currentMonthlyReport: MonthlyReport?,
    val isSendingNotification: Boolean,
    val notificationMessage: String?,
    val notificationStatus: NotificationDeliveryStatus,
    val lastBatchSummary: NotificationBatchSummary?,
    val alreadySentSourceIds: Set<String>
)

class ReportsViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val attendanceRepository: AttendanceRepository = RepositoryProvider.attendanceRepository,
    private val recitationRepository: RecitationRepository = RepositoryProvider.recitationRepository,
    private val examRepository: ExamRepository = RepositoryProvider.examRepository,
    private val homeworkRepository: HomeworkRepository = RepositoryProvider.homeworkRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val notificationEventRepository: NotificationEventRepository = RepositoryProvider.notificationEventRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val monthlyReportRepository: MonthlyReportRepository = RepositoryProvider.monthlyReportRepository
) : ViewModel() {

    companion object {
        const val MIN_RECITATIONS_REQUIRED = 3
        const val MIN_EXAMS_REQUIRED = 3
        const val MIN_HOMEWORK_REQUIRED = 3
    }

    private val _selectedTab = MutableStateFlow(ReportsTab.GROUP_DAILY)
    private val _isMonthlyReportMode = MutableStateFlow(false)
    private val _activeQuickAction = MutableStateFlow<QuickActionType?>(null)
    private val _quickActionScope = MutableStateFlow(QuickActionScope.SELECTED_DATE)
    private val _selectedDate = MutableStateFlow(LocalDate.now())
    private val _startDate = MutableStateFlow(LocalDate.now().minusDays(30))
    private val _endDate = MutableStateFlow(LocalDate.now())
    private val _selectedMonth = MutableStateFlow(LocalDate.now().monthValue)
    private val _selectedYear = MutableStateFlow(LocalDate.now().year)
    private val _monthlyGradeFilterId = MutableStateFlow<String?>(null)
    private val _monthlyGroupFilterId = MutableStateFlow<String?>(null)
    private val _selectedStudentId = MutableStateFlow<String?>(null)
    private val _selectedGradeId = MutableStateFlow<String?>(null)
    private val _selectedGroupId = MutableStateFlow<String?>(null)
    private val _groupReportMode = MutableStateFlow(GroupReportMode.PERIOD)
    private val _topStudentsMode = MutableStateFlow(TopStudentsMode.CLASS)

    private val _currentMonthlyReport = MutableStateFlow<MonthlyReport?>(null)
    private val _isSendingNotification = MutableStateFlow(false)
    private val _notificationMessage = MutableStateFlow<String?>(null)
    private val _notificationStatus = MutableStateFlow(NotificationDeliveryStatus.IDLE)
    private val _lastBatchSummary = MutableStateFlow<NotificationBatchSummary?>(null)
    private val _lastBatchRefs = MutableStateFlow<List<ManualNotificationSourceRef>>(emptyList())
    private val _alreadySentSourceIds = MutableStateFlow<Set<String>>(emptySet())
    private val _isLoading = MutableStateFlow(false)
    private val _loadError = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val _teacherId = MutableStateFlow("")

    private val _uiState = MutableStateFlow(ReportsUiState())
    val uiState: StateFlow<ReportsUiState> = _uiState.asStateFlow()

    init {
        loadData()
        performRefresh(force = true)
    }

    fun retry() = performRefresh(force = true)

    fun refresh() = performRefresh(force = false)

    private fun performRefresh(force: Boolean) {
        if (_isLoading.value && !force) return
        viewModelScope.launch {
            _isLoading.value = true
            _loadError.value = null to false
            try {
                val teacher = teacherRepository.fetchCurrentTeacher()
                val teacherId = teacher?.id ?: ""
                _teacherId.value = teacherId

                coroutineScope {
                    val groupsDef = async(ioDispatcher) {
                        if (teacherId.isNotEmpty()) groupRepository.refreshGroups(teacherId) else Result.success(Unit)
                    }
                    val gradesDef = async(ioDispatcher) { gradeRepository.refreshGradesResult(teacher?.educationalStage) }
                    val studentsDef = async(ioDispatcher) { studentRepository.refreshStudents() }
                    val attendanceDef = async(ioDispatcher) { attendanceRepository.refreshAllAttendanceForTeacher() }
                    val recitationsDef = async(ioDispatcher) { recitationRepository.refreshAllRecitationsForTeacher() }
                    val examsDef = async(ioDispatcher) { examRepository.refreshAllExamsForTeacher() }
                    val homeworkDef = async(ioDispatcher) { homeworkRepository.refreshHomeworkForTeacher() }

                    val firstError = groupsDef.await().exceptionOrNull()
                        ?: gradesDef.await().exceptionOrNull()
                        ?: studentsDef.await().exceptionOrNull()
                        ?: attendanceDef.await().exceptionOrNull()
                        ?: recitationsDef.await().exceptionOrNull()
                        ?: examsDef.await().exceptionOrNull()
                        ?: homeworkDef.await().exceptionOrNull()

                    if (firstError != null) {
                        _loadError.value = firstError.toArabicErrorMessage() to firstError.isOfflineOrNetworkError()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _loadError.value = e.toArabicErrorMessage() to e.isOfflineOrNetworkError()
            } finally {
                _isLoading.value = false
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun loadData() {
        viewModelScope.launch {
            val basePart1 = combine(_selectedTab, _isMonthlyReportMode, _quickActionScope, _selectedDate, _startDate) { tab, monthly, scope, date, start ->
                listOf<Any?>(tab, monthly, scope, date, start)
            }
            val basePart2 = combine(_endDate, _selectedMonth, _selectedYear, _monthlyGradeFilterId, _monthlyGroupFilterId) { end, m, y, mGrade, mGroup ->
                listOf<Any?>(end, m, y, mGrade, mGroup)
            }
            val basePart3 = combine(_selectedStudentId, _selectedGradeId, _selectedGroupId, _groupReportMode, _topStudentsMode) { st, gr, gp, gMode, tMode ->
                listOf<Any?>(st, gr, gp, gMode, tMode)
            }

            val paramsFlow = combine(basePart1, basePart2, basePart3) { p1, p2, p3 ->
                BaseFilterParams(
                    tab = p1[0] as ReportsTab,
                    isMonthlyReportMode = p1[1] as Boolean,
                    quickActionScope = p1[2] as QuickActionScope,
                    date = p1[3] as LocalDate,
                    start = p1[4] as LocalDate,
                    end = p2[0] as LocalDate,
                    month = p2[1] as Int,
                    year = p2[2] as Int,
                    monthlyGradeFilterId = p2[3] as String?,
                    monthlyGroupFilterId = p2[4] as String?,
                    studentId = p3[0] as String?,
                    gradeId = p3[1] as String?,
                    groupId = p3[2] as String?,
                    groupReportMode = p3[3] as GroupReportMode,
                    topStudentsMode = p3[4] as TopStudentsMode
                )
            }

            val groupsFlow = _teacherId.flatMapLatest { id ->
                if (id.isNotBlank()) groupRepository.observeGroups(id) else flowOf(emptyList())
            }

            val repoDataFlow = combine(
                combine(studentRepository.getStudents(), gradeRepository.getGrades(), groupsFlow, attendanceRepository.getAllAttendanceForTeacher()) { s, g, gr, att ->
                    listOf(s, g, gr, att)
                },
                combine(recitationRepository.getAllRecitationsForTeacher(), examRepository.getAllExamsForTeacher(), homeworkRepository.getHomeworkForTeacher()) { rec, ex, hw ->
                    listOf(rec, ex, hw)
                }
            ) { p1, p2 ->
                @Suppress("UNCHECKED_CAST")
                RepoSnapshot(
                    students = p1[0] as List<Student>,
                    grades = p1[1] as List<Grade>,
                    groups = p1[2] as List<Group>,
                    attendance = p1[3] as List<Attendance>,
                    recitations = p2[0] as List<Recitation>,
                    exams = p2[1] as List<Exam>,
                    homework = p2[2] as List<Homework>
                )
            }

            val overlayFlow = combine(
                combine(_isLoading, _loadError, _activeQuickAction, _currentMonthlyReport) { loading, err, qa, mr ->
                    listOf<Any?>(loading, err, qa, mr)
                },
                combine(_isSendingNotification, _notificationMessage, _notificationStatus, _lastBatchSummary, _alreadySentSourceIds) { sending, msg, status, summary, sentIds ->
                    listOf<Any?>(sending, msg, status, summary, sentIds)
                }
            ) { o1, o2 ->
                @Suppress("UNCHECKED_CAST")
                UiOverlayState(
                    isLoading = o1[0] as Boolean,
                    loadError = o1[1] as Pair<String?, Boolean>,
                    activeQuickAction = o1[2] as QuickActionType?,
                    currentMonthlyReport = o1[3] as MonthlyReport?,
                    isSendingNotification = o2[0] as Boolean,
                    notificationMessage = o2[1] as String?,
                    notificationStatus = o2[2] as NotificationDeliveryStatus,
                    lastBatchSummary = o2[3] as NotificationBatchSummary?,
                    alreadySentSourceIds = o2[4] as Set<String>
                )
            }

            combine(paramsFlow, repoDataFlow, _teacherId, overlayFlow) { params, repo, teacherId, overlay ->
                val computed = ReportsAnalyticsCalculator.buildUiState(
                    ReportsSnapshotInput(
                        tab = params.tab,
                        isMonthlyReportMode = params.isMonthlyReportMode,
                        quickActionScope = params.quickActionScope,
                        selectedDate = params.date,
                        startDate = params.start,
                        endDate = params.end,
                        selectedMonth = params.month,
                        selectedYear = params.year,
                        monthlyGradeFilterId = params.monthlyGradeFilterId,
                        monthlyGroupFilterId = params.monthlyGroupFilterId,
                        selectedStudentId = params.studentId,
                        selectedGradeId = params.gradeId,
                        selectedGroupId = params.groupId,
                        groupReportMode = params.groupReportMode,
                        topStudentsMode = params.topStudentsMode,
                        teacherId = teacherId,
                        students = repo.students,
                        grades = repo.grades,
                        groups = repo.groups,
                        attendance = repo.attendance,
                        recitations = repo.recitations,
                        exams = repo.exams,
                        homework = repo.homework
                    )
                )
                computed.copy(
                    isLoading = overlay.isLoading,
                    loadError = overlay.loadError.first,
                    isOfflineError = overlay.loadError.second,
                    activeQuickAction = overlay.activeQuickAction,
                    currentMonthlyReport = overlay.currentMonthlyReport,
                    isSendingNotification = overlay.isSendingNotification,
                    notificationMessage = overlay.notificationMessage,
                    notificationStatus = overlay.notificationStatus,
                    lastBatchSummary = overlay.lastBatchSummary,
                    alreadySentSourceIds = overlay.alreadySentSourceIds
                )
            }.catch { e ->
                _loadError.value = e.toArabicErrorMessage() to e.isOfflineOrNetworkError()
                _isLoading.value = false
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    fun selectTab(tab: ReportsTab) {
        _isMonthlyReportMode.value = false
        _selectedTab.value = tab
    }

    fun setMonthlyReportMode(enabled: Boolean) {
        _isMonthlyReportMode.value = enabled
        if (enabled) {
            _selectedTab.value = ReportsTab.STUDENT
            fetchMonthlyReportForStudent(_selectedStudentId.value, _selectedYear.value, _selectedMonth.value)
        } else {
            fetchMonthlyReportForStudent(_selectedStudentId.value, _startDate.value.year, _startDate.value.monthValue)
        }
    }

    fun openQuickAction(actionType: QuickActionType) {
        _activeQuickAction.value = actionType
        if (actionType == QuickActionType.MONTHLY_REPORTS) {
            fetchMonthlyReportForStudent(_selectedStudentId.value, _selectedYear.value, _selectedMonth.value)
        }
    }

    fun closeQuickAction() {
        _activeQuickAction.value = null
    }

    fun setQuickActionScope(scope: QuickActionScope) {
        _quickActionScope.value = scope
    }

    fun setGroupReportMode(mode: GroupReportMode) {
        _groupReportMode.value = mode
    }

    fun setSelectedDate(date: LocalDate) {
        _selectedDate.value = date
        val year = if (_isMonthlyReportMode.value) _selectedYear.value else date.year
        val month = if (_isMonthlyReportMode.value) _selectedMonth.value else date.monthValue
        fetchMonthlyReportForStudent(_selectedStudentId.value, year, month)
    }

    fun previousDay() = setSelectedDate(_selectedDate.value.minusDays(1))

    fun nextDay() = setSelectedDate(_selectedDate.value.plusDays(1))

    fun setDateRange(start: LocalDate, end: LocalDate) {
        _startDate.value = start
        _endDate.value = end
        val year = if (_isMonthlyReportMode.value) _selectedYear.value else start.year
        val month = if (_isMonthlyReportMode.value) _selectedMonth.value else start.monthValue
        fetchMonthlyReportForStudent(_selectedStudentId.value, year, month)
    }

    fun selectMonthYear(year: Int, month: Int) {
        val clamped = month.coerceIn(1, 12)
        _selectedYear.value = year
        _selectedMonth.value = clamped
        fetchMonthlyReportForStudent(_selectedStudentId.value, year, clamped)
    }

    fun selectMonthlyGradeFilter(gradeId: String?) {
        _monthlyGradeFilterId.value = gradeId
        if (gradeId != null) {
            val currentGroup = _uiState.value.groups.find { it.id == _monthlyGroupFilterId.value }
            if (currentGroup != null && currentGroup.gradeId != gradeId) {
                _monthlyGroupFilterId.value = null
            }
        }
    }

    fun selectMonthlyGroupFilter(groupId: String?) {
        _monthlyGroupFilterId.value = groupId
    }

    fun selectStudent(studentId: String?) {
        _selectedStudentId.value = studentId
        val useMonthlyCalendar = _isMonthlyReportMode.value || _activeQuickAction.value == QuickActionType.MONTHLY_REPORTS
        val year = if (useMonthlyCalendar) _selectedYear.value else _startDate.value.year
        val month = if (useMonthlyCalendar) _selectedMonth.value else _startDate.value.monthValue
        fetchMonthlyReportForStudent(studentId, year, month)
    }

    fun selectGrade(gradeId: String?) {
        _selectedGradeId.value = gradeId
    }

    fun selectGroup(groupId: String?) {
        _selectedGroupId.value = groupId
    }

    fun setTopStudentsMode(mode: TopStudentsMode) {
        _topStudentsMode.value = mode
    }

    fun fetchMonthlyReportForStudent(studentId: String?, year: Int, month: Int) {
        if (studentId.isNullOrBlank()) {
            _currentMonthlyReport.value = null
            return
        }
        viewModelScope.launch {
            try {
                _currentMonthlyReport.value = monthlyReportRepository.getMonthlyReport(studentId, year, month)
            } catch (_: Exception) {
                _currentMonthlyReport.value = null
            }
        }
    }

    fun sendMonthlyReportNotification(
        student: Student,
        report: MonthlyReport,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        if (_isSendingNotification.value) return
        if (student.parentPhone.isBlank()) {
            val msg = "لا يوجد رقم هاتف مسجل لولي الأمر."
            _notificationStatus.value = NotificationDeliveryStatus.NO_PHONE
            _notificationMessage.value = msg
            onComplete(false, msg)
            return
        }
        if (report.reportId.isBlank() || student.studentId.isBlank()) {
            val msg = "معرّف التقرير الشهري أو الطالب غير صالح."
            _notificationStatus.value = NotificationDeliveryStatus.FAILED
            _notificationMessage.value = msg
            onComplete(false, msg)
            return
        }

        viewModelScope.launch {
            _isSendingNotification.value = true
            try {
                val teacherId = _teacherId.value.takeIf { it.isNotBlank() }
                    ?: teacherRepository.fetchCurrentTeacher()?.id?.takeIf { it.isNotBlank() }
                    ?: "teacher"
                val requestKey = "manual:$teacherId:${NotificationEventType.MONTHLY_REPORT.name}:${report.reportId}"

                val manualResult = notificationEventRepository.requestManualNotification(
                    eventType = NotificationEventType.MONTHLY_REPORT.name,
                    sourceId = report.reportId,
                    requestKey = requestKey
                ).getOrElse { err ->
                    val msg = err.message ?: "فشل تسجيل طلب إشعار التقرير الشهري"
                    _notificationStatus.value = NotificationDeliveryStatus.FAILED
                    _notificationMessage.value = "فشل الإرسال: $msg"
                    onComplete(false, msg)
                    return@launch
                }

                when (manualResult) {
                    is ManualNotificationRequestResult.Failed -> {
                        _notificationStatus.value = NotificationDeliveryStatus.FAILED
                        _notificationMessage.value = "فشل الإرسال: ${manualResult.message}"
                        onComplete(false, manualResult.message)
                    }
                    is ManualNotificationRequestResult.AlreadySent -> {
                        _alreadySentSourceIds.update { it + report.reportId }
                        val msg = "تم إرسال إشعار التقرير الشهري مسبقاً دون إعادة إرسال ✓"
                        _notificationStatus.value = NotificationDeliveryStatus.ALREADY_SENT
                        _notificationMessage.value = msg
                        onComplete(true, msg)
                    }
                    is ManualNotificationRequestResult.Requested,
                    is ManualNotificationRequestResult.Idempotent -> {
                        _notificationStatus.value = NotificationDeliveryStatus.SENDING
                        when (val workerResult = notificationEventRepository.triggerNotificationWorker(NotificationEventType.MONTHLY_REPORT.name)) {
                            is NotificationWorkerResult.Success -> {
                                if (workerResult.failedCount == 0 && workerResult.successCount > 0) {
                                    _alreadySentSourceIds.update { it + report.reportId }
                                }
                                val msg = "تم إرسال رسالة التقرير الشهري بنجاح ✅"
                                _notificationStatus.value = NotificationDeliveryStatus.SENT
                                _notificationMessage.value = msg
                                onComplete(true, msg)
                            }
                            is NotificationWorkerResult.NoEligibleEvents -> {
                                val msg = "تم تسجيل طلب الإرسال، لكن لم يعثر العامل على حدث مؤهل للمعالجة"
                                _notificationStatus.value = NotificationDeliveryStatus.NO_ELIGIBLE_EVENT
                                _notificationMessage.value = msg
                                onComplete(false, msg)
                            }
                            is NotificationWorkerResult.Error -> {
                                val msg = "تم تسجيل طلب الإرسال، لكن فشل الإرسال: ${workerResult.message}"
                                _notificationStatus.value = NotificationDeliveryStatus.FAILED
                                _notificationMessage.value = msg
                                onComplete(false, msg)
                            }
                            is NotificationWorkerResult.Skipped -> {
                                val msg = "تم تسجيل طلب الإرسال (${workerResult.reason})"
                                _notificationStatus.value = NotificationDeliveryStatus.QUEUED
                                _notificationMessage.value = msg
                                onComplete(true, msg)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = "فشل الإرسال: ${e.message ?: "خطأ غير معروف"}"
                _notificationStatus.value = NotificationDeliveryStatus.FAILED
                _notificationMessage.value = msg
                onComplete(false, msg)
            } finally {
                _isSendingNotification.value = false
            }
        }
    }

    fun getAbsentStudentsForCurrentGroup(): List<StudentDailyAttendance> = _uiState.value.groupDailyReport?.absentStudents ?: emptyList()
    fun getRecitationsForCurrentGroup(): List<StudentDailyRecitation> = _uiState.value.groupDailyReport?.dailyRecitations ?: emptyList()
    fun getExamsForCurrentGroup(): List<StudentDailyExam> = _uiState.value.groupDailyReport?.dailyExams ?: emptyList()
    fun getAbsentStudentsForCurrentGrade(): List<StudentDailyAttendance> = _uiState.value.gradeDailyReport?.absentStudents ?: emptyList()
    fun getRecitationsForCurrentGrade(): List<StudentDailyRecitation> = _uiState.value.gradeDailyReport?.dailyRecitations ?: emptyList()
    fun getExamsForCurrentGrade(): List<StudentDailyExam> = _uiState.value.gradeDailyReport?.dailyExams ?: emptyList()

    fun getNotificationRecipients(eventType: NotificationEventType): List<NotificationRecipient> {
        val state = _uiState.value
        val useGrade = state.selectedTab == ReportsTab.GRADE_DAILY
        val absentList = if (useGrade) state.gradeDailyReport?.absentStudents else state.groupDailyReport?.absentStudents
        val recList = if (useGrade) state.gradeDailyReport?.dailyRecitations else state.groupDailyReport?.dailyRecitations
        val examList = if (useGrade) state.gradeDailyReport?.dailyExams else state.groupDailyReport?.dailyExams
        val reportDate = if (useGrade) state.gradeDailyReport?.date else state.groupDailyReport?.date

        return when (eventType) {
            NotificationEventType.ABSENCE -> (absentList ?: emptyList()).map {
                NotificationRecipient(
                    studentId = it.student.studentId,
                    studentName = it.student.fullName,
                    parentPhone = it.student.parentPhone.takeIf { p -> p.isNotBlank() },
                    sourceId = it.attendance?.attendanceId ?: "",
                    notificationType = NotificationEventType.ABSENCE,
                    previewDetails = "غائب في تاريخ ${reportDate ?: state.selectedDate}",
                    isSelectable = it.student.parentPhone.isNotBlank() && it.attendance != null,
                    isSelected = it.student.parentPhone.isNotBlank() && it.attendance != null,
                    deliveryStatus = if (it.student.parentPhone.isBlank()) NotificationDeliveryStatus.NO_PHONE else NotificationDeliveryStatus.IDLE
                )
            }
            NotificationEventType.RECITATION -> (recList ?: emptyList()).map {
                NotificationRecipient(
                    studentId = it.student.studentId,
                    studentName = it.student.fullName,
                    parentPhone = it.student.parentPhone.takeIf { p -> p.isNotBlank() },
                    sourceId = it.recitation.recitationId,
                    notificationType = NotificationEventType.RECITATION,
                    previewDetails = "${it.recitation.title}: ${it.recitation.score}/${it.recitation.maxScore}",
                    isSelectable = it.student.parentPhone.isNotBlank(),
                    isSelected = it.student.parentPhone.isNotBlank(),
                    deliveryStatus = if (it.student.parentPhone.isBlank()) NotificationDeliveryStatus.NO_PHONE else NotificationDeliveryStatus.IDLE
                )
            }
            NotificationEventType.EXAM -> (examList ?: emptyList()).map {
                NotificationRecipient(
                    studentId = it.student.studentId,
                    studentName = it.student.fullName,
                    parentPhone = it.student.parentPhone.takeIf { p -> p.isNotBlank() },
                    sourceId = it.exam.examId,
                    notificationType = NotificationEventType.EXAM,
                    previewDetails = "${it.exam.examName}: ${it.exam.score}/${it.exam.maxScore}",
                    isSelectable = it.student.parentPhone.isNotBlank(),
                    isSelected = it.student.parentPhone.isNotBlank(),
                    deliveryStatus = if (it.student.parentPhone.isBlank()) NotificationDeliveryStatus.NO_PHONE else NotificationDeliveryStatus.IDLE
                )
            }
            else -> emptyList()
        }
    }

    fun sendBatchNotifications(
        recipients: List<NotificationRecipient>,
        onComplete: (NotificationBatchSummary) -> Unit = {}
    ) {
        if (_isSendingNotification.value) return
        if (recipients.isEmpty()) {
            val summary = NotificationBatchSummary(
                totalCount = 0, createdCount = 0, alreadyExistsCount = 0, failedCount = 0, skippedCount = 0,
                message = "لا يوجد طلاب محددين للإرسال", deliveryStatus = NotificationDeliveryStatus.IDLE
            )
            _notificationStatus.value = NotificationDeliveryStatus.IDLE
            _notificationMessage.value = summary.message
            onComplete(summary)
            return
        }

        viewModelScope.launch {
            _isSendingNotification.value = true
            _notificationStatus.value = NotificationDeliveryStatus.SENDING
            try {
                // One unique notification per source record. Duplicate UI entries can never
                // become a second WhatsApp send in the same batch.
                val uniqueRecipients = recipients.distinctBy {
                    "${it.notificationType.name}:${it.sourceId.trim()}"
                }
                var requested = 0
                var idempotentCount = 0
                var alreadySent = 0
                var registrationFailed = 0
                var skipped = recipients.size - uniqueRecipients.size
                val failureReasons = mutableListOf<String>()
                val workerEventTypes = linkedSetOf<NotificationEventType>()
                val deliveryRefs = mutableListOf<ManualNotificationSourceRef>()

                val currentTeacherId = _teacherId.value.takeIf { it.isNotBlank() }
                    ?: teacherRepository.fetchCurrentTeacher()?.id?.takeIf { it.isNotBlank() }
                    ?: "teacher"

                val eligibleRecipients = uniqueRecipients.filter { recipient ->
                    val valid = !recipient.parentPhone.isNullOrBlank() &&
                        recipient.sourceId.isNotBlank() &&
                        recipient.studentId.isNotBlank()
                    if (!valid) skipped++
                    valid
                }
                val eligibleRefs = eligibleRecipients.map { recipient ->
                    ManualNotificationSourceRef(recipient.notificationType.name, recipient.sourceId)
                }
                deliveryRefs.addAll(eligibleRefs)

                if (eligibleRefs.isNotEmpty()) {
                    notificationEventRepository.requestManualNotificationBatch(
                        items = eligibleRefs,
                        requestKeyPrefix = "manual:$currentTeacherId"
                    ).fold(
                        onSuccess = { batch ->
                            requested = batch.requestedCount
                            idempotentCount = batch.idempotentCount
                            alreadySent = batch.alreadySentCount
                            registrationFailed = batch.failedCount +
                                (eligibleRefs.size - batch.totalCount).coerceAtLeast(0)
                            batch.items
                                .filterNot { it.alreadySent }
                                .mapNotNull { item ->
                                    runCatching { NotificationEventType.valueOf(item.eventType) }.getOrNull()
                                }
                                .forEach(workerEventTypes::add)
                            if (batch.duplicateCount > 0) skipped += batch.duplicateCount
                        },
                        onFailure = { error ->
                            // The single database transaction may have committed even if the
                            // HTTP response was lost. Query every intended source below before
                            // classifying the batch; retrying uses the same deterministic keys.
                            registrationFailed = eligibleRefs.size
                            error.message?.takeIf { it.isNotBlank() }?.let(failureReasons::add)
                        }
                    )
                }

                val uniqueRefs = deliveryRefs.distinctBy {
                    "${it.eventType.uppercase()}:${it.sourceId}"
                }
                _lastBatchRefs.value = uniqueRefs

                // A worker call is only a processing trigger. Its aggregate success count
                // must never be used to mark every member of a batch as sent.
                var workerClaimed = 0
                var workerSucceeded = 0
                var workerFailed = 0
                val workerErrors = mutableListOf<String>()
                for (type in workerEventTypes) {
                    when (val worker = notificationEventRepository.triggerNotificationWorker(type.name)) {
                        is NotificationWorkerResult.Success -> {
                            workerClaimed += worker.claimedCount
                            workerSucceeded += worker.successCount
                            workerFailed += worker.failedCount
                        }
                        is NotificationWorkerResult.Error -> workerErrors.add(worker.message)
                        is NotificationWorkerResult.NoEligibleEvents -> Unit
                        is NotificationWorkerResult.Skipped -> Unit
                    }
                }

                var delivered = 0
                var pending = 0
                var providerFailed = 0
                var verificationError: String? = null

                if (uniqueRefs.isNotEmpty()) {
                    notificationEventRepository.getManualNotificationDeliveryStatus(uniqueRefs)
                        .onSuccess { status ->
                            delivered = status.deliveredCount.coerceIn(0, uniqueRefs.size)
                            pending = status.pendingCount.coerceAtLeast(0)
                            providerFailed = status.failedCount.coerceAtLeast(0)
                            registrationFailed = status.items.count { it.deliveryState == "NOT_FOUND" }

                            // Only DEVICE-or-better acknowledgement is shown as delivered.
                            val confirmedIds = status.items
                                .filter { it.deliveryState == "DELIVERED" }
                                .map { it.sourceId }
                                .toSet()
                            if (confirmedIds.isNotEmpty()) {
                                _alreadySentSourceIds.update { it + confirmedIds }
                            }
                            if (status.totalCount != uniqueRefs.size) {
                                verificationError = "عدد السجلات التي تم التحقق منها لا يطابق عدد الطلبات المسجلة"
                            }
                        }
                        .onFailure { error ->
                            verificationError = error.message ?: "تعذر قراءة حالة وصول الإشعارات"
                        }
                }

                val alreadyExistsCount = alreadySent + idempotentCount
                val unresolvedCount = (uniqueRefs.size - delivered - providerFailed).coerceAtLeast(0)
                val totalUnaccounted = (recipients.size - delivered - pending - providerFailed -
                    registrationFailed - skipped).coerceAtLeast(0)
                val allDeviceDelivered =
                    verificationError == null &&
                    uniqueRefs.isNotEmpty() &&
                    delivered == uniqueRefs.size &&
                    pending == 0 &&
                    providerFailed == 0 &&
                    registrationFailed == 0 &&
                    skipped == 0 &&
                    uniqueRefs.size == uniqueRecipients.size

                val finalStatus: NotificationDeliveryStatus
                val finalMessage: String
                when {
                    allDeviceDelivered -> {
                        finalStatus = NotificationDeliveryStatus.SENT
                        finalMessage = "تم تأكيد وصول جميع الإشعارات إلى أجهزة أولياء الأمور: $delivered من $delivered ✅"
                    }
                    verificationError != null -> {
                        finalStatus = if (uniqueRefs.isNotEmpty()) NotificationDeliveryStatus.QUEUED else NotificationDeliveryStatus.FAILED
                        finalMessage = buildString {
                            append("تم تسجيل $requested طلب جديد و$idempotentCount طلب قائم، لكن تعذر التحقق من وصولها الآن. ")
                            append("لم يتم اعتبار أي طلب غير مؤكد على أنه وصل. ")
                            append("سبب التحقق: $verificationError")
                            if (registrationFailed > 0) append("؛ فشل تسجيل $registrationFailed")
                            if (skipped > 0) append("؛ تم تخطي $skipped")
                        }
                    }
                    pending > 0 || unresolvedCount > 0 -> {
                        finalStatus = NotificationDeliveryStatus.QUEUED
                        finalMessage = buildString {
                            append("تأكيد وصول واتساب إلى أجهزة أولياء الأمور: $delivered من ${uniqueRefs.size}. ")
                            append("قيد الإرسال أو انتظار تأكيد الجهاز: $pending. ")
                            if (providerFailed > 0) append("فشل مؤكد: $providerFailed. ")
                            if (registrationFailed > 0) append("فشل تسجيل الطلب: $registrationFailed. ")
                            if (skipped > 0) append("تم التخطي: $skipped. ")
                            append("الطلبات غير المكتملة تظل ظاهرة في الطابور؛ لا تعِد إرسالها يدويًا الآن حتى لا تتكرر.")
                        }
                    }
                    registrationFailed > 0 || providerFailed > 0 || uniqueRefs.isEmpty() -> {
                        finalStatus = NotificationDeliveryStatus.FAILED
                        finalMessage = buildString {
                            append("لم يكتمل إرسال الدفعة. ")
                            append("وصل إلى أجهزة أولياء الأمور: $delivered. ")
                            append("فشل التسجيل: $registrationFailed. فشل واتساب المؤكد: $providerFailed. ")
                            if (skipped > 0) append("تم التخطي: $skipped. ")
                            if (failureReasons.isNotEmpty()) append(failureReasons.distinct().take(3).joinToString("؛ "))
                            if (workerErrors.isNotEmpty()) append("؛ معالج الإشعارات: ${workerErrors.distinct().take(2).joinToString("؛ ")}")
                        }
                    }
                    else -> {
                        finalStatus = NotificationDeliveryStatus.QUEUED
                        finalMessage = "تم حفظ الطلبات، لكن لا يوجد تأكيد كافٍ لاكتمال الدفعة. الوصول المؤكد: $delivered من ${uniqueRefs.size}."
                    }
                }

                val summary = NotificationBatchSummary(
                    totalCount = recipients.size,
                    createdCount = requested,
                    alreadyExistsCount = alreadyExistsCount,
                    failedCount = registrationFailed + providerFailed,
                    skippedCount = skipped,
                    message = if (totalUnaccounted > 0 && finalStatus != NotificationDeliveryStatus.SENT) {
                        "$finalMessage يوجد $totalUnaccounted سجل لم يُحسم وضعه بعد."
                    } else finalMessage,
                    deliveryStatus = finalStatus,
                    workerClaimedCount = workerClaimed,
                    workerSuccessCount = workerSucceeded,
                    workerFailedCount = workerFailed,
                    deliveredCount = delivered,
                    pendingDeliveryCount = pending,
                    providerFailedCount = providerFailed
                )
                _lastBatchSummary.value = summary
                _notificationStatus.value = finalStatus
                _notificationMessage.value = summary.message
                onComplete(summary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = "تعذر إكمال متابعة الإشعارات بأمان: ${error.message ?: "خطأ غير معروف"}. لم يتم إعلان نجاح أي رسالة غير مؤكدة."
                val summary = NotificationBatchSummary(
                    totalCount = recipients.size,
                    createdCount = 0,
                    alreadyExistsCount = 0,
                    failedCount = recipients.size,
                    skippedCount = 0,
                    message = message,
                    deliveryStatus = NotificationDeliveryStatus.FAILED
                )
                _lastBatchSummary.value = summary
                _notificationStatus.value = NotificationDeliveryStatus.FAILED
                _notificationMessage.value = message
                onComplete(summary)
            } finally {
                _isSendingNotification.value = false
            }
        }
    }

    fun sendAbsenceNotifications(targets: List<StudentDailyAttendance>, onComplete: (NotificationBatchSummary) -> Unit = {}) {
        val recipients = targets.mapNotNull { target ->
            val att = target.attendance ?: return@mapNotNull null
            if (att.status != AttendanceStatus.ABSENT || att.attendanceId.isBlank()) return@mapNotNull null
            NotificationRecipient(
                studentId = target.student.studentId, studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = att.attendanceId, notificationType = NotificationEventType.ABSENCE,
                previewDetails = "غائب في تاريخ ${att.date}"
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun sendRecitationNotifications(targets: List<StudentDailyRecitation>, onComplete: (NotificationBatchSummary) -> Unit = {}) {
        val recipients = targets.map { target ->
            NotificationRecipient(
                studentId = target.student.studentId, studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = target.recitation.recitationId, notificationType = NotificationEventType.RECITATION,
                previewDetails = "${target.recitation.title}: ${target.recitation.score}/${target.recitation.maxScore}"
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun sendExamNotifications(targets: List<StudentDailyExam>, onComplete: (NotificationBatchSummary) -> Unit = {}) {
        val recipients = targets.map { target ->
            NotificationRecipient(
                studentId = target.student.studentId, studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = target.exam.examId, notificationType = NotificationEventType.EXAM,
                previewDetails = "${target.exam.examName}: ${target.exam.score}/${target.exam.maxScore}"
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun sendIncompleteHomeworkNotifications(targets: List<StudentDailyHomework>, onComplete: (NotificationBatchSummary) -> Unit = {}) {
        val recipients = targets.mapNotNull { target ->
            if (target.homework.status != HomeworkStatus.NOT_COMPLETED || target.homework.homeworkId.isBlank()) return@mapNotNull null
            NotificationRecipient(
                studentId = target.student.studentId, studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = target.homework.homeworkId, notificationType = NotificationEventType.HOMEWORK,
                previewDetails = "${target.homework.title}: ${target.homework.status.labelAr}"
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun sendTargetedNotifications(
        eventType: NotificationEventType,
        targets: List<Pair<Student, String>>,
        onComplete: (NotificationBatchSummary) -> Unit = {}
    ) {
        val recipients = targets.map { (student, sourceId) ->
            NotificationRecipient(
                studentId = student.studentId, studentName = student.fullName,
                parentPhone = student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = sourceId, notificationType = eventType
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun clearNotificationMessage() {
        _notificationMessage.value = null
    }

    fun refreshLastBatchDeliveryStatus() {
        if (_isSendingNotification.value) return
        val refs = _lastBatchRefs.value
        val previous = _lastBatchSummary.value
        if (refs.isEmpty() || previous == null) return

        viewModelScope.launch {
            _isSendingNotification.value = true
            _notificationStatus.value = NotificationDeliveryStatus.SENDING
            try {
                notificationEventRepository.getManualNotificationDeliveryStatus(refs)
                    .onSuccess { status ->
                        val delivered = status.deliveredCount.coerceIn(0, refs.size)
                        val pending = status.pendingCount.coerceAtLeast(0)
                        val failed = status.failedCount.coerceAtLeast(0)
                        val hasExactCount = status.totalCount == refs.size && status.items.size == refs.size
                        val confirmedIds = status.items
                            .filter { it.deliveryState == "DELIVERED" }
                            .map { it.sourceId }
                            .toSet()
                        _alreadySentSourceIds.update { it + confirmedIds }

                        val deliveryStatus = when {
                            hasExactCount && delivered == refs.size && pending == 0 && failed == 0 ->
                                NotificationDeliveryStatus.SENT
                            hasExactCount && pending == 0 && failed > 0 ->
                                NotificationDeliveryStatus.FAILED
                            else -> NotificationDeliveryStatus.QUEUED
                        }
                        val message = when (deliveryStatus) {
                            NotificationDeliveryStatus.SENT ->
                                "تم تأكيد وصول كل الإشعارات إلى أجهزة أولياء الأمور: $delivered من ${refs.size} ✅"
                            NotificationDeliveryStatus.FAILED ->
                                "تأكيد وصول الأجهزة: $delivered من ${refs.size}، وفشل مؤكد: $failed. راجع حالات الفشل قبل أي إعادة إرسال."
                            else ->
                                "تأكيد وصول الأجهزة: $delivered من ${refs.size}. قيد الإرسال أو انتظار تأكيد واتساب: $pending. لم نحتسب أي رسالة غير مؤكدة على أنها وصلت."
                        }
                        val updated = previous.copy(
                            deliveredCount = delivered,
                            pendingDeliveryCount = pending,
                            providerFailedCount = failed,
                            failedCount = failed,
                            message = if (hasExactCount) message else "تعذر مطابقة عدد حالات التسليم مع عدد المستلمين؛ لا يمكن إعلان اكتمال الدفعة."
                                ,
                            deliveryStatus = if (hasExactCount) deliveryStatus else NotificationDeliveryStatus.QUEUED
                        )
                        _lastBatchSummary.value = updated
                        _notificationStatus.value = updated.deliveryStatus
                        _notificationMessage.value = updated.message
                    }
                    .onFailure { error ->
                        _notificationStatus.value = previous.deliveryStatus
                        _notificationMessage.value =
                            "تعذر تحديث حالة وصول الإشعارات: ${error.message ?: "خطأ غير معروف"}. لم يتم تغيير حالة أي مستلم."
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _notificationStatus.value = previous.deliveryStatus
                _notificationMessage.value =
                    "تعذر تحديث حالة وصول الإشعارات: ${error.message ?: "خطأ غير معروف"}."
            } finally {
                _isSendingNotification.value = false
            }
        }
    }

    fun clearBatchSummary() {
        _lastBatchSummary.value = null
        _lastBatchRefs.value = emptyList()
    }

    internal fun calculateTopStudents(
        allStudents: List<Student>,
        allRecitations: List<Recitation>,
        allExams: List<Exam>,
        allHomework: List<Homework>,
        allAttendance: List<Attendance>,
        gradeId: String?,
        groupId: String?,
        mode: TopStudentsMode,
        allGrades: List<Grade>,
        allGroups: List<Group>,
        startDateStr: String? = null,
        endDateStr: String? = null
    ): TopStudentsReportData = ReportsAnalyticsCalculator.calculateTopStudents(
        allStudents, allRecitations, allExams, allHomework, allAttendance,
        gradeId, groupId, mode, allGrades, allGroups, startDateStr, endDateStr
    )
}
