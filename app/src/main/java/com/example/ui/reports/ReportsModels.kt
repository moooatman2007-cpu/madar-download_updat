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

enum class ReportsSection(val titleAr: String) {
    ATTENDANCE("الحضور"),
    PERFORMANCE("الأداء"),
    STUDENTS("الطلاب"),
    TOP_AND_AT_RISK("الأوائل"),
    FINANCE("المالية"),
    MONTHLY_EXPORT("الشهري والتصدير")
}

enum class AttendanceSubTab(val titleAr: String) {
    TEACHER("المدرس"),
    GROUP("المجموعة"),
    GRADE("الصف")
}

enum class TopRiskSubTab(val titleAr: String) {
    TOP("الأوائل"),
    MOST_ABSENT("الأكثر غيابًا"),
    DECLINING("تراجع المستوى"),
    INCOMPLETE_HOMEWORK("واجبات ناقصة"),
    FOLLOW_UP("تحتاج متابعة")
}

enum class FinancePinMode {
    CREATE,
    UNLOCK,
    CHANGE
}

data class FinancialPrivacyUiState(
    val isPinConfigured: Boolean = false,
    val isUnlocked: Boolean = false,
    val showPinScreen: Boolean = false,
    val pinMode: FinancePinMode = FinancePinMode.UNLOCK,
    val pinError: String? = null,
    val lockoutRemainingSeconds: Long = 0L
)

data class PerformanceBreakdownItem(
    val id: String,
    val name: String,
    val studentCount: Int,
    val recitationAvg: Float?,
    val examAvg: Float?,
    val homeworkPercent: Float?,
    val attendancePercent: Float?
)

data class PerformanceSummaryData(
    val recitationAvg: Float?,
    val recitationCount: Int = 0,
    val examAvg: Float?,
    val examCount: Int = 0,
    val homeworkPercent: Float?,
    val homeworkCompleted: Int = 0,
    val homeworkIncomplete: Int = 0,
    val homeworkTotal: Int = 0,
    val masteryRate: Float? = null,
    val attendancePercent: Float? = null,
    val byGroup: List<PerformanceBreakdownItem> = emptyList(),
    val byGrade: List<PerformanceBreakdownItem> = emptyList(),
    val prevRecitationAvg: Float? = null,
    val prevExamAvg: Float? = null,
    val prevHomeworkPercent: Float? = null,
    val prevAttendancePercent: Float? = null
)

data class MonthlyMetricPoint(
    val year: Int,
    val month: Int,
    val labelAr: String,
    val attendancePercent: Float?,
    val recitationAvg: Float?,
    val examAvg: Float?,
    val homeworkPercent: Float?
)

data class AtRiskStudentItem(
    val student: Student,
    val groupName: String,
    val gradeName: String,
    val absentCount: Int = 0,
    val totalAttendanceCount: Int = 0,
    val attendanceRate: Float? = null,
    val incompleteHomeworkCount: Int = 0,
    val totalHomeworkCount: Int = 0,
    val recentScoreAvg: Float? = null,
    val previousScoreAvg: Float? = null,
    val scoreDelta: Float? = null,
    val reasonAr: String
)

data class AtRiskAndFollowUpData(
    val mostAbsent: List<AtRiskStudentItem> = emptyList(),
    val declining: List<AtRiskStudentItem> = emptyList(),
    val insufficientDeclineDataCount: Int = 0,
    val incompleteHomework: List<AtRiskStudentItem> = emptyList(),
    val needsFollowUp: List<AtRiskStudentItem> = emptyList()
)

data class FinanceMonthlyRow(
    val year: Int,
    val month: Int,
    val labelAr: String,
    val totalDue: Double,
    val totalCollected: Double,
    val totalRemaining: Double,
    val recordCount: Int
) {
    val collectionRate: Float
        get() = if (totalDue > 0.0) ((totalCollected / totalDue) * 100.0).toFloat().coerceIn(0f, 100f) else 0f
}

data class GroupFinanceBreakdown(
    val groupId: String,
    val groupName: String,
    val totalDue: Double,
    val totalCollected: Double,
    val totalRemaining: Double,
    val paidCount: Int,
    val partialCount: Int,
    val unpaidCount: Int,
    val studentsWithoutRecordCount: Int
) {
    val collectionRate: Float
        get() = if (totalDue > 0.0) ((totalCollected / totalDue) * 100.0).toFloat().coerceIn(0f, 100f) else 0f
}

