package com.example.ui.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.*
import com.example.data.repository.*
import com.example.util.isOfflineOrNetworkError
import com.example.util.toArabicErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class ReportsTab(val titleAr: String) {
    GROUP_DAILY("تقرير مجموعة"),
    GRADE_DAILY("تقرير صف"),
    TEACHER_DAILY("تقرير المدرس"),
    STUDENT("تقرير طالب"),
    TOP_STUDENTS("الأوائل");

    companion object {
        val GROUP = GROUP_DAILY
    }
}

enum class DailyAttendanceStatus(val labelAr: String, val iconSymbol: String) {
    PRESENT("حاضر", "🟢"),
    ABSENT("غائب", "🔴"),
    NO_RECORD("لم يسجل", "⚪")
}

data class StudentDailyAttendance(
    val student: Student,
    val status: DailyAttendanceStatus,
    val note: String? = null,
    val attendance: Attendance? = null
) {
    val attendanceId: String? get() = attendance?.attendanceId
}

data class StudentDailyRecitation(
    val student: Student,
    val recitation: Recitation
)

data class StudentDailyExam(
    val student: Student,
    val exam: Exam
)

data class StudentDailyHomework(
    val student: Student,
    val homework: Homework
)

data class NotificationBatchSummary(
    val totalCount: Int,
    val createdCount: Int,
    val alreadyExistsCount: Int,
    val failedCount: Int,
    val skippedCount: Int,
    val message: String,
    val deliveryStatus: NotificationDeliveryStatus = NotificationDeliveryStatus.IDLE,
    val workerClaimedCount: Int = 0,
    val workerSuccessCount: Int = 0,
    val workerFailedCount: Int = 0
)

enum class GroupReportMode(val labelAr: String) {
    PERIOD("فترة زمنية"),
    DAILY("تقرير يومي")
}

data class StudentGroupPeriodAttendance(
    val student: Student,
    val primaryGroupName: String,
    val presentCount: Int,
    val absentCount: Int,
    val lateCount: Int,
    val excusedCount: Int,
    val totalRecordedSessions: Int,
    val attendanceRate: Float,
    val isGuest: Boolean
)

data class GroupPeriodReportData(
    val group: Group,
    val gradeName: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val totalSessionsHeld: Int,
    val totalStudents: Int,
    val avgAttendanceRate: Float,
    val studentList: List<StudentGroupPeriodAttendance>
)

data class GroupDailyReportData(
    val group: Group,
    val gradeName: String,
    val date: LocalDate,
    val totalStudents: Int,
    val presentCount: Int,
    val absentCount: Int,
    val noRecordCount: Int,
    val studentList: List<StudentDailyAttendance>,
    val dailyRecitations: List<StudentDailyRecitation> = emptyList(),
    val dailyExams: List<StudentDailyExam> = emptyList()
) {
    val absentStudents: List<StudentDailyAttendance>
        get() = studentList.filter { it.status == DailyAttendanceStatus.ABSENT && it.attendance != null }
}

data class GroupBreakdown(
    val group: Group,
    val totalStudents: Int,
    val presentCount: Int,
    val absentCount: Int,
    val noRecordCount: Int
)

data class GradeDailyReportData(
    val grade: Grade,
    val date: LocalDate,
    val totalStudents: Int,
    val totalGroups: Int,
    val presentCount: Int,
    val absentCount: Int,
    val noRecordCount: Int,
    val groupBreakdowns: List<GroupBreakdown>,
    val studentList: List<StudentDailyAttendance> = emptyList(),
    val dailyRecitations: List<StudentDailyRecitation> = emptyList(),
    val dailyExams: List<StudentDailyExam> = emptyList()
) {
    val absentStudents: List<StudentDailyAttendance>
        get() = studentList.filter { it.status == DailyAttendanceStatus.ABSENT && it.attendance != null }
}

data class StageDailyReport(
    val stageName: String,
    val totalStudents: Int,
    val totalGroups: Int,
    val presentCount: Int,
    val absentCount: Int,
    val noRecordCount: Int,
    val gradeBreakdowns: List<GradeDailyReportData>
)

data class TeacherDailyReportData(
    val date: LocalDate,
    val totalStudents: Int,
    val totalGroups: Int,
    val totalGradesWithGroups: Int,
    val presentCount: Int,
    val absentCount: Int,
    val noRecordCount: Int,
    val stageBreakdowns: List<StageDailyReport>
)

data class StudentReportData(
    val student: Student,
    val attendancePercent: Float,
    val presentCount: Int,
    val absentCount: Int,
    val recitationAvg: Float,
    val recitationCount: Int,
    val homeworkPercent: Float,
    val homeworkCompletedCount: Int,
    val homeworkIncompleteCount: Int,
    val examAvg: Float,
    val examCount: Int,
    val attendanceDetails: List<Attendance>,
    val recitationDetails: List<Recitation>,
    val homeworkDetails: List<Homework>,
    val examDetails: List<Exam>
)

data class GroupReportData(
    val grade: Grade,
    val totalStudents: Int,
    val avgAttendance: Float,
    val totalRecitations: Int,
    val homeworkCompleted: Int,
    val homeworkIncomplete: Int,
    val totalExams: Int,
    val avgExamScore: Float,
    val studentStats: List<StudentGroupMetric>
)

data class StudentGroupMetric(
    val student: Student,
    val attendanceRate: Float,
    val recitationRate: Float,
    val examRate: Float
)

data class TopStudent(
    val student: Student,
    val overallScore: Double?,
    val isQualified: Boolean,
    val rank: Int = 0,
    val isTied: Boolean = false,
    val recitationCount: Int = 0,
    val recitationAvg: Float? = null,
    val examCount: Int = 0,
    val examAvg: Float? = null,
    val homeworkCount: Int = 0,
    val completedHomeworkCount: Int = 0,
    val homeworkPercent: Float? = null,
    val attendanceCount: Int = 0,
    val presentCount: Int = 0,
    val absentCount: Int = 0,
    val attendancePercent: Float? = null,
    val unqualifiedReason: String? = null
)

enum class TopStudentsMode { CLASS, GROUP }

data class TopStudentsReportData(
    val title: String,
    val students: List<TopStudent>,
    val unqualifiedStudents: List<TopStudent> = emptyList(),
    val selectedGradeName: String?,
    val selectedGroupName: String?,
    val minRecitationsRequired: Int = ReportsViewModel.MIN_RECITATIONS_REQUIRED,
    val minExamsRequired: Int = ReportsViewModel.MIN_EXAMS_REQUIRED,
    val minHomeworkRequired: Int = ReportsViewModel.MIN_HOMEWORK_REQUIRED,
    val totalRecitationsCount: Int = 0,
    val totalExamsCount: Int = 0,
    val totalHomeworkCount: Int = 0,
    val isDataSufficient: Boolean = false,
    val sufficientDataMessage: String? = null
)

