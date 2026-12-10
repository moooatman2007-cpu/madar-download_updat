package com.example.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonSession
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.repository.GroupRepository
import com.example.data.repository.LessonSessionRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.TeacherRepository
import com.example.notifications.LessonReminderScheduler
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
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class LessonCalendarMode { DAY, WEEK, MONTH }

data class LessonCalendarItem(
    val session: LessonSession,
    val groupName: String,
    val hasConflict: Boolean,
    val needsData: Boolean
)

data class LessonCalendarUiState(
    val isLoading: Boolean = true,
    val mode: LessonCalendarMode = LessonCalendarMode.DAY,
    val selectedDate: LocalDate = LocalDate.now(ZoneId.of("Africa/Cairo")),
    val items: List<LessonCalendarItem> = emptyList(),
    val completedCount: Int = 0,
    val cancelledCount: Int = 0,
    val missingDataCount: Int = 0,
    val conflictCount: Int = 0,
    val errorMessage: String? = null,
    val actionMessage: String? = null
)

class LessonCalendarViewModel(
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val lessonRepository: LessonSessionRepository = LessonSessionRepository(),
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(LessonCalendarUiState())
    val uiState: StateFlow<LessonCalendarUiState> = _uiState.asStateFlow()

    private val groups = MutableStateFlow<List<Group>>(emptyList())
    private val days = MutableStateFlow<List<GroupDay>>(emptyList())
    private val savedSessions = MutableStateFlow<List<LessonSession>>(emptyList())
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
                    ?: AccountSessionManager.getActiveTeacherId()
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

                launch { groupRepository.observeGroups(id).collect { groups.value = it } }
                launch { groupRepository.observeAllGroupDays(id).collect { days.value = it } }
                launch { lessonRepository.observeSessions(id).collect { savedSessions.value = it } }
                launch {
                    combine(groups, days, savedSessions, selectedDate, mode) { g, d, saved, date, view ->
                        buildState(id, g, d, saved, date, view)
                    }.collect { _uiState.value = it }
                }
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
        val now = LocalDateTime.now(ZoneId.of("Africa/Cairo"))
        val items = sessions.map { session ->
            val groupName = groups.firstOrNull { it.id == session.groupId }?.name ?: "مجموعة محذوفة"
            val end = runCatching {
                LocalDate.parse(session.sessionDate).atTime(LessonCalendarEngine.normalizeTime(session.endTime)!!)
            }.getOrNull()
            LessonCalendarItem(
                session = session,
                groupName = groupName,
                hasConflict = session.id in conflicts,
                needsData = session.status == LessonSession.STATUS_SCHEDULED && end?.isBefore(now) == true
            )
        }
        return LessonCalendarUiState(
            isLoading = false,
            mode = view,
            selectedDate = date,
            items = items,
            completedCount = sessions.count { it.status == LessonSession.STATUS_COMPLETED },
            cancelledCount = sessions.count { it.status == LessonSession.STATUS_CANCELLED },
            missingDataCount = items.count { it.needsData },
            conflictCount = conflicts.size
        )
    }

    fun selectMode(newMode: LessonCalendarMode) {
        mode.value = newMode
        refreshRemoteRange()
    }

    fun selectDate(date: LocalDate) {
        selectedDate.value = date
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

    fun refresh() = refreshRemoteRange()

    private fun refreshRemoteRange() {
        val id = teacherId ?: return
        val (from, to) = rangeFor(selectedDate.value, mode.value)
        viewModelScope.launch {
            lessonRepository.refreshSessions(id, from.toString(), to.toString())
            LessonReminderScheduler.scheduleForTeacher(id)
        }
    }

    fun markCompleted(session: LessonSession) = saveStatus(session, LessonSession.STATUS_COMPLETED)
    fun cancel(session: LessonSession) = saveStatus(session, LessonSession.STATUS_CANCELLED)

    private fun saveStatus(session: LessonSession, status: String) {
        viewModelScope.launch {
            val result = lessonRepository.saveSession(session.copy(status = status))
            _uiState.update {
                it.copy(
                    actionMessage = if (result.isSuccess) "تم تحديث حالة الحصة." else null,
                    errorMessage = result.exceptionOrNull()?.message
                )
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
                    actionMessage = if (result.isSuccess) "تم تأجيل الحصة وإضافة موعد تعويضي." else null,
                    errorMessage = result.exceptionOrNull()?.message
                )
            }
            LessonReminderScheduler.scheduleForTeacher(original.teacherId)
            refreshRemoteRange()
        }
    }

    private fun rangeFor(date: LocalDate, view: LessonCalendarMode): Pair<LocalDate, LocalDate> =
        when (view) {
            LessonCalendarMode.DAY -> date to date
            LessonCalendarMode.WEEK -> {
                val daysFromSaturday = (date.dayOfWeek.value + 1) % 7
                val start = date.minusDays(daysFromSaturday.toLong())
                start to start.plusDays(6)
            }
            LessonCalendarMode.MONTH -> date.withDayOfMonth(1) to date.withDayOfMonth(1).plusMonths(1).minusDays(1)
        }
}
