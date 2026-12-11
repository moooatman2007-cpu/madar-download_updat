package com.example.ui.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Exam
import com.example.core.model.Group
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.repository.ExamRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.HomeworkRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

enum class GroupAssessmentMode { EXAM, HOMEWORK }

data class GroupAssessmentUiState(
    val isLoading: Boolean = true,
    val group: Group? = null,
    val students: List<Student> = emptyList(),
    val exams: List<Exam> = emptyList(),
    val homeworks: List<Homework> = emptyList(),
    val mode: GroupAssessmentMode = GroupAssessmentMode.EXAM,
    val examName: String = "امتحان أسبوعي",
    val examSubject: String = "",
    val examDate: String = LocalDate.now(ZoneId.of("Africa/Cairo")).toString(),
    val examMaxScore: String = "100",
    val scoreInputs: Map<String, String> = emptyMap(),
    val homeworkTitle: String = "",
    val homeworkNote: String = "",
    val homeworkDate: String = LocalDate.now(ZoneId.of("Africa/Cairo")).toString(),
    val homeworkRetryStudentIds: Set<String>? = null,
    val isSaving: Boolean = false,
    val message: String? = null,
    val error: String? = null
) {
    val completedHomeworkCount: Int get() = homeworks.count { it.status == HomeworkStatus.COMPLETED }
    val pendingHomeworkCount: Int get() = homeworks.count { it.status == HomeworkStatus.PENDING }
    val missedHomeworkCount: Int get() = homeworks.count { it.status == HomeworkStatus.NOT_COMPLETED }
}

