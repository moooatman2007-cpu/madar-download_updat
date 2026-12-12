package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import com.example.core.model.*
import com.example.data.repository.*
import com.example.ui.reports.*
import com.example.ui.theme.StudentManagerTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi", sdk = [36])
class ReportsRedesignScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val teacherId = "t-shot"
    private val today = LocalDate.now()

    private val teacher = Teacher(
        id = teacherId,
        fullName = "أ. عبد الرحمن",
        phoneNumber = "01000000001",
        subject = "القرآن الكريم",
        educationalStage = EducationalStages.PREPARATORY
    )

    private val grade1 = Grade(id = "g1", teacherId = teacherId, name = "الأول الإعدادي", displayOrder = 1)
    private val grade2 = Grade(id = "g2", teacherId = teacherId, name = "الثاني الإعدادي", displayOrder = 2)
    private val groupA = Group(id = "grpA", teacherId = teacherId, gradeId = "g1", name = "مجموعة الفجر", startTime = "16:00", endTime = "17:30")
    private val groupB = Group(id = "grpB", teacherId = teacherId, gradeId = "g2", name = "مجموعة النور", startTime = "18:00", endTime = "19:30")

    private val s1 = Student(studentId = "s1", teacherId = teacherId, fullName = "أحمد محمد علي", gradeId = "g1", groupId = "grpA", parentPhone = "01011111111")
    private val s2 = Student(studentId = "s2", teacherId = teacherId, fullName = "يوسف حسن إبراهيم", gradeId = "g1", groupId = "grpA", parentPhone = "01022222222")
    private val s3 = Student(studentId = "s3", teacherId = teacherId, fullName = "عمر خالد محمود", gradeId = "g2", groupId = "grpB", parentPhone = "01033333333")

    private class FakePaymentRepo(items: List<LessonPayment>) : PaymentRepository {
        private val flow = MutableStateFlow(items)
        override fun observeAllPaymentsForTeacher(): Flow<List<LessonPayment>> = flow
        override fun getMonthlyPayments(year: Int, month: Int): Flow<List<LessonPayment>> =
            flowOf(flow.value.filter { it.year == year && it.month == month })
        override suspend fun getMonthlyPaymentsList(year: Int, month: Int): List<LessonPayment> =
            flow.value.filter { it.year == year && it.month == month }
        override suspend fun getPaymentForStudent(studentId: String, year: Int, month: Int): LessonPayment? =
            flow.value.find { it.studentId == studentId && it.year == year && it.month == month }
        override suspend fun setPaymentStatus(studentId: String, year: Int, month: Int, isPaid: Boolean, amount: Double): Result<LessonPayment> =
            Result.failure(UnsupportedOperationException())
        override suspend fun togglePaymentStatus(studentId: String, year: Int, month: Int, amount: Double): Result<LessonPayment> =
            Result.failure(UnsupportedOperationException())
    }

    private fun buildPopulatedViewModel(empty: Boolean = false): ReportsViewModel {
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        val groupRepo = MockGroupRepository()
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = if (empty) emptyList() else listOf(s1, s2, s3))
        val attRepo = MockAttendanceRepository()
        val recRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        val hwRepo = MockHomeworkRepository()
        val teacherRepo = MockTeacherRepository(initialTeacher = teacher)
        val monthlyRepo = MockMonthlyReportRepository(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attRepo,
            recitationRepository = recRepo,
            examRepository = examRepo
        )
        val payments = if (empty) emptyList() else listOf(
            LessonPayment(paymentId = "p1", studentId = "s1", teacherId = teacherId, year = today.year, month = today.monthValue, amount = 300.0, paidAmount = 300.0, isPaid = true),
            LessonPayment(paymentId = "p2", studentId = "s2", teacherId = teacherId, year = today.year, month = today.monthValue, amount = 300.0, paidAmount = 150.0, isPaid = false)
        )

        if (!empty) {
            runBlocking {
                gradeRepo.addGrade(grade1)
                gradeRepo.addGrade(grade2)
                groupRepo.createGroup(groupA)
                groupRepo.createGroup(groupB)
                attRepo.recordOrUpdateAttendance(studentId = "s1", date = today.toString(), status = AttendanceStatus.PRESENT, groupId = "grpA")
                attRepo.recordOrUpdateAttendance(studentId = "s2", date = today.toString(), status = AttendanceStatus.ABSENT, groupId = "grpA")
                attRepo.recordOrUpdateAttendance(studentId = "s3", date = today.minusDays(1).toString(), status = AttendanceStatus.PRESENT, groupId = "grpB")
                recRepo.addRecitation(studentId = "s1", date = today.toString(), title = "سورة الملك", content = "تسميع", score = 9.5, maxScore = 10.0)
                recRepo.addRecitation(studentId = "s2", date = today.minusDays(2).toString(), title = "سورة القلم", content = "تسميع", score = 8.0, maxScore = 10.0)
                examRepo.addExam(studentId = "s1", date = today.minusDays(1).toString(), examName = "اختبار شهري", subject = "القرآن الكريم", score = 19.0, maxScore = 20.0)
                hwRepo.addHomework(studentId = "s1", date = today.toString(), title = "واجب التجويد", status = HomeworkStatus.COMPLETED)
                hwRepo.addHomework(studentId = "s2", date = today.toString(), title = "واجب الحفظ", status = HomeworkStatus.NOT_COMPLETED)
            }
        }

        val notifRepo = object : NotificationEventRepository {
            override suspend fun createNotificationEvent(event: NotificationEvent) = NotificationEventCreationResult.Created(event)
            override suspend fun requestManualNotification(eventType: String, sourceId: String, requestKey: String) =
                Result.success(ManualNotificationRequestResult.Requested("e1", "PENDING"))
            override suspend fun requestManualNotificationBatch(items: List<ManualNotificationBatchRequest>) =
                Result.success(ManualNotificationBatchRequestResult(items.size, items.size, items.size, 0, 0, 0, emptyList()))
            override suspend fun getManualNotificationDeliveryStatus(items: List<ManualNotificationDeliveryStatusQueryItem>) =
                Result.success(ManualNotificationDeliveryStatus(items.size, items.size, 0, 0, 0, 0, 0, 0, false, emptyList()))
            override suspend fun triggerNotificationWorker(eventType: String?) = NotificationWorkerResult.NoEligibleEvents("none")
            override suspend fun getPendingRecitations(): Result<List<PendingRecitationNotificationDto>> = Result.success(emptyList())
            override suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult> =
                Result.success(ApproveRecitationResult.Success("evt", recitationId))
        }

        return ReportsViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attRepo,
            recitationRepository = recRepo,
            examRepository = examRepo,
            homeworkRepository = hwRepo,
            groupRepository = groupRepo,
            teacherRepository = teacherRepo,
            notificationEventRepository = notifRepo,
            monthlyReportRepository = monthlyRepo,
            paymentRepository = FakePaymentRepo(payments),
            pinManager = null
        )
    }

    private fun renderAndCapture(
        fileName: String,
        viewModel: ReportsViewModel,
        themeMode: ThemeMode = ThemeMode.LIGHT
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                StudentManagerTheme(themeMode = themeMode) {
                    ReportsScreen(
                        onNavigateToStudentDetail = {},
                        viewModel = viewModel
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$fileName")
    }

    @Test
    fun captureAttendanceLight() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.ATTENDANCE)
        renderAndCapture("reports_redesign_attendance_light.png", vm, ThemeMode.LIGHT)
    }

    @Test
    fun captureAttendanceDark() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.ATTENDANCE)
        renderAndCapture("reports_redesign_attendance_dark.png", vm, ThemeMode.DARK)
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp-xhdpi", sdk = [36])
    fun captureAttendanceW320() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.ATTENDANCE)
        renderAndCapture("reports_redesign_attendance_w320.png", vm, ThemeMode.LIGHT)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi", sdk = [36])
    fun capturePerformanceW412() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.PERFORMANCE)
        renderAndCapture("reports_redesign_performance_w412.png", vm, ThemeMode.LIGHT)
    }

    @Test
    fun capturePerformanceDark() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.PERFORMANCE)
        renderAndCapture("reports_redesign_performance_dark.png", vm, ThemeMode.DARK)
    }

    @Test
    fun captureFinanceLockedLight() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.FINANCE)
        renderAndCapture("reports_redesign_finance_locked_light.png", vm, ThemeMode.LIGHT)
    }

    @Test
    fun captureTopAndAtRiskLight() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.TOP_AND_AT_RISK)
        vm.selectTopRiskSubTab(TopRiskSubTab.MOST_ABSENT)
        renderAndCapture("reports_redesign_top_risk_light.png", vm, ThemeMode.LIGHT)
    }

    @Test
    fun captureMonthlyExportLight() {
        val vm = buildPopulatedViewModel()
        vm.selectSection(ReportsSection.MONTHLY_EXPORT)
        renderAndCapture("reports_redesign_monthly_export_light.png", vm, ThemeMode.LIGHT)
    }

    @Test
    fun captureEmptyStateLight() {
        val vm = buildPopulatedViewModel(empty = true)
        vm.selectSection(ReportsSection.PERFORMANCE)
        renderAndCapture("reports_redesign_empty_light.png", vm, ThemeMode.LIGHT)
    }
}
