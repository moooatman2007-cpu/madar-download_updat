package com.example.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonSession
import com.example.core.model.RecurringScheduleIssue
import com.example.core.model.RecurringScheduleIssueType
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.LessonSessionRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.notifications.LessonReminderScheduler
import com.example.util.toArabicErrorMessage
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

enum class LessonCalendarMode { DAY, WEEK, MONTH }

data class SessionAttendanceStats(
    val expectedCount: Int = 0,
    val recordedCount: Int = 0,
    val presentCount: Int = 0,
    val absentCount: Int = 0,
    val lateCount: Int = 0
)

data class LessonCalendarItem(
    val session: LessonSession,
    val groupName: String,
    val hasConflict: Boolean,
    val needsData: Boolean,
    val missingAttendanceCount: Int = 0,
    val needsStatusConfirmation: Boolean = false,
    val gradeName: String = "",
    val location: String? = null,
    val studentCount: Int = 0,
    val isHappeningNow: Boolean = false,
    val attendanceStats: SessionAttendanceStats = SessionAttendanceStats()
)

data class LessonCalendarUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val mode: LessonCalendarMode = LessonCalendarMode.DAY,
    val selectedDate: LocalDate = LocalDate.now(ZoneId.of("Africa/Cairo")),
    val items: List<LessonCalendarItem> = emptyList(),
    val upcomingCount: Int = 0,
    val completedCount: Int = 0,
    val cancelledCount: Int = 0,
    val postponedCount: Int = 0,
    val missingDataCount: Int = 0,
    val conflictCount: Int = 0,
    val needsStatusConfirmationCount: Int = 0,
    val scheduleIssues: List<RecurringScheduleIssue> = emptyList(),
    val availableGroups: List<Group> = emptyList(),
    val grades: List<Grade> = emptyList(),
    val studentsByGroup: Map<String, List<Student>> = emptyMap(),
    val isSavingAction: Boolean = false,
    val errorMessage: String? = null,
    val actionMessage: String? = null
)