data class GradeFinanceBreakdown(
    val gradeId: String,
    val gradeName: String,
    val totalDue: Double,
    val totalCollected: Double,
    val totalRemaining: Double,
    val paidCount: Int,
    val partialCount: Int,
    val unpaidCount: Int,
    val studentsWithoutRecordCount: Int
) {
    val collectionRate: Float
        get() = if (totalDue > 0.0) ((totalCollected / totalDue) * 100.0).toFloat().coerceIn(0f, 100f) else 0f
}

data class StudentBalanceItem(
    val student: Student,
    val groupName: String,
    val gradeName: String,
    val amountDue: Double,
    val paidAmount: Double,
    val remainingAmount: Double,
    val isPartiallyPaid: Boolean
)

data class FinanceSummaryData(
    val year: Int = LocalDate.now().year,
    val month: Int = LocalDate.now().monthValue,
    val hasRecordsForMonth: Boolean = false,
    val recordedPaymentsCount: Int = 0,
    val studentsWithoutRecordCount: Int = 0,
    val totalDue: Double = 0.0,
    val totalCollected: Double = 0.0,
    val totalRemaining: Double = 0.0,
    val paidCount: Int = 0,
    val partialCount: Int = 0,
    val unpaidCount: Int = 0,
    val byMonth: List<FinanceMonthlyRow> = emptyList(),
    val byGroup: List<GroupFinanceBreakdown> = emptyList(),
    val byGrade: List<GradeFinanceBreakdown> = emptyList(),
    val studentsWithRemaining: List<StudentBalanceItem> = emptyList()
) {
    val collectionRate: Float
        get() = if (totalDue > 0.0) ((totalCollected / totalDue) * 100.0).toFloat().coerceIn(0f, 100f) else 0f
}

data class MonthlyComparisonData(
    val currentLabelAr: String,
    val previousLabelAr: String,
    val currentAttendance: Float?,
    val previousAttendance: Float?,
    val currentRecitation: Float?,
    val previousRecitation: Float?,
    val currentExam: Float?,
    val previousExam: Float?,
    val currentHomework: Float?,
    val previousHomework: Float?,
    val currentSessionsCount: Int = 0,
    val previousSessionsCount: Int = 0
)

data class ReportsUiState(
    val isLoading: Boolean = false,
    val loadError: String? = null,
    val isOfflineError: Boolean = false,
    val selectedTab: ReportsTab = ReportsTab.GROUP_DAILY,
    val selectedSection: ReportsSection = ReportsSection.ATTENDANCE,
    val selectedAttendanceSubTab: AttendanceSubTab = AttendanceSubTab.GROUP,
    val selectedTopRiskSubTab: TopRiskSubTab = TopRiskSubTab.TOP,
    val isSnapshotExpanded: Boolean = false,
    val showQuickActionsHub: Boolean = false,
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
    val studentMonthlyProgress: List<MonthlyMetricPoint> = emptyList(),
    val monthlyStudentReport: StudentReportData? = null,
    val groupReport: GroupReportData? = null,
    val topStudentsReport: TopStudentsReportData? = null,
    val topStudentsMode: TopStudentsMode = TopStudentsMode.CLASS,
    val performanceSummary: PerformanceSummaryData? = null,
    val atRiskData: AtRiskAndFollowUpData = AtRiskAndFollowUpData(),
    val financeSummary: FinanceSummaryData = FinanceSummaryData(),
    val currentMonthFinanceSummary: FinanceSummaryData = FinanceSummaryData(),
    val financeLoadError: String? = null,
    val financialPrivacy: FinancialPrivacyUiState = FinancialPrivacyUiState(),
    val monthlyComparison: MonthlyComparisonData? = null,
    val currentMonthlyReport: MonthlyReport? = null,
    val isSendingNotification: Boolean = false,
    val notificationMessage: String? = null,
    val notificationStatus: NotificationDeliveryStatus = NotificationDeliveryStatus.IDLE,
    val lastBatchSummary: NotificationBatchSummary? = null,
    val alreadySentSourceIds: Set<String> = emptySet()
)
