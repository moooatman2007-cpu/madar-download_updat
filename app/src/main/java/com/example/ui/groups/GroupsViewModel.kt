package com.example.ui.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.Attendance
import com.example.core.model.EducationalStages
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonPayment
import com.example.core.model.LessonSession
import com.example.core.model.OnlineLoadState
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupDeletionBlockedException
import com.example.data.repository.GroupRepository
import com.example.data.repository.LessonSessionRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.notifications.LessonReminderScheduler
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

enum class GroupStatusFilter(val labelAr: String) {
    ALL("الكل"),
    ACTIVE("النشطة"),
    INACTIVE("المتوقفة")
}

data class GroupsUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val groups: List<Group> = emptyList(),
    val filteredGroups: List<Group> = emptyList(),
    val groupStudentCounts: Map<String, Int> = emptyMap(),
    val groupDays: Map<String, List<String>> = emptyMap(),
    val grades: List<Grade> = emptyList(),
    val selectedStage: String? = null,
    val selectedGradeId: String? = null,
    val searchQuery: String = "",
    val selectedDayFilter: String? = null,
    val selectedStatusFilter: GroupStatusFilter = GroupStatusFilter.ALL,

    // Summary metrics (real repository-derived counts)
    val activeGroupsCount: Int = 0,
    val totalEnrolledStudentsCount: Int = 0,
    val todayScheduledGroupsCount: Int = 0,
    val groupsWithoutScheduleCount: Int = 0,
    val todayGroupIds: Set<String> = emptySet(),

    // Group Details support
    val selectedDetailGroupId: String? = null,
    val allTeacherStudents: List<Student> = emptyList(),
    val allAttendanceRecords: List<Attendance> = emptyList(),
    val groupSavedSessions: List<LessonSession> = emptyList(),
    val currentMonthPayments: List<LessonPayment> = emptyList(),

    // Online-Only state
    val loadState: OnlineLoadState<List<Group>> = OnlineLoadState.Loading,
    val isOfflineError: Boolean = false,

    // Create/Edit Group form state
    val showAddEditDialog: Boolean = false,
    val editingGroup: Group? = null,
    val formName: String = "",
    val formStage: String? = null,
    val formGradeId: String = "",
    val formDays: List<String> = emptyList(),
    val formStartTime: String = "13:00",
    val formEndTime: String = "14:00",
    val formCapacity: String = "",
    val formLocation: String = "",
    val formActive: Boolean = true,
    val formError: String? = null,
    val formConflictHint: String? = null,
    val formConflictGroupId: String? = null,
    val isSaving: Boolean = false,

    // Delete / Blocked-Delete Deactivate group state
    val groupToDelete: Group? = null,
    val groupBlockedToDeactivate: Group? = null,
    val isDeleting: Boolean = false,
    val isAssigningStudent: Boolean = false,
    val actionMessage: String? = null,
    val errorMessage: String? = null
)