class LessonCalendarViewModel(
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val lessonRepository: LessonSessionRepository = LessonSessionRepository(),
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val attendanceRepository: AttendanceRepository = RepositoryProvider.attendanceRepository,
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(LessonCalendarUiState())
    val uiState: StateFlow<LessonCalendarUiState> = _uiState.asStateFlow()

    private val selectedDate = MutableStateFlow(LocalDate.now(ZoneId.of("Africa/Cairo")))
    private val mode = MutableStateFlow(LessonCalendarMode.DAY)
    private var teacherId: String? = null

    init { load() }

    private fun load() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val teacher = teacherRepository.fetchCurrentTeacher()
                val id = teacher?.id?.takeIf { it.isNotBlank() }
                    ?: SupabaseClientProvider.mockTeacherId
                    ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
                if (id.isNullOrBlank()) {
                    _uiState.update { it.copy(isLoading = false, errorMessage = "سجّل الدخول لعرض جدول الحصص.") }
                    return@launch
                }
                teacherId = id
                groupRepository.refreshGroups(id)
                val initialRange = rangeFor(selectedDate.value, mode.value)
                lessonRepository.refreshSessions(id, initialRange.first.toString(), initialRange.second.toString())

                val calendarData = combine(
                    groupRepository.observeGroups(id),
                    groupRepository.observeAllGroupDays(id),
                    lessonRepository.observeSessions(id),
                    gradeRepository.getGrades()
                ) { g, d, saved, gr ->
                    CalendarBundle(g, d, saved, gr)
                }
                val attendanceData = combine(
                    attendanceRepository.getAllAttendanceForTeacher(),
                    studentRepository.getStudents()
                ) { attendance, roster ->
                    attendance to roster
                }
                launch {
                    combine(calendarData, attendanceData, selectedDate, mode) { calendar, activity, date, view ->
                        buildState(
                            teacherId = id,
                            groups = calendar.groups,
                            days = calendar.days,
                            saved = calendar.saved,
                            gradesList = calendar.grades,
                            attendance = activity.first,
                            students = activity.second,
                            date = date,
                            view = view
                        )
                    }.collect { computed ->
                        _uiState.update { current ->
                            computed.copy(
                                isRefreshing = current.isRefreshing,
                                isSavingAction = current.isSavingAction,
                                actionMessage = current.actionMessage,
                                errorMessage = current.errorMessage,
                                isLoading = false
                            )
                        }
                    }
                }
                launch { runCatching { gradeRepository.refreshGrades(teacher?.educationalStage) } }
                launch { runCatching { attendanceRepository.refreshAllAttendanceForTeacher() } }
                launch { runCatching { studentRepository.refreshStudents() } }
                LessonReminderScheduler.scheduleForTeacher(id)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { it.copy(isLoading = false, errorMessage = e.message ?: "تعذر تحميل جدول الحصص.") }
            }
        }
    }

    private fun buildState(
        teacherId: String,
        groups: List<Group>,
        days: List<GroupDay>,
        saved: List<LessonSession>,
        gradesList: List<Grade>,
        attendance: List<Attendance>,
        students: List<Student>,
        date: LocalDate,
        view: LessonCalendarMode
    ): LessonCalendarUiState {
        val (from, to) = rangeFor(date, view)
        val generated = LessonCalendarEngine.generateRegularSessions(teacherId, groups, days, from, to)
        val savedInRange = saved.filter { it.sessionDate >= from.toString() && it.sessionDate <= to.toString() }
        val sessions = LessonCalendarEngine.applySavedStatuses(generated, savedInRange)
            .filter { it.sessionDate >= from.toString() && it.sessionDate <= to.toString() }
            .sortedWith(compareBy<LessonSession> { it.sessionDate }.thenBy { it.startTime })
        val conflicts = LessonCalendarEngine.conflictingSessionIds(sessions)
        val recurringIssues = LessonCalendarEngine.recurringScheduleIssues(groups, days, teacherId)
        val groupById = groups.associateBy { it.id }
        val gradeNameById = gradesList.associate { it.id to it.name }

        val activeRosterByGroup = students.asSequence()
            .filter { (it.teacherId == teacherId || it.teacherId.isNullOrBlank()) && it.deletedAt == null && !it.groupId.isNullOrBlank() }
            .distinctBy { it.studentId }
            .groupBy { it.groupId.orEmpty() }

        val studentIdsByGroup = activeRosterByGroup.mapValues { (_, roster) ->
            roster.mapTo(mutableSetOf()) { it.studentId }
        }

        val cairoZone = ZoneId.of("Africa/Cairo")
        val now = LocalDateTime.now(cairoZone)
        val todayStr = now.toLocalDate().toString()
        val nowTime = now.toLocalTime()

        val items = sessions.map { session ->
            val group = groupById[session.groupId]
            val groupName = group?.name ?: "مجموعة محذوفة"
            val gradeName = group?.gradeId?.let { gradeNameById[it] }.orEmpty()
            val location = group?.location?.trim()?.takeIf { it.isNotEmpty() }
            val expectedIds = studentIdsByGroup[session.groupId].orEmpty()
            val startParsed = LessonCalendarEngine.normalizeTime(session.startTime)
            val endParsed = LessonCalendarEngine.normalizeTime(session.endTime)
            val endDateTime = runCatching {
                endParsed?.let { LocalDate.parse(session.sessionDate).atTime(it) }
            }.getOrNull()

            val isHappeningNow = session.status == LessonSession.STATUS_SCHEDULED &&
                session.sessionDate == todayStr &&
                startParsed != null &&
                endParsed != null &&
                !nowTime.isBefore(startParsed) &&
                nowTime.isBefore(endParsed)

            val sessionAttendance = attendance.filter { record ->
                (record.teacherId == session.teacherId || record.teacherId.isNullOrBlank()) &&
                    record.date == session.sessionDate &&
                    (record.groupId == session.groupId ||
                        (record.groupId.isNullOrBlank() && record.studentId in expectedIds))
            }.distinctBy { it.studentId }

            val presentCount = sessionAttendance.count { it.status == AttendanceStatus.PRESENT }
            val absentCount = sessionAttendance.count { it.status == AttendanceStatus.ABSENT }
            val lateCount = sessionAttendance.count { it.status == AttendanceStatus.LATE }

            val missingAttendance = LessonCalendarEngine.missingAttendanceCount(
                session = session,
                expectedStudentIds = expectedIds,
                attendanceRecords = attendance
            )

            LessonCalendarItem(
                session = session,
                groupName = groupName,
                hasConflict = session.id in conflicts,
                needsData = missingAttendance > 0,
                missingAttendanceCount = missingAttendance,
                needsStatusConfirmation = session.status == LessonSession.STATUS_SCHEDULED &&
                    endDateTime?.isBefore(now) == true,
                gradeName = gradeName,
                location = location,
                studentCount = expectedIds.size,
                isHappeningNow = isHappeningNow,
                attendanceStats = SessionAttendanceStats(
                    expectedCount = expectedIds.size,
                    recordedCount = sessionAttendance.size,
                    presentCount = presentCount,
                    absentCount = absentCount,
                    lateCount = lateCount
                )
            )
        }

        val upcomingCount = items.count {
            it.session.status == LessonSession.STATUS_SCHEDULED && !it.needsStatusConfirmation
        }

        return LessonCalendarUiState(
            isLoading = false,
            mode = view,
            selectedDate = date,
            items = items,
            upcomingCount = upcomingCount,
            completedCount = sessions.count { it.status == LessonSession.STATUS_COMPLETED },
            cancelledCount = sessions.count { it.status == LessonSession.STATUS_CANCELLED },
            postponedCount = sessions.count { it.status == LessonSession.STATUS_POSTPONED },
            missingDataCount = items.count { it.needsData },
            conflictCount = recurringIssues.count { it.type == RecurringScheduleIssueType.TIME_OVERLAP }
                .coerceAtLeast(conflicts.size),
            needsStatusConfirmationCount = items.count { it.needsStatusConfirmation },
            scheduleIssues = recurringIssues,
            availableGroups = groups.filter { it.teacherId == teacherId && it.active },
            grades = gradesList,
            studentsByGroup = activeRosterByGroup
        )
    }

    fun selectMode(newMode: LessonCalendarMode) {
        if (mode.value == newMode) return
        mode.value = newMode
        refreshRemoteRange()
    }

    fun selectDate(date: LocalDate) {
        selectedDate.value = date
        refreshRemoteRange()
    }

    fun jumpToToday() {
        selectedDate.value = LocalDate.now(ZoneId.of("Africa/Cairo"))
        refreshRemoteRange()
    }

    fun movePeriod(delta: Long) {
        selectedDate.value = when (mode.value) {
            LessonCalendarMode.DAY -> selectedDate.value.plusDays(delta)
            LessonCalendarMode.WEEK -> selectedDate.value.plusWeeks(delta)
            LessonCalendarMode.MONTH -> selectedDate.value.plusMonths(delta)
        }
        refreshRemoteRange()
    }

    fun refresh() {
        val id = teacherId ?: return
        val (from, to) = rangeFor(selectedDate.value, mode.value)
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }
            runCatching { groupRepository.refreshGroups(id) }
            val result = lessonRepository.refreshSessions(id, from.toString(), to.toString())
            runCatching { attendanceRepository.refreshAllAttendanceForTeacher() }
            LessonReminderScheduler.scheduleForTeacher(id)
            _uiState.update {
                it.copy(
                    isRefreshing = false,
                    errorMessage = result.exceptionOrNull()?.toArabicErrorMessage()
                )
            }
        }
    }

    private fun refreshRemoteRange() {
        val id = teacherId ?: return
        val (from, to) = rangeFor(selectedDate.value, mode.value)
        viewModelScope.launch {
            lessonRepository.refreshSessions(id, from.toString(), to.toString())
            LessonReminderScheduler.scheduleForTeacher(id)
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(actionMessage = null, errorMessage = null) }
    }

    fun markCompleted(session: LessonSession) = saveStatus(session, LessonSession.STATUS_COMPLETED)
    fun cancel(session: LessonSession) = saveStatus(session, LessonSession.STATUS_CANCELLED)
    fun restoreScheduled(session: LessonSession) = saveStatus(session, LessonSession.STATUS_SCHEDULED)

    private fun saveStatus(session: LessonSession, status: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingAction = true, errorMessage = null, actionMessage = null) }
            val result = lessonRepository.saveSession(session.copy(status = status))
            _uiState.update {
                it.copy(
                    isSavingAction = false,
                    actionMessage = if (result.isSuccess) "تم تحديث حالة الحصة بنجاح." else null,
                    errorMessage = result.exceptionOrNull()?.toArabicErrorMessage()
                )
            }
            if (result.isSuccess) {
                LessonReminderScheduler.scheduleForTeacher(session.teacherId)
                refreshRemoteRange()
            }
        }
    }

    fun createExtraSession(
        groupId: String,
        dateText: String,
        startTime: String,
        endTime: String,
        notes: String? = null
    ) {
        val id = teacherId ?: return
        viewModelScope.launch {
            val date = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
            if (date == null) {
                _uiState.update { it.copy(errorMessage = "اختر تاريخًا صحيحًا للحصة.") }
                return@launch
            }
            val start = LessonCalendarEngine.normalizeTime(startTime)
            val end = LessonCalendarEngine.normalizeTime(endTime)
            if (start == null || end == null || !end.isAfter(start)) {
                _uiState.update { it.copy(errorMessage = "تأكد من أن وقت النهاية بعد وقت البداية.") }
                return@launch
            }
            if (groupId.isBlank()) {
                _uiState.update { it.copy(errorMessage = "اختر المجموعة أولًا.") }
                return@launch
            }
            _uiState.update { it.copy(isSavingAction = true, errorMessage = null, actionMessage = null) }
            val extra = LessonSession(
                id = UUID.randomUUID().toString(),
                teacherId = id,
                groupId = groupId,
                sessionDate = date.toString(),
                startTime = start.toString(),
                endTime = end.toString(),
                sessionType = LessonSession.TYPE_MAKEUP,
                status = LessonSession.STATUS_SCHEDULED,
                notes = notes?.trim()?.takeIf { it.isNotEmpty() } ?: "حصة إضافية"
            )
            val result = lessonRepository.saveSession(extra)
            _uiState.update {
                it.copy(
                    isSavingAction = false,
                    actionMessage = if (result.isSuccess) "تمت إضافة الحصة إلى الجدول." else null,
                    errorMessage = result.exceptionOrNull()?.toArabicErrorMessage()
                )
            }
            if (result.isSuccess) {
                selectedDate.value = date
                LessonReminderScheduler.scheduleForTeacher(id)
                refreshRemoteRange()
            }
        }
    }

    fun createMakeup(original: LessonSession, dateText: String, startTime: String, endTime: String) {
        viewModelScope.launch {
            val date = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
            if (date == null || date.isBefore(LocalDate.now(ZoneId.of("Africa/Cairo")))) {
                _uiState.update { it.copy(errorMessage = "اكتب تاريخًا صحيحًا اليوم أو بعده بصيغة YYYY-MM-DD.") }
                return@launch
            }
            val start = LessonCalendarEngine.normalizeTime(startTime)
            val end = LessonCalendarEngine.normalizeTime(endTime)
            if (start == null || end == null || !end.isAfter(start)) {
                _uiState.update { it.copy(errorMessage = "راجع وقت بداية ونهاية الحصة التعويضية.") }
                return@launch
            }
            _uiState.update { it.copy(isSavingAction = true, errorMessage = null, actionMessage = null) }
            val makeup = original.copy(
                id = UUID.randomUUID().toString(),
                sessionDate = date.toString(),
                startTime = start.toString(),
                endTime = end.toString(),
                sessionType = LessonSession.TYPE_MAKEUP,
                status = LessonSession.STATUS_SCHEDULED,
                sourceSessionId = original.id,
                notes = "حصة تعويضية"
            )
            val result = lessonRepository.saveSessionsAtomically(
                listOf(original.copy(status = LessonSession.STATUS_POSTPONED), makeup)
            )
            _uiState.update {
                it.copy(
                    isSavingAction = false,
                    actionMessage = if (result.isSuccess) "تم تأجيل الحصة وإضافة موعد تعويضي." else null,
                    errorMessage = result.exceptionOrNull()?.toArabicErrorMessage()
                )
            }
            if (result.isSuccess) {
                LessonReminderScheduler.scheduleForTeacher(original.teacherId)
                refreshRemoteRange()
            }
        }
    }

    fun rangeFor(date: LocalDate, view: LessonCalendarMode): Pair<LocalDate, LocalDate> =
        when (view) {
            LessonCalendarMode.DAY -> date to date
            LessonCalendarMode.WEEK -> {
                val daysFromSaturday = (date.dayOfWeek.value + 1) % 7
                val start = date.minusDays(daysFromSaturday.toLong())
                start to start.plusDays(6)
            }
            LessonCalendarMode.MONTH -> date.withDayOfMonth(1) to date.withDayOfMonth(1).plusMonths(1).minusDays(1)
        }

    private data class CalendarBundle(
        val groups: List<Group>,
        val days: List<GroupDay>,
        val saved: List<LessonSession>,
        val grades: List<Grade>
    )
}
