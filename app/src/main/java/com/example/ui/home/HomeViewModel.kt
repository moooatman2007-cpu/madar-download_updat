package com.example.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.Grade
import com.example.core.model.Teacher
import com.example.core.model.TeacherStats
import com.example.core.model.Student
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Recitation
import com.example.core.model.Exam
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.ExamRepository
import com.example.data.repository.GradeRepository
import com.example.data.repository.RecitationRepository
import com.example.data.repository.RepositoryProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.StudentRepository
import com.example.data.repository.TeacherRepository
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class FollowUpStudent(
    val studentId: String,
    val studentName: String,
    val reason: String
)

data class TodayGroup(
    val id: String,
    val name: String,
    val gradeName: String,
    val startTime: String,
    val endTime: String,
    val location: String?,
    val studentCount: Int
)

data class HomeUiState(
    val isLoading: Boolean = false,
    val grades: List<Grade> = emptyList(),
    val stats: TeacherStats = TeacherStats(),
    val teacherName: String = "",
    val avatarUrl: String? = null,
    val currentDate: String = "",
    val todayPresentCount: Int = 0,
    val todayAbsentCount: Int = 0,
    val todayNotRecordedCount: Int = 0,
    val attendancePercentage: Float = 0f,
    val recitationsThisMonth: Int = 0,
    val examsThisMonth: Int = 0,
    val followUpStudents: List<FollowUpStudent> = emptyList(),
    val todayGroups: List<TodayGroup> = emptyList(),
    val errorMessage: String? = null,
    val isOfflineError: Boolean = false
)