data class ReportsUiState(
    val isLoading: Boolean = false,
    val loadError: String? = null,
    val isOfflineError: Boolean = false,
    val selectedTab: ReportsTab = ReportsTab.GROUP_DAILY,
    val selectedDate: LocalDate = LocalDate.now(),
    val startDate: LocalDate = LocalDate.now().minusDays(30),
    val endDate: LocalDate = LocalDate.now(),
    val students: List<Student> = emptyList(),
    val grades: List<Grade> = emptyList(),
    val groups: List<Group> = emptyList(),
    val selectedStudentId: String? = null,
    val selectedGradeId: String? = null,
    val selectedGroupId: String? = null,
    val groupReportMode: GroupReportMode = GroupReportMode.PERIOD,
    val groupPeriodReport: GroupPeriodReportData? = null,
    val groupDailyReport: GroupDailyReportData? = null,
    val gradeDailyReport: GradeDailyReportData? = null,
    val teacherDailyReport: TeacherDailyReportData? = null,
    val studentReport: StudentReportData? = null,
    val groupReport: GroupReportData? = null,
    val topStudentsReport: TopStudentsReportData? = null,
    val topStudentsMode: TopStudentsMode = TopStudentsMode.CLASS,
    val currentMonthlyReport: MonthlyReport? = null,
    val allAbsentStudents: List<StudentDailyAttendance> = emptyList(),
    val allDailyRecitations: List<StudentDailyRecitation> = emptyList(),
    val allDailyExams: List<StudentDailyExam> = emptyList(),
    val incompleteHomework: List<StudentDailyHomework> = emptyList(),
    val isSendingNotification: Boolean = false,
    val notificationMessage: String? = null,
    val notificationStatus: NotificationDeliveryStatus = NotificationDeliveryStatus.IDLE
)

private data class FilterParams(
    val tab: ReportsTab,
    val date: LocalDate,
    val start: LocalDate,
    val end: LocalDate,
    val studentId: String?,
    val gradeId: String?,
    val groupId: String?,
    val groupReportMode: GroupReportMode,
    val topStudentsMode: TopStudentsMode
)

private data class RepoData(
    val students: List<Student>,
    val grades: List<Grade>,
    val groups: List<Group>,
    val attendance: List<Attendance>,
    val recitations: List<Recitation>,
    val exams: List<Exam>,
    val homework: List<Homework>
)

