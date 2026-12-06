package com.example.ui.reports

import com.example.core.model.*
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

enum class QuickActionType(val titleAr: String) {
    ABSENCE("الغياب وإشعارات أولياء الأمور"),
    RECITATION("التسميعات وإرسال النتائج"),
    EXAM("الامتحانات وإرسال الدرجات"),
    INCOMPLETE_HOMEWORK("الواجبات غير المكتملة"),
    MONTHLY_REPORTS("التقارير الشهرية")
}

enum class QuickActionScope(val labelAr: String) {
    SELECTED_DATE("اليوم المحدد"),
    LAST_7_DAYS("آخر 7 أيام"),
    ALL("كل المسجل")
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

data class DashboardSummaryData(
    val date: LocalDate = LocalDate.now(),
    val totalStudents: Int = 0,
    val totalGroups: Int = 0,
    val totalGrades: Int = 0,
    val presentCount: Int = 0,
    val absentCount: Int = 0,
    val excusedCount: Int = 0,
    val noRecordCount: Int = 0
) {
    val attendanceRate: Float
        get() = if (totalStudents > 0) (presentCount.toFloat() / totalStudents) * 100f else 0f
}

data class QuickActionsData(
    val absentCases: List<StudentDailyAttendance> = emptyList(),
    val recitationCases: List<StudentDailyRecitation> = emptyList(),
    val examCases: List<StudentDailyExam> = emptyList(),
    val incompleteHomeworkCases: List<StudentDailyHomework> = emptyList(),
    val todayRecitationCount: Int = 0,
    val allRecitationCount: Int = 0,
    val todayExamCount: Int = 0,
    val allExamCount: Int = 0,
    val todayIncompleteHomeworkCount: Int = 0,
    val allIncompleteHomeworkCount: Int = 0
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
    val workerFailedCount: Int = 0,
    val deviceDeliveredCount: Int = 0,
    val deviceReadCount: Int = 0,
    val serverSentCount: Int = 0,
    val pendingDeliveryCount: Int = 0,
    val missingDeliveryCount: Int = 0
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
        get() = studentList.filter {
            it.status == DailyAttendanceStatus.ABSENT &&
                it.attendance != null &&
                it.attendance.status == AttendanceStatus.ABSENT &&
                it.attendance.attendanceId.isNotBlank()
        }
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
        get() = studentList.filter {
            it.status == DailyAttendanceStatus.ABSENT &&
                it.attendance != null &&
                it.attendance.status == AttendanceStatus.ABSENT &&
                it.attendance.attendanceId.isNotBlank()
        }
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
    val isMonthlyReportMode: Boolean = false,
    val activeQuickAction: QuickActionType? = null,
    val quickActionScope: QuickActionScope = QuickActionScope.SELECTED_DATE,
    val selectedDate: LocalDate = LocalDate.now(),
    val startDate: LocalDate = LocalDate.now().minusDays(30),
    val endDate: LocalDate = LocalDate.now(),
    val selectedMonth: Int = LocalDate.now().monthValue,
    val selectedYear: Int = LocalDate.now().year,
    val monthlyGradeFilterId: String? = null,
    val monthlyGroupFilterId: String? = null,
    val students: List<Student> = emptyList(),
    val monthlyFilteredStudents: List<Student> = emptyList(),
    val grades: List<Grade> = emptyList(),
    val groups: List<Group> = emptyList(),
    val selectedStudentId: String? = null,
    val selectedGradeId: String? = null,
    val selectedGroupId: String? = null,
    val groupReportMode: GroupReportMode = GroupReportMode.PERIOD,
    val dashboardSummary: DashboardSummaryData = DashboardSummaryData(),
    val quickActionsData: QuickActionsData = QuickActionsData(),
    val groupPeriodReport: GroupPeriodReportData? = null,
    val groupDailyReport: GroupDailyReportData? = null,
    val gradeDailyReport: GradeDailyReportData? = null,
    val teacherDailyReport: TeacherDailyReportData? = null,
    val studentReport: StudentReportData? = null,
    val monthlyStudentReport: StudentReportData? = null,
    val groupReport: GroupReportData? = null,
    val topStudentsReport: TopStudentsReportData? = null,
    val topStudentsMode: TopStudentsMode = TopStudentsMode.CLASS,
    val currentMonthlyReport: MonthlyReport? = null,
    val isSendingNotification: Boolean = false,
    val notificationMessage: String? = null,
    val notificationStatus: NotificationDeliveryStatus = NotificationDeliveryStatus.IDLE,
    val lastBatchSummary: NotificationBatchSummary? = null,
    val alreadySentSourceIds: Set<String> = emptySet()
)
