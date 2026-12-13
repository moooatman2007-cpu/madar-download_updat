package com.example.ui.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.*
import com.example.data.auth.AccountSessionManager
import com.example.data.repository.*
import com.example.data.security.FinancialAuthorizationGrant
import com.example.data.security.FinancialAuthorizationScope
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinAuthorizeChangeResult
import com.example.data.security.PinAuthorizeSetupResult
import com.example.data.security.PinAuthorizeVerifyResult
import com.example.data.security.PinVerifyResult
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate

private data class BaseFilterParams(
    val tab: ReportsTab,
    val selectedSection: ReportsSection,
    val selectedAttendanceSubTab: AttendanceSubTab,
    val selectedTopRiskSubTab: TopRiskSubTab,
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
    val homework: List<Homework>,
    val payments: List<LessonPayment>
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
    val alreadySentSourceIds: Set<String>,
    val isSnapshotExpanded: Boolean,
    val showQuickActionsHub: Boolean,
    val financeLoadError: String?,
    val financialPrivacy: FinancialPrivacyUiState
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
    private val monthlyReportRepository: MonthlyReportRepository = RepositoryProvider.monthlyReportRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository,
    private val pinManager: FinancialPrivacyPinManager? = RepositoryProvider.financialPrivacyPinManager
) : ViewModel() {

    companion object {
        const val MIN_RECITATIONS_REQUIRED = 3
        const val MIN_EXAMS_REQUIRED = 3
        const val MIN_HOMEWORK_REQUIRED = 3
    }

    private val _selectedTab = MutableStateFlow(ReportsTab.GROUP_DAILY)
    private val _selectedSection = MutableStateFlow(ReportsSection.ATTENDANCE)
    private val _selectedAttendanceSubTab = MutableStateFlow(AttendanceSubTab.GROUP)
    private val _selectedTopRiskSubTab = MutableStateFlow(TopRiskSubTab.TOP)
    private val _isSnapshotExpanded = MutableStateFlow(false)
    private val _showQuickActionsHub = MutableStateFlow(false)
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
    private var lastBatchDeliveryItems: List<ManualNotificationDeliveryStatusQueryItem> = emptyList()
    private var lastBatchDeliverySources: Map<String, String> = emptyMap()
    private var batchDeliveryMonitorJob: Job? = null
    private var batchDeliveryMonitorGeneration: Long = 0L
    private val _alreadySentSourceIds = MutableStateFlow<Set<String>>(emptySet())
    private val _isLoading = MutableStateFlow(false)
    private val _loadError = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val _financeLoadError = MutableStateFlow<String?>(null)
    private val _financialPrivacy = MutableStateFlow(initialFinancialPrivacyState())
    private val _teacherId = MutableStateFlow("")
    @Volatile
    private var currentExportAuthorization: FinancialAuthorizationGrant? = null
    @Volatile
    private var lastKnownSessionEpoch: Long = AccountSessionManager.currentSessionEpoch()

    private val _uiState = MutableStateFlow(ReportsUiState())
    val uiState: StateFlow<ReportsUiState> = _uiState.asStateFlow()

    init {
        observeSessionChanges()
        loadData()
        performRefresh(force = true)
    }

    private fun observeSessionChanges() {
        viewModelScope.launch {
            AccountSessionManager.sessionEpochFlow.collect { epoch ->
                if (epoch != lastKnownSessionEpoch) {
                    lastKnownSessionEpoch = epoch
                    lockFinanceTotals()
                    refreshFinancialPrivacyState()
                }
            }
        }
    }

    fun activeExportAuthorizationOrNull(): FinancialAuthorizationGrant? {
        val manager = pinManager ?: return null
        val grant = currentExportAuthorization ?: return null
        val valid = runCatching {
            manager.validateAuthorization(grant, FinancialAuthorizationScope.FINANCIAL_EXPORT)
        }.getOrDefault(false)
        if (!valid) {
            currentExportAuthorization = null
            if (_financialPrivacy.value.isUnlocked) {
                _financialPrivacy.value = _financialPrivacy.value.copy(isUnlocked = false)
            }
            return null
        }
        return grant
    }

    fun pinManagerForExport(): FinancialPrivacyPinManager? = pinManager

    private fun revokeAndClearFinanceAuthorization() {
        val grant = currentExportAuthorization
        currentExportAuthorization = null
        runCatching { pinManager?.revokeAuthorization(grant) }
    }

    private fun initialFinancialPrivacyState(): FinancialPrivacyUiState {
        val manager = pinManager ?: return FinancialPrivacyUiState(
            isPinConfigured = false,
            isUnlocked = false
        )
        val configured = try { manager.isPinConfigured() } catch (_: Exception) { false }
        val lockout = try { manager.getLockoutStatus().remainingSeconds } catch (_: Exception) { 0L }
        return FinancialPrivacyUiState(
            isPinConfigured = configured,
            isUnlocked = false,
            lockoutRemainingSeconds = lockout
        )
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
                val previousTeacherId = _teacherId.value
                _teacherId.value = teacherId
                if (previousTeacherId.isNotEmpty() && previousTeacherId != teacherId) {
                    lockFinanceTotals()
                }
                refreshFinancialPrivacyState()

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
                    val paymentsDef = async(ioDispatcher) {
                        paymentRepository.fetchMonthlyPaymentsResult(_selectedYear.value, _selectedMonth.value)
                    }

                    val firstError = groupsDef.await().exceptionOrNull()
                        ?: gradesDef.await().exceptionOrNull()
                        ?: studentsDef.await().exceptionOrNull()
                        ?: attendanceDef.await().exceptionOrNull()
                        ?: recitationsDef.await().exceptionOrNull()
                        ?: examsDef.await().exceptionOrNull()
                        ?: homeworkDef.await().exceptionOrNull()

                    val paymentsError = paymentsDef.await().exceptionOrNull()
                    _financeLoadError.value = paymentsError?.toArabicErrorMessage()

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
            val sectionPart = combine(_selectedSection, _selectedAttendanceSubTab, _selectedTopRiskSubTab) { sec, attSub, topSub ->
                Triple(sec, attSub, topSub)
            }
            val basePart1 = combine(_selectedTab, _isMonthlyReportMode, _quickActionScope, _selectedDate, _startDate) { tab, monthly, scope, date, start ->
                listOf<Any?>(tab, monthly, scope, date, start)
            }
            val basePart2 = combine(_endDate, _selectedMonth, _selectedYear, _monthlyGradeFilterId, _monthlyGroupFilterId) { end, m, y, mGrade, mGroup ->
                listOf<Any?>(end, m, y, mGrade, mGroup)
            }
            val basePart3 = combine(_selectedStudentId, _selectedGradeId, _selectedGroupId, _groupReportMode, _topStudentsMode) { st, gr, gp, gMode, tMode ->
                listOf<Any?>(st, gr, gp, gMode, tMode)
            }

            val paramsFlow = combine(sectionPart, basePart1, basePart2, basePart3) { sec, p1, p2, p3 ->
                BaseFilterParams(
                    tab = p1[0] as ReportsTab,
                    selectedSection = sec.first,
                    selectedAttendanceSubTab = sec.second,
                    selectedTopRiskSubTab = sec.third,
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
                combine(
                    recitationRepository.getAllRecitationsForTeacher(),
                    examRepository.getAllExamsForTeacher(),
                    homeworkRepository.getHomeworkForTeacher(),
                    paymentRepository.observeAllPaymentsForTeacher()
                        // Finance data is optional for the first render; do not block attendance,
                        // homework, exams, or recitations while the local/remote payment stream starts.
                        .onStart { emit(emptyList()) }
                        .catch { emit(emptyList()) }
                ) { rec, ex, hw, pay ->
                    listOf(rec, ex, hw, pay)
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
                    homework = p2[2] as List<Homework>,
                    payments = p2[3] as List<LessonPayment>
                )
            }

            val extraOverlayFlow = combine(
                _isSnapshotExpanded,
                _showQuickActionsHub,
                _financeLoadError,
                _financialPrivacy
            ) { expanded, showHub, finErr, privacy ->
                listOf<Any?>(expanded, showHub, finErr, privacy)
            }

            val overlayFlow = combine(
                combine(_isLoading, _loadError, _activeQuickAction, _currentMonthlyReport) { loading, err, qa, mr ->
                    listOf<Any?>(loading, err, qa, mr)
                },
                combine(_isSendingNotification, _notificationMessage, _notificationStatus, _lastBatchSummary, _alreadySentSourceIds) { sending, msg, status, summary, sentIds ->
                    listOf<Any?>(sending, msg, status, summary, sentIds)
                },
                extraOverlayFlow
            ) { o1, o2, o3 ->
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
                    alreadySentSourceIds = o2[4] as Set<String>,
                    isSnapshotExpanded = o3[0] as Boolean,
                    showQuickActionsHub = o3[1] as Boolean,
                    financeLoadError = o3[2] as String?,
                    financialPrivacy = o3[3] as FinancialPrivacyUiState
                )
            }

            combine(paramsFlow, repoDataFlow, _teacherId, overlayFlow) { params, repo, teacherId, overlay ->
                val grantValid = overlay.financialPrivacy.isUnlocked &&
                    currentExportAuthorization != null &&
                    (pinManager?.validateAuthorization(
                        currentExportAuthorization,
                        FinancialAuthorizationScope.FINANCIAL_EXPORT
                    ) == true)
                val effectivePrivacy = if (grantValid == overlay.financialPrivacy.isUnlocked) {
                    overlay.financialPrivacy
                } else {
                    overlay.financialPrivacy.copy(isUnlocked = false)
                }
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
                        homework = repo.homework,
                        payments = if (grantValid) repo.payments else emptyList(),
                        includeFinanceSummaries = grantValid,
                        selectedSection = params.selectedSection,
                        selectedAttendanceSubTab = params.selectedAttendanceSubTab,
                        selectedTopRiskSubTab = params.selectedTopRiskSubTab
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
                    alreadySentSourceIds = overlay.alreadySentSourceIds,
                    isSnapshotExpanded = overlay.isSnapshotExpanded,
                    showQuickActionsHub = overlay.showQuickActionsHub,
                    financeLoadError = overlay.financeLoadError,
                    financialPrivacy = effectivePrivacy
                )
            }.catch { e ->
                _loadError.value = e.toArabicErrorMessage() to e.isOfflineOrNetworkError()
                _isLoading.value = false
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    fun selectSection(section: ReportsSection) {
        _selectedSection.value = section
        when (section) {
            ReportsSection.ATTENDANCE -> {
                _isMonthlyReportMode.value = false
                _selectedTab.value = when (_selectedAttendanceSubTab.value) {
                    AttendanceSubTab.TEACHER -> ReportsTab.TEACHER_DAILY
                    AttendanceSubTab.GROUP -> ReportsTab.GROUP_DAILY
                    AttendanceSubTab.GRADE -> ReportsTab.GRADE_DAILY
                }
            }
            ReportsSection.PERFORMANCE -> {
                _isMonthlyReportMode.value = false
            }
            ReportsSection.STUDENTS -> {
                _isMonthlyReportMode.value = false
                _selectedTab.value = ReportsTab.STUDENT
            }
            ReportsSection.TOP_AND_AT_RISK -> {
                _isMonthlyReportMode.value = false
                _selectedTab.value = ReportsTab.TOP_STUDENTS
            }
            ReportsSection.FINANCE -> {
                _isMonthlyReportMode.value = false
                refreshPaymentsForSelectedMonth()
            }
            ReportsSection.MONTHLY_EXPORT -> {
                _isMonthlyReportMode.value = true
                _selectedTab.value = ReportsTab.STUDENT
                fetchMonthlyReportForStudent(_selectedStudentId.value, _selectedYear.value, _selectedMonth.value)
            }
        }
    }

    fun selectAttendanceSubTab(subTab: AttendanceSubTab) {
        _selectedAttendanceSubTab.value = subTab
        _selectedSection.value = ReportsSection.ATTENDANCE
        _isMonthlyReportMode.value = false
        _selectedTab.value = when (subTab) {
            AttendanceSubTab.TEACHER -> ReportsTab.TEACHER_DAILY
            AttendanceSubTab.GROUP -> ReportsTab.GROUP_DAILY
            AttendanceSubTab.GRADE -> ReportsTab.GRADE_DAILY
        }
    }

    fun selectTopRiskSubTab(subTab: TopRiskSubTab) {
        _selectedTopRiskSubTab.value = subTab
        _selectedSection.value = ReportsSection.TOP_AND_AT_RISK
        _isMonthlyReportMode.value = false
        _selectedTab.value = ReportsTab.TOP_STUDENTS
    }

    fun toggleSnapshotExpanded() {
        _isSnapshotExpanded.value = !_isSnapshotExpanded.value
    }

    fun openQuickActionsHub() {
        _showQuickActionsHub.value = true
    }

    fun closeQuickActionsHub() {
        _showQuickActionsHub.value = false
    }

    private fun refreshPaymentsForSelectedMonth() {
        viewModelScope.launch(ioDispatcher) {
            val result = paymentRepository.fetchMonthlyPaymentsResult(_selectedYear.value, _selectedMonth.value)
            _financeLoadError.value = result.exceptionOrNull()?.toArabicErrorMessage()
        }
    }

    fun requestFinanceUnlock() {
        val manager = pinManager ?: return
        val configured = manager.isPinConfigured()
        val lockout = manager.getLockoutStatus().remainingSeconds
        _financialPrivacy.value = _financialPrivacy.value.copy(
            isPinConfigured = configured,
            showPinScreen = true,
            pinMode = if (configured) FinancePinMode.UNLOCK else FinancePinMode.CREATE,
            pinError = null,
            lockoutRemainingSeconds = lockout
        )
    }

    fun requestFinanceChangePin() {
        val manager = pinManager ?: return
        if (!manager.isPinConfigured()) {
            requestFinanceUnlock()
            return
        }
        val lockout = manager.getLockoutStatus().remainingSeconds
        _financialPrivacy.value = _financialPrivacy.value.copy(
            isPinConfigured = true,
            showPinScreen = true,
            pinMode = FinancePinMode.CHANGE,
            pinError = null,
            lockoutRemainingSeconds = lockout
        )
    }

    fun dismissPinScreen() {
        _financialPrivacy.value = _financialPrivacy.value.copy(
            showPinScreen = false,
            pinError = null
        )
    }

    fun clearFinancePinError() {
        _financialPrivacy.value = _financialPrivacy.value.copy(pinError = null)
    }

    fun refreshFinancialPrivacyState() {
        val manager = pinManager ?: return
        val configured = runCatching { manager.isPinConfigured() }.getOrDefault(false)
        val lockout = runCatching { manager.getLockoutStatus().remainingSeconds }.getOrDefault(0L)
        val stillUnlocked = _financialPrivacy.value.isUnlocked &&
            currentExportAuthorization != null &&
            runCatching {
                manager.validateAuthorization(currentExportAuthorization, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            }.getOrDefault(false)
        if (!stillUnlocked) {
            currentExportAuthorization = null
        }
        val nextPrivacy = _financialPrivacy.value.copy(
            isPinConfigured = configured,
            isUnlocked = stillUnlocked,
            lockoutRemainingSeconds = lockout
        )
        _financialPrivacy.value = nextPrivacy
        if (!stillUnlocked) {
            _uiState.update { state ->
                state.copy(
                    financeSummary = FinanceSummaryData(year = state.selectedYear, month = state.selectedMonth),
                    currentMonthFinanceSummary = FinanceSummaryData(),
                    financialPrivacy = nextPrivacy
                )
            }
        }
    }

    fun refreshPinLockout() {
        refreshFinancialPrivacyState()
    }

    fun createFinancePin(pin: String, confirmPin: String): Boolean {
        val manager = pinManager ?: return false
        return when (val result = manager.createPinAndAuthorize(pin, confirmPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)) {
            is PinAuthorizeSetupResult.Success -> {
                currentExportAuthorization = result.grant
                _financialPrivacy.value = FinancialPrivacyUiState(
                    isPinConfigured = true,
                    isUnlocked = true,
                    showPinScreen = false,
                    pinMode = FinancePinMode.UNLOCK,
                    pinError = null,
                    lockoutRemainingSeconds = 0L
                )
                _notificationMessage.value = "تم حفظ رمز الخصوصية بنجاح."
                true
            }
            is PinAuthorizeSetupResult.ValidationError -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = result.messageAr,
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
            is PinAuthorizeSetupResult.SecurityStorageError -> {
                revokeAndClearFinanceAuthorization()
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    isUnlocked = false,
                    pinError = result.messageAr,
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
        }
    }

    fun unlockFinancePin(pin: String): Boolean {
        val manager = pinManager ?: return false
        return when (val result = manager.verifyPinAndAuthorize(pin, FinancialAuthorizationScope.FINANCIAL_EXPORT)) {
            is PinAuthorizeVerifyResult.Success -> {
                currentExportAuthorization = result.grant
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    isPinConfigured = true,
                    isUnlocked = true,
                    showPinScreen = false,
                    pinError = null,
                    lockoutRemainingSeconds = 0L
                )
                true
            }
            is PinAuthorizeVerifyResult.NotConfigured -> {
                revokeAndClearFinanceAuthorization()
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    isPinConfigured = false,
                    isUnlocked = false,
                    pinMode = FinancePinMode.CREATE,
                    pinError = "يرجى إنشاء رمز خصوصية أولًا."
                )
                false
            }
            is PinAuthorizeVerifyResult.WrongPin -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = "رمز الخصوصية غير صحيح. المتبقي قبل القفل المؤقت: ${result.remainingAttemptsBeforeLockout}.",
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
            is PinAuthorizeVerifyResult.LockedOut -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية.",
                    lockoutRemainingSeconds = result.remainingSeconds
                )
                false
            }
            is PinAuthorizeVerifyResult.SecurityStorageError -> {
                revokeAndClearFinanceAuthorization()
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    isUnlocked = false,
                    pinError = result.messageAr,
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
        }
    }

    fun verifyFinancePin(currentPin: String): Boolean {
        val manager = pinManager ?: return false
        return when (val result = manager.verifyPin(currentPin)) {
            is PinVerifyResult.Success -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = null,
                    lockoutRemainingSeconds = 0L
                )
                true
            }
            is PinVerifyResult.NotConfigured -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    isPinConfigured = false,
                    pinError = "لا يوجد رمز خصوصية مسجّل."
                )
                false
            }
            is PinVerifyResult.WrongPin -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = "الرمز الحالي غير صحيح. المتبقي قبل القفل المؤقت: ${result.remainingAttemptsBeforeLockout}.",
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
            is PinVerifyResult.LockedOut -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية.",
                    lockoutRemainingSeconds = result.remainingSeconds
                )
                false
            }
            is PinVerifyResult.SecurityStorageError -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = result.messageAr,
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
        }
    }

    fun changeFinancePin(currentPin: String, newPin: String, confirmNewPin: String): Boolean {
        val manager = pinManager ?: return false
        return when (val result = manager.changePinAndAuthorize(currentPin, newPin, confirmNewPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)) {
            is PinAuthorizeChangeResult.Success -> {
                currentExportAuthorization = result.grant
                _financialPrivacy.value = FinancialPrivacyUiState(
                    isPinConfigured = true,
                    isUnlocked = true,
                    showPinScreen = false,
                    pinMode = FinancePinMode.UNLOCK,
                    pinError = null,
                    lockoutRemainingSeconds = 0L
                )
                _notificationMessage.value = "تم تغيير رمز الخصوصية بنجاح."
                true
            }
            is PinAuthorizeChangeResult.NotConfigured -> {
                revokeAndClearFinanceAuthorization()
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    isPinConfigured = false,
                    isUnlocked = false,
                    pinMode = FinancePinMode.CREATE,
                    pinError = "لا يوجد رمز مسجّل. أنشئ رمزًا جديدًا."
                )
                false
            }
            is PinAuthorizeChangeResult.CurrentPinWrong -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = "الرمز الحالي غير صحيح. المتبقي قبل القفل المؤقت: ${result.remainingAttemptsBeforeLockout}.",
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
            is PinAuthorizeChangeResult.LockedOut -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${result.remainingSeconds} ثانية.",
                    lockoutRemainingSeconds = result.remainingSeconds
                )
                false
            }
            is PinAuthorizeChangeResult.NewPinInvalid -> {
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    pinError = result.messageAr,
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
            is PinAuthorizeChangeResult.SecurityStorageError -> {
                revokeAndClearFinanceAuthorization()
                _financialPrivacy.value = _financialPrivacy.value.copy(
                    isUnlocked = false,
                    pinError = result.messageAr,
                    lockoutRemainingSeconds = manager.getLockoutStatus().remainingSeconds
                )
                false
            }
        }
    }

    fun lockFinanceTotals() {
        revokeAndClearFinanceAuthorization()
        val lockedPrivacy = _financialPrivacy.value.copy(
            isUnlocked = false,
            showPinScreen = false,
            pinError = null
        )
        _financialPrivacy.value = lockedPrivacy
        _uiState.update { state ->
            state.copy(
                financeSummary = FinanceSummaryData(year = state.selectedYear, month = state.selectedMonth),
                currentMonthFinanceSummary = FinanceSummaryData(),
                financialPrivacy = lockedPrivacy
            )
        }
    }

    fun resetFinancePinAfterReauth() {
        val manager = pinManager ?: return
        revokeAndClearFinanceAuthorization()
        manager.resetPinAfterVerifiedReauth()
        val resetPrivacy = FinancialPrivacyUiState(
            isPinConfigured = false,
            isUnlocked = false,
            showPinScreen = true,
            pinMode = FinancePinMode.CREATE,
            pinError = null,
            lockoutRemainingSeconds = 0L
        )
        _financialPrivacy.value = resetPrivacy
        _uiState.update { state ->
            state.copy(
                financeSummary = FinanceSummaryData(year = state.selectedYear, month = state.selectedMonth),
                currentMonthFinanceSummary = FinanceSummaryData(),
                financialPrivacy = resetPrivacy
            )
        }
        _notificationMessage.value = "تم التحقق من الحساب. أنشئ رمز خصوصية جديدًا الآن."
    }

    fun selectTab(tab: ReportsTab) {
        _isMonthlyReportMode.value = false
        _selectedTab.value = tab
        when (tab) {
            ReportsTab.GROUP_DAILY -> {
                _selectedSection.value = ReportsSection.ATTENDANCE
                _selectedAttendanceSubTab.value = AttendanceSubTab.GROUP
            }
            ReportsTab.GRADE_DAILY -> {
                _selectedSection.value = ReportsSection.ATTENDANCE
                _selectedAttendanceSubTab.value = AttendanceSubTab.GRADE
            }
            ReportsTab.TEACHER_DAILY -> {
                _selectedSection.value = ReportsSection.ATTENDANCE
                _selectedAttendanceSubTab.value = AttendanceSubTab.TEACHER
            }
            ReportsTab.STUDENT -> {
                _selectedSection.value = ReportsSection.STUDENTS
            }
            ReportsTab.TOP_STUDENTS -> {
                _selectedSection.value = ReportsSection.TOP_AND_AT_RISK
                _selectedTopRiskSubTab.value = TopRiskSubTab.TOP
            }
        }
    }

    fun setMonthlyReportMode(enabled: Boolean) {
        _isMonthlyReportMode.value = enabled
        if (enabled) {
            _selectedTab.value = ReportsTab.STUDENT
            _selectedSection.value = ReportsSection.MONTHLY_EXPORT
            fetchMonthlyReportForStudent(_selectedStudentId.value, _selectedYear.value, _selectedMonth.value)
        } else {
            _selectedSection.value = ReportsSection.STUDENTS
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
        refreshPaymentsForSelectedMonth()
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

    private suspend fun pollNotificationDeviceDelivery(
        items: List<ManualNotificationDeliveryStatusQueryItem>,
        maxChecks: Int = 7
    ): ManualNotificationDeliveryStatus? {
        var latest: ManualNotificationDeliveryStatus? = null
        for (index in 0 until maxChecks) {
            val result = notificationEventRepository.getManualNotificationDeliveryStatus(items)
            if (result.isSuccess) {
                val candidate = result.getOrThrow()
                if (
                    candidate.inputCount != items.size ||
                    candidate.totalCount != items.size ||
                    candidate.items.size != items.size
                ) {
                    // Never trust a partial status response as a complete batch receipt.
                    if (index < maxChecks - 1) delay(5_000)
                    continue
                }
                latest = candidate
                val status = candidate
                val terminalCount = status.deliveredCount + status.failedCount + status.missingCount
                if (
                    status.allDeviceDelivered ||
                    (status.pendingCount == 0 && status.serverSentCount == 0 && terminalCount >= status.totalCount)
                ) {
                    return status
                }
            } else {
                val error = result.exceptionOrNull()
                if (error is UnsupportedOperationException) return latest
            }
            if (index < maxChecks - 1) delay(5_000)
        }
        return latest
    }

    private fun startBatchDeliveryMonitor(
        items: List<ManualNotificationDeliveryStatusQueryItem>,
        sourceIdsByEventId: Map<String, String>,
        expectedCount: Int,
        generation: Long
    ) {
        if (items.isEmpty() || expectedCount <= 0) return
        batchDeliveryMonitorJob?.cancel()
        batchDeliveryMonitorJob = viewModelScope.launch {
            val deadline = System.currentTimeMillis() + 30L * 60L * 1000L
            var consecutiveErrors = 0

            while (isActive && generation == batchDeliveryMonitorGeneration && System.currentTimeMillis() < deadline) {
                delay(10_000L)
                if (generation != batchDeliveryMonitorGeneration) return@launch

                val result = notificationEventRepository.getManualNotificationDeliveryStatus(items)
                if (result.isFailure) {
                    val error = result.exceptionOrNull()
                    if (error is UnsupportedOperationException) return@launch
                    consecutiveErrors += 1
                    if (consecutiveErrors >= 3) {
                        _notificationStatus.value = NotificationDeliveryStatus.QUEUED
                        _notificationMessage.value = "الدفعة محفوظة، لكن تعذر تحديث تأكيدات واتساب مؤقتًا. سيستمر العامل في المعالجة، ولم نعلن نجاحًا."
                    }
                    continue
                }
                val delivery = result.getOrThrow()

                if (
                    delivery.inputCount != items.size ||
                    delivery.totalCount != expectedCount ||
                    delivery.items.size != items.size
                ) {
                    consecutiveErrors += 1
                    _notificationStatus.value = NotificationDeliveryStatus.QUEUED
                    _notificationMessage.value = "تم تسجيل الدفعة، لكن رد حالة التسليم غير مكتمل. نعيد التحقق دون اعتبار أي مستلم ناجحًا."
                    continue
                }
                consecutiveErrors = 0

                val deliveredCount = delivery.deliveredCount
                val readCount = delivery.readCount
                val serverSentCount = delivery.serverSentCount
                val failedCount = delivery.failedCount + delivery.missingCount
                val allConfirmed = delivery.allDeviceDelivered &&
                    delivery.totalCount == expectedCount &&
                    delivery.inputCount == expectedCount &&
                    delivery.items.size == expectedCount &&
                    deliveredCount == expectedCount &&
                    failedCount == 0
                val terminalFailure = delivery.pendingCount == 0 &&
                    delivery.serverSentCount == 0 &&
                    failedCount > 0

                val nextStatus = when {
                    allConfirmed -> NotificationDeliveryStatus.SENT
                    terminalFailure -> NotificationDeliveryStatus.FAILED
                    else -> NotificationDeliveryStatus.QUEUED
                }

                val nextMessage = when {
                    allConfirmed -> "تم تأكيد وصول جميع الإشعارات إلى أجهزة أولياء الأمور: $deliveredCount من $expectedCount ✅"
                    terminalFailure -> "انتهت معالجة الدفعة دون اكتمالها. تأكد وصول $deliveredCount من $expectedCount، وفشل/مفقود $failedCount. لا توجد رسائل معلقة."
                    else -> buildString {
                        append("متابعة الدفعة تلقائيًا: وصل إلى الأجهزة $deliveredCount من $expectedCount.")
                        if (serverSentCount > 0) append(" أرسل خادم واتساب $serverSentCount وينتظر تأكيد الجهاز.")
                        if (delivery.pendingCount > 0) append(" قيد المعالجة أو في قائمة الانتظار ${delivery.pendingCount}.")
                        if (failedCount > 0) append(" فشل مؤقت/نهائي حتى الآن $failedCount.")
                        append(" لن نعلن الاكتمال قبل تأكيد كل مستلم.")
                    }
                }

                val deliveredEventIds = delivery.items
                    .filter { it.status == "DEVICE_DELIVERED" || it.status == "READ" }
                    .map { it.eventId }
                    .toSet()
                if (deliveredEventIds.isNotEmpty()) {
                    val deliveredSources = deliveredEventIds.mapNotNull(sourceIdsByEventId::get).toSet()
                    if (deliveredSources.isNotEmpty()) {
                        _alreadySentSourceIds.update { it + deliveredSources }
                    }
                }

                _lastBatchSummary.update { current ->
                    current?.copy(
                        message = nextMessage,
                        deliveryStatus = nextStatus,
                        deviceDeliveredCount = deliveredCount,
                        deviceReadCount = readCount,
                        serverSentCount = serverSentCount,
                        failedCount = failedCount,
                        pendingDeliveryCount = delivery.pendingCount,
                        missingDeliveryCount = delivery.missingCount
                    )
                }
                _notificationStatus.value = nextStatus
                _notificationMessage.value = nextMessage

                if (allConfirmed || terminalFailure) return@launch

                // Only pending or explicit WAHA ACK errors need another worker cycle.
                // SERVER_SENT waits for message.ack and is never resent just because ACK is late.
                val needsAnotherWorkerCycle = delivery.items.any {
                    it.status == "PENDING" || it.status == "ACK_ERROR"
                }
                if (needsAnotherWorkerCycle) {
                    when (val worker = notificationEventRepository.triggerNotificationWorker()) {
                        is NotificationWorkerResult.Error -> {
                            _notificationMessage.value = "$nextMessage تعذر تشغيل دورة العامل التالية مؤقتًا: ${worker.message}"
                        }
                        is NotificationWorkerResult.NoEligibleEvents -> Unit
                        is NotificationWorkerResult.Skipped -> Unit
                        is NotificationWorkerResult.Success -> Unit
                    }
                }
            }

            if (generation == batchDeliveryMonitorGeneration) {
                val current = _lastBatchSummary.value
                if (current != null &&
                    current.deliveryStatus != NotificationDeliveryStatus.SENT &&
                    current.deliveryStatus != NotificationDeliveryStatus.FAILED
                ) {
                    val delivered = current.deviceDeliveredCount
                    val msg = "انتهت مهلة المتابعة داخل التطبيق. تأكد وصول $delivered من $expectedCount فقط؛ الباقي لم يحصل على تأكيد جهاز بعد، وسيواصل Cron معالجة الطلبات المؤهلة. لم نعلن نجاح الدفعة."
                    _lastBatchSummary.value = current.copy(
                        message = msg,
                        deliveryStatus = NotificationDeliveryStatus.QUEUED
                    )
                    _notificationStatus.value = NotificationDeliveryStatus.QUEUED
                    _notificationMessage.value = msg
                }
            }
        }
    }
    fun sendMonthlyReportNotification(
        student: Student,
        report: MonthlyReport,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        if (_isSendingNotification.value) return
        batchDeliveryMonitorJob?.cancel()
        val deliveryMonitorGeneration = ++batchDeliveryMonitorGeneration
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
                val request = ManualNotificationBatchRequest(
                    eventType = NotificationEventType.MONTHLY_REPORT.name,
                    sourceId = report.reportId,
                    requestKey = "manual:$teacherId:MONTHLY_REPORT:${report.reportId}"
                )
                val batch = notificationEventRepository.requestManualNotificationBatch(listOf(request))
                    .getOrElse { err ->
                        val msg = "فشل تسجيل طلب إشعار التقرير الشهري: ${err.message ?: "خطأ غير معروف"}"
                        _notificationStatus.value = NotificationDeliveryStatus.FAILED
                        _notificationMessage.value = msg
                        onComplete(false, msg)
                        return@launch
                    }

                if (batch.totalCount != 1 || batch.items.size != 1) {
                    val msg = "رد قاعدة البيانات غير مكتمل: لم يتم تسجيل إشعار التقرير مرة واحدة بالضبط."
                    _notificationStatus.value = NotificationDeliveryStatus.FAILED
                    _notificationMessage.value = msg
                    onComplete(false, msg)
                    return@launch
                }

                val item = batch.items.single()
                val monthlyDeliveryItems = listOf(
                    ManualNotificationDeliveryStatusQueryItem(item.eventType, item.eventId)
                )
                lastBatchDeliveryItems = monthlyDeliveryItems
                lastBatchDeliverySources = mapOf(item.eventId to report.reportId)
                _notificationStatus.value = NotificationDeliveryStatus.SENDING
                var workerError: String? = null
                if (!item.alreadySent) {
                    when (val result = notificationEventRepository.triggerNotificationWorker(NotificationEventType.MONTHLY_REPORT.name)) {
                        is NotificationWorkerResult.Error -> workerError = result.message
                        is NotificationWorkerResult.NoEligibleEvents -> workerError = result.message
                        is NotificationWorkerResult.Skipped -> workerError = result.reason
                        is NotificationWorkerResult.Success -> Unit
                    }
                }

                val delivery = pollNotificationDeviceDelivery(monthlyDeliveryItems)
                when {
                    delivery?.allDeviceDelivered == true &&
                        delivery.inputCount == 1 &&
                        delivery.totalCount == 1 &&
                        delivery.items.size == 1 &&
                        delivery.deliveredCount == 1 &&
                        delivery.failedCount == 0 &&
                        delivery.missingCount == 0 -> {
                        _alreadySentSourceIds.update { it + report.reportId }
                        val msg = "تم تأكيد وصول إشعار التقرير الشهري إلى جهاز ولي الأمر ✅"
                        _notificationStatus.value = NotificationDeliveryStatus.SENT
                        _notificationMessage.value = msg
                        onComplete(true, msg)
                    }
                    delivery != null &&
                        delivery.pendingCount == 0 &&
                        delivery.serverSentCount == 0 &&
                        (delivery.failedCount > 0 || delivery.missingCount > 0) -> {
                        val msg = "لم يكتمل وصول إشعار التقرير الشهري. وصل إلى الجهاز: ${delivery.deliveredCount}/1، فشل: ${delivery.failedCount}، غير موجود: ${delivery.missingCount}."
                        _notificationStatus.value = NotificationDeliveryStatus.FAILED
                        _notificationMessage.value = msg
                        onComplete(false, msg)
                    }
                    else -> {
                        val sentToServer = delivery?.serverSentCount ?: 0
                        val msg = buildString {
                            append("تم تسجيل إشعار التقرير الشهري، لكن لم يصل تأكيد وصوله لجهاز ولي الأمر بعد.")
                            if (sentToServer > 0) append(" واتساب أكد استلامه من الخادم فقط.")
                            workerError?.takeIf { it.isNotBlank() }?.let { append(" تفاصيل المعالج: $it") }
                        }
                        _notificationStatus.value = NotificationDeliveryStatus.QUEUED
                        _notificationMessage.value = msg
                        _lastBatchSummary.value = NotificationBatchSummary(
                            totalCount = 1,
                            createdCount = batch.requestedCount,
                            alreadyExistsCount = batch.idempotentCount + batch.alreadySentCount,
                            failedCount = delivery?.failedCount ?: 0,
                            skippedCount = 0,
                            message = msg,
                            deliveryStatus = NotificationDeliveryStatus.QUEUED,
                            deviceDeliveredCount = delivery?.deliveredCount ?: 0,
                            deviceReadCount = delivery?.readCount ?: 0,
                            serverSentCount = delivery?.serverSentCount ?: 0,
                            pendingDeliveryCount = delivery?.pendingCount ?: 1,
                            missingDeliveryCount = delivery?.missingCount ?: 0
                        )
                        startBatchDeliveryMonitor(
                            monthlyDeliveryItems,
                            lastBatchDeliverySources,
                            expectedCount = 1,
                            generation = deliveryMonitorGeneration
                        )
                        onComplete(false, msg)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = "فشل فحص تسليم إشعار التقرير الشهري: ${e.message ?: "خطأ غير معروف"}"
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

        batchDeliveryMonitorJob?.cancel()
        val deliveryMonitorGeneration = ++batchDeliveryMonitorGeneration
        viewModelScope.launch {
            _isSendingNotification.value = true
            try {
                val invalidRecipients = recipients.filter {
                    it.parentPhone.isNullOrBlank() || it.sourceId.isBlank() || it.studentId.isBlank()
                }
                val duplicateCount = recipients.size -
                    recipients.distinctBy { it.notificationType.name to it.sourceId }.size
                val overLimit = recipients.size > 500

                // Fail closed: never send a partial selection. If 1 of 100 has a
                // missing phone/ID, duplicate source, or the batch exceeds the DB
                // limit, register and send zero messages until the teacher fixes it.
                if (invalidRecipients.isNotEmpty() || duplicateCount > 0 || overLimit) {
                    val missingPhones = recipients.count { it.parentPhone.isNullOrBlank() }
                    val missingIds = recipients.count { it.sourceId.isBlank() || it.studentId.isBlank() }
                    val msg = buildString {
                        append("لم يتم تسجيل أو إرسال أي إشعار. تم إيقاف الدفعة بالكامل قبل الإرسال.")
                        if (missingPhones > 0) append(" أرقام هواتف ناقصة: $missingPhones.")
                        if (missingIds > 0) append(" سجلات بمعرّفات ناقصة: $missingIds.")
                        if (duplicateCount > 0) append(" سجلات مكررة: $duplicateCount.")
                        if (overLimit) append(" الحد الأقصى للدفعة الواحدة 500 إشعار.")
                    }
                    val status = if (missingPhones > 0) {
                        NotificationDeliveryStatus.NO_PHONE
                    } else {
                        NotificationDeliveryStatus.FAILED
                    }
                    val summary = NotificationBatchSummary(
                        totalCount = recipients.size,
                        createdCount = 0,
                        alreadyExistsCount = 0,
                        failedCount = 0,
                        skippedCount = recipients.size,
                        message = msg,
                        deliveryStatus = status
                    )
                    _lastBatchSummary.value = summary
                    _notificationStatus.value = status
                    _notificationMessage.value = msg
                    onComplete(summary)
                    return@launch
                }

                val uniqueRecipients = recipients
                val skipped = 0

                val currentTeacherId = _teacherId.value.takeIf { it.isNotBlank() }
                    ?: teacherRepository.fetchCurrentTeacher()?.id?.takeIf { it.isNotBlank() }
                    ?: "teacher"
                val requestItems = uniqueRecipients.map { recipient ->
                    ManualNotificationBatchRequest(
                        eventType = recipient.notificationType.name,
                        sourceId = recipient.sourceId,
                        requestKey = "manual:$currentTeacherId:${recipient.notificationType.name}:${recipient.sourceId}"
                    )
                }

                _notificationStatus.value = NotificationDeliveryStatus.SENDING
                // Production uses one atomic RPC: either the whole selected eligible
                // batch is registered or the transaction rolls back completely.
                val batchResult = notificationEventRepository.requestManualNotificationBatch(requestItems)
                val batch = batchResult.getOrElse { err ->
                    val msg = "فشل تسجيل الدفعة بالكامل؛ لم نعتبر أي رسالة ناجحة: ${err.message ?: "خطأ غير معروف"}"
                    val summary = NotificationBatchSummary(
                        totalCount = recipients.size, createdCount = 0, alreadyExistsCount = 0,
                        failedCount = uniqueRecipients.size, skippedCount = skipped, message = msg,
                        deliveryStatus = NotificationDeliveryStatus.FAILED
                    )
                    _lastBatchSummary.value = summary
                    _notificationStatus.value = summary.deliveryStatus
                    _notificationMessage.value = msg
                    onComplete(summary)
                    return@launch
                }

                if (batch.totalCount != uniqueRecipients.size ||
                    batch.items.size != uniqueRecipients.size ||
                    batch.items.map { it.eventType to it.sourceId }.toSet() != requestItems.map { it.eventType to it.sourceId }.toSet()
                ) {
                    val msg = "توقف الإرسال الآمن: عدد أو معرفات الأحداث التي سجلتها قاعدة البيانات لا تطابق الدفعة المحددة."
                    val summary = NotificationBatchSummary(
                        totalCount = recipients.size, createdCount = batch.requestedCount,
                        alreadyExistsCount = batch.idempotentCount + batch.alreadySentCount,
                        failedCount = uniqueRecipients.size, skippedCount = skipped, message = msg,
                        deliveryStatus = NotificationDeliveryStatus.FAILED
                    )
                    _lastBatchSummary.value = summary
                    _notificationStatus.value = summary.deliveryStatus
                    _notificationMessage.value = msg
                    onComplete(summary)
                    return@launch
                }

                // Events already accepted by WAHA must be protected from duplicate sends,
                // even while waiting for the separately tracked DEVICE acknowledgement.
                val previouslyAcceptedSources = batch.items
                    .filter { it.alreadySent }
                    .map { it.sourceId }
                    .toSet()
                if (previouslyAcceptedSources.isNotEmpty()) {
                    _alreadySentSourceIds.update { it + previouslyAcceptedSources }
                }
                val deliveryItems = batch.items.map {
                    ManualNotificationDeliveryStatusQueryItem(it.eventType, it.eventId)
                }
                val sourceIdsByEventId = batch.items.associate { it.eventId to it.sourceId }
                lastBatchDeliveryItems = deliveryItems
                lastBatchDeliverySources = sourceIdsByEventId

                var workerClaimed = 0
                var workerSuccess = 0
                var workerFailed = 0
                val workerErrors = mutableListOf<String>()
                val needsWorkerKick = batch.items.any { !it.alreadySent }

                // One global worker kick handles all five event tables in a single
                // bounded cycle. Calling once per type could block the UI for several
                // 130-second HTTP waits; cron continues draining the durable queue.
                if (needsWorkerKick) {
                    when (val workerResult = notificationEventRepository.triggerNotificationWorker()) {
                        is NotificationWorkerResult.Success -> {
                            workerClaimed = workerResult.claimedCount
                            workerSuccess = workerResult.successCount
                            workerFailed = workerResult.failedCount
                        }
                        is NotificationWorkerResult.Error -> workerErrors += workerResult.message
                        is NotificationWorkerResult.NoEligibleEvents -> workerErrors += workerResult.message
                        is NotificationWorkerResult.Skipped -> workerErrors += workerResult.reason
                    }
                }

                // Worker counters are not delivery receipts. Confirm each exact event ID.
                val delivery = pollNotificationDeviceDelivery(deliveryItems)
                val deliveredCount = delivery?.deliveredCount ?: 0
                val readCount = delivery?.readCount ?: 0
                val serverSentCount = delivery?.serverSentCount ?: 0
                val deliveryFailedCount = (delivery?.failedCount ?: 0) + (delivery?.missingCount ?: 0)
                val pendingCount = delivery?.pendingCount
                    ?: (batch.totalCount - deliveredCount - deliveryFailedCount - serverSentCount)

                val deliveredEventIds = delivery?.items
                    ?.filter { it.status == "DEVICE_DELIVERED" || it.status == "READ" }
                    ?.map { it.eventId }
                    ?.toSet()
                    .orEmpty()
                if (deliveredEventIds.isNotEmpty()) {
                    val deliveredSources = batch.items
                        .filter { it.eventId in deliveredEventIds }
                        .map { it.sourceId }
                        .toSet()
                    _alreadySentSourceIds.update { it + deliveredSources }
                }

                val allConfirmed = delivery?.allDeviceDelivered == true &&
                    delivery.inputCount == deliveryItems.size &&
                    delivery.totalCount == batch.totalCount &&
                    delivery.items.size == deliveryItems.size &&
                    deliveredCount == batch.totalCount &&
                    deliveryFailedCount == 0 &&
                    skipped == 0
                val terminalFailure = delivery != null &&
                    delivery.pendingCount == 0 &&
                    delivery.serverSentCount == 0 &&
                    deliveryFailedCount > 0
                val finalStatus = when {
                    allConfirmed -> NotificationDeliveryStatus.SENT
                    terminalFailure -> NotificationDeliveryStatus.FAILED
                    skipped > 0 -> NotificationDeliveryStatus.FAILED
                    else -> NotificationDeliveryStatus.QUEUED
                }
                val finalMessage = when {
                    allConfirmed -> "تم تأكيد وصول كل الإشعارات إلى أجهزة أولياء الأمور: $deliveredCount من $deliveredCount ✅"
                    delivery == null -> buildString {
                        append("تم تسجيل الدفعة ذريًا: ${batch.totalCount} من ${batch.inputCount} إشعار. لم يصل بعد تأكيد الجهاز لكل رسالة، لذلك لم نعرض نجاحًا.")
                        workerErrors.distinct().takeIf { it.isNotEmpty() }?.let { append(" المعالج: ${it.joinToString("؛ ")}") }
                    }
                    else -> buildString {
                        append("تأكيد وصول الأجهزة: $deliveredCount من ${batch.totalCount}.")
                        if (serverSentCount > 0) append(" أرسل خادم واتساب $serverSentCount، لكن لم يصل تأكيد الجهاز لها بعد.")
                        if (pendingCount > 0) append(" قيد المعالجة/بدون تأكيد: $pendingCount.")
                        if (deliveryFailedCount > 0) append(" فشل أو مفقود: $deliveryFailedCount.")
                        if (skipped > 0) append(" تم تخطي $skipped من المختارين لعدم صلاحية الهاتف/المعرف أو لتكرار نفس الحدث.")
                    }
                }

                val summary = NotificationBatchSummary(
                    totalCount = recipients.size,
                    createdCount = batch.requestedCount,
                    alreadyExistsCount = batch.idempotentCount + batch.alreadySentCount,
                    failedCount = deliveryFailedCount,
                    skippedCount = skipped,
                    message = finalMessage,
                    deliveryStatus = finalStatus,
                    workerClaimedCount = workerClaimed,
                    workerSuccessCount = workerSuccess,
                    workerFailedCount = workerFailed,
                    deviceDeliveredCount = deliveredCount,
                    deviceReadCount = readCount,
                    serverSentCount = serverSentCount,
                    pendingDeliveryCount = pendingCount,
                    missingDeliveryCount = delivery?.missingCount ?: 0
                )
                _lastBatchSummary.value = summary
                _notificationStatus.value = finalStatus
                _notificationMessage.value = finalMessage
                if (finalStatus == NotificationDeliveryStatus.QUEUED) {
                    startBatchDeliveryMonitor(
                        deliveryItems,
                        sourceIdsByEventId,
                        expectedCount = batch.totalCount,
                        generation = deliveryMonitorGeneration
                    )
                }
                onComplete(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = "فشل الإرسال الآمن: ${e.message ?: "خطأ غير معروف"}"
                val summary = NotificationBatchSummary(
                    totalCount = recipients.size, createdCount = 0, alreadyExistsCount = 0,
                    failedCount = recipients.size, skippedCount = 0, message = msg,
                    deliveryStatus = NotificationDeliveryStatus.FAILED
                )
                _lastBatchSummary.value = summary
                _notificationStatus.value = NotificationDeliveryStatus.FAILED
                _notificationMessage.value = msg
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
        val queryItems = lastBatchDeliveryItems
        if (queryItems.isEmpty() || _isSendingNotification.value) return
        viewModelScope.launch {
            _isSendingNotification.value = true
            try {
                val result = notificationEventRepository.getManualNotificationDeliveryStatus(queryItems)
                val delivery = result.getOrElse { error ->
                    _notificationMessage.value = "تعذر تحديث حالة وصول الإشعارات: ${error.message ?: "خطأ غير معروف"}"
                    return@launch
                }
                if (
                    delivery.inputCount != queryItems.size ||
                    delivery.totalCount != queryItems.size ||
                    delivery.items.size != queryItems.size
                ) {
                    _notificationMessage.value = "رد حالة التسليم غير مكتمل؛ لم نغيّر نتيجة الدفعة."
                    return@launch
                }
                val allConfirmed = delivery.allDeviceDelivered &&
                    delivery.deliveredCount == queryItems.size &&
                    delivery.missingCount == 0
                val finalStatus = when {
                    allConfirmed -> NotificationDeliveryStatus.SENT
                    delivery.pendingCount == 0 && delivery.serverSentCount == 0 &&
                        (delivery.failedCount > 0 || delivery.missingCount > 0) -> NotificationDeliveryStatus.FAILED
                    else -> NotificationDeliveryStatus.QUEUED
                }
                val current = _lastBatchSummary.value
                if (current != null) {
                    val nextMessage = when {
                        allConfirmed -> "تم تأكيد وصول كل الإشعارات إلى أجهزة أولياء الأمور: ${delivery.deliveredCount} من ${queryItems.size} ✅"
                        finalStatus == NotificationDeliveryStatus.FAILED ->
                            "انتهى فحص الدفعة: وصل للجهاز ${delivery.deliveredCount} من ${queryItems.size}، فشل ${delivery.failedCount}، غير موجود ${delivery.missingCount}."
                        else ->
                            "حالة الدفعة الآن: وصل للجهاز ${delivery.deliveredCount} من ${queryItems.size}، أرسل للخادم ${delivery.serverSentCount}، قيد التأكيد ${delivery.pendingCount}."
                    }
                    _lastBatchSummary.value = current.copy(
                        message = nextMessage,
                        deliveryStatus = finalStatus,
                        deviceDeliveredCount = delivery.deliveredCount,
                        deviceReadCount = delivery.readCount,
                        serverSentCount = delivery.serverSentCount,
                        failedCount = delivery.failedCount,
                        pendingDeliveryCount = delivery.pendingCount,
                        missingDeliveryCount = delivery.missingCount
                    )
                    _notificationStatus.value = finalStatus
                    _notificationMessage.value = nextMessage
                }
                val newlyDeliveredIds = delivery.items
                    .filter { it.status == "DEVICE_DELIVERED" || it.status == "READ" }
                    .map { it.eventId }
                    .toSet()
                if (newlyDeliveredIds.isNotEmpty()) {
                    val newlyDeliveredSources = lastBatchDeliverySources
                        .filterKeys { it in newlyDeliveredIds }
                        .values
                        .toSet()
                    if (newlyDeliveredSources.isNotEmpty()) {
                        _alreadySentSourceIds.update { it + newlyDeliveredSources }
                    }
                }
                if (finalStatus == NotificationDeliveryStatus.QUEUED &&
                    batchDeliveryMonitorJob?.isActive != true
                ) {
                    startBatchDeliveryMonitor(
                        queryItems,
                        lastBatchDeliverySources,
                        expectedCount = queryItems.size,
                        generation = batchDeliveryMonitorGeneration
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notificationMessage.value = "تعذر تحديث حالات التسليم: ${e.message ?: "خطأ غير معروف"}"
            } finally {
                _isSendingNotification.value = false
            }
        }
    }

    fun clearBatchSummary() {
        batchDeliveryMonitorGeneration += 1
        batchDeliveryMonitorJob?.cancel()
        batchDeliveryMonitorJob = null
        _lastBatchSummary.value = null
        lastBatchDeliveryItems = emptyList()
        lastBatchDeliverySources = emptyMap()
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

    override fun onCleared() {
        revokeAndClearFinanceAuthorization()
        super.onCleared()
    }
}