class GroupAssessmentViewModel(
    private val groupRepository: GroupRepository = RepositoryProvider.groupRepository,
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val examRepository: ExamRepository = RepositoryProvider.examRepository,
    private val homeworkRepository: HomeworkRepository = RepositoryProvider.homeworkRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(GroupAssessmentUiState())
    val uiState: StateFlow<GroupAssessmentUiState> = _uiState.asStateFlow()
    private var loadedGroupId: String? = null

    fun load(groupId: String) {
        if (groupId.isBlank() || loadedGroupId == groupId) return
        loadedGroupId = groupId
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, message = null) }
            try {
                val teacher = teacherRepository.fetchCurrentTeacher()
                val teacherId = teacher?.id?.takeIf { it.isNotBlank() }
                    ?: SupabaseClientProvider.mockTeacherId
                    ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
                if (teacherId.isNullOrBlank()) {
                    _uiState.update { it.copy(isLoading = false, error = "سجّل الدخول لعرض بيانات المجموعة.") }
                    return@launch
                }
                groupRepository.refreshGroups(teacherId)
                studentRepository.refreshStudents()

                combine(
                    groupRepository.observeGroups(teacherId),
                    studentRepository.getStudents(),
                    examRepository.getAllExamsForTeacher(),
                    homeworkRepository.getHomeworkForTeacher()
                ) { groups, allStudents, allExams, allHomework ->
                    val group = groups.firstOrNull { it.id == groupId && it.teacherId == teacherId }
                    val activeStudents = allStudents
                        .filter {
                            it.groupId == groupId && it.deletedAt == null &&
                                (it.teacherId.isNullOrBlank() || it.teacherId == teacherId)
                        }
                        .sortedBy { it.fullName }
                    val ids = activeStudents.map { it.studentId }.toSet()
                    Triple(
                        group to activeStudents,
                        allExams.filter { it.studentId in ids && (it.teacherId.isBlank() || it.teacherId == teacherId) },
                        allHomework.filter { it.studentId in ids && (it.teacherId.isBlank() || it.teacherId == teacherId) }
                    )
                }.collect { snapshot ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            group = snapshot.first.first,
                            students = snapshot.first.second,
                            exams = snapshot.second,
                            homeworks = snapshot.third,
                            error = if (snapshot.first.first == null) "المجموعة غير موجودة أو لم تعد متاحة." else null
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "تعذر تحميل بيانات المجموعة.") }
            }
        }
    }

    fun selectMode(mode: GroupAssessmentMode) = _uiState.update { it.copy(mode = mode, message = null, error = null) }
    fun onExamNameChange(value: String) = _uiState.update { it.copy(examName = value, message = null) }
    fun onExamSubjectChange(value: String) = _uiState.update { it.copy(examSubject = value) }
    fun onExamDateChange(value: String) = _uiState.update { it.copy(examDate = value) }
    fun onExamMaxScoreChange(value: String) = _uiState.update { it.copy(examMaxScore = value) }
    fun onScoreChange(studentId: String, value: String) = _uiState.update {
        it.copy(scoreInputs = it.scoreInputs + (studentId to value), error = null)
    }
    fun onHomeworkTitleChange(value: String) = _uiState.update { it.copy(homeworkTitle = value, error = null) }
    fun onHomeworkNoteChange(value: String) = _uiState.update { it.copy(homeworkNote = value) }
    fun onHomeworkDateChange(value: String) = _uiState.update { it.copy(homeworkDate = value, error = null) }

    fun applyExamTemplate(template: String) {
        val title = when (template) {
            "يومي" -> "امتحان يومي"
            "شهري" -> "امتحان شهري"
            else -> "امتحان أسبوعي"
        }
        _uiState.update { it.copy(examName = title, scoreInputs = emptyMap(), error = null, message = null) }
    }

    fun saveGroupExam() {
        val state = _uiState.value
        if (state.isSaving) return
        if (state.students.isEmpty()) {
            _uiState.update { it.copy(error = "لا يوجد طلاب نشطون في هذه المجموعة.") }
            return
        }
        if (state.examName.isBlank()) {
            _uiState.update { it.copy(error = "اكتب اسم الامتحان أولًا.") }
            return
        }
        val date = runCatching { LocalDate.parse(state.examDate.trim()) }.getOrNull()
        if (date == null) {
            _uiState.update { it.copy(error = "اكتب تاريخًا صحيحًا بصيغة YYYY-MM-DD.") }
            return
        }
        val maxScore = state.examMaxScore.trim().replace(',', '.').toDoubleOrNull()
        if (maxScore == null || !maxScore.isFinite() || maxScore <= 0.0) {
            _uiState.update { it.copy(error = "الدرجة النهائية يجب أن تكون رقمًا أكبر من صفر.") }
            return
        }
        val scores = state.students.mapNotNull { student ->
            val raw = state.scoreInputs[student.studentId]?.trim().orEmpty()
            if (raw.isBlank()) null else student to raw.replace(',', '.').toDoubleOrNull()
        }
        if (scores.isEmpty()) {
            _uiState.update { it.copy(error = "أدخل درجة طالب واحد على الأقل قبل الحفظ.") }
            return
        }
        if (scores.any { it.second == null || !it.second!!.isFinite() || it.second!! < 0.0 || it.second!! > maxScore }) {
            _uiState.update { it.copy(error = "راجع الدرجات: يجب أن تكون أرقامًا من صفر حتى الدرجة النهائية.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            var saved = 0
            val failures = mutableListOf<String>()
            val failedIds = mutableSetOf<String>()
            scores.forEach { (student, score) ->
                val result = examRepository.addExam(
                    studentId = student.studentId,
                    date = date.toString(),
                    examName = state.examName.trim(),
                    subject = state.examSubject.trim().ifBlank { null },
                    score = score!!,
                    maxScore = maxScore,
                    note = null
                )
                if (result.isSuccess) saved++ else {
                    failures += student.fullName
                    failedIds += student.studentId
                }
            }
            _uiState.update {
                it.copy(
                    isSaving = false,
                    scoreInputs = if (failures.isEmpty()) emptyMap() else it.scoreInputs.filterKeys { key -> key in failedIds },
                    message = if (failures.isEmpty()) "تم تسجيل درجات $saved طالب. النجاح محسوب تلقائيًا من 50%."
                    else "تم حفظ $saved درجة، وتعذر حفظ " + failures.size + ". احتفظنا بدرجات المتعذر حفظهم لإعادة المحاولة دون تكرار المحفوظ.",
                    error = failures.takeIf { it.isNotEmpty() }?.joinToString("، ", prefix = "تعذر الحفظ للطلاب: ")
                )
            }
        }
    }

    fun saveGroupHomework() {
        val state = _uiState.value
        if (state.isSaving) return
        if (state.homeworkTitle.isBlank()) {
            _uiState.update { it.copy(error = "اكتب عنوان الواجب أولًا.") }
            return
        }
        val targetStudents = state.homeworkRetryStudentIds?.let { retryIds ->
            state.students.filter { it.studentId in retryIds }
        } ?: state.students
        if (targetStudents.isEmpty()) {
            _uiState.update { it.copy(error = "لا يوجد طلاب متبقون لإعادة إسناد الواجب لهم.") }
            return
        }
        val date = runCatching { LocalDate.parse(state.homeworkDate.trim()) }.getOrNull()
        if (date == null) {
            _uiState.update { it.copy(error = "اكتب تاريخًا صحيحًا للواجب بصيغة YYYY-MM-DD.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, message = null) }
            var saved = 0
            val failures = mutableListOf<String>()
            val failedIds = mutableSetOf<String>()
            targetStudents.forEach { student ->
                val result = homeworkRepository.addHomework(
                    studentId = student.studentId,
                    date = date.toString(),
                    title = state.homeworkTitle.trim(),
                    status = HomeworkStatus.PENDING,
                    note = state.homeworkNote.trim().ifBlank { null }
                )
                if (result.isSuccess) saved++ else {
                    failures += student.fullName
                    failedIds += student.studentId
                }
            }
            _uiState.update {
                it.copy(
                    isSaving = false,
                    homeworkTitle = if (failures.isEmpty()) "" else it.homeworkTitle,
                    homeworkNote = if (failures.isEmpty()) "" else it.homeworkNote,
                    homeworkRetryStudentIds = failedIds.takeIf { it.isNotEmpty() },
                    message = if (failures.isEmpty()) "تم إسناد الواجب إلى $saved طالب، وحالة الجميع «قيد الانتظار»."
                    else "تم إسناد الواجب إلى $saved طالب، وتعذر حفظه لـ" + failures.size + ". إعادة المحاولة ستقتصر على الطلاب الذين فشلوا.",
                    error = failures.takeIf { it.isNotEmpty() }?.joinToString("، ", prefix = "تعذر الحفظ للطلاب: ")
                )
            }
        }
    }

    fun updateHomeworkStatus(homework: Homework, status: HomeworkStatus) {
        if (_uiState.value.isSaving || homework.status == status) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, message = null, error = null) }
            val result = homeworkRepository.updateHomework(homework.copy(status = status))
            _uiState.update {
                it.copy(
                    isSaving = false,
                    message = if (result.isSuccess) "تم تحديث حالة واجب الطالب." else null,
                    error = result.exceptionOrNull()?.message
                )
            }
        }
    }
}