class GroupsViewModel(
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val attendanceRepository: AttendanceRepository = RepositoryProvider.attendanceRepository,
    private val lessonRepository: LessonSessionRepository = LessonSessionRepository(),
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(GroupsUiState())
    val uiState: StateFlow<GroupsUiState> = _uiState.asStateFlow()

    private var teacherId: String? = null

    @Volatile
    private var hasCompletedFetch = false

    @Volatile
    private var lastFetchSucceeded = false

    init {
        loadData()
    }

    fun retry() {
        val tId = teacherId
        if (tId == null) {
            loadData()
        } else {
            refresh()
        }
    }

    fun refresh() {
        val tId = teacherId ?: run {
            loadData()
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshing = true,
                    isLoading = it.groups.isEmpty(),
                    loadState = if (it.groups.isEmpty()) OnlineLoadState.Loading else it.loadState,
                    isOfflineError = false,
                    errorMessage = null
                )
            }
            val groupsDeferred = async { groupRepository.refreshGroups(tId) }
            val studentsDeferred = async { studentRepository.refreshStudents() }
            val gradesDeferred = async {
                val teacher = teacherRepository.fetchCurrentTeacher()
                gradeRepository.refreshGrades(teacher?.educationalStage)
            }

            val groupsRes = groupsDeferred.await()
            studentsDeferred.await()
            gradesDeferred.await()
            hasCompletedFetch = true

            if (groupsRes.isSuccess) {
                lastFetchSucceeded = true
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        isLoading = false,
                        isOfflineError = false,
                        errorMessage = null,
                        loadState = OnlineLoadState.Success(it.groups)
                    )
                }
            } else {
                lastFetchSucceeded = false
                val ex = groupsRes.exceptionOrNull()
                val offline = ex?.isOfflineOrNetworkError() ?: true
                val msg = ex?.toArabicErrorMessage() ?: "تعذر تحميل المجموعات من السيرفر."
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        isLoading = false,
                        isOfflineError = offline,
                        errorMessage = msg,
                        loadState = if (offline) OnlineLoadState.Offline(msg) else OnlineLoadState.Error(msg)
                    )
                }
            }
        }
    }

    private fun resolveFallbackTeacherId(): String? {
        return SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    }

    private fun loadData() {
        val nowPeriod = YearMonth.now(ZoneId.of("Africa/Cairo"))
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    loadState = OnlineLoadState.Loading,
                    isOfflineError = false,
                    errorMessage = null
                )
            }
            val teacher = teacherRepository.fetchCurrentTeacher()
            val resolvedTeacherId = teacher?.id ?: resolveFallbackTeacherId()

            if (resolvedTeacherId != null) {
                teacherId = resolvedTeacherId

                val groupsDeferred = async { groupRepository.refreshGroups(resolvedTeacherId) }
                val studentsDeferred = async { studentRepository.refreshStudents() }
                val gradesDeferred = async { gradeRepository.refreshGrades(teacher?.educationalStage) }

                val groupsRes = groupsDeferred.await()
                studentsDeferred.await()
                gradesDeferred.await()
                hasCompletedFetch = true

                if (groupsRes.isFailure) {
                    lastFetchSucceeded = false
                    val ex = groupsRes.exceptionOrNull()
                    val offline = ex?.isOfflineOrNetworkError() ?: true
                    val msg = ex?.toArabicErrorMessage() ?: "تعذر تحميل المجموعات من السيرفر."
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isOfflineError = offline,
                            errorMessage = msg,
                            loadState = if (offline) OnlineLoadState.Offline(msg) else OnlineLoadState.Error(msg)
                        )
                    }
                } else {
                    lastFetchSucceeded = true
                }

                launch {
                    runCatching { attendanceRepository.refreshAllAttendanceForTeacher() }
                    runCatching {
                        val today = LocalDate.now(ZoneId.of("Africa/Cairo"))
                        lessonRepository.refreshSessions(
                            resolvedTeacherId,
                            today.minusDays(14).toString(),
                            today.plusDays(14).toString()
                        )
                    }
                    runCatching { paymentRepository.fetchMonthlyPaymentsResult(nowPeriod.year, nowPeriod.monthValue) }
                }

                launch {
                    val sessionsFlow = runCatching {
                        lessonRepository.observeSessions(resolvedTeacherId)
                    }.getOrElse { kotlinx.coroutines.flow.flowOf(emptyList()) }
                    combine(
                        attendanceRepository.getAllAttendanceForTeacher(),
                        sessionsFlow,
                        paymentRepository.getMonthlyPayments(nowPeriod.year, nowPeriod.monthValue)
                    ) { attendance, sessions, payments ->
                        Triple(attendance, sessions, payments)
                    }.collectLatest { (attendance, sessions, payments) ->
                        _uiState.update { current ->
                            current.copy(
                                allAttendanceRecords = attendance,
                                groupSavedSessions = sessions,
                                currentMonthPayments = payments
                            )
                        }
                    }
                }

                combine(
                    groupRepository.observeGroups(resolvedTeacherId),
                    studentRepository.getStudents(),
                    groupRepository.observeAllGroupDays(resolvedTeacherId)
                ) { groups, students, days ->
                    val teacherStudents = students
                        .filter { (it.teacherId == resolvedTeacherId || it.teacherId.isNullOrBlank()) && it.deletedAt == null }
                        .distinctBy { it.studentId }

                    val studentCountMap = groups.associate { group ->
                        group.id to teacherStudents.count { it.groupId == group.id }
                    }
                    val daysMap = days.groupBy { it.groupId }.mapValues { entry ->
                        GroupDayMapper.toArabicDisplayList(entry.value.map { it.dayOfWeek })
                    }
                    val todayArabic = ArabicDateTimeFormatter.dayNameAr(
                        LocalDate.now(ZoneId.of("Africa/Cairo")).dayOfWeek
                    )
                    val todayGroupIds = groups
                        .filter { it.active && (daysMap[it.id]?.contains(todayArabic) == true) }
                        .mapTo(mutableSetOf()) { it.id }
                    val enrolledDistinct = teacherStudents.count { student ->
                        !student.groupId.isNullOrBlank() && groups.any { it.id == student.groupId }
                    }
                    val activeGroups = groups.count { it.active }
                    val withoutSchedule = groups.count { it.active && daysMap[it.id].isNullOrEmpty() }

                    GroupsCoreSnapshot(
                        groups = groups,
                        teacherStudents = teacherStudents,
                        studentCountMap = studentCountMap,
                        daysMap = daysMap,
                        activeGroupsCount = activeGroups,
                        totalEnrolledStudentsCount = enrolledDistinct,
                        todayScheduledGroupsCount = todayGroupIds.size,
                        groupsWithoutScheduleCount = withoutSchedule,
                        todayGroupIds = todayGroupIds
                    )
                }.collectLatest { snap ->
                    _uiState.update { current ->
                        val nextLoadState = when {
                            !hasCompletedFetch -> current.loadState
                            lastFetchSucceeded -> OnlineLoadState.Success(snap.groups)
                            else -> current.loadState
                        }
                        current.copy(
                            groups = snap.groups,
                            allTeacherStudents = snap.teacherStudents,
                            groupStudentCounts = snap.studentCountMap,
                            groupDays = snap.daysMap,
                            activeGroupsCount = snap.activeGroupsCount,
                            totalEnrolledStudentsCount = snap.totalEnrolledStudentsCount,
                            todayScheduledGroupsCount = snap.todayScheduledGroupsCount,
                            groupsWithoutScheduleCount = snap.groupsWithoutScheduleCount,
                            todayGroupIds = snap.todayGroupIds,
                            isLoading = if (hasCompletedFetch) false else current.isLoading,
                            loadState = nextLoadState
                        )
                    }
                    filterGroups()
                }
            } else {
                val msg = "انتهت الجلسة، يرجى تسجيل الدخول لعرض المجموعات."
                hasCompletedFetch = true
                lastFetchSucceeded = false
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = msg,
                        loadState = OnlineLoadState.Error(msg)
                    )
                }
            }
        }

        viewModelScope.launch {
            gradeRepository.getGrades().collectLatest { gradesList ->
                _uiState.update { current ->
                    val updatedFormGrade = if (current.formGradeId.isBlank() && gradesList.isNotEmpty()) {
                        current.selectedGradeId ?: gradesList.first().id
                    } else {
                        current.formGradeId
                    }
                    current.copy(
                        grades = gradesList,
                        formGradeId = updatedFormGrade
                    )
                }
                filterGroups()
            }
        }
    }

    fun selectStage(stage: String?) {
        _uiState.update { it.copy(selectedStage = stage, selectedGradeId = null) }
        filterGroups()
    }

    fun selectGrade(gradeId: String?) {
        _uiState.update { it.copy(selectedGradeId = gradeId) }
        filterGroups()
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        filterGroups()
    }

    fun selectDayFilter(day: String?) {
        val next = if (_uiState.value.selectedDayFilter == day) null else day
        _uiState.update { it.copy(selectedDayFilter = next) }
        filterGroups()
    }

    fun selectStatusFilter(status: GroupStatusFilter) {
        _uiState.update { it.copy(selectedStatusFilter = status) }
        filterGroups()
    }

    fun clearAllFilters() {
        _uiState.update {
            it.copy(
                selectedStage = null,
                selectedGradeId = null,
                searchQuery = "",
                selectedDayFilter = null,
                selectedStatusFilter = GroupStatusFilter.ALL
            )
        }
        filterGroups()
    }

    private fun filterGroups() {
        val state = _uiState.value
        val gradeNameById = state.grades.associate { it.id to it.name }
        var list = state.groups

        if (state.selectedGradeId != null) {
            list = list.filter { it.gradeId == state.selectedGradeId }
        } else if (state.selectedStage != null) {
            val matchingGradeIds = state.grades.filter { grade ->
                EducationalStages.isGradeMatchingStage(grade.name, state.selectedStage)
            }.map { it.id }
            list = list.filter { it.gradeId in matchingGradeIds }
        }

        if (state.selectedDayFilter != null) {
            val targetDay = state.selectedDayFilter
            list = list.filter { group ->
                state.groupDays[group.id]?.contains(targetDay) == true
            }
        }

        list = when (state.selectedStatusFilter) {
            GroupStatusFilter.ALL -> list
            GroupStatusFilter.ACTIVE -> list.filter { it.active }
            GroupStatusFilter.INACTIVE -> list.filter { !it.active }
        }

        val query = state.searchQuery.trim()
        if (query.isNotEmpty()) {
            val normQuery = EducationalStages.normalizeArabic(query).lowercase(Locale.ROOT)
            list = list.filter { group ->
                val gradeName = gradeNameById[group.gradeId].orEmpty()
                EducationalStages.normalizeArabic(group.name).lowercase(Locale.ROOT).contains(normQuery) ||
                    EducationalStages.normalizeArabic(gradeName).lowercase(Locale.ROOT).contains(normQuery) ||
                    EducationalStages.normalizeArabic(group.location).lowercase(Locale.ROOT).contains(normQuery)
            }
        }

        _uiState.update { it.copy(filteredGroups = list) }
    }

    fun openGroupDetails(groupId: String) {
        _uiState.update { it.copy(selectedDetailGroupId = groupId) }
        val tId = teacherId ?: return
        viewModelScope.launch {
            runCatching { attendanceRepository.refreshAllAttendanceForTeacher() }
            val today = LocalDate.now(ZoneId.of("Africa/Cairo"))
            runCatching {
                lessonRepository.refreshSessions(
                    tId,
                    today.minusDays(14).toString(),
                    today.plusDays(14).toString()
                )
            }
            val nowPeriod = YearMonth.now(ZoneId.of("Africa/Cairo"))
            runCatching { paymentRepository.fetchMonthlyPaymentsResult(nowPeriod.year, nowPeriod.monthValue) }
        }
    }

    fun closeGroupDetails() {
        _uiState.update { it.copy(selectedDetailGroupId = null) }
    }

    fun assignStudentToGroup(student: Student, targetGroupId: String?) {
        val tId = teacherId ?: resolveFallbackTeacherId() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isAssigningStudent = true, errorMessage = null) }
            val result = groupRepository.assignStudentToGroup(tId, student.studentId, targetGroupId)
            if (result.isSuccess && groupRepository is MockGroupRepository) {
                studentRepository.updateStudent(student.copy(groupId = targetGroupId))
            }
            _uiState.update {
                it.copy(
                    isAssigningStudent = false,
                    actionMessage = if (result.isSuccess) {
                        if (targetGroupId != null) {
                            "تمت إضافة الطالب \"${student.fullName}\" إلى المجموعة مع الحفاظ على جميع السجلات."
                        } else {
                            "تمت إزالة الطالب \"${student.fullName}\" من المجموعة."
                        }
                    } else null,
                    errorMessage = result.exceptionOrNull()?.toArabicErrorMessage()
                )
            }
        }
    }

    fun openAddDialog() {
        val state = _uiState.value
        val defaultGrade = state.selectedGradeId
            ?: state.formGradeId.ifBlank { null }
            ?: state.grades.firstOrNull()?.id
            ?: ""
        val defaultGradeName = state.grades.firstOrNull { it.id == defaultGrade }?.name.orEmpty()
        val resolvedStage = state.selectedStage
            ?: EducationalStages.ALL_STAGES.firstOrNull {
                EducationalStages.isGradeMatchingStage(defaultGradeName, it)
            }

        _uiState.update { current ->
            val next = current.copy(
                showAddEditDialog = true,
                editingGroup = null,
                formName = "",
                formStage = resolvedStage,
                formGradeId = defaultGrade,
                formDays = listOf(GroupDayMapper.ARABIC_WEEKDAYS.first()),
                formStartTime = "13:00",
                formEndTime = "14:00",
                formCapacity = "20",
                formLocation = "",
                formActive = true,
                formError = null
            )
            updateConflictState(next, next.formDays, next.formStartTime, next.formEndTime, next.formActive)
        }
    }

    fun openEditDialog(group: Group) {
        val state = _uiState.value
        val days = GroupDayMapper.toArabicDisplayList(state.groupDays[group.id] ?: emptyList())
        val gradeName = state.grades.firstOrNull { it.id == group.gradeId }?.name.orEmpty()
        val resolvedStage = EducationalStages.ALL_STAGES.firstOrNull {
            EducationalStages.isGradeMatchingStage(gradeName, it)
        }
        val cleanStart = ArabicDateTimeFormatter.formatHhMmForInput(group.startTime)
        val cleanEnd = ArabicDateTimeFormatter.formatHhMmForInput(group.endTime)

        _uiState.update { current ->
            val next = current.copy(
                showAddEditDialog = true,
                editingGroup = group,
                formName = group.name,
                formStage = resolvedStage,
                formGradeId = group.gradeId,
                formDays = days,
                formStartTime = cleanStart,
                formEndTime = cleanEnd,
                formCapacity = group.capacity?.toString() ?: "",
                formLocation = group.location ?: "",
                formActive = group.active,
                formError = null
            )
            updateConflictState(next, next.formDays, next.formStartTime, next.formEndTime, next.formActive)
        }
    }

    fun closeDialog() {
        _uiState.update { it.copy(showAddEditDialog = false, formError = null, formConflictHint = null, formConflictGroupId = null) }
    }

    fun onFormNameChange(name: String) {
        _uiState.update { it.copy(formName = name, formError = null) }
    }

    fun onFormStageChange(stage: String?) {
        _uiState.update { current ->
            val filtered = if (stage == null) {
                current.grades
            } else {
                current.grades.filter { EducationalStages.isGradeMatchingStage(it.name, stage) }
            }
            val nextGradeId = if (filtered.any { it.id == current.formGradeId }) {
                current.formGradeId
            } else {
                filtered.firstOrNull()?.id ?: current.formGradeId
            }
            current.copy(formStage = stage, formGradeId = nextGradeId, formError = null)
        }
    }

    fun onFormGradeChange(gradeId: String) {
        _uiState.update { it.copy(formGradeId = gradeId, formError = null) }
    }

    fun onFormDayToggle(day: String) {
        val normalizedArabic = GroupDayMapper.toArabicDisplayOrNull(day) ?: return
        _uiState.update { current ->
            val currentArabic = GroupDayMapper.toArabicDisplayList(current.formDays)
            val updated = if (currentArabic.contains(normalizedArabic)) {
                currentArabic - normalizedArabic
            } else {
                GroupDayMapper.toArabicDisplayList(currentArabic + normalizedArabic)
            }
            val next = current.copy(
                formDays = updated,
                formError = null
            )
            updateConflictState(next, next.formDays, next.formStartTime, next.formEndTime, next.formActive)
        }
    }

    fun onFormStartTimeChange(time: String) {
        _uiState.update { current ->
            val startMinutes = parseTimeToMinutes(time)
            val currentStartMinutes = parseTimeToMinutes(current.formStartTime) ?: 780
            val currentEndMinutes = parseTimeToMinutes(current.formEndTime) ?: 840
            val durationMinutes = maxOf(30, currentEndMinutes - currentStartMinutes)

            val updatedEnd = if (startMinutes != null) {
                val newEndMinutes = (startMinutes + durationMinutes) % 1440
                String.format(Locale.US, "%02d:%02d", newEndMinutes / 60, newEndMinutes % 60)
            } else {
                current.formEndTime
            }

            val next = current.copy(
                formStartTime = time,
                formEndTime = updatedEnd,
                formError = null
            )
            updateConflictState(next, next.formDays, next.formStartTime, next.formEndTime, next.formActive)
        }
    }

    fun onFormEndTimeChange(time: String) {
        _uiState.update { current ->
            val next = current.copy(
                formEndTime = time,
                formError = null
            )
            updateConflictState(next, next.formDays, next.formStartTime, next.formEndTime, next.formActive)
        }
    }

    fun onFormDurationPreset(additionalMinutes: Int) {
        _uiState.update { current ->
            val startMinutes = parseTimeToMinutes(current.formStartTime) ?: 780
            val newEndMinutes = (startMinutes + additionalMinutes) % 1440
            val endHour = newEndMinutes / 60
            val endMin = newEndMinutes % 60
            val endStr = String.format(Locale.US, "%02d:%02d", endHour, endMin)
            val next = current.copy(
                formEndTime = endStr,
                formError = null
            )
            updateConflictState(next, next.formDays, next.formStartTime, next.formEndTime, next.formActive)
        }
    }

    fun onFormCapacityChange(cap: String) {
        _uiState.update { it.copy(formCapacity = cap.filter { c -> c.isDigit() }, formError = null) }
    }

    fun onFormLocationChange(loc: String) {
        _uiState.update { it.copy(formLocation = loc, formError = null) }
    }

    fun onFormActiveChange(active: Boolean) {
        _uiState.update { current ->
            val next = current.copy(
                formActive = active
            )
            updateConflictState(next, next.formDays, next.formStartTime, next.formEndTime, next.formActive)
        }
    }

    private fun updateConflictState(
        current: GroupsUiState,
        days: List<String>,
        startStr: String,
        endStr: String,
        active: Boolean
    ): GroupsUiState {
        if (!active || days.isEmpty()) {
            return current.copy(formConflictHint = null, formConflictGroupId = null)
        }
        val start = LessonCalendarEngine.normalizeTime(startStr) ?: return current.copy(formConflictHint = null, formConflictGroupId = null)
        val end = LessonCalendarEngine.normalizeTime(endStr) ?: return current.copy(formConflictHint = null, formConflictGroupId = null)
        if (!end.isAfter(start)) {
            return current.copy(formConflictHint = null, formConflictGroupId = null)
        }
        val arabicDays = GroupDayMapper.toArabicDisplayList(days)
        for (other in current.groups) {
            if (!other.active || other.id == current.editingGroup?.id) continue
            val otherDays = current.groupDays[other.id].orEmpty()
            val overlappingDays = arabicDays.filter { it in otherDays }
            if (overlappingDays.isEmpty()) continue
            val otherStart = LessonCalendarEngine.normalizeTime(other.startTime) ?: continue
            val otherEnd = LessonCalendarEngine.normalizeTime(other.endTime) ?: continue
            if (start < otherEnd && otherStart < end) {
                val range = ArabicDateTimeFormatter.formatTimeRangeAr(other.startTime, other.endTime)
                val hint = "تنبيه: يتعارض مع \"${other.name}\" يوم ${overlappingDays.joinToString(" و")} ($range)."
                return current.copy(formConflictHint = hint, formConflictGroupId = other.id)
            }
        }
        return current.copy(formConflictHint = null, formConflictGroupId = null)
    }

    private fun computeFormConflictHint(
        editingId: String?,
        days: List<String>,
        startStr: String,
        endStr: String,
        active: Boolean
    ): String? {
        if (!active || days.isEmpty()) return null
        val start = LessonCalendarEngine.normalizeTime(startStr) ?: return null
        val end = LessonCalendarEngine.normalizeTime(endStr) ?: return null
        if (!end.isAfter(start)) return null
        val state = _uiState.value
        val arabicDays = GroupDayMapper.toArabicDisplayList(days)
        for (other in state.groups) {
            if (!other.active || other.id == editingId) continue
            val otherDays = state.groupDays[other.id].orEmpty()
            val overlappingDays = arabicDays.filter { it in otherDays }
            if (overlappingDays.isEmpty()) continue
            val otherStart = LessonCalendarEngine.normalizeTime(other.startTime) ?: continue
            val otherEnd = LessonCalendarEngine.normalizeTime(other.endTime) ?: continue
            if (start < otherEnd && otherStart < end) {
                val range = ArabicDateTimeFormatter.formatTimeRangeAr(other.startTime, other.endTime)
                return "تنبيه: يتعارض مع \"${other.name}\" يوم ${overlappingDays.joinToString(" و")} ($range)."
            }
        }
        return null
    }

    fun clearActionMessage() {
        _uiState.update { it.copy(actionMessage = null) }
    }

    fun clearErrorMessage() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun requestDeleteGroup(group: Group) {
        _uiState.update { it.copy(groupToDelete = group) }
    }

    fun dismissDeleteGroup() {
        _uiState.update { it.copy(groupToDelete = null) }
    }

    fun dismissDeactivateBlockedGroup() {
        _uiState.update { it.copy(groupBlockedToDeactivate = null) }
    }

    fun confirmDeleteGroup() {
        val group = _uiState.value.groupToDelete ?: return
        val tId = teacherId ?: return

        _uiState.update { it.copy(isDeleting = true) }

        viewModelScope.launch {
            val result = groupRepository.deleteGroup(tId, group.id)
            if (result.isSuccess) {
                LessonReminderScheduler.scheduleForTeacher(tId)
                _uiState.update {
                    it.copy(
                        isDeleting = false,
                        groupToDelete = null,
                        selectedDetailGroupId = if (it.selectedDetailGroupId == group.id) null else it.selectedDetailGroupId,
                        actionMessage = "تم حذف مجموعة \"${group.name}\" بنجاح."
                    )
                }
            } else {
                val ex = result.exceptionOrNull()
                if (ex is GroupDeletionBlockedException) {
                    _uiState.update {
                        it.copy(
                            isDeleting = false,
                            groupToDelete = null,
                            groupBlockedToDeactivate = group
                        )
                    }
                } else {
                    val errorMsg = ex?.toArabicErrorMessage() ?: "فشل في حذف المجموعة."
                    _uiState.update {
                        it.copy(
                            isDeleting = false,
                            groupToDelete = null,
                            errorMessage = errorMsg
                        )
                    }
                }
            }
        }
    }

    fun confirmDeactivateBlockedGroup() {
        val group = _uiState.value.groupBlockedToDeactivate ?: return
        val tId = teacherId ?: return

        _uiState.update { it.copy(isDeleting = true) }

        viewModelScope.launch {
            val result = groupRepository.deactivateGroup(tId, group.id)
            if (result.isSuccess) {
                LessonReminderScheduler.scheduleForTeacher(tId)
                _uiState.update {
                    it.copy(
                        isDeleting = false,
                        groupBlockedToDeactivate = null,
                        actionMessage = "تم تعطيل مجموعة \"${group.name}\" بنجاح مع الحفاظ على جميع بيانات الطلاب والحضور."
                    )
                }
            } else {
                val msg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "تعذر تعطيل المجموعة."
                _uiState.update {
                    it.copy(
                        isDeleting = false,
                        groupBlockedToDeactivate = null,
                        errorMessage = msg
                    )
                }
            }
        }
    }

    fun saveGroup() {
        val state = _uiState.value
        val trimmedName = state.formName.trim()
        if (trimmedName.isBlank()) {
            _uiState.update { it.copy(formError = "يرجى كتابة اسم المجموعة") }
            return
        }
        if (state.formGradeId.isBlank() || !state.grades.any { it.id == state.formGradeId }) {
            _uiState.update { it.copy(formError = "يرجى اختيار صف دراسي صحيح تابع لك") }
            return
        }
        val canonicalDays = GroupDayMapper.toCanonicalEnglishList(state.formDays)
        if (canonicalDays.isEmpty()) {
            _uiState.update { it.copy(formError = "يرجى اختيار يوم واحد على الأقل للمجموعة") }
            return
        }

        if (state.formCapacity.isNotBlank()) {
            val capacity = state.formCapacity.toIntOrNull()
            if (capacity == null || capacity <= 0) {
                _uiState.update { it.copy(formError = "السعة القصوى يجب أن تكون رقمًا صحيحًا أكبر من صفر") }
                return
            }
        }

        val timeError = validateTimes(state.formStartTime.trim(), state.formEndTime.trim())
        if (timeError != null) {
            _uiState.update { it.copy(formError = timeError) }
            return
        }

        val scheduleConflict = computeFormConflictHint(
            editingId = state.editingGroup?.id,
            days = canonicalDays,
            startStr = state.formStartTime.trim(),
            endStr = state.formEndTime.trim(),
            active = state.formActive
        )
        if (scheduleConflict != null) {
            _uiState.update {
                it.copy(
                    formError = scheduleConflict.replaceFirst("تنبيه: ", "لا يمكن حفظ المجموعة: ")
                )
            }
            return
        }

        _uiState.update { it.copy(isSaving = true, formError = null) }

        viewModelScope.launch {
            val tId = teacherId
                ?: teacherRepository.fetchCurrentTeacher()?.also { teacherId = it.id }?.id
                ?: resolveFallbackTeacherId()?.also { teacherId = it }
            if (tId == null) {
                _uiState.update { it.copy(isSaving = false, formError = "انتهت الجلسة، يرجى إعادة تسجيل الدخول") }
                return@launch
            }

            val capacityInt = state.formCapacity.toIntOrNull()?.takeIf { it > 0 }
            val locationStr = state.formLocation.trim().ifBlank { null }
            val id = state.editingGroup?.id ?: UUID.randomUUID().toString()

            val group = Group(
                id = id,
                teacherId = tId,
                gradeId = state.formGradeId,
                name = trimmedName,
                active = state.formActive,
                startTime = state.formStartTime.trim(),
                endTime = state.formEndTime.trim(),
                capacity = capacityInt,
                location = locationStr
            )

            val result = if (state.editingGroup == null) {
                groupRepository.createGroup(group)
            } else {
                groupRepository.updateGroup(group)
            }

            if (result.isSuccess) {
                val savedGroup = result.getOrNull() ?: group
                val daysResult = groupRepository.replaceGroupDays(tId, savedGroup.id, canonicalDays)
                if (daysResult.isSuccess) {
                    LessonReminderScheduler.scheduleForTeacher(tId)
                    _uiState.update {
                        it.copy(
                            showAddEditDialog = false,
                            isSaving = false,
                            actionMessage = if (state.editingGroup == null) "تمت إضافة المجموعة بنجاح" else "تم حفظ تعديلات المجموعة بنجاح"
                        )
                    }
                } else {
                    val errMsg = daysResult.exceptionOrNull()?.toArabicErrorMessage() ?: "تعذر حفظ أيام المجموعة."
                    _uiState.update {
                        it.copy(
                            editingGroup = savedGroup,
                            isSaving = false,
                            formError = "تم حفظ بيانات المجموعة، لكن تعذر حفظ الأيام على السيرفر: $errMsg"
                        )
                    }
                }
            } else {
                val errMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "خطأ غير معروف"
                _uiState.update {
                    it.copy(
                        formError = "فشل في حفظ المجموعة: $errMsg",
                        isSaving = false
                    )
                }
            }
        }
    }

    fun toggleGroupActive(group: Group) {
        val tId = teacherId ?: return
        viewModelScope.launch {
            val result = if (group.active) {
                groupRepository.deactivateGroup(tId, group.id)
            } else {
                groupRepository.updateGroup(group.copy(active = true)).map { }
            }
            if (result.isSuccess) {
                LessonReminderScheduler.scheduleForTeacher(tId)
                _uiState.update {
                    it.copy(
                        actionMessage = if (group.active) "تم تعطيل المجموعة" else "تم تفعيل المجموعة"
                    )
                }
            } else {
                val errMsg = result.exceptionOrNull()?.toArabicErrorMessage() ?: "تعذر تحديث حالة المجموعة."
                _uiState.update { it.copy(errorMessage = errMsg) }
            }
        }
    }

    private fun validateTimes(startStr: String, endStr: String): String? {
        if (startStr.isBlank() || endStr.isBlank()) {
            return "يرجى تحديد وقت البدء ووقت الانتهاء"
        }

        val startMinutes = parseTimeToMinutes(startStr)
            ?: return "صيغة وقت البدء غير صحيحة، يرجى اختيار الوقت من القائمة"
        val endMinutes = parseTimeToMinutes(endStr)
            ?: return "صيغة وقت الانتهاء غير صحيحة، يرجى اختيار الوقت من القائمة"

        if (endMinutes <= startMinutes) {
            return "وقت نهاية الحصة يجب أن يكون بعد وقت البدء"
        }

        return null
    }

    private fun parseTimeToMinutes(timeStr: String): Int? {
        // Group times are stored in one canonical 24-hour format.
        if (!timeStr.matches(Regex("^(?:[01]\\d|2[0-3]):[0-5]\\d$"))) return null
        val parts = timeStr.split(":")
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        return hour * 60 + minute
    }

    private data class GroupsCoreSnapshot(
        val groups: List<Group>,
        val teacherStudents: List<Student>,
        val studentCountMap: Map<String, Int>,
        val daysMap: Map<String, List<String>>,
        val activeGroupsCount: Int,
        val totalEnrolledStudentsCount: Int,
        val todayScheduledGroupsCount: Int,
        val groupsWithoutScheduleCount: Int,
        val todayGroupIds: Set<String>
    )
}