private data class StudentDailyStatusInfo(
    val effectiveGroupId: String?,
    val status: DailyAttendanceStatus,
    val note: String?,
    val attendance: Attendance?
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
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    companion object {
        const val MIN_RECITATIONS_REQUIRED = 3
        const val MIN_EXAMS_REQUIRED = 3
        const val MIN_HOMEWORK_REQUIRED = 3
    }

    private val _selectedTab = MutableStateFlow(ReportsTab.GROUP_DAILY)
    private val _selectedDate = MutableStateFlow(LocalDate.now())
    private val _startDate = MutableStateFlow(LocalDate.now().minusDays(30))
    private val _endDate = MutableStateFlow(LocalDate.now())
    private val _selectedStudentId = MutableStateFlow<String?>(null)
    private val _selectedGradeId = MutableStateFlow<String?>(null)
    private val _selectedGroupId = MutableStateFlow<String?>(null)
    private val _groupReportMode = MutableStateFlow(GroupReportMode.PERIOD)
    private val _currentMonthlyReport = MutableStateFlow<MonthlyReport?>(null)
    private val _isSendingNotification = MutableStateFlow(false)
    private val _notificationMessage = MutableStateFlow<String?>(null)
    private val _notificationStatus = MutableStateFlow(NotificationDeliveryStatus.IDLE)
    private val _topStudentsMode = MutableStateFlow(TopStudentsMode.CLASS)
    private val _isLoading = MutableStateFlow(false)
    private val _loadError = MutableStateFlow<Pair<String?, Boolean>>(null to false)
    private val _teacherId = MutableStateFlow("")

    private val _uiState = MutableStateFlow(ReportsUiState())
    val uiState: StateFlow<ReportsUiState> = _uiState.asStateFlow()

    init {
        loadData()
        performRefresh(force = true)
    }

    fun retry() {
        performRefresh(force = true)
    }

    fun refresh() {
        performRefresh(force = false)
    }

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
                    val gradesDef = async(ioDispatcher) {
                        gradeRepository.refreshGradesResult(teacher?.educationalStage)
                    }
                    val studentsDef = async(ioDispatcher) { studentRepository.refreshStudents() }
                    val attendanceDef = async(ioDispatcher) { attendanceRepository.refreshAllAttendanceForTeacher() }
                    val recitationsDef = async(ioDispatcher) { recitationRepository.refreshAllRecitationsForTeacher() }
                    val examsDef = async(ioDispatcher) { examRepository.refreshAllExamsForTeacher() }
                    val homeworkDef = async(ioDispatcher) { homeworkRepository.refreshHomeworkForTeacher() }

                    val groupsRes = groupsDef.await()
                    val gradesRes = gradesDef.await()
                    val studentsRes = studentsDef.await()
                    val attendanceRes = attendanceDef.await()
                    val recitationsRes = recitationsDef.await()
                    val examsRes = examsDef.await()
                    val homeworkRes = homeworkDef.await()

                    val firstError = groupsRes.exceptionOrNull()
                        ?: gradesRes.exceptionOrNull()
                        ?: studentsRes.exceptionOrNull()
                        ?: attendanceRes.exceptionOrNull()
                        ?: recitationsRes.exceptionOrNull()
                        ?: examsRes.exceptionOrNull()
                        ?: homeworkRes.exceptionOrNull()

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
            val paramsFlow = combine(
                combine(_selectedTab, _selectedDate, _startDate) { tab, date, start -> Triple(tab, date, start) },
                combine(_endDate, _groupReportMode, _topStudentsMode) { end, mode, topMode -> Triple(end, mode, topMode) },
                combine(_selectedStudentId, _selectedGradeId, _selectedGroupId) { studentId, gradeId, groupId -> Triple(studentId, gradeId, groupId) }
            ) { p1, p2, p3 ->
                FilterParams(
                    tab = p1.first,
                    date = p1.second,
                    start = p1.third,
                    end = p2.first,
                    groupReportMode = p2.second,
                    topStudentsMode = p2.third,
                    studentId = p3.first,
                    gradeId = p3.second,
                    groupId = p3.third
                )
            }

            val groupsFlow = _teacherId.flatMapLatest { id ->
                if (id.isNotBlank()) {
                    groupRepository.observeGroups(id)
                } else {
                    flowOf(emptyList())
                }
            }

            val repoDataFlow = combine(
                combine(
                    studentRepository.getStudents(),
                    gradeRepository.getGrades(),
                    groupsFlow,
                    attendanceRepository.getAllAttendanceForTeacher()
                ) { students, grades, groups, attendance ->
                    listOf(students, grades, groups, attendance)
                },
                combine(
                    recitationRepository.getAllRecitationsForTeacher(),
                    examRepository.getAllExamsForTeacher(),
                    homeworkRepository.getHomeworkForTeacher()
                ) { rec, ex, hw ->
                    listOf(rec, ex, hw)
                }
            ) { part1, part2 ->
                @Suppress("UNCHECKED_CAST")
                RepoData(
                    students = part1[0] as List<Student>,
                    grades = part1[1] as List<Grade>,
                    groups = part1[2] as List<Group>,
                    attendance = part1[3] as List<Attendance>,
                    recitations = part2[0] as List<Recitation>,
                    exams = part2[1] as List<Exam>,
                    homework = part2[2] as List<Homework>
                )
            }

            combine(paramsFlow, repoDataFlow, _teacherId) { params, repo, teacherId ->
                val tab = params.tab
                val selectedDate = params.date
                val start = params.start
                val end = params.end
                val studentId = params.studentId
                var gradeId = params.gradeId
                var groupId = params.groupId

                val allStudents = repo.students
                val allGrades = repo.grades
                val allGroups = repo.groups
                val allAttendance = repo.attendance
                val allRecitations = repo.recitations
                val allExams = repo.exams
                val allHomework = repo.homework

                // Tenant filtering:
                val filteredStudents = allStudents.filter {
                    it.deletedAt == null && (teacherId.isEmpty() || it.teacherId == null || it.teacherId == teacherId)
                }
                val filteredGrades = allGrades.filter {
                    teacherId.isEmpty() || it.teacherId == null || it.teacherId == teacherId
                }.sortedBy { it.displayOrder }

                val filteredGroups = allGroups.filter {
                    teacherId.isEmpty() || it.teacherId == teacherId
                }

                // Default auto-selections if null:
                if (groupId == null && filteredGroups.isNotEmpty()) {
                    groupId = filteredGroups.first().id
                }
                if (gradeId == null && filteredGrades.isNotEmpty()) {
                    gradeId = filteredGrades.first().id
                }

                val dateStr = selectedDate.toString()
                val dateAttendance = allAttendance.filter { it.date == dateStr }
                val dateRecitations = allRecitations.filter { it.date == dateStr }
                val dateExams = allExams.filter { it.date == dateStr }
                val dateAttendanceByStudent = dateAttendance.associateBy { it.studentId }

                // Map students to their effective status & group for selectedDate (O(1) indexed lookup)
                val studentDailyMap = filteredStudents.associateWith { s ->
                    val att = dateAttendanceByStudent[s.studentId]
                    val effectiveGroupId = att?.groupId ?: s.groupId
                    val status = if (att != null) {
                        if (att.status == AttendanceStatus.PRESENT || att.status == AttendanceStatus.LATE) {
                            DailyAttendanceStatus.PRESENT
                        } else {
                            DailyAttendanceStatus.ABSENT
                        }
                    } else {
                        DailyAttendanceStatus.NO_RECORD
                    }
                    StudentDailyStatusInfo(effectiveGroupId, status, att?.note, att)
                }

                // Global daily actions are scoped to the signed-in teacher, not the selected
                // group or grade. Only an explicit ABSENT record is included in the absence action.
                val allAbsentStudents = studentDailyMap.mapNotNull { (student, info) ->
                    if (info.attendance?.status == AttendanceStatus.ABSENT) {
                        StudentDailyAttendance(
                            student = student,
                            status = DailyAttendanceStatus.ABSENT,
                            note = info.note,
                            attendance = info.attendance
                        )
                    } else null
                }.sortedBy { it.student.fullName }

                val studentById = filteredStudents.associateBy { it.studentId }
                val allDailyRecitations = dateRecitations.mapNotNull { recitation ->
                    studentById[recitation.studentId]?.let { student ->
                        StudentDailyRecitation(student, recitation)
                    }
                }.sortedBy { it.student.fullName }

                val allDailyExams = dateExams.mapNotNull { exam ->
                    studentById[exam.studentId]?.let { student ->
                        StudentDailyExam(student, exam)
                    }
                }.sortedBy { it.student.fullName }

                // PENDING homework is awaiting completion; only explicitly NOT_COMPLETED
                // records are eligible for the dashboard's missed-homework notification.
                val incompleteHomework = allHomework.asSequence()
                    .filter { it.date == dateStr && it.status == HomeworkStatus.NOT_COMPLETED }
                    .mapNotNull { homework ->
                        studentById[homework.studentId]?.let { student ->
                            StudentDailyHomework(student, homework)
                        }
                    }
                    .sortedBy { it.student.fullName }
                    .toList()

                // 1. Group Daily & Period Report
                val group = if (groupId != null) filteredGroups.find { it.id == groupId } else null
                val groupDailyReport = if (group != null) {
                    val gradeName = filteredGrades.find { it.id == group.gradeId }?.name ?: ""
                    val groupStudentsWithStatus = studentDailyMap.filter { (s, info) ->
                        info.effectiveGroupId == group.id
                    }.map { (s, info) ->
                        StudentDailyAttendance(
                            student = s,
                            status = info.status,
                            note = info.note,
                            attendance = info.attendance
                        )
                    }.sortedBy { it.student.fullName }

                    val groupStudentMap = groupStudentsWithStatus.associateBy { it.student.studentId }
                    val groupDailyRecitations = dateRecitations.mapNotNull { rec ->
                        val s = groupStudentMap[rec.studentId]?.student ?: filteredStudents.find { it.studentId == rec.studentId && it.groupId == group.id }
                        if (s != null) StudentDailyRecitation(student = s, recitation = rec) else null
                    }.sortedBy { it.student.fullName }

                    val groupDailyExams = dateExams.mapNotNull { exam ->
                        val s = groupStudentMap[exam.studentId]?.student ?: filteredStudents.find { it.studentId == exam.studentId && it.groupId == group.id }
                        if (s != null) StudentDailyExam(student = s, exam = exam) else null
                    }.sortedBy { it.student.fullName }

                    GroupDailyReportData(
                        group = group,
                        gradeName = gradeName,
                        date = selectedDate,
                        totalStudents = groupStudentsWithStatus.size,
                        presentCount = groupStudentsWithStatus.count { it.status == DailyAttendanceStatus.PRESENT },
                        absentCount = groupStudentsWithStatus.count { it.status == DailyAttendanceStatus.ABSENT },
                        noRecordCount = groupStudentsWithStatus.count { it.status == DailyAttendanceStatus.NO_RECORD },
                        studentList = groupStudentsWithStatus,
                        dailyRecitations = groupDailyRecitations,
                        dailyExams = groupDailyExams
                    )
                } else null

                val startStr = start.toString()
                val endStr = end.toString()
                val groupPeriodReport = if (group != null) {
                    val gradeName = filteredGrades.find { it.id == group.gradeId }?.name ?: ""
                    val groupAttendanceInRange = allAttendance.filter {
                        it.groupId == group.id && it.date in startStr..endStr
                    }
                    val sessionDates = groupAttendanceInRange.map { it.date }.distinct()
                    val totalSessionsHeld = sessionDates.size

                    val baseStudents = filteredStudents.filter { it.groupId == group.id }
                    val guestStudentIds = groupAttendanceInRange.map { it.studentId }.toSet() - baseStudents.map { it.studentId }.toSet()
                    val guestStudents = filteredStudents.filter { guestStudentIds.contains(it.studentId) }
                    val allGroupReportingStudents = (baseStudents + guestStudents).distinctBy { it.studentId }

                    val studentStatsList = allGroupReportingStudents.map { student ->
                        val studentRecords = groupAttendanceInRange.filter { it.studentId == student.studentId }
                        val presentCount = studentRecords.count { it.status == AttendanceStatus.PRESENT }
                        val absentCount = studentRecords.count { it.status == AttendanceStatus.ABSENT }
                        val lateCount = studentRecords.count { it.status == AttendanceStatus.LATE }
                        val excusedCount = studentRecords.count { it.status == AttendanceStatus.EXCUSED }
                        val totalRecorded = studentRecords.size

                        val attendedCount = presentCount + lateCount
                        val rate = if (totalRecorded > 0) {
                            (attendedCount.toFloat() / totalRecorded) * 100f
                        } else 0f

                        val primaryGroup = filteredGroups.find { it.id == student.groupId }
                        val primaryGroupName = primaryGroup?.name ?: "بدون مجموعة"
                        val isGuest = student.groupId != group.id

                        StudentGroupPeriodAttendance(
                            student = student,
                            primaryGroupName = primaryGroupName,
                            presentCount = presentCount,
                            absentCount = absentCount,
                            lateCount = lateCount,
                            excusedCount = excusedCount,
                            totalRecordedSessions = totalRecorded,
                            attendanceRate = rate,
                            isGuest = isGuest
                        )
                    }.sortedWith(compareBy({ it.isGuest }, { it.student.fullName }))

                    val avgRate = if (studentStatsList.isNotEmpty()) {
                        studentStatsList.map { it.attendanceRate }.average().toFloat()
                    } else 0f

                    GroupPeriodReportData(
                        group = group,
                        gradeName = gradeName,
                        startDate = start,
                        endDate = end,
                        totalSessionsHeld = totalSessionsHeld,
                        totalStudents = studentStatsList.size,
                        avgAttendanceRate = avgRate,
                        studentList = studentStatsList
                    )
                } else null

                // 2. Grade Daily Report
                val gradeDailyReport = if (gradeId != null) {
                    val grade = filteredGrades.find { it.id == gradeId }
                    if (grade != null) {
                        val gradeGroups = filteredGroups.filter { it.gradeId == gradeId }
                        val groupBreakdowns = gradeGroups.map { g ->
                            val gStudents = studentDailyMap.filter { (_, info) -> info.effectiveGroupId == g.id }
                            GroupBreakdown(
                                group = g,
                                totalStudents = gStudents.size,
                                presentCount = gStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
                                absentCount = gStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
                                noRecordCount = gStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD }
                            )
                        }

                        val gradeStudents = studentDailyMap.filter { (s, info) ->
                            val g = filteredGroups.find { grp -> grp.id == info.effectiveGroupId }
                            g?.gradeId == gradeId || (info.effectiveGroupId == null && s.gradeId == gradeId)
                        }

                        val gradeDailyStudentsWithStatus = gradeStudents.map { (s, info) ->
                            StudentDailyAttendance(
                                student = s,
                                status = info.status,
                                note = info.note,
                                attendance = info.attendance
                            )
                        }.sortedBy { it.student.fullName }

                        val gradeStudentMap = gradeDailyStudentsWithStatus.associateBy { it.student.studentId }
                        val gradeDailyRecitations = dateRecitations.mapNotNull { rec ->
                            val s = gradeStudentMap[rec.studentId]?.student ?: filteredStudents.find { it.studentId == rec.studentId && it.gradeId == gradeId }
                            if (s != null) StudentDailyRecitation(student = s, recitation = rec) else null
                        }.sortedBy { it.student.fullName }

                        val gradeDailyExams = dateExams.mapNotNull { exam ->
                            val s = gradeStudentMap[exam.studentId]?.student ?: filteredStudents.find { it.studentId == exam.studentId && it.gradeId == gradeId }
                            if (s != null) StudentDailyExam(student = s, exam = exam) else null
                        }.sortedBy { it.student.fullName }

                        GradeDailyReportData(
                            grade = grade,
                            date = selectedDate,
                            totalStudents = gradeStudents.size,
                            totalGroups = gradeGroups.size,
                            presentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
                            absentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
                            noRecordCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD },
                            groupBreakdowns = groupBreakdowns,
                            studentList = gradeDailyStudentsWithStatus,
                            dailyRecitations = gradeDailyRecitations,
                            dailyExams = gradeDailyExams
                        )
                    } else null
                } else null

                // 3. Teacher Daily Report
                val totalStudentsCount = filteredStudents.size
                val totalGroupsCount = filteredGroups.size
                val activeGradesCount = filteredGrades.count { grade ->
                    filteredGroups.any { it.gradeId == grade.id } || filteredStudents.any { it.gradeId == grade.id }
                }

                val allPresentCount = studentDailyMap.count { it.value.status == DailyAttendanceStatus.PRESENT }
                val allAbsentCount = studentDailyMap.count { it.value.status == DailyAttendanceStatus.ABSENT }
                val allNoRecordCount = studentDailyMap.count { it.value.status == DailyAttendanceStatus.NO_RECORD }

                val stages = EducationalStages.ALL_STAGES
                val stageBreakdowns = stages.mapNotNull { stageName ->
                    val stageGrades = filteredGrades.filter { grade ->
                        EducationalStages.isGradeMatchingStage(grade.name, stageName)
                    }
                    if (stageGrades.isEmpty()) return@mapNotNull null

                    val stageGradeReports = stageGrades.mapNotNull { grade ->
                        val gradeGroups = filteredGroups.filter { it.gradeId == grade.id }
                        val groupBreakdowns = gradeGroups.map { g ->
                            val gStudents = studentDailyMap.filter { (_, info) -> info.effectiveGroupId == g.id }
                            GroupBreakdown(
                                group = g,
                                totalStudents = gStudents.size,
                                presentCount = gStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
                                absentCount = gStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
                                noRecordCount = gStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD }
                            )
                        }

                        val gradeStudents = studentDailyMap.filter { (s, info) ->
                            val g = filteredGroups.find { grp -> grp.id == info.effectiveGroupId }
                            g?.gradeId == grade.id || (info.effectiveGroupId == null && s.gradeId == grade.id)
                        }

                        GradeDailyReportData(
                            grade = grade,
                            date = selectedDate,
                            totalStudents = gradeStudents.size,
                            totalGroups = gradeGroups.size,
                            presentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.PRESENT },
                            absentCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.ABSENT },
                            noRecordCount = gradeStudents.count { it.value.status == DailyAttendanceStatus.NO_RECORD },
                            groupBreakdowns = groupBreakdowns
                        )
                    }

                    val stageTotalStudents = stageGradeReports.sumOf { it.totalStudents }
                    val stageTotalGroups = stageGradeReports.sumOf { it.totalGroups }
                    val stagePresent = stageGradeReports.sumOf { it.presentCount }
                    val stageAbsent = stageGradeReports.sumOf { it.absentCount }
                    val stageNoRecord = stageGradeReports.sumOf { it.noRecordCount }

                    StageDailyReport(
                        stageName = stageName,
                        totalStudents = stageTotalStudents,
                        totalGroups = stageTotalGroups,
                        presentCount = stagePresent,
                        absentCount = stageAbsent,
                        noRecordCount = stageNoRecord,
                        gradeBreakdowns = stageGradeReports
                    )
                }

                val teacherDailyReport = TeacherDailyReportData(
                    date = selectedDate,
                    totalStudents = totalStudentsCount,
                    totalGroups = totalGroupsCount,
                    totalGradesWithGroups = activeGradesCount,
                    presentCount = allPresentCount,
                    absentCount = allAbsentCount,
                    noRecordCount = allNoRecordCount,
                    stageBreakdowns = stageBreakdowns
                )

                // 4. Student Report (Period based)
                val studentReport = if (studentId != null) {
                    val student = filteredStudents.find { it.studentId == studentId }
                    if (student != null) {
                        val studentAttendance = allAttendance.filter { it.studentId == studentId && it.date in startStr..endStr }
                        val studentRecitations = allRecitations.filter { it.studentId == studentId && it.date in startStr..endStr }
                        val studentExams = allExams.filter { it.studentId == studentId && it.date in startStr..endStr }
                        val studentHomework = allHomework.filter { it.studentId == studentId && it.date in startStr..endStr }

                        val attTotal = studentAttendance.size
                        val attPresent = studentAttendance.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
                        val attPercent = if (attTotal > 0) (attPresent.toFloat() / attTotal) * 100f else 0f

                        val recTotal = studentRecitations.size
                        val recAvg = if (recTotal > 0) studentRecitations.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f

                        val hwTotal = studentHomework.size
                        val hwDone = studentHomework.count { it.status == HomeworkStatus.COMPLETED }
                        val hwPercent = if (hwTotal > 0) (hwDone.toFloat() / hwTotal) * 100f else 0f

                        val exTotal = studentExams.size
                        val exAvg = if (exTotal > 0) studentExams.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f

                        StudentReportData(
                            student = student,
                            attendancePercent = attPercent,
                            presentCount = attPresent,
                            absentCount = studentAttendance.count { it.status == AttendanceStatus.ABSENT },
                            recitationAvg = recAvg,
                            recitationCount = recTotal,
                            homeworkPercent = hwPercent,
                            homeworkCompletedCount = hwDone,
                            homeworkIncompleteCount = studentHomework.count { it.status == HomeworkStatus.NOT_COMPLETED },
                            examAvg = exAvg,
                            examCount = exTotal,
                            attendanceDetails = studentAttendance.sortedByDescending { it.date },
                            recitationDetails = studentRecitations.sortedByDescending { it.date },
                            homeworkDetails = studentHomework.sortedByDescending { it.date },
                            examDetails = studentExams.sortedByDescending { it.date }
                        )
                    } else null
                } else null

                val groupReport = if (gradeId != null) {
                    val grade = filteredGrades.find { it.id == gradeId }
                    if (grade != null) {
                        val gradeStudents = filteredStudents.filter { it.gradeId == gradeId }
                        val studentIdsForGrade = gradeStudents.map { it.studentId }.toSet()

                        val groupAttendance = allAttendance.filter { it.studentId in studentIdsForGrade && it.date in startStr..endStr }
                        val groupRecitations = allRecitations.filter { it.studentId in studentIdsForGrade && it.date in startStr..endStr }
                        val groupExams = allExams.filter { it.studentId in studentIdsForGrade && it.date in startStr..endStr }
                        val groupHomework = allHomework.filter { it.studentId in studentIdsForGrade && it.date in startStr..endStr }

                        val studentStats = gradeStudents.map { s ->
                            val sAtt = groupAttendance.filter { it.studentId == s.studentId }
                            val sRec = groupRecitations.filter { it.studentId == s.studentId }
                            val sEx = groupExams.filter { it.studentId == s.studentId }

                            val sAttRate = if (sAtt.isNotEmpty()) (sAtt.count { it.status == AttendanceStatus.PRESENT }.toFloat() / sAtt.size) * 100f else 0f
                            val sRecRate = if (sRec.isNotEmpty()) sRec.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f
                            val sExRate = if (sEx.isNotEmpty()) sEx.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f

                            StudentGroupMetric(s, sAttRate, sRecRate, sExRate)
                        }

                        val avgAtt = if (groupAttendance.isNotEmpty()) (groupAttendance.count { it.status == AttendanceStatus.PRESENT }.toFloat() / groupAttendance.size) * 100f else 0f
                        val avgEx = if (groupExams.isNotEmpty()) groupExams.map { if (it.maxScore > 0) (it.score / it.maxScore) * 100 else 0.0 }.average().toFloat() else 0f

                        GroupReportData(
                            grade = grade,
                            totalStudents = gradeStudents.size,
                            avgAttendance = avgAtt,
                            totalRecitations = groupRecitations.size,
                            homeworkCompleted = groupHomework.count { it.status == HomeworkStatus.COMPLETED },
                            homeworkIncomplete = groupHomework.count { it.status == HomeworkStatus.NOT_COMPLETED },
                            totalExams = groupExams.size,
                            avgExamScore = avgEx,
                            studentStats = studentStats
                        )
                    } else null
                } else null

                val topStudentsReport = if (tab == ReportsTab.TOP_STUDENTS) {
                    calculateTopStudents(
                        allStudents = filteredStudents,
                        allRecitations = allRecitations,
                        allExams = allExams,
                        allHomework = allHomework,
                        allAttendance = allAttendance,
                        gradeId = gradeId,
                        groupId = groupId,
                        mode = params.topStudentsMode,
                        allGrades = filteredGrades,
                        allGroups = filteredGroups,
                        startDateStr = startStr,
                        endDateStr = endStr
                    )
                } else null

                ReportsUiState(
                    isLoading = _isLoading.value,
                    loadError = _loadError.value.first,
                    isOfflineError = _loadError.value.second,
                    selectedTab = tab,
                    selectedDate = selectedDate,
                    startDate = start,
                    endDate = end,
                    students = filteredStudents,
                    grades = filteredGrades,
                    groups = filteredGroups,
                    selectedStudentId = studentId,
                    selectedGradeId = gradeId,
                    selectedGroupId = groupId,
                    groupReportMode = params.groupReportMode,
                    groupPeriodReport = groupPeriodReport,
                    groupDailyReport = groupDailyReport,
                    gradeDailyReport = gradeDailyReport,
                    teacherDailyReport = teacherDailyReport,
                    studentReport = studentReport,
                    groupReport = groupReport,
                    topStudentsReport = topStudentsReport,
                    topStudentsMode = params.topStudentsMode,
                    allAbsentStudents = allAbsentStudents,
                    allDailyRecitations = allDailyRecitations,
                    allDailyExams = allDailyExams,
                    incompleteHomework = incompleteHomework
                )
            }.combine(_isLoading) { state, loading ->
                state.copy(isLoading = loading)
            }.combine(_loadError) { state, errPair ->
                state.copy(loadError = errPair.first, isOfflineError = errPair.second)
            }.combine(_currentMonthlyReport) { state, monthlyReport ->
                state.copy(currentMonthlyReport = monthlyReport)
            }.combine(_isSendingNotification) { state, isSending ->
                state.copy(isSendingNotification = isSending)
            }.combine(_notificationMessage) { state, msg ->
                state.copy(notificationMessage = msg)
            }.combine(_notificationStatus) { state, status ->
                state.copy(notificationStatus = status)
            }.catch { e ->
                _loadError.value = e.toArabicErrorMessage() to e.isOfflineOrNetworkError()
                _isLoading.value = false
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    fun selectTab(tab: ReportsTab) {
        _selectedTab.value = tab
    }

    fun setGroupReportMode(mode: GroupReportMode) {
        _groupReportMode.value = mode
    }

    fun setSelectedDate(date: LocalDate) {
        _selectedDate.value = date
        fetchMonthlyReportForStudent(_selectedStudentId.value, date.year, date.monthValue)
    }

    fun previousDay() {
        val newDate = _selectedDate.value.minusDays(1)
        _selectedDate.value = newDate
        fetchMonthlyReportForStudent(_selectedStudentId.value, newDate.year, newDate.monthValue)
    }

    fun nextDay() {
        val newDate = _selectedDate.value.plusDays(1)
        _selectedDate.value = newDate
        fetchMonthlyReportForStudent(_selectedStudentId.value, newDate.year, newDate.monthValue)
    }

    fun setDateRange(start: LocalDate, end: LocalDate) {
        _startDate.value = start
        _endDate.value = end
        fetchMonthlyReportForStudent(_selectedStudentId.value, start.year, start.monthValue)
    }

    fun selectStudent(studentId: String?) {
        _selectedStudentId.value = studentId
        fetchMonthlyReportForStudent(studentId, _startDate.value.year, _startDate.value.monthValue)
    }

    fun selectGrade(gradeId: String?) {
        _selectedGradeId.value = gradeId
    }

    fun selectGroup(groupId: String?) {
        _selectedGroupId.value = groupId
    }

    fun fetchMonthlyReportForStudent(studentId: String?, year: Int, month: Int) {
        if (studentId.isNullOrBlank()) {
            _currentMonthlyReport.value = null
            return
        }
        viewModelScope.launch {
            try {
                val report = RepositoryProvider.monthlyReportRepository.getMonthlyReport(studentId, year, month)
                _currentMonthlyReport.value = report
            } catch (_: Exception) {
                _currentMonthlyReport.value = null
            }
        }
    }

    /**
     * Creates a PENDING monthly_report_notification_events record in Supabase.
     * Android only inserts as PENDING with attempts = 0 and does not perform UPDATE/DELETE.
     */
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

                val rpcResult = notificationEventRepository.requestManualNotification(
                    eventType = NotificationEventType.MONTHLY_REPORT.name,
                    sourceId = report.reportId,
                    requestKey = requestKey
                )

                val manualResult = rpcResult.getOrElse { err ->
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
                        val msg = "تم إرسال إشعار التقرير الشهري مسبقاً دون إعادة إرسال ✓"
                        _notificationStatus.value = NotificationDeliveryStatus.ALREADY_SENT
                        _notificationMessage.value = msg
                        onComplete(true, msg)
                    }
                    is ManualNotificationRequestResult.Requested,
                    is ManualNotificationRequestResult.Idempotent -> {
                        _notificationStatus.value = NotificationDeliveryStatus.QUEUED
                        _notificationStatus.value = NotificationDeliveryStatus.SENDING

                        val workerResult = notificationEventRepository.triggerNotificationWorker(
                            NotificationEventType.MONTHLY_REPORT.name
                        )
                        when (workerResult) {
                            is NotificationWorkerResult.Success -> {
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

    fun getAbsentStudentsForCurrentGroup(): List<StudentDailyAttendance> {
        return _uiState.value.groupDailyReport?.absentStudents ?: emptyList()
    }

    fun getRecitationsForCurrentGroup(): List<StudentDailyRecitation> {
        return _uiState.value.groupDailyReport?.dailyRecitations ?: emptyList()
    }

    fun getExamsForCurrentGroup(): List<StudentDailyExam> {
        return _uiState.value.groupDailyReport?.dailyExams ?: emptyList()
    }

    fun getAbsentStudentsForCurrentGrade(): List<StudentDailyAttendance> {
        return _uiState.value.gradeDailyReport?.absentStudents ?: emptyList()
    }

    fun getRecitationsForCurrentGrade(): List<StudentDailyRecitation> {
        return _uiState.value.gradeDailyReport?.dailyRecitations ?: emptyList()
    }

    fun getExamsForCurrentGrade(): List<StudentDailyExam> {
        return _uiState.value.gradeDailyReport?.dailyExams ?: emptyList()
    }

    /**
     * Builds a list of candidate notification recipients for the current group or grade report
     * based on the requested notification event type.
     */
    fun getNotificationRecipients(eventType: NotificationEventType): List<NotificationRecipient> {
        val state = _uiState.value
        return when (state.selectedTab) {
            ReportsTab.GRADE_DAILY -> {
                val gradeReport = state.gradeDailyReport ?: return emptyList()
                when (eventType) {
                    NotificationEventType.ABSENCE -> gradeReport.absentStudents.map {
                        NotificationRecipient(
                            studentId = it.student.studentId,
                            studentName = it.student.fullName,
                            parentPhone = it.student.parentPhone.takeIf { p -> p.isNotBlank() },
                            sourceId = it.attendance?.attendanceId ?: "",
                            notificationType = NotificationEventType.ABSENCE,
                            previewDetails = "غائب في تاريخ ${gradeReport.date}",
                            isSelectable = it.student.parentPhone.isNotBlank() && it.attendance != null,
                            isSelected = it.student.parentPhone.isNotBlank() && it.attendance != null,
                            deliveryStatus = if (it.student.parentPhone.isBlank()) NotificationDeliveryStatus.NO_PHONE else NotificationDeliveryStatus.IDLE
                        )
                    }
                    NotificationEventType.RECITATION -> gradeReport.dailyRecitations.map {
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
                    NotificationEventType.EXAM -> gradeReport.dailyExams.map {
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
            else -> {
                val groupReport = state.groupDailyReport ?: return emptyList()
                when (eventType) {
                    NotificationEventType.ABSENCE -> groupReport.absentStudents.map {
                        NotificationRecipient(
                            studentId = it.student.studentId,
                            studentName = it.student.fullName,
                            parentPhone = it.student.parentPhone.takeIf { p -> p.isNotBlank() },
                            sourceId = it.attendance?.attendanceId ?: "",
                            notificationType = NotificationEventType.ABSENCE,
                            previewDetails = "غائب في تاريخ ${groupReport.date}",
                            isSelectable = it.student.parentPhone.isNotBlank() && it.attendance != null,
                            isSelected = it.student.parentPhone.isNotBlank() && it.attendance != null,
                            deliveryStatus = if (it.student.parentPhone.isBlank()) NotificationDeliveryStatus.NO_PHONE else NotificationDeliveryStatus.IDLE
                        )
                    }
                    NotificationEventType.RECITATION -> groupReport.dailyRecitations.map {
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
                    NotificationEventType.EXAM -> groupReport.dailyExams.map {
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
        }
    }

    /**
     * Sends targeted batch notification requests via `request_manual_whatsapp_notification` RPC
     * and invokes the notification worker once per required notification type.
     * Android does not send WhatsApp messages directly and only marks delivery as succeeded
     * when the worker confirms actual processed successes.
     */
    fun sendBatchNotifications(
        recipients: List<NotificationRecipient>,
        onComplete: (NotificationBatchSummary) -> Unit = {}
    ) {
        if (_isSendingNotification.value) return
        if (recipients.isEmpty()) {
            val summary = NotificationBatchSummary(
                totalCount = 0,
                createdCount = 0,
                alreadyExistsCount = 0,
                failedCount = 0,
                skippedCount = 0,
                message = "لا يوجد طلاب محددين للإرسال",
                deliveryStatus = NotificationDeliveryStatus.IDLE
            )
            _notificationStatus.value = NotificationDeliveryStatus.IDLE
            _notificationMessage.value = summary.message
            onComplete(summary)
            return
        }

        viewModelScope.launch {
            _isSendingNotification.value = true
            try {
                var requested = 0
                var idempotentCount = 0
                var alreadySent = 0
                var failed = 0
                var skipped = 0
                val failureReasons = mutableListOf<String>()
                val workerEventTypes = linkedSetOf<NotificationEventType>()

                val currentTeacherId = _teacherId.value.takeIf { it.isNotBlank() }
                    ?: teacherRepository.fetchCurrentTeacher()?.id?.takeIf { it.isNotBlank() }
                    ?: "teacher"

                for (r in recipients) {
                    if (r.parentPhone.isNullOrBlank() || r.sourceId.isBlank() || r.studentId.isBlank()) {
                        skipped++
                        continue
                    }
                    val requestKey = "manual:$currentTeacherId:${r.notificationType.name}:${r.sourceId}"
                    try {
                        val result = notificationEventRepository.requestManualNotification(
                            eventType = r.notificationType.name,
                            sourceId = r.sourceId,
                            requestKey = requestKey
                        )
                        result.fold(
                            onSuccess = { manualResult ->
                                when (manualResult) {
                                    is ManualNotificationRequestResult.Requested -> {
                                        requested++
                                        workerEventTypes.add(r.notificationType)
                                    }
                                    is ManualNotificationRequestResult.Idempotent -> {
                                        idempotentCount++
                                        workerEventTypes.add(r.notificationType)
                                    }
                                    is ManualNotificationRequestResult.AlreadySent -> {
                                        alreadySent++
                                    }
                                    is ManualNotificationRequestResult.Failed -> {
                                        failed++
                                        if (manualResult.message.isNotBlank()) {
                                            failureReasons.add(manualResult.message)
                                        }
                                    }
                                }
                            },
                            onFailure = { err ->
                                failed++
                                err.message?.takeIf { it.isNotBlank() }?.let { failureReasons.add(it) }
                            }
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed++
                        e.message?.takeIf { it.isNotBlank() }?.let { failureReasons.add(it) }
                    }
                }

                val existingOrAlreadySent = alreadySent + idempotentCount

                if (workerEventTypes.isEmpty()) {
                    val status = when {
                        alreadySent > 0 && failed == 0 -> NotificationDeliveryStatus.ALREADY_SENT
                        failed > 0 -> NotificationDeliveryStatus.FAILED
                        else -> NotificationDeliveryStatus.IDLE
                    }
                    val msg = buildString {
                        if (alreadySent > 0) append("تم إرسال الإشعار مسبقاً ($alreadySent) دون إعادة إرسال. ")
                        if (skipped > 0) append("($skipped تم تخطيه لعدم وجود هاتف أو معرف صالح). ")
                        if (failed > 0) {
                            append("فشل الإرسال لـ $failed طالب")
                            if (failureReasons.isNotEmpty()) {
                                append(": ${failureReasons.distinct().joinToString("؛ ")}")
                            }
                            append(".")
                        }
                    }.trim().ifBlank { "لم يتم العثور على طلبات إرسال صالحة." }

                    val summary = NotificationBatchSummary(
                        totalCount = recipients.size,
                        createdCount = requested,
                        alreadyExistsCount = existingOrAlreadySent,
                        failedCount = failed,
                        skippedCount = skipped,
                        message = msg,
                        deliveryStatus = status
                    )
                    _notificationStatus.value = status
                    _notificationMessage.value = msg
                    onComplete(summary)
                    return@launch
                }

                _notificationStatus.value = NotificationDeliveryStatus.QUEUED
                _notificationStatus.value = NotificationDeliveryStatus.SENDING

                var totalWorkerClaimed = 0
                var totalWorkerSuccess = 0
                var totalWorkerFailed = 0
                var noEligibleEventsTypes = 0
                var skippedWorkerTypes = 0
                val workerErrors = mutableListOf<String>()

                for (eventType in workerEventTypes) {
                    when (val workerResult = notificationEventRepository.triggerNotificationWorker(eventType.name)) {
                        is NotificationWorkerResult.Success -> {
                            totalWorkerClaimed += workerResult.claimedCount
                            totalWorkerSuccess += workerResult.successCount
                            totalWorkerFailed += workerResult.failedCount
                        }
                        is NotificationWorkerResult.NoEligibleEvents -> {
                            noEligibleEventsTypes++
                        }
                        is NotificationWorkerResult.Error -> {
                            workerErrors.add(workerResult.message)
                        }
                        is NotificationWorkerResult.Skipped -> {
                            skippedWorkerTypes++
                        }
                    }
                }

                val finalStatus: NotificationDeliveryStatus
                val finalMessage: String

                when {
                    workerErrors.isNotEmpty() -> {
                        finalStatus = NotificationDeliveryStatus.FAILED
                        finalMessage = buildString {
                            append("تم تسجيل طلب الإرسال (${requested + idempotentCount})، لكن فشل الإرسال: ")
                            append(workerErrors.distinct().joinToString("؛ "))
                        }
                    }
                    totalWorkerSuccess > 0 -> {
                        finalStatus = NotificationDeliveryStatus.SENT
                        finalMessage = buildString {
                            append("تم إرسال الرسالة بنجاح ($totalWorkerSuccess) ✅")
                            if (alreadySent > 0) append(" ($alreadySent مرسل مسبقاً)")
                            if (skipped > 0) append(" ($skipped متخطى)")
                            if (failed > 0) append(" ($failed فشل تسجيله)")
                        }
                    }
                    noEligibleEventsTypes > 0 -> {
                        finalStatus = NotificationDeliveryStatus.NO_ELIGIBLE_EVENT
                        finalMessage = "تم تسجيل طلب الإرسال، لكن لم يعثر العامل على حدث مؤهل للمعالجة"
                    }
                    skippedWorkerTypes > 0 -> {
                        finalStatus = NotificationDeliveryStatus.QUEUED
                        finalMessage = "تم تسجيل طلب الإرسال (${requested + idempotentCount})، وتم تخطي المعالج الفوري في هذه البيئة"
                    }
                    else -> {
                        finalStatus = NotificationDeliveryStatus.FAILED
                        finalMessage = "فشل الإرسال: لم تكتمل معالجة أي رسالة واتساب"
                    }
                }

                val summary = NotificationBatchSummary(
                    totalCount = recipients.size,
                    createdCount = requested,
                    alreadyExistsCount = existingOrAlreadySent,
                    failedCount = failed,
                    skippedCount = skipped,
                    message = finalMessage,
                    deliveryStatus = finalStatus,
                    workerClaimedCount = totalWorkerClaimed,
                    workerSuccessCount = totalWorkerSuccess,
                    workerFailedCount = totalWorkerFailed
                )
                _notificationStatus.value = finalStatus
                _notificationMessage.value = finalMessage
                onComplete(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = "فشل الإرسال: ${e.message ?: "خطأ غير معروف"}"
                val summary = NotificationBatchSummary(
                    totalCount = recipients.size,
                    createdCount = 0,
                    alreadyExistsCount = 0,
                    failedCount = recipients.size,
                    skippedCount = 0,
                    message = msg,
                    deliveryStatus = NotificationDeliveryStatus.FAILED
                )
                _notificationStatus.value = NotificationDeliveryStatus.FAILED
                _notificationMessage.value = msg
                onComplete(summary)
            } finally {
                _isSendingNotification.value = false
            }
        }
    }

    fun sendAbsenceNotifications(
        targets: List<StudentDailyAttendance>,
        onComplete: (NotificationBatchSummary) -> Unit = {}
    ) {
        val recipients = targets.mapNotNull { target ->
            val attId = target.attendance?.attendanceId ?: return@mapNotNull null
            NotificationRecipient(
                studentId = target.student.studentId,
                studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = attId,
                notificationType = NotificationEventType.ABSENCE,
                previewDetails = "غائب في تاريخ ${_selectedDate.value}"
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun sendRecitationNotifications(
        targets: List<StudentDailyRecitation>,
        onComplete: (NotificationBatchSummary) -> Unit = {}
    ) {
        val recipients = targets.map { target ->
            NotificationRecipient(
                studentId = target.student.studentId,
                studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = target.recitation.recitationId,
                notificationType = NotificationEventType.RECITATION,
                previewDetails = "${target.recitation.title}: ${target.recitation.score}/${target.recitation.maxScore}"
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun sendExamNotifications(
        targets: List<StudentDailyExam>,
        onComplete: (NotificationBatchSummary) -> Unit = {}
    ) {
        val recipients = targets.map { target ->
            NotificationRecipient(
                studentId = target.student.studentId,
                studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = target.exam.examId,
                notificationType = NotificationEventType.EXAM,
                previewDetails = "${target.exam.examName}: ${target.exam.score}/${target.exam.maxScore}"
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun sendHomeworkNotifications(
        targets: List<StudentDailyHomework>,
        onComplete: (NotificationBatchSummary) -> Unit = {}
    ) {
        val recipients = targets.map { target ->
            NotificationRecipient(
                studentId = target.student.studentId,
                studentName = target.student.fullName,
                parentPhone = target.student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = target.homework.homeworkId,
                notificationType = NotificationEventType.HOMEWORK,
                previewDetails = "الواجب: ${target.homework.title}"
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
                studentId = student.studentId,
                studentName = student.fullName,
                parentPhone = student.parentPhone.takeIf { it.isNotBlank() },
                sourceId = sourceId,
                notificationType = eventType
            )
        }
        sendBatchNotifications(recipients, onComplete)
    }

    fun clearNotificationMessage() {
        _notificationMessage.value = null
    }

    fun setTopStudentsMode(mode: TopStudentsMode) {
        _topStudentsMode.value = mode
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
    ): TopStudentsReportData {
        val studentsInScope = when (mode) {
            TopStudentsMode.CLASS -> if (gradeId != null) allStudents.filter { it.gradeId == gradeId } else allStudents
            TopStudentsMode.GROUP -> if (groupId != null) allStudents.filter { it.groupId == groupId } else allStudents
        }

        val studentIdsInScope = studentsInScope.map { it.studentId }.toSet()

        val recsFilteredByDate = if (startDateStr != null && endDateStr != null) {
            allRecitations.filter { it.date in startDateStr..endDateStr }
        } else allRecitations

        val examsFilteredByDate = if (startDateStr != null && endDateStr != null) {
            allExams.filter { it.date in startDateStr..endDateStr }
        } else allExams

        val hwFilteredByDate = if (startDateStr != null && endDateStr != null) {
            allHomework.filter { it.date in startDateStr..endDateStr }
        } else allHomework

        val recitationsInScope = recsFilteredByDate
            .filter { it.studentId in studentIdsInScope }

        val examsInScope = examsFilteredByDate
            .filter { it.studentId in studentIdsInScope }

        val homeworkInScope = hwFilteredByDate
            .filter { it.studentId in studentIdsInScope }

        val evaluatedStudents = studentsInScope.map { s ->
            val sRec = recitationsInScope.filter { it.studentId == s.studentId && it.maxScore > 0.0 }
            val sEx = examsInScope.filter { it.studentId == s.studentId && it.maxScore > 0.0 }
            val sHw = homeworkInScope.filter { it.studentId == s.studentId }
            val sAtt = allAttendance.filter { it.studentId == s.studentId && it.date in (startDateStr ?: "0000-00-00")..(endDateStr ?: "9999-99-99") }

            val recCount = sRec.size
            val exCount = sEx.size
            val hwCount = sHw.size
            val attRecords = sAtt.filter { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.ABSENT || it.status == AttendanceStatus.LATE || it.status == AttendanceStatus.EXCUSED }
            val attCount = attRecords.size
            val presentCount = attRecords.count { it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.LATE }
            val absentCount = attRecords.count { it.status == AttendanceStatus.ABSENT }

            val recAvg = if (recCount >= MIN_RECITATIONS_REQUIRED) {
                sRec.map { (it.score / it.maxScore) * 100.0 }.average().toFloat()
            } else null

            val exAvg = if (exCount >= MIN_EXAMS_REQUIRED) {
                sEx.map { (it.score / it.maxScore) * 100.0 }.average().toFloat()
            } else null

            val completedHwCount = sHw.count { it.status == HomeworkStatus.COMPLETED }
            val hwPct = if (hwCount >= MIN_HOMEWORK_REQUIRED) {
                (completedHwCount.toDouble() / hwCount.toDouble() * 100.0).toFloat()
            } else null

            val attPct = if (attCount >= 3) {
                (presentCount.toDouble() / attCount.toDouble() * 100.0).toFloat()
            } else null

            val isQualified = recAvg != null && exAvg != null && hwPct != null && attPct != null

            val overallScore = if (isQualified) {
                (recAvg!!.toDouble() + exAvg!!.toDouble() + hwPct!!.toDouble() + attPct!!.toDouble()) / 4.0
            } else null

            val unqualifiedReasons = mutableListOf<String>()
            if (recCount < MIN_RECITATIONS_REQUIRED) {
                unqualifiedReasons.add("تسميعات: $recCount/$MIN_RECITATIONS_REQUIRED")
            }
            if (exCount < MIN_EXAMS_REQUIRED) {
                unqualifiedReasons.add("امتحانات: $exCount/$MIN_EXAMS_REQUIRED")
            }
            if (hwCount < MIN_HOMEWORK_REQUIRED) {
                unqualifiedReasons.add("واجبات: $hwCount/$MIN_HOMEWORK_REQUIRED")
            }
            if (attCount < 3) {
                unqualifiedReasons.add("الحضور: $attCount/3")
            }

            val reasonStr = if (!isQualified) "ينقص: " + unqualifiedReasons.joinToString(" • ") else null

            TopStudent(
                student = s,
                overallScore = overallScore,
                isQualified = isQualified,
                rank = 0,
                isTied = false,
                recitationCount = recCount,
                recitationAvg = recAvg,
                examCount = exCount,
                examAvg = exAvg,
                homeworkCount = hwCount,
                completedHomeworkCount = completedHwCount,
                homeworkPercent = hwPct,
                attendanceCount = attCount,
                presentCount = presentCount,
                absentCount = absentCount,
                attendancePercent = attPct,
                unqualifiedReason = reasonStr
            )
        }

        val qualifiedList = evaluatedStudents
            .filter { it.isQualified && it.overallScore != null }
            .sortedByDescending { it.overallScore!! }

        val unqualifiedList = evaluatedStudents
            .filter { !it.isQualified }
            .sortedBy { it.student.fullName }

        val rankedQualified = mutableListOf<TopStudent>()
        var currentRank = 1
        for (i in qualifiedList.indices) {
            val curr = qualifiedList[i]
            if (i > 0) {
                val prev = qualifiedList[i - 1]
                if (Math.abs(curr.overallScore!! - prev.overallScore!!) < 0.001) {
                    rankedQualified.add(curr.copy(rank = rankedQualified[i - 1].rank, isTied = true))
                    if (!rankedQualified[i - 1].isTied) {
                        rankedQualified[i - 1] = rankedQualified[i - 1].copy(isTied = true)
                    }
                } else {
                    currentRank = i + 1
                    rankedQualified.add(curr.copy(rank = currentRank, isTied = false))
                }
            } else {
                rankedQualified.add(curr.copy(rank = 1, isTied = false))
            }
        }

        val gradeName = allGrades.find { it.id == gradeId }?.name
        val groupName = allGroups.find { it.id == groupId }?.name

        val isDataSufficient = rankedQualified.isNotEmpty()

        return TopStudentsReportData(
            title = if (mode == TopStudentsMode.CLASS) "أوائل الصف ${gradeName ?: ""}" else "أوائل المجموعة ${groupName ?: ""}",
            students = rankedQualified,
            unqualifiedStudents = unqualifiedList,
            selectedGradeName = gradeName,
            selectedGroupName = groupName,
            minRecitationsRequired = MIN_RECITATIONS_REQUIRED,
            minExamsRequired = MIN_EXAMS_REQUIRED,
            minHomeworkRequired = MIN_HOMEWORK_REQUIRED,
            totalRecitationsCount = recitationsInScope.size,
            totalExamsCount = examsInScope.size,
            totalHomeworkCount = homeworkInScope.size,
            isDataSufficient = isDataSufficient,
            sufficientDataMessage = if (!isDataSufficient) {
                "لا توجد بيانات كافية لإعداد ترتيب موثوق للأوائل حاليًا. نحتاج إلى تسجيل المزيد من التسميعات والامتحانات والواجبات."
            } else null
        )
    }
}