class HomeViewModel(
    private val studentRepository: StudentRepository = RepositoryProvider.studentRepository,
    private val gradeRepository: GradeRepository = RepositoryProvider.gradeRepository,
    private val attendanceRepository: AttendanceRepository = RepositoryProvider.attendanceRepository,
    private val recitationRepository: RecitationRepository = RepositoryProvider.recitationRepository,
    private val examRepository: ExamRepository = RepositoryProvider.examRepository,
    private val homeworkRepository: com.example.data.repository.HomeworkRepository = RepositoryProvider.homeworkRepository,
    private val groupRepository: com.example.data.repository.GroupRepository = RepositoryProvider.groupRepository,
    private val teacherRepository: TeacherRepository = RepositoryProvider.teacherRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(isLoading = true))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _loadError = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private var streamsStarted = false

    init {
        loadData()
    }

    fun retry() {
        loadData()
    }

    fun loadData() {
        val cairoTimeZone = TimeZone.getTimeZone("Africa/Cairo")
        val dateFormat = SimpleDateFormat("EEEE، d MMMM yyyy", Locale.forLanguageTag("ar")).apply {
            timeZone = cairoTimeZone
        }
        val todayStr = dateFormat.format(Date())

        val calendar = Calendar.getInstance(cairoTimeZone)
        val currentYear = calendar.get(Calendar.YEAR)
        val currentMonth = calendar.get(Calendar.MONTH) + 1

        _loadError.value = null to false
        _uiState.update { it.copy(currentDate = todayStr, isLoading = true, errorMessage = null, isOfflineError = false) }

        // 1. Fetch teacher, counts, and core collections directly from Supabase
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
                val attListDeferred = async { attendanceRepository.refreshAllAttendanceForTeacher() }
                val recListDeferred = async { recitationRepository.refreshAllRecitationsForTeacher() }
                val exListDeferred = async { examRepository.refreshAllExamsForTeacher() }
                val hwListDeferred = async { homeworkRepository.refreshHomeworkForTeacher() }

                val gradesRes = gradesDeferred.await()
                val studentsRes = studentsDeferred.await()
                val groupsRes = groupsDeferred?.await()
                attListDeferred.await()
                recListDeferred.await()
                exListDeferred.await()
                hwListDeferred.await()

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

                val (todayPresent, todayAbsent) = todayAttRes.getOrElse { 0 to 0 }
                val recThisMonth = recCountRes.getOrElse { 0 }
                val exThisMonth = exCountRes.getOrElse { 0 }
                val teacherName = teacher?.fullName?.ifBlank { null } ?: teacher?.email ?: ""
                _uiState.update { current ->
                    val notRecorded = (current.stats.totalStudents - (todayPresent + todayAbsent)).coerceAtLeast(0)
                    val totalRecorded = todayPresent + todayAbsent
                    val attendancePct = if (current.stats.totalStudents > 0) (totalRecorded.toFloat() / current.stats.totalStudents.toFloat()) * 100f else 0f
                    val (errMsg, isOff) = _loadError.value
                    current.copy(
                        isLoading = false,
                        teacherName = if (current.teacherName.isBlank()) teacherName else current.teacherName,
                        avatarUrl = current.avatarUrl ?: teacher?.avatarUrl,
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
                if (e is kotlinx.coroutines.CancellationException) throw e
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

        // 2. Observe reactive local Room streams immediately (Stale-While-Revalidate)
        viewModelScope.launch {
            val firstFive = combine(
                gradeRepository.getGrades(),
                studentRepository.getStats(),
                teacherRepository.getCurrentTeacher(),
                studentRepository.getStudents(),
                attendanceRepository.getAllAttendanceForTeacher()
            ) { liveGrades, stats, liveTeacher, students, attendance ->
                DataBundle1(liveGrades, stats, liveTeacher, students, attendance)
            }

            @OptIn(ExperimentalCoroutinesApi::class)
            val groupsAndDaysFlow = teacherRepository.getCurrentTeacher().flatMapLatest { teacher ->
                if (teacher != null) {
                    combine(
                        groupRepository.observeGroups(teacher.id),
                        groupRepository.observeAllGroupDays(teacher.id)
                    ) { groups, days ->
                        Pair(groups, days)
                    }
                } else {
                    flowOf(Pair(emptyList(), emptyList()))
                }
            }

            val lastThree = combine(
                recitationRepository.getAllRecitationsForTeacher(),
                examRepository.getAllExamsForTeacher(),
                homeworkRepository.getHomeworkForTeacher(),
                groupsAndDaysFlow
            ) { recitations, exams, homework, (groups, days) ->
                DataBundle2(recitations, exams, homework, groups, days)
            }

            combine(firstFive, lastThree, _loadError) { b1, b2, (errMsg, isOffline) ->
                val liveGrades = b1.liveGrades
                val stats = b1.stats
                val liveTeacher = b1.liveTeacher
                val students = b1.students
                val attendance = b1.attendance

                val recitations = b2.recitations
                val exams = b2.exams
                val homework = b2.homework
                val groups = b2.groups
                val groupDays = b2.groupDays

                val currentTeacher = liveTeacher
                val name = currentTeacher?.fullName?.ifBlank { null } ?: currentTeacher?.email ?: ""
                val avatar = currentTeacher?.avatarUrl
                val teacherStage = currentTeacher?.educationalStage

                val sourceGrades = liveGrades
                val filteredGrades = if (!teacherStage.isNullOrBlank()) {
                    sourceGrades.filter { com.example.core.model.EducationalStages.isGradeMatchingStage(it.name, teacherStage) }
                } else {
                    sourceGrades
                }
                val updatedGrades = filteredGrades.map { grade ->
                    grade.copy(studentCount = stats.gradeCounts[grade.id] ?: 0)
                }.sortedBy { it.displayOrder }

                val followUp = calculateFollowUpStudents(students, attendance, recitations, exams, homework)

                val todayCalendarDay = Calendar.getInstance(java.util.TimeZone.getTimeZone("Africa/Cairo")).get(Calendar.DAY_OF_WEEK)
                val dayOfWeekArabic = GroupDayMapper.arabicForCalendarDay(todayCalendarDay)

                val groupsToday = groups.filter { g ->
                    g.active && groupDays.any { gd ->
                        gd.groupId == g.id && GroupDayMapper.matchesCalendarDay(gd.dayOfWeek, todayCalendarDay)
                    }
                }.map { g ->
                    val gradeName = updatedGrades.find { gd -> gd.id == g.gradeId }?.name ?: ""
                    val count = students.count { st -> st.groupId == g.id }
                    TodayGroup(
                        id = g.id,
                        name = g.name,
                        gradeName = gradeName,
                        startTime = g.startTime,
                        endTime = g.endTime,
                        location = g.location,
                        studentCount = count
                    )
                }.sortedBy { tg -> tg.startTime }

                val currentPres = _uiState.value.todayPresentCount
                val currentAbs = _uiState.value.todayAbsentCount
                val totalStudents = stats.totalStudents
                val notRecorded = (totalStudents - (currentPres + currentAbs)).coerceAtLeast(0)
                val totalRecorded = currentPres + currentAbs
                val attendancePct = if (totalStudents > 0) (totalRecorded.toFloat() / totalStudents.toFloat()) * 100f else 0f

                HomeUiState(
                    isLoading = false,
                    grades = updatedGrades,
                    stats = stats,
                    teacherName = name,
                    avatarUrl = avatar,
                    currentDate = todayStr,
                    todayPresentCount = currentPres,
                    todayAbsentCount = currentAbs,
                    todayNotRecordedCount = notRecorded,
                    attendancePercentage = attendancePct,
                    recitationsThisMonth = _uiState.value.recitationsThisMonth,
                    examsThisMonth = _uiState.value.examsThisMonth,
                    followUpStudents = followUp,
                    todayGroups = groupsToday,
                    errorMessage = errMsg,
                    isOfflineError = isOffline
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
        val groupDays: List<GroupDay>
    )

    private fun calculateFollowUpStudents(
        students: List<Student>,
        attendance: List<Attendance>,
        recitations: List<Recitation>,
        exams: List<Exam>,
        homework: List<Homework>
    ): List<FollowUpStudent> {
        val followUpList = mutableListOf<FollowUpStudent>()
        val thirtyDaysAgo = LocalDate.now().minusDays(30).toString()
        val fourteenDaysAgo = LocalDate.now().minusDays(14).toString()

        // O(1) indexed lookups
        val attendanceByStudent = attendance.groupBy { it.studentId }
        val recitationsByStudent = recitations.groupBy { it.studentId }
        val examsByStudent = exams.groupBy { it.studentId }
        val homeworkByStudent = homework.groupBy { it.studentId }

        students.forEach { student ->
            val studentAttendance = attendanceByStudent[student.studentId] ?: emptyList()
            val studentRecitations = recitationsByStudent[student.studentId] ?: emptyList()
            val studentExams = examsByStudent[student.studentId] ?: emptyList()
            val studentHomework = homeworkByStudent[student.studentId] ?: emptyList()

            // Rule A: 3+ absences in last 30 days
            val absencesInLast30Days = studentAttendance.filter { 
                it.status == AttendanceStatus.ABSENT && it.date >= thirtyDaysAgo 
            }.size
            if (absencesInLast30Days >= 3) {
                followUpList.add(FollowUpStudent(student.studentId, student.fullName, "غياب متكرر — $absencesInLast30Days مرات خلال آخر 30 يوم"))
                return@forEach
            }

            // Rule B: Absent in last 2 recorded sessions
            if (studentAttendance.size >= 2) {
                val lastTwo = studentAttendance.take(2)
                if (lastTwo.all { it.status == AttendanceStatus.ABSENT }) {
                    followUpList.add(FollowUpStudent(student.studentId, student.fullName, "غياب في آخر حصتين"))
                    return@forEach
                }
            }

            // Rule C: 2+ incomplete homework in last 30 days
            val incompleteHomeworkLast30 = studentHomework.filter {
                it.status == HomeworkStatus.NOT_COMPLETED && it.date >= thirtyDaysAgo
            }.size
            if (incompleteHomeworkLast30 >= 2) {
                followUpList.add(FollowUpStudent(student.studentId, student.fullName, "واجبان غير مكتملين أو أكثر"))
                return@forEach
            }

            // Rule D: No recitation in last 14 days
            if (studentRecitations.isNotEmpty()) {
                val lastRecitationDate = studentRecitations.maxOf { it.date }
                if (lastRecitationDate < fourteenDaysAgo) {
                    followUpList.add(FollowUpStudent(student.studentId, student.fullName, "لم يسجل تسميع منذ 14 يوم"))
                    return@forEach
                }
            }

            // Rule E: Average of last 3 exams < 50%
            if (studentExams.isNotEmpty()) {
                val lastThreeExams = studentExams.take(3)
                val avgPct = lastThreeExams.map { (it.score / it.maxScore) * 100.0 }.average()
                if (avgPct < 50.0) {
                    followUpList.add(FollowUpStudent(student.studentId, student.fullName, "درجات منخفضة في آخر الاختبارات"))
                    return@forEach
                }
            }
        }

        return followUpList.take(5)
    }
}
