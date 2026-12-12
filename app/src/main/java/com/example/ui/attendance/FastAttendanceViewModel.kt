package com.example.ui.attendance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.AttendanceStatus
import com.example.core.model.BatchAttendanceItemDto
import com.example.core.model.Grade
import com.example.core.model.LessonPayment
import com.example.core.model.Student
import com.example.BuildConfig
import io.github.jan.supabase.auth.auth
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.TeacherRepository
import com.example.data.repository.PaymentRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.SupabaseGradeRepository
import com.example.data.repository.SupabaseStudentRepository
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicReference

enum class ScanResultType {
    SUCCESS_PRESENT,
    SUCCESS_PRESENT_AFTER_PREVIOUS_ABSENCE,
    MARKED_ABSENT,
    ALREADY_PRESENT,
    ALREADY_ABSENT,
    NOT_FOUND,
    WRONG_GROUP
}

data class ScanFeedback(
    val student: Student? = null,
    val type: ScanResultType,
    val rawCode: String = "",
    val eventId: Long = System.nanoTime()
)

data class FastAttendanceSummary(
    val presentCount: Int = 0,
    val absentCount: Int = 0,
    val totalCount: Int = 0,
    val date: String = ""
)

data class FastAttendanceUiState(
    val searchQuery: String = "",
    val selectedGradeId: String? = null,
    val selectedGroupId: String? = null,
    val groupName: String? = null,
    val grades: List<Grade> = emptyList(),
    val baseGroupStudents: List<Student> = emptyList(),
    val extraSessionStudents: List<Student> = emptyList(),
    val allStudentsInScope: List<Student> = emptyList(),
    val filteredStudents: List<Student> = emptyList(),
    val presentStudentIds: Set<String> = emptySet(),
    val absentStudentIds: Set<String> = emptySet(),
    val lateStudentIds: Set<String> = emptySet(),
    val excusedStudentIds: Set<String> = emptySet(),
    val attendanceStatusMap: Map<String, AttendanceStatus> = emptyMap(),
    val previousLessonAbsentStudentIds: Set<String> = emptySet(),
    val isLoadingPreviousLessonAttendance: Boolean = false,
    val currentDate: String = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")),
    val currentYear: Int = LocalDate.now().year,
    val currentMonth: Int = LocalDate.now().monthValue,
    val paymentsMap: Map<String, LessonPayment> = emptyMap(),
    val paidCount: Int = 0,
    val unpaidCount: Int = 0,
    val isLoading: Boolean = true,
    val loadError: String? = null,
    val isOfflineError: Boolean = false,
    val isSaving: Boolean = false,
    val saveSummary: FastAttendanceSummary? = null,
    val errorMessage: String? = null,
    val isScannerActive: Boolean = false,
    val scanFeedback: ScanFeedback? = null,
    val recentScannedStudents: List<Student> = emptyList(),
    val isAddStudentDialogOpen: Boolean = false,
    val isLoadingAttendance: Boolean = false,
    val togglingPaymentStudentIds: Set<String> = emptySet(),
    val statusChangeMessage: String? = null
)

class FastAttendanceViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val attendanceRepository: AttendanceRepository = RepositoryProvider.attendanceRepository,
    private val paymentRepository: PaymentRepository = RepositoryProvider.paymentRepository,
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository,
    private val settingsRepository: SettingsRepository = RepositoryProvider.settingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FastAttendanceUiState())
    private val defaultMonthlyFee = MutableStateFlow(0.0)
    val uiState: StateFlow<FastAttendanceUiState> = _uiState.asStateFlow()

    private var allStudentsList: List<Student> = emptyList()
    private var monthlyPaymentsJob: Job? = null

    // O(1) In-memory lookup maps for instant scanning without UI lag
    private var studentCodeMap: Map<String, Student> = emptyMap()
    private var inScopeStudentIdsSet: Set<String> = emptySet()
    private var previousGroupHistoryJob: Job? = null
    private var pendingScanDrainJob: Job? = null
    private val pendingScanCodes = linkedMapOf<String, String?>()

    init {
        viewModelScope.launch {
            settingsRepository.getDefaultMonthlyFee().collect { fee ->
                defaultMonthlyFee.value = fee.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
            }
        }
        loadData()
        loadMonthlyPayments()
        loadExistingAttendance()
    }

    fun loadExistingAttendance() {
        viewModelScope.launch {
            val requestedState = _uiState.value
            val requestedDate = requestedState.currentDate
            val requestedGradeId = requestedState.selectedGradeId
            val requestedGroupId = requestedState.selectedGroupId

            fun isSameAttendanceScope(current: FastAttendanceUiState): Boolean =
                current.currentDate == requestedDate &&
                    current.selectedGradeId == requestedGradeId &&
                    current.selectedGroupId == requestedGroupId

            _uiState.update { current ->
                if (isSameAttendanceScope(current)) current.copy(isLoadingAttendance = true) else current
            }

            try {
                val result = attendanceRepository.fetchAttendanceForDateAndGroupResult(
                    requestedDate,
                    requestedGroupId
                )

                if (result.isFailure) {
                    val ex = result.exceptionOrNull()
                    _uiState.update { current ->
                        if (isSameAttendanceScope(current)) {
                            current.copy(
                                isLoadingAttendance = false,
                                errorMessage = ex?.toArabicErrorMessage()
                                    ?: "تعذر تحميل سجل الحضور الحالي."
                            )
                        } else {
                            current
                        }
                    }
                    return@launch
                }

                val records = result.getOrDefault(emptyList())
                var appliedToCurrentScope = false
                _uiState.update { currentState ->
                    // A slow response from a previous date, grade or group must never
                    // overwrite the current attendance session.
                    if (!isSameAttendanceScope(currentState)) {
                        currentState
                    } else {
                        // Only use persisted attendance for students in the selected
                        // group/grade or explicitly scanned into this session.
                        val combinedExtra = if (requestedGroupId == null) {
                            currentState.extraSessionStudents
                        } else {
                            emptyList()
                        }
                        val combinedScope = (currentState.baseGroupStudents + combinedExtra)
                            .distinctBy { it.studentId }
                        val allowedStudentIds = combinedScope.mapTo(HashSet()) { it.studentId }
                        val scopedRecords = records.filter { it.studentId in allowedStudentIds }

                        val loadedPresent = scopedRecords
                            .filter { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
                            .map { it.studentId }
                            .toSet()
                        val loadedAbsent = scopedRecords
                            .filter { it.status == AttendanceStatus.ABSENT }
                            .map { it.studentId }
                            .toSet()
                        val loadedLate = scopedRecords
                            .filter { it.status == AttendanceStatus.LATE }
                            .map { it.studentId }
                            .toSet()
                        val loadedExcused = scopedRecords
                            .filter { it.status == AttendanceStatus.EXCUSED }
                            .map { it.studentId }
                            .toSet()
                        val statusMap = scopedRecords.associate { it.studentId to it.status }

                        val updatedPresent = currentState.presentStudentIds + loadedPresent
                        val updatedAbsent = (currentState.absentStudentIds + loadedAbsent) - updatedPresent

                        appliedToCurrentScope = true
                        currentState.copy(
                            presentStudentIds = updatedPresent,
                            absentStudentIds = updatedAbsent,
                            lateStudentIds = currentState.lateStudentIds + loadedLate,
                            excusedStudentIds = currentState.excusedStudentIds + loadedExcused,
                            attendanceStatusMap = currentState.attendanceStatusMap + statusMap,
                            extraSessionStudents = combinedExtra,
                            allStudentsInScope = combinedScope,
                            isLoadingAttendance = false,
                            errorMessage = null
                        )
                    }
                }
                if (appliedToCurrentScope) applyFilters()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    android.util.Log.e("FastAttendanceVM", "Failed to load existing attendance", e)
                }
                _uiState.update { current ->
                    if (isSameAttendanceScope(current)) {
                        current.copy(
                            isLoadingAttendance = false,
                            errorMessage = e.toArabicErrorMessage()
                        )
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun setInitialSessionDate(dateText: String?) {
        val date = dateText?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return
        val current = _uiState.value
        if (current.currentDate == date.toString()) return
        _uiState.update {
            it.copy(
                currentDate = date.toString(),
                currentYear = date.year,
                currentMonth = date.monthValue
            )
        }
        loadMonthlyPayments()
    }

    fun setInitialGradeId(gradeId: String?) {
        if (!gradeId.isNullOrBlank()) {
            onGradeSelected(gradeId)
        }
    }

    fun setInitialGroupId(groupId: String?, initialGroupName: String? = null) {
        if (groupId.isNullOrBlank()) return
        val groupChanged = _uiState.value.selectedGroupId != groupId
        _uiState.update {
            it.copy(
                selectedGroupId = groupId,
                groupName = initialGroupName ?: it.groupName,
                extraSessionStudents = if (groupChanged) emptyList() else it.extraSessionStudents,
                previousLessonAbsentStudentIds = if (groupChanged) emptySet() else it.previousLessonAbsentStudentIds
            )
        }
        viewModelScope.launch {
            try {
                val teacher = try { teacherRepository.fetchCurrentTeacher() } catch (_: Exception) { null }
                val teacherId = teacher?.id
                    ?: com.example.data.SupabaseClientProvider.mockTeacherId
                    ?: try { com.example.data.SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }

                if (teacherId != null) {
                    val groupResult = groupRepository.fetchGroupById(teacherId, groupId)
                    if (groupResult.isFailure) {
                        val ex = groupResult.exceptionOrNull()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                loadError = ex?.toArabicErrorMessage() ?: "تعذر تحميل بيانات المجموعة من السيرفر.",
                                isOfflineError = ex?.isOfflineOrNetworkError() == true
                            )
                        }
                        return@launch
                    }
                    val group = groupResult.getOrNull()
                    if (group != null) {
                        _uiState.update { it.copy(groupName = group.name, loadError = null, isOfflineError = false) }
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                loadError = "لا يمكن الوصول لهذه المجموعة: غير مصرح أو غير موجودة.",
                                isOfflineError = false,
                                allStudentsInScope = emptyList(),
                                filteredStudents = emptyList()
                            )
                        }
                        return@launch
                    }
                }
                val currentGradeId = _uiState.value.selectedGradeId
                updateLookupMaps(allStudentsList, currentGradeId, groupId)
                applyFilters()
                loadPreviousGroupAttendance(groupId)
                loadExistingAttendance()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        loadError = e.toArabicErrorMessage(),
                        isOfflineError = e.isOfflineOrNetworkError()
                    )
                }
            }
        }
    }

    private fun updateLookupMaps(activeStudents: List<Student>, selectedGradeId: String?, selectedGroupId: String?) {
        studentCodeMap = activeStudents
            .filter { it.studentCode.isNotBlank() }
            .associateBy { it.studentCode.trim().lowercase() }
        val base = when {
            selectedGroupId != null -> activeStudents.filter { it.groupId == selectedGroupId }
            selectedGradeId != null -> activeStudents.filter { it.gradeId == selectedGradeId }
            else -> activeStudents
        }
        val extra = if (selectedGroupId == null) _uiState.value.extraSessionStudents else emptyList()
        val scope = (base + extra).distinctBy { it.studentId }
        inScopeStudentIdsSet = scope.mapTo(HashSet()) { it.studentId }
    }

    fun retry() {
        _uiState.update { it.copy(loadError = null, isOfflineError = false, errorMessage = null) }
        refreshOnlineData()
        loadExistingAttendance()
        val state = _uiState.value
        val groupId = state.selectedGroupId
        if (!groupId.isNullOrBlank()) {
            setInitialGroupId(groupId, state.groupName)
        }
    }

    private fun refreshOnlineData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, loadError = null, isOfflineError = false) }
            try {
                coroutineScope {
                    val gradesDef = async { gradeRepository.refreshGradesResult() }
                    val studentsDef = async { studentRepository.refreshStudents() }
                    val paymentsDef = async {
                        paymentRepository.fetchMonthlyPaymentsResult(
                            _uiState.value.currentYear,
                            _uiState.value.currentMonth
                        )
                    }

                    val gradesRes = gradesDef.await()
                    val studentsRes = studentsDef.await()
                    val paymentsRes = paymentsDef.await()

                    val firstFailure = gradesRes.exceptionOrNull()
                        ?: studentsRes.exceptionOrNull()
                        ?: paymentsRes.exceptionOrNull()

                    if (firstFailure != null) {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                loadError = firstFailure.toArabicErrorMessage(),
                                isOfflineError = firstFailure.isOfflineOrNetworkError()
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                loadError = null,
                                isOfflineError = false
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        loadError = e.toArabicErrorMessage(),
                        isOfflineError = e.isOfflineOrNetworkError()
                    )
                }
            }
        }
    }

    private fun loadData() {
        refreshOnlineData()

        viewModelScope.launch {
            combine(
                gradeRepository.getGrades(),
                studentRepository.getStudents()
            ) { gradesList, studentsList ->
                val activeStudents = studentsList.filter { it.deletedAt == null }
                allStudentsList = activeStudents
                Pair(gradesList, activeStudents)
            }.catch { error ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        loadError = error.toArabicErrorMessage(),
                        isOfflineError = error.isOfflineOrNetworkError()
                    )
                }
            }.collect { (gradesList, activeStudents) ->
                val currentGradeId = _uiState.value.selectedGradeId
                val currentGroupId = _uiState.value.selectedGroupId
                updateLookupMaps(activeStudents, currentGradeId, currentGroupId)

                val base = when {
                    currentGroupId != null -> activeStudents.filter { it.groupId == currentGroupId }
                    currentGradeId != null -> activeStudents.filter { it.gradeId == currentGradeId }
                    else -> activeStudents
                }
                val extra = if (currentGroupId == null) _uiState.value.extraSessionStudents else emptyList()
                val scope = (base + extra).distinctBy { it.studentId }

                val currentPayments = _uiState.value.paymentsMap
                val paid = scope.count { currentPayments[it.studentId]?.isPaid == true }
                val unpaid = (scope.size - paid).coerceAtLeast(0)

                _uiState.update { state ->
                    state.copy(
                        grades = gradesList,
                        baseGroupStudents = base,
                        extraSessionStudents = extra,
                        allStudentsInScope = scope,
                        paidCount = paid,
                        unpaidCount = unpaid,
                        isLoading = if (gradesList.isNotEmpty() || activeStudents.isNotEmpty()) false else state.isLoading
                    )
                }
                applyFilters()
            }
        }
    }

    private fun loadMonthlyPayments() {
        val year = _uiState.value.currentYear
        val month = _uiState.value.currentMonth

        monthlyPaymentsJob?.cancel()
        monthlyPaymentsJob = viewModelScope.launch {
            paymentRepository.getMonthlyPayments(year, month)
                .catch { error ->
                    if (BuildConfig.DEBUG) android.util.Log.e("FastAttendanceVM", "Failed to load monthly payments for $year-$month", error)
                    _uiState.update {
                        it.copy(errorMessage = error.toArabicErrorMessage())
                    }
                }
                .collect { paymentsList ->
                    val map = paymentsList.associateBy { it.studentId }
                    _uiState.update { state ->
                        val scope = state.allStudentsInScope
                        val paid = scope.count { map[it.studentId]?.isPaid == true }
                        val unpaid = (scope.size - paid).coerceAtLeast(0)
                        state.copy(
                            paymentsMap = map,
                            paidCount = paid,
                            unpaidCount = unpaid
                        )
                    }
                }
        }
    }

    fun togglePaymentStatus(studentId: String) {
        val currentState = _uiState.value
        if (currentState.togglingPaymentStudentIds.contains(studentId)) return

        val year = currentState.currentYear
        val month = currentState.currentMonth
        val oldPayment = currentState.paymentsMap[studentId]
        if (oldPayment?.isPaid == true) {
            _uiState.update {
                it.copy(errorMessage = "لا يمكن إلغاء تحصيل مسجل؛ راجع سجل حركة الدفعات.")
            }
            return
        }
        val collectionAmount = oldPayment?.amount?.takeIf { it > 0.0 } ?: defaultMonthlyFee.value
        if (collectionAmount <= 0.0) {
            _uiState.update {
                it.copy(errorMessage = "حدد قيمة الاشتراك الشهري من الإعدادات قبل تسجيل التحصيل.")
            }
            return
        }
        val newIsPaid = true

        _uiState.update {
            it.copy(
                togglingPaymentStudentIds = it.togglingPaymentStudentIds + studentId,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val result = paymentRepository.setPaymentStatus(
                    studentId = studentId,
                    year = year,
                    month = month,
                    isPaid = newIsPaid,
                    amount = collectionAmount
                )

                if (result.isSuccess) {
                    val savedPayment = result.getOrThrow()
                    _uiState.update { state ->
                        val newPaymentsMap = state.paymentsMap.toMutableMap().apply {
                            put(studentId, savedPayment)
                        }
                        val scope = state.allStudentsInScope
                        val paid = scope.count { newPaymentsMap[it.studentId]?.isPaid == true }
                        val unpaid = (scope.size - paid).coerceAtLeast(0)
                        state.copy(
                            paymentsMap = newPaymentsMap,
                            paidCount = paid,
                            unpaidCount = unpaid,
                            togglingPaymentStudentIds = state.togglingPaymentStudentIds - studentId,
                            statusChangeMessage = if (savedPayment.isPaid) "تم تأكيد دفع الشهر ✓" else "تم إلغاء تأكيد الدفع"
                        )
                    }
                } else {
                    val ex = result.exceptionOrNull()
                    _uiState.update {
                        it.copy(
                            togglingPaymentStudentIds = it.togglingPaymentStudentIds - studentId,
                            errorMessage = ex?.toArabicErrorMessage() ?: "تعذر تحديث حالة الدفع، يرجى المحاولة لاحقاً."
                        )
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update {
                    it.copy(togglingPaymentStudentIds = it.togglingPaymentStudentIds - studentId)
                }
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        togglingPaymentStudentIds = it.togglingPaymentStudentIds - studentId,
                        errorMessage = e.toArabicErrorMessage()
                    )
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        applyFilters()
    }

    fun onGradeSelected(gradeId: String?) {
        val previousState = _uiState.value
        if (previousState.selectedGroupId != null) return // Lock scope to the selected group

        val gradeChanged = previousState.selectedGradeId != gradeId
        val scope = if (gradeId == null) {
            allStudentsList
        } else {
            allStudentsList.filter { it.gradeId == gradeId }
        }

        _uiState.update { current ->
            val clearedForNewGrade = if (gradeChanged) {
                current.copy(
                    extraSessionStudents = emptyList(),
                    presentStudentIds = emptySet(),
                    absentStudentIds = emptySet(),
                    lateStudentIds = emptySet(),
                    excusedStudentIds = emptySet(),
                    attendanceStatusMap = emptyMap(),
                    previousLessonAbsentStudentIds = emptySet(),
                    recentScannedStudents = emptyList(),
                    scanFeedback = null,
                    statusChangeMessage = null
                )
            } else {
                current
            }
            val paid = scope.count { clearedForNewGrade.paymentsMap[it.studentId]?.isPaid == true }
            val unpaid = (scope.size - paid).coerceAtLeast(0)
            clearedForNewGrade.copy(
                selectedGradeId = gradeId,
                baseGroupStudents = scope,
                allStudentsInScope = scope,
                paidCount = paid,
                unpaidCount = unpaid
            )
        }

        updateLookupMaps(allStudentsList, gradeId, null)
        applyFilters()
        loadExistingAttendance()
    }

    fun toggleStudentPresent(studentId: String) {
        val currentState = _uiState.value
        val student = allStudentsList.find { it.studentId == studentId }
            ?: currentState.allStudentsInScope.find { it.studentId == studentId }
            ?: return

        val selectedGroupId = currentState.selectedGroupId
        if (selectedGroupId != null && student.groupId != selectedGroupId) {
            _uiState.update { it.copy(errorMessage = "${student.fullName} ليس ضمن المجموعة المحددة.") }
            updateScanFeedback(ScanFeedback(student, ScanResultType.WRONG_GROUP, student.studentCode))
            return
        }

        val wasPresent = currentState.presentStudentIds.contains(studentId)
        val currentPresent = currentState.presentStudentIds.toMutableSet()
        val currentAbsent = currentState.absentStudentIds.toMutableSet()
        val currentStatusMap = currentState.attendanceStatusMap.toMutableMap()

        val message = if (wasPresent) {
            currentPresent.remove(studentId)
            currentAbsent.add(studentId)
            currentStatusMap[studentId] = AttendanceStatus.ABSENT
            "تم تسجيل ${student.fullName} غائبًا"
        } else {
            currentPresent.add(studentId)
            currentAbsent.remove(studentId)
            currentStatusMap[studentId] = AttendanceStatus.PRESENT
            "تم تسجيل حضور ${student.fullName} ✓"
        }

        _uiState.update { state ->
            state.copy(
                presentStudentIds = currentPresent,
                absentStudentIds = currentAbsent,
                attendanceStatusMap = currentStatusMap,
                statusChangeMessage = message
            )
        }

        updateScanFeedback(
            if (wasPresent) {
                ScanFeedback(student, ScanResultType.MARKED_ABSENT, student.studentCode)
            } else {
                presentFeedbackFor(student)
            }
        )
    }

    fun changeAbsentToPresent(studentId: String) {
        val student = allStudentsList.find { it.studentId == studentId }
            ?: _uiState.value.allStudentsInScope.find { it.studentId == studentId }
            ?: return
        val selectedGroupId = _uiState.value.selectedGroupId
        if (selectedGroupId != null && student.groupId != selectedGroupId) {
            _uiState.update { it.copy(errorMessage = "${student.fullName} ليس ضمن المجموعة المحددة.") }
            updateScanFeedback(ScanFeedback(student, ScanResultType.WRONG_GROUP, student.studentCode))
            return
        }

        val updatedPresent = _uiState.value.presentStudentIds + studentId
        val updatedAbsent = _uiState.value.absentStudentIds - studentId
        val updatedStatusMap = _uiState.value.attendanceStatusMap + (studentId to AttendanceStatus.PRESENT)
        val updatedRecent = (listOf(student) + _uiState.value.recentScannedStudents.filter { it.studentId != studentId }).take(5)

        _uiState.update { state ->
            state.copy(
                presentStudentIds = updatedPresent,
                absentStudentIds = updatedAbsent,
                attendanceStatusMap = updatedStatusMap,
                recentScannedStudents = updatedRecent,
                statusChangeMessage = "تم تعديل حالة ${student.fullName} من غائب إلى حاضر بنجاح ✓"
            )
        }
        updateScanFeedback(presentFeedbackFor(student))
        applyFilters()
    }

    private fun presentFeedbackFor(student: Student): ScanFeedback {
        val wasAbsentLastLesson = _uiState.value.previousLessonAbsentStudentIds.contains(student.studentId)
        return ScanFeedback(
            student = student,
            type = if (wasAbsentLastLesson) {
                ScanResultType.SUCCESS_PRESENT_AFTER_PREVIOUS_ABSENCE
            } else {
                ScanResultType.SUCCESS_PRESENT
            },
            rawCode = student.studentCode
        )
    }

    fun clearStatusChangeMessage() {
        _uiState.update { it.copy(statusChangeMessage = null) }
    }

    fun toggleScanner(active: Boolean) {
        _uiState.update { it.copy(isScannerActive = active, scanFeedback = null) }
    }

    private var feedbackJob: Job? = null
    private val lastScannedCodeRef = AtomicReference("")

    private fun loadPreviousGroupAttendance(groupId: String) {
        val targetDate = _uiState.value.currentDate
        previousGroupHistoryJob?.cancel()
        _uiState.update {
            it.copy(
                isLoadingPreviousLessonAttendance = true,
                previousLessonAbsentStudentIds = emptySet()
            )
        }

        previousGroupHistoryJob = viewModelScope.launch {
            try {
                // Refresh the teacher-scoped history first; if offline, use the local cache.
                val refreshed = attendanceRepository.refreshAllAttendanceForTeacher()
                val cached = runCatching {
                    attendanceRepository.getAllAttendanceForTeacher().first()
                }.getOrDefault(emptyList())
                val history = refreshed.getOrNull()?.takeIf { it.isNotEmpty() } ?: cached

                val previousGroupRecords = history.filter {
                    it.groupId == groupId && it.date < targetDate
                }
                val lastLessonDate = previousGroupRecords.maxOfOrNull { it.date }
                val absentIds = if (lastLessonDate == null) {
                    emptySet()
                } else {
                    previousGroupRecords
                        .filter { it.date == lastLessonDate && it.status == AttendanceStatus.ABSENT }
                        .mapTo(HashSet()) { it.studentId }
                }

                _uiState.update { state ->
                    if (state.selectedGroupId == groupId && state.currentDate == targetDate) {
                        state.copy(
                            previousLessonAbsentStudentIds = absentIds,
                            isLoadingPreviousLessonAttendance = false
                        )
                    } else {
                        state
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    android.util.Log.w("FastAttendanceVM", "Could not load previous group lesson history", e)
                }
                _uiState.update { state ->
                    if (state.selectedGroupId == groupId && state.currentDate == targetDate) {
                        state.copy(
                            previousLessonAbsentStudentIds = emptySet(),
                            isLoadingPreviousLessonAttendance = false
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    private fun queueBarcodeUntilPreviousHistoryLoads(code: String, groupId: String?) {
        pendingScanCodes[code.lowercase()] = groupId
        if (pendingScanDrainJob?.isActive == true) return

        pendingScanDrainJob = viewModelScope.launch {
            uiState.first { !it.isLoadingPreviousLessonAttendance }
            val activeGroupId = _uiState.value.selectedGroupId
            val readyCodes = pendingScanCodes
                .filterValues { it == activeGroupId }
                .keys
                .toList()
            pendingScanCodes.clear()
            readyCodes.forEach { queuedCode ->
                processScannedBarcode(queuedCode)
            }
        }
    }

    fun processScannedBarcode(rawBarcode: String) {
        val code = rawBarcode.trim()
        if (code.isBlank()) return

        val state = _uiState.value
        if (state.selectedGroupId != null && state.isLoadingPreviousLessonAttendance) {
            queueBarcodeUntilPreviousHistoryLoads(code, state.selectedGroupId)
            return
        }
        // O(1) Instant lookup
        val foundGlobalStudent = studentCodeMap[code.lowercase()]
        if (foundGlobalStudent == null) {
            updateScanFeedback(ScanFeedback(
                student = null,
                type = ScanResultType.NOT_FOUND,
                rawCode = code
            ))
            return
        }

        // Verify teacher ownership
        val authTeacherId = com.example.data.SupabaseClientProvider.mockTeacherId
            ?: try { com.example.data.SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
        if (authTeacherId != null && !foundGlobalStudent.teacherId.isNullOrBlank() && foundGlobalStudent.teacherId != authTeacherId) {
            updateScanFeedback(ScanFeedback(
                student = null,
                type = ScanResultType.NOT_FOUND,
                rawCode = code
            ))
            return
        }

        if (state.selectedGroupId != null && foundGlobalStudent.groupId != state.selectedGroupId) {
            updateScanFeedback(
                ScanFeedback(
                    student = foundGlobalStudent,
                    type = ScanResultType.WRONG_GROUP,
                    rawCode = code
                )
            )
            return
        }

        // Check if student is already marked present in this session
        if (state.presentStudentIds.contains(foundGlobalStudent.studentId)) {
            updateScanFeedback(ScanFeedback(
                student = foundGlobalStudent,
                type = ScanResultType.ALREADY_PRESENT,
                rawCode = code
            ))
            return
        }

        // Check if student is already marked absent in this session/date
        if (state.absentStudentIds.contains(foundGlobalStudent.studentId) || 
            state.attendanceStatusMap[foundGlobalStudent.studentId] == AttendanceStatus.ABSENT) {
            updateScanFeedback(ScanFeedback(
                student = foundGlobalStudent,
                type = ScanResultType.ALREADY_ABSENT,
                rawCode = code
            ))
            return
        }

        // Extra students are allowed only in non-group sessions. Group sessions are strict.
        val alreadyInScope = state.allStudentsInScope.any { it.studentId == foundGlobalStudent.studentId }
        val updatedExtra = if (state.selectedGroupId == null && !alreadyInScope) {
            state.extraSessionStudents + foundGlobalStudent
        } else {
            state.extraSessionStudents
        }

        // Successfully mark present
        val updatedPresent = (state.presentStudentIds + foundGlobalStudent.studentId)
        val updatedAbsent = state.absentStudentIds - foundGlobalStudent.studentId
        val updatedStatusMap = state.attendanceStatusMap + (foundGlobalStudent.studentId to AttendanceStatus.PRESENT)
        val updatedRecent = (listOf(foundGlobalStudent) + state.recentScannedStudents.filter { it.studentId != foundGlobalStudent.studentId }).take(5)

        _uiState.update {
            it.copy(
                extraSessionStudents = updatedExtra,
                presentStudentIds = updatedPresent,
                absentStudentIds = updatedAbsent,
                attendanceStatusMap = updatedStatusMap,
                recentScannedStudents = updatedRecent
            )
        }
        applyFilters()
        
        updateScanFeedback(presentFeedbackFor(foundGlobalStudent).copy(rawCode = code))
    }

    fun addStudentToCurrentSession(studentId: String) {
        val student = allStudentsList.find { it.studentId == studentId } ?: return

        // Verify teacher ownership
        val authTeacherId = com.example.data.SupabaseClientProvider.mockTeacherId
            ?: try { com.example.data.SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
        if (authTeacherId != null && !student.teacherId.isNullOrBlank() && student.teacherId != authTeacherId) {
            _uiState.update { it.copy(errorMessage = "لا يمكن إضافة طالب غير تابع لك.") }
            return
        }

        val currentState = _uiState.value
        if (currentState.selectedGroupId != null && student.groupId != currentState.selectedGroupId) {
            _uiState.update {
                it.copy(errorMessage = "${student.fullName} ليس ضمن المجموعة المحددة.")
            }
            updateScanFeedback(ScanFeedback(student, ScanResultType.WRONG_GROUP, student.studentCode))
            return
        }

        val alreadyInScope = currentState.allStudentsInScope.any { it.studentId == studentId }
        val updatedExtra = if (currentState.selectedGroupId == null && !alreadyInScope) {
            currentState.extraSessionStudents + student
        } else {
            currentState.extraSessionStudents
        }

        val updatedPresent = currentState.presentStudentIds + studentId

        _uiState.update { state ->
            state.copy(
                extraSessionStudents = updatedExtra,
                presentStudentIds = updatedPresent,
                isAddStudentDialogOpen = false
            )
        }
        applyFilters()
        updateScanFeedback(presentFeedbackFor(student))
    }

    fun openAddStudentDialog() {
        _uiState.update { it.copy(isAddStudentDialogOpen = true) }
    }

    fun closeAddStudentDialog() {
        _uiState.update { it.copy(isAddStudentDialogOpen = false) }
    }

    fun getAllAvailableStudentsForAdd(): List<Student> {
        val inScopeIds = _uiState.value.allStudentsInScope.map { it.studentId }.toSet()
        return allStudentsList.filterNot { inScopeIds.contains(it.studentId) }
    }

    private fun updateScanFeedback(feedback: ScanFeedback) {
        feedbackJob?.cancel()
        _uiState.update { it.copy(scanFeedback = feedback) }
        if (feedback.type != ScanResultType.ALREADY_ABSENT) {
            feedbackJob = viewModelScope.launch {
                delay(3000)
                _uiState.update { it.copy(scanFeedback = null) }
            }
        }
    }

    fun clearScanFeedback() {
        feedbackJob?.cancel()
        _uiState.update { it.copy(scanFeedback = null) }
    }

    private fun applyFilters() {
        _uiState.update { state ->
            val query = state.searchQuery.trim().lowercase()
            val base = when {
                state.selectedGroupId != null -> allStudentsList.filter { it.groupId == state.selectedGroupId }
                state.selectedGradeId != null -> allStudentsList.filter { it.gradeId == state.selectedGradeId }
                else -> allStudentsList
            }
            val extra = if (state.selectedGroupId == null) state.extraSessionStudents else emptyList()
            val scope = (base + extra).distinctBy { it.studentId }

            val filtered = scope.filter { student ->
                val matchesQuery = query.isEmpty() ||
                        student.fullName.lowercase().contains(query) ||
                        student.studentCode.lowercase().contains(query)
                matchesQuery
            }

            val paid = scope.count { state.paymentsMap[it.studentId]?.isPaid == true }
            val unpaid = (scope.size - paid).coerceAtLeast(0)

            state.copy(
                baseGroupStudents = base,
                allStudentsInScope = scope,
                filteredStudents = filtered,
                paidCount = paid,
                unpaidCount = unpaid
            )
        }
    }

    fun finishAttendance() {
        val currentState = _uiState.value
        if (currentState.isSaving) return // Prevent concurrent duplicate submissions
        val scopeStudents = currentState.allStudentsInScope
        if (scopeStudents.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "لا يوجد طلاب في الصف/المجموعة المحددة.") }
            return
        }

        _uiState.update { it.copy(isSaving = true, errorMessage = null, isScannerActive = false) }

        viewModelScope.launch {
            try {
                val date = currentState.currentDate
                val presentIds = currentState.presentStudentIds
                val currentGroupId = currentState.selectedGroupId
                val baseStudents = if (currentGroupId != null) {
                    currentState.baseGroupStudents.filter { it.groupId == currentGroupId }
                } else {
                    currentState.baseGroupStudents
                }
                val extraStudents = if (currentGroupId == null) currentState.extraSessionStudents else emptyList()

                val records = mutableListOf<BatchAttendanceItemDto>()

                if (currentGroupId != null) {
                    // 1. Base group students:
                    // If PRESENT -> PRESENT
                    // If NOT present -> ABSENT
                    for (student in baseStudents) {
                        val status = if (presentIds.contains(student.studentId)) {
                            AttendanceStatus.PRESENT
                        } else {
                            AttendanceStatus.ABSENT
                        }
                        records.add(
                            BatchAttendanceItemDto(
                                studentId = student.studentId,
                                status = status.name,
                                note = null
                            )
                        )
                    }

                    // 2. Extra/Guest students:
                    // If PRESENT -> PRESENT in this group
                    // If NOT present -> DO NOT record ABSENT!
                    for (student in extraStudents) {
                        if (presentIds.contains(student.studentId)) {
                            records.add(
                                BatchAttendanceItemDto(
                                    studentId = student.studentId,
                                    status = AttendanceStatus.PRESENT.name,
                                    note = "طالب ضيف من مجموعة أخرى"
                                )
                            )
                        }
                    }
                } else {
                    for (student in scopeStudents) {
                        val status = if (presentIds.contains(student.studentId)) {
                            AttendanceStatus.PRESENT
                        } else {
                            AttendanceStatus.ABSENT
                        }
                        records.add(
                            BatchAttendanceItemDto(
                                studentId = student.studentId,
                                status = status.name,
                                note = null
                            )
                        )
                    }
                }

                val result = attendanceRepository.recordBatchAttendance(
                    date = date,
                    records = records,
                    groupId = currentGroupId
                )

                if (result.isSuccess) {
                    val summary = result.getOrNull()
                    val newStatusMap = records.associate { it.studentId to AttendanceStatus.fromString(it.status) }
                    val newPresent = records.filter { it.status == AttendanceStatus.PRESENT.name || it.status == AttendanceStatus.LATE.name }.map { it.studentId }.toSet()
                    val newAbsent = records.filter { it.status == AttendanceStatus.ABSENT.name }.map { it.studentId }.toSet()
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            presentStudentIds = newPresent,
                            absentStudentIds = newAbsent,
                            attendanceStatusMap = it.attendanceStatusMap + newStatusMap,
                            saveSummary = FastAttendanceSummary(
                                presentCount = summary?.presentCount ?: records.count { r -> r.status == AttendanceStatus.PRESENT.name },
                                absentCount = summary?.absentCount ?: records.count { r -> r.status == AttendanceStatus.ABSENT.name },
                                totalCount = summary?.total ?: records.size,
                                date = date
                            )
                        )
                    }
                    applyFilters()
                } else {
                    val ex = result.exceptionOrNull()
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            errorMessage = ex?.message ?: "فشل حفظ تسجيل الحضور، يرجى التحقق من الاتصال بالإنترنت والمحاولة مرة أخرى."
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = e.message ?: "حدث خطأ غير متوقع أثناء حفظ تسجيل الحضور."
                    )
                }
            }
        }
    }

    fun dismissSummary() {
        _uiState.update {
            it.copy(
                saveSummary = null,
                searchQuery = ""
            )
        }
        applyFilters()
        loadExistingAttendance()
    }

    fun setStudentsForScope(scopeStudents: List<Student>, allStudents: List<Student>) {
        val activeStudents = allStudents.filter { it.deletedAt == null }
        allStudentsList = activeStudents
        val selectedGradeId = _uiState.value.selectedGradeId
        val selectedGroupId = _uiState.value.selectedGroupId
        updateLookupMaps(activeStudents, selectedGradeId, selectedGroupId)

        val actualScope = when {
            selectedGroupId != null -> activeStudents.filter { it.groupId == selectedGroupId }
            selectedGradeId != null -> activeStudents.filter { it.gradeId == selectedGradeId }
            else -> scopeStudents.filter { it.deletedAt == null }
        }

        _uiState.update { state ->
            val paid = actualScope.count { state.paymentsMap[it.studentId]?.isPaid == true }
            val unpaid = (actualScope.size - paid).coerceAtLeast(0)
            state.copy(
                baseGroupStudents = actualScope,
                extraSessionStudents = if (selectedGroupId != null) emptyList() else state.extraSessionStudents,
                allStudentsInScope = actualScope,
                filteredStudents = actualScope,
                paidCount = paid,
                unpaidCount = unpaid
            )
        }
        loadExistingAttendance()
    }

    fun clearErrorMessage() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}


