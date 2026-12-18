package com.example.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.EducationalStages
import com.example.core.model.Exam
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Homework
import com.example.core.model.LessonPayment
import com.example.core.model.LessonSession
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.Recitation
import com.example.core.model.Student
import com.example.core.model.Teacher
import com.example.core.model.TeacherStats
import com.example.data.local.DatabaseProvider
import com.example.data.local.dao.OutboxDao
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.ExamRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.HomeworkRepository
import com.example.data.repository.LessonSessionRepository
import com.example.data.repository.NotificationEventRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RecitationRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.data.auth.AccountSessionManager
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.sync.OutboxOperationUiItem
import com.example.data.sync.OutboxSyncErrorClassifier
import com.example.data.sync.OutboxSyncScheduler
import com.example.data.sync.toSafeUiItem
import com.example.notifications.LessonReminderScheduler
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class HomeUiState(
    val isLoading: Boolean = false,
    val grades: List<Grade> = emptyList(),
    val stats: TeacherStats = TeacherStats(),
    val teacherName: String = "",
    val avatarUrl: String? = null,
    val teacherSubjectOrCenter: String? = null,
    val greetingText: String = "أهلاً بك",
    val currentDate: String = "",
    val todayPresentCount: Int = 0,
    val todayAbsentCount: Int = 0,
    val todayNotRecordedCount: Int = 0,
    val attendancePercentage: Float = 0f,
    val recitationsThisMonth: Int = 0,
    val examsThisMonth: Int = 0,
    val followUpStudents: List<FollowUpStudent> = emptyList(),
    val totalFollowUpCount: Int = 0,
    val todayGroups: List<TodayGroup> = emptyList(),
    val dailyTasksSummary: DailyTasksSummary = DailyTasksSummary(),
    val pendingRecitationsCount: Int = 0,
    val pendingOutboxCount: Int = 0,
    val failedOutboxCount: Int = 0,
    val outboxOperations: List<OutboxOperationUiItem> = emptyList(),
    val syncActionMessage: String? = null,
    val isDeviceOnline: Boolean = true,
    val connectivityState: ConnectivityBadgeState = ConnectivityBadgeState.ONLINE_SYNCED,
    val hasScheduledGroupsToday: Boolean = false,
    val errorMessage: String? = null,
    val isOfflineError: Boolean = false
)

class HomeViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val attendanceRepository: AttendanceRepository = RepositoryProvider.attendanceRepository,
    private val recitationRepository: RecitationRepository = RepositoryProvider.recitationRepository,
    private val examRepository: ExamRepository = RepositoryProvider.examRepository,
    private val homeworkRepository: HomeworkRepository = RepositoryProvider.homeworkRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository,
    private val notificationEventRepository: NotificationEventRepository = RepositoryProvider.notificationEventRepository,
    private val lessonSessionRepository: LessonSessionRepository? = null,
    private val pinManager: FinancialPrivacyPinManager? = RepositoryProvider.financialPrivacyPinManager,
    private val outboxDaoProvider: () -> OutboxDao? = {
        runCatching { DatabaseProvider.getDatabase().outboxDao() }.getOrNull()
    },
    private val isOnlineFlow: Flow<Boolean>? = null,
    private val cairoDateProvider: () -> LocalDate = { LocalDate.now(ZoneId.of("Africa/Cairo")) },
    private val cairoTimeProvider: () -> LocalTime = { LocalTime.now(ZoneId.of("Africa/Cairo")) }
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(isLoading = true))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _loadError = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val _remoteTodayAttendance = MutableStateFlow<Pair<Int, Int>?>(null)
    private val _monthlyCounters = MutableStateFlow(0 to 0)
    private val _pendingRecitations = MutableStateFlow<List<PendingRecitationNotificationDto>>(emptyList())
    private val _openSystemAlertsCount = MutableStateFlow(0)
    private val _syncActionMessage = MutableStateFlow<String?>(null)
    private var lastObservedTeacherId: String? = null
    private var streamsStarted = false

    init {
        loadData()
    }

    fun retry() {
        loadData()
    }

    fun triggerOutboxSync() {
        runCatching { OutboxSyncScheduler.scheduleSync() }
    }

    fun clearSyncActionMessage() {
        _syncActionMessage.value = null
    }

    fun retryOutboxOperation(operationId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val activeTeacherId = AccountSessionManager.getActiveTeacherId()?.takeIf { it.isNotBlank() }
                ?: lastObservedTeacherId?.takeIf { it.isNotBlank() }
            if (activeTeacherId == null) {
                _syncActionMessage.value = "لا يوجد حساب نشط لإعادة محاولة العملية."
                return@launch
            }
            val dao = runCatching { outboxDaoProvider() }.getOrNull()
            if (dao == null) {
                _syncActionMessage.value = "تعذر الوصول إلى سجل المزامنة المحلي."
                return@launch
            }
            val op = dao.getOperationById(operationId)
            if (op == null || op.teacherId != activeTeacherId) {
                _syncActionMessage.value = "العملية المطلوبة غير موجودة ضمن حسابك الحالي."
                return@launch
            }
            if (!op.status.equals("FAILED", ignoreCase = true)) {
                _syncActionMessage.value = "هذه العملية ليست متوقفة عن المزامنة حاليًا."
                return@launch
            }
            val classification = OutboxSyncErrorClassifier.classify(op.lastError, op.retryCount)
            if (classification.isManualRetryBlocked) {
                _syncActionMessage.value = classification.messageAr
                return@launch
            }
            val updated = dao.retryFailedOperationForTeacher(op.id, activeTeacherId)
            if (updated == 1) {
                runCatching { OutboxSyncScheduler.scheduleSync() }
                _syncActionMessage.value = "تمت جدولة العملية لإعادة المزامنة مع الاحتفاظ ببياناتها الأصلية."
            } else {
                _syncActionMessage.value = "تعذر إعادة جدولة العملية. حدّث القائمة وحاول مجددًا."
            }
        }
    }

    fun updateOpenSystemAlertsCount(count: Int) {
        val normalized = count.coerceAtLeast(0)
        if (_openSystemAlertsCount.value != normalized) {
            _openSystemAlertsCount.value = normalized
        }
    }

    private fun resetPerTeacherState() {
        _loadError.value = null to false
        _remoteTodayAttendance.value = null
        _monthlyCounters.value = 0 to 0
        _pendingRecitations.value = emptyList()
        _openSystemAlertsCount.value = 0
        _syncActionMessage.value = null
    }

    fun loadData() {
        val today = cairoDateProvider()
        val nowTime = cairoTimeProvider()
        val todayStr = ArabicDateTimeFormatter.formatDateHeaderAr(today)
        val greeting = DailyTaskEngine.greetingForHour(nowTime.hour)
        val currentYear = today.year
        val currentMonth = today.monthValue

        _loadError.value = null to false
        _uiState.update {
            it.copy(
                currentDate = todayStr,
                greetingText = greeting,
                isLoading = true,
                errorMessage = null,
                isOfflineError = false
            )
        }

        val resolvedSessionRepo = lessonSessionRepository
            ?: runCatching {
                DatabaseProvider.getDatabase()
                LessonSessionRepository()
            }.getOrNull()

        // 1. Fetch teacher, counts, and core collections from backend
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val teacherDeferred = async { runCatching { teacherRepository.fetchCurrentTeacher() } }
                val todayAttDeferred = async { attendanceRepository.fetchTodayAttendanceCountResult() }
                val recCountDeferred = async { recitationRepository.fetchRecitationsCountThisMonthResult(currentYear, currentMonth) }
                val exCountDeferred = async { examRepository.fetchExamsCountThisMonthResult(currentYear, currentMonth) }

                val teacherRes = teacherDeferred.await()
                val teacher = teacherRes.getOrNull()
                val todayAttRes = todayAttDeferred.await()
                val recCountRes = recCountDeferred.await()
                val exCountRes = exCountDeferred.await()

                val gradesDeferred = async { gradeRepository.refreshGradesResult(teacher?.educationalStage) }
                val studentsDeferred = async { studentRepository.refreshStudents() }
                val groupsDeferred = teacher?.id?.takeIf { it.isNotBlank() }?.let { teacherId ->
                    async { groupRepository.refreshGroups(teacherId) }
                }
                val sessionsDeferred = teacher?.id?.takeIf { it.isNotBlank() }?.let { teacherId ->
                    resolvedSessionRepo?.let { repo ->
                        async { runCatching { repo.refreshSessions(teacherId, today.toString(), today.plusDays(14).toString()) } }
                    }
                }
                val attListDeferred = async { attendanceRepository.refreshAllAttendanceForTeacher() }
                val recListDeferred = async { recitationRepository.refreshAllRecitationsForTeacher() }
                val exListDeferred = async { examRepository.refreshAllExamsForTeacher() }
                val hwListDeferred = async { homeworkRepository.refreshHomeworkForTeacher() }
                val homeworkSubmissionsDeferred = async { runCatching { homeworkRepository.refreshHomeworkSubmissionsForTeacher() } }
                val paymentsDeferred = async {
                    runCatching { paymentRepository.fetchMonthlyPaymentsResult(currentYear, currentMonth) }
                }
                val pendingRecsDeferred = async {
                    runCatching { notificationEventRepository.getPendingRecitations() }
                }

                val gradesRes = gradesDeferred.await()
                val studentsRes = studentsDeferred.await()
                val groupsRes = groupsDeferred?.await()
                sessionsDeferred?.await()
                // Keep lesson reminders ready even when the teacher never opens the calendar.
                // Groups and their days are refreshed into Room above; saved future sessions are
                // fetched for the same 14-day horizon before the scheduler reads the local database.
                teacher?.id?.takeIf { it.isNotBlank() }?.let(LessonReminderScheduler::scheduleForTeacher)
                attListDeferred.await()
                recListDeferred.await()
                exListDeferred.await()
                hwListDeferred.await()
                homeworkSubmissionsDeferred.await()
                paymentsDeferred.await()
                pendingRecsDeferred.await()
                    .getOrNull()
                    ?.getOrNull()
                    ?.let { list -> _pendingRecitations.value = list }

                val firstFailure = listOfNotNull(
                    teacherRes.exceptionOrNull(),
                    studentsRes.exceptionOrNull(),
                    gradesRes.exceptionOrNull(),
                    groupsRes?.exceptionOrNull(),
                    todayAttRes.exceptionOrNull(),
                    recCountRes.exceptionOrNull(),
                    exCountRes.exceptionOrNull()
                ).firstOrNull()

                if (firstFailure != null) {
                    _loadError.value = firstFailure.toArabicErrorMessage() to firstFailure.isOfflineOrNetworkError()
                } else {
                    _loadError.value = null to false
                }

                todayAttRes.getOrNull()?.let { _remoteTodayAttendance.value = it }
                val (todayPresent, todayAbsent) = todayAttRes.getOrElse { 0 to 0 }
                val recThisMonth = recCountRes.getOrElse { 0 }
                val exThisMonth = exCountRes.getOrElse { 0 }
                _monthlyCounters.value = recThisMonth to exThisMonth

                val teacherName = teacher?.fullName?.ifBlank { null } ?: teacher?.email ?: ""
                val subjectOrCenter = listOfNotNull(
                    teacher?.subject?.takeIf { it.isNotBlank() },
                    teacher?.centerName?.takeIf { it.isNotBlank() }
                ).joinToString(" • ").ifBlank { null }

                _uiState.update { current ->
                    val notRecorded = (current.stats.totalStudents - (todayPresent + todayAbsent)).coerceAtLeast(0)
                    val totalRecorded = todayPresent + todayAbsent
                    val attendancePct = if (current.stats.totalStudents > 0) {
                        (totalRecorded.toFloat() / current.stats.totalStudents.toFloat()) * 100f
                    } else 0f
                    val (errMsg, isOff) = _loadError.value
                    current.copy(
                        isLoading = false,
                        teacherName = if (current.teacherName.isBlank()) teacherName else current.teacherName,
                        avatarUrl = current.avatarUrl ?: teacher?.avatarUrl,
                        teacherSubjectOrCenter = current.teacherSubjectOrCenter ?: subjectOrCenter,
                        todayPresentCount = todayPresent,
                        todayAbsentCount = todayAbsent,
                        todayNotRecordedCount = notRecorded,
                        attendancePercentage = attendancePct,
                        recitationsThisMonth = recThisMonth,
                        examsThisMonth = exThisMonth,
                        errorMessage = errMsg,
                        isOfflineError = isOff
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _loadError.value = e.toArabicErrorMessage() to e.isOfflineOrNetworkError()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = _loadError.value.first,
                        isOfflineError = _loadError.value.second
                    )
                }
            }
        }

        if (streamsStarted) return
        streamsStarted = true

        // 2. Observe reactive Room / repository streams immediately
        viewModelScope.launch {
            val bundle1Flow = combine(
                gradeRepository.getGrades(),
                studentRepository.getStats(),
                teacherRepository.getCurrentTeacher(),
                studentRepository.getStudents(),
                attendanceRepository.getAllAttendanceForTeacher()
            ) { liveGrades, stats, liveTeacher, students, attendance ->
                DataBundle1(liveGrades, stats, liveTeacher, students, attendance)
            }

            @OptIn(ExperimentalCoroutinesApi::class)
            val groupsDaysAndSessionsFlow = teacherRepository.getCurrentTeacher().flatMapLatest { teacher ->
                if (teacher != null && teacher.id.isNotBlank()) {
                    val sessionsFlow = (resolvedSessionRepo?.observeSessions(teacher.id) ?: flowOf(emptyList()))
                        .onStart { emit(emptyList()) }
                        .catch { emit(emptyList()) }
                    combine(
                        groupRepository.observeGroups(teacher.id),
                        groupRepository.observeAllGroupDays(teacher.id),
                        sessionsFlow
                    ) { groups, days, sessions ->
                        Triple(groups, days, sessions)
                    }
                } else {
                    flowOf(Triple(emptyList(), emptyList(), emptyList()))
                }
            }

            val paymentsFlow = paymentRepository.observeAllPaymentsForTeacher()
                .onStart { emit(emptyList()) }
                .catch { emit(emptyList()) }

            val bundle2Flow = combine(
                recitationRepository.getAllRecitationsForTeacher(),
                examRepository.getAllExamsForTeacher(),
                homeworkRepository.getHomeworkForTeacher(),
                groupsDaysAndSessionsFlow,
                paymentsFlow
            ) { recitations, exams, homework, gds, payments ->
                DataBundle2(
                    recitations = recitations,
                    exams = exams,
                    homework = homework,
                    groups = gds.first,
                    groupDays = gds.second,
                    lessonSessions = gds.third,
                    payments = payments
                )
            }

            @OptIn(ExperimentalCoroutinesApi::class)
            val outboxStateFlow = combine(
                teacherRepository.getCurrentTeacher(),
                AccountSessionManager.sessionEpochFlow
            ) { teacher, _ ->
                val sessionTeacherId = AccountSessionManager.getActiveTeacherId()?.takeIf { it.isNotBlank() }
                val teacherId = teacher?.id?.takeIf { it.isNotBlank() } ?: sessionTeacherId
                val previousTeacherId = lastObservedTeacherId
                if (previousTeacherId != null && teacherId != previousTeacherId) {
                    resetPerTeacherState()
                }
                lastObservedTeacherId = teacherId
                teacherId
            }.flatMapLatest { teacherId ->
                if (teacherId.isNullOrBlank()) {
                    flowOf(OutboxTeacherState())
                } else {
                    val dao = runCatching { outboxDaoProvider() }.getOrNull()
                    if (dao == null) {
                        flowOf(OutboxTeacherState())
                    } else {
                        combine(
                            dao.observePendingCount(teacherId),
                            dao.observeFailedCount(teacherId),
                            dao.observeUnsyncedOperationsForTeacher(teacherId)
                        ) { pending, failed, ops ->
                            OutboxTeacherState(
                                pendingCount = pending,
                                failedCount = failed,
                                operations = ops.map { it.toSafeUiItem() }
                            )
                        }
                            .onStart { emit(OutboxTeacherState()) }
                            .catch { emit(OutboxTeacherState()) }
                    }
                }
            }

            val resolvedOnlineFlow = (isOnlineFlow ?: RepositoryProvider.networkMonitor?.isOnline ?: flowOf(true))
                .onStart { emit(true) }
                .catch { emit(true) }

            val bundle3Flow = combine(
                _loadError,
                _pendingRecitations,
                _openSystemAlertsCount,
                outboxStateFlow,
                combine(resolvedOnlineFlow, _syncActionMessage) { online, msg -> online to msg }
            ) { loadErr, pendingRecs, alertsCount, outboxState, onlineAndMsg ->
                DataBundle3(
                    errorMessage = loadErr.first,
                    isOfflineError = loadErr.second,
                    pendingRecitations = pendingRecs,
                    openAlertsCount = alertsCount,
                    pendingOutboxCount = outboxState.pendingCount,
                    failedOutboxCount = outboxState.failedCount,
                    outboxOperations = outboxState.operations,
                    syncActionMessage = onlineAndMsg.second,
                    isDeviceOnline = onlineAndMsg.first
                )
            }

            val remoteAuxFlow = combine(_remoteTodayAttendance, _monthlyCounters) { att, counters ->
                att to counters
            }

            combine(bundle1Flow, bundle2Flow, bundle3Flow, remoteAuxFlow) { b1, b2, b3, aux ->
                val currentDate = cairoDateProvider()
                val currentTime = cairoTimeProvider()
                val todayIso = currentDate.toString()

                val teacher = b1.liveTeacher
                val teacherName = teacher?.fullName?.ifBlank { null } ?: teacher?.email ?: ""
                val subjectOrCenter = listOfNotNull(
                    teacher?.subject?.takeIf { it.isNotBlank() },
                    teacher?.centerName?.takeIf { it.isNotBlank() }
                ).joinToString(" • ").ifBlank { null }
                val teacherStage = teacher?.educationalStage

                val filteredGrades = if (!teacherStage.isNullOrBlank()) {
                    b1.liveGrades.filter { EducationalStages.isGradeMatchingStage(it.name, teacherStage) }
                } else {
                    b1.liveGrades
                }
                val updatedGrades = filteredGrades.map { grade ->
                    grade.copy(studentCount = b1.stats.gradeCounts[grade.id] ?: 0)
                }.sortedBy { it.displayOrder }

                val activeStudents = b1.students
                    .filter { it.deletedAt == null }
                    .distinctBy { it.studentId }
                val activeStudentIds = activeStudents.mapTo(HashSet()) { it.studentId }
                val studentNamesById = activeStudents.associate { it.studentId to it.fullName }

                val followUpResult = DailyTaskEngine.calculateFollowUpStudents(
                    students = activeStudents,
                    attendance = b1.attendance,
                    recitations = b2.recitations,
                    exams = b2.exams,
                    homework = b2.homework,
                    today = currentDate,
                    displayLimit = 5
                )

                val todayGroups = DailyTaskEngine.buildTodayGroups(
                    teacherId = teacher?.id,
                    groups = b2.groups,
                    groupDays = b2.groupDays,
                    lessonSessions = b2.lessonSessions,
                    students = activeStudents,
                    attendance = b1.attendance,
                    grades = updatedGrades,
                    today = currentDate,
                    nowTime = currentTime
                )

                val currentMonthPayments = b2.payments.filter {
                    it.year == currentDate.year && it.month == currentDate.monthValue
                }

                val isPinConfigured = runCatching { pinManager?.isPinConfigured() == true }
                    .getOrDefault(false)

                val dailyTasksSummary = DailyTaskEngine.buildDailyTasks(
                    DailyTasksInput(
                        todayGroups = todayGroups,
                        followUpResult = followUpResult,
                        pendingRecitations = b3.pendingRecitations,
                        homework = b2.homework,
                        activeStudentIds = activeStudentIds,
                        studentNamesById = studentNamesById,
                        monthlyPayments = currentMonthPayments,
                        isFinancialPinConfigured = isPinConfigured,
                        openSystemAlertsCount = b3.openAlertsCount,
                        failedOutboxCount = b3.failedOutboxCount,
                        isOnline = b3.isDeviceOnline
                    )
                )

                // Accurate daily attendance snapshot without double counting
                val liveTodayRecords = b1.attendance
                    .filter { it.date == todayIso && it.studentId in activeStudentIds }
                    .sortedByDescending { it.updatedAt }
                    .distinctBy { it.studentId }

                val (rawPresent, rawAbsent) = if (liveTodayRecords.isNotEmpty()) {
                    val p = liveTodayRecords.count {
                        it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE
                    }
                    val a = liveTodayRecords.count {
                        it.status == AttendanceStatus.ABSENT || it.status == AttendanceStatus.EXCUSED
                    }
                    p to a
                } else {
                    aux.first ?: (0 to 0)
                }

                val totalStudents = b1.stats.totalStudents.coerceAtLeast(activeStudents.size)
                val todayPresent = rawPresent.coerceIn(0, totalStudents)
                val todayAbsent = rawAbsent.coerceIn(0, (totalStudents - todayPresent).coerceAtLeast(0))
                val todayNotRecorded = (totalStudents - (todayPresent + todayAbsent)).coerceAtLeast(0)
                val totalRecorded = todayPresent + todayAbsent
                val attendancePct = if (totalStudents > 0) {
                    (totalRecorded.toFloat() / totalStudents.toFloat()) * 100f
                } else 0f

                val connectivityState = DailyTaskEngine.resolveConnectivityBadgeState(
                    isOnline = b3.isDeviceOnline && !b3.isOfflineError,
                    pendingOutboxCount = b3.pendingOutboxCount,
                    failedOutboxCount = b3.failedOutboxCount
                )

                HomeUiState(
                    isLoading = false,
                    grades = updatedGrades,
                    stats = b1.stats.copy(totalStudents = totalStudents),
                    teacherName = teacherName,
                    avatarUrl = teacher?.avatarUrl,
                    teacherSubjectOrCenter = subjectOrCenter,
                    greetingText = DailyTaskEngine.greetingForHour(currentTime.hour),
                    currentDate = ArabicDateTimeFormatter.formatDateHeaderAr(currentDate),
                    todayPresentCount = todayPresent,
                    todayAbsentCount = todayAbsent,
                    todayNotRecordedCount = todayNotRecorded,
                    attendancePercentage = attendancePct,
                    recitationsThisMonth = aux.second.first,
                    examsThisMonth = aux.second.second,
                    followUpStudents = followUpResult.displayedStudents,
                    totalFollowUpCount = followUpResult.totalCount,
                    todayGroups = todayGroups,
                    dailyTasksSummary = dailyTasksSummary,
                    pendingRecitationsCount = b3.pendingRecitations.count { !it.teacherApproved },
                    pendingOutboxCount = b3.pendingOutboxCount,
                    failedOutboxCount = b3.failedOutboxCount,
                    outboxOperations = b3.outboxOperations,
                    syncActionMessage = b3.syncActionMessage,
                    isDeviceOnline = b3.isDeviceOnline && !b3.isOfflineError,
                    connectivityState = connectivityState,
                    hasScheduledGroupsToday = todayGroups.isNotEmpty(),
                    errorMessage = b3.errorMessage,
                    isOfflineError = b3.isOfflineError
                )
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    private data class DataBundle1(
        val liveGrades: List<Grade>,
        val stats: TeacherStats,
        val liveTeacher: Teacher?,
        val students: List<Student>,
        val attendance: List<Attendance>
    )

    private data class DataBundle2(
        val recitations: List<Recitation>,
        val exams: List<Exam>,
        val homework: List<Homework>,
        val groups: List<Group>,
        val groupDays: List<GroupDay>,
        val lessonSessions: List<LessonSession>,
        val payments: List<LessonPayment>
    )

    private data class OutboxTeacherState(
        val pendingCount: Int = 0,
        val failedCount: Int = 0,
        val operations: List<OutboxOperationUiItem> = emptyList()
    )

    private data class DataBundle3(
        val errorMessage: String?,
        val isOfflineError: Boolean,
        val pendingRecitations: List<PendingRecitationNotificationDto>,
        val openAlertsCount: Int,
        val pendingOutboxCount: Int,
        val failedOutboxCount: Int,
        val outboxOperations: List<OutboxOperationUiItem>,
        val syncActionMessage: String?,
        val isDeviceOnline: Boolean
    )
}
