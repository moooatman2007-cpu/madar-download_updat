package com.example

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.EducationalStages
import com.example.core.model.Group
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.NotificationEvent
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.Student
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.repository.ApproveRecitationResult
import com.example.data.repository.AttendanceRepository
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockExamRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockHomeworkRepository
import com.example.data.repository.MockMonthlyReportRepository
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockSettingsRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.NotificationEventCreationResult
import com.example.data.repository.NotificationEventRepository
import com.example.data.repository.ThemeMode
import com.example.ui.student_detail.StudentDetailScreen
import com.example.ui.student_detail.StudentDetailTab
import com.example.ui.student_detail.StudentDetailViewModel
import com.example.ui.theme.StudentManagerTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi", sdk = [36])
class StudentDetailRedesignScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: AppDatabase
    private val teacherId = "teacher_detail_screenshot"
    private val nowDate = LocalDate.now()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)
        SupabaseClientProvider.mockTeacherId = teacherId
        AccountSessionManager.setActiveTeacherId(teacherId)
    }

    @After
    fun tearDown() {
        runBlocking { AccountSessionManager.onSessionTerminated() }
        SupabaseClientProvider.mockTeacherId = null
        DatabaseProvider.resetForTesting()
        db.close()
    }

    private fun buildRichStudentScenario(): Pair<String, StudentDetailViewModel> {
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        val group1 = Group(
            id = "grp_rich_1",
            teacherId = teacherId,
            gradeId = "grade_prep_1",
            name = "مجموعة التفوق - صباحي",
            active = true,
            startTime = "09:00:00",
            endTime = "10:30:00"
        )
        val group2 = Group(
            id = "grp_rich_2",
            teacherId = teacherId,
            gradeId = "grade_prep_1",
            name = "مجموعة الأوائل - مسائي",
            active = true,
            startTime = "17:00:00",
            endTime = "18:30:00"
        )
        val groupRepo = MockGroupRepository(initialGroups = listOf(group1, group2))
        val richStudent = Student(
            studentId = "st_rich_1",
            studentCode = "MD-402",
            fullName = "عبد الرحمن محمد إبراهيم المنصور",
            gradeId = "grade_prep_1",
            parentPhone = "01012345678",
            hasWhatsApp = true,
            alternativePhone = "01198765432",
            teacherId = teacherId,
            groupId = group1.id
        )
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = listOf(richStudent))
        val attRepo = MockAttendanceRepository()
        val recRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        val hwRepo = MockHomeworkRepository()
        val paymentRepo = MockPaymentRepository()
        val settingsRepo = MockSettingsRepository().apply {
            runBlocking { setDefaultMonthlyFee(300.0) }
        }
        val student = richStudent.studentId

        val curYm = String.format(Locale.US, "%04d-%02d", nowDate.year, nowDate.monthValue)
        val prev1Date = nowDate.minusMonths(1)
        val prev2Date = nowDate.minusMonths(2)
        val prev1Ym = String.format(Locale.US, "%04d-%02d", prev1Date.year, prev1Date.monthValue)
        val prev2Ym = String.format(Locale.US, "%04d-%02d", prev2Date.year, prev2Date.monthValue)

        runBlocking {
            // Current month: mix of Present, Late, Absent (triggers Smart Follow-Up medium/high alert)
            attRepo.recordOrUpdateAttendance(student, "$curYm-02", AttendanceStatus.PRESENT, "منتظم جداً")
            attRepo.recordOrUpdateAttendance(student, "$curYm-04", AttendanceStatus.LATE, "تأخر 10 دقائق")
            attRepo.recordOrUpdateAttendance(student, "$curYm-06", AttendanceStatus.ABSENT, null)
            attRepo.recordOrUpdateAttendance(student, "$curYm-08", AttendanceStatus.ABSENT, null)
            attRepo.recordOrUpdateAttendance(student, "$curYm-10", AttendanceStatus.EXCUSED, "عذر مرضي")
            // Previous months attendance for Year Progress chart
            attRepo.recordOrUpdateAttendance(student, "$prev1Ym-05", AttendanceStatus.PRESENT, null)
            attRepo.recordOrUpdateAttendance(student, "$prev1Ym-12", AttendanceStatus.PRESENT, null)
            attRepo.recordOrUpdateAttendance(student, "$prev2Ym-05", AttendanceStatus.PRESENT, null)
            attRepo.recordOrUpdateAttendance(student, "$prev2Ym-12", AttendanceStatus.ABSENT, "غياب بعذر سابق")

            // Recitations across months
            recRepo.addRecitation(student, "$curYm-03", "سورة النبأ", "من آية 1 إلى 40", 9.5, 10.0, "تجويد ممتاز")
            recRepo.addRecitation(student, "$curYm-09", "سورة النازعات", "من آية 1 إلى 26", 8.5, 10.0, null)
            recRepo.addRecitation(student, "$prev1Ym-10", "سورة المعارج", "كاملة", 9.0, 10.0, "ممتاز")

            // Exams across months
            examRepo.addExam(student, "$curYm-07", "اختبار الشهر الأول", "التجويد والحفظ", 44.0, 50.0, "أداء قوي")
            examRepo.addExam(student, "$curYm-11", "تقييم المراجعة", "جزء عم", 38.0, 50.0, null)
            examRepo.addExam(student, "$prev1Ym-15", "امتحان شامل", "قرآن وتجويد", 92.0, 100.0, "متفوق")
            examRepo.addExam(student, "$prev2Ym-15", "تقييم البداية", "تجويد", 76.0, 100.0, null)

            // Homework items
            hwRepo.addHomework(student, "$curYm-03", "كتابة أحكام النون الساكنة", HomeworkStatus.COMPLETED, "خط منظم")
            hwRepo.addHomework(student, "$curYm-05", "مراجعة سورة النبأ", HomeworkStatus.PENDING, null)
            hwRepo.addHomework(student, "$curYm-08", "تدريب المد المنفصل", HomeworkStatus.NOT_COMPLETED, "لم يسلم")

            // Payments: previous month paid, current month partially paid (200 / 300)
            paymentRepo.setPaymentStatus(student, prev1Date.year, prev1Date.monthValue, true, 300.0)
            paymentRepo.recordPayment(
                studentId = student,
                year = nowDate.year,
                month = nowDate.monthValue,
                dueAmount = 300.0,
                amount = 200.0,
                paymentMethod = "cash",
                note = "دفعة أولى من المصروفات"
            )
        }

        val notifRepo = object : NotificationEventRepository {
            override suspend fun createNotificationEvent(event: NotificationEvent) =
                NotificationEventCreationResult.Created(event)

            override suspend fun getPendingRecitations(): Result<List<PendingRecitationNotificationDto>> =
                Result.success(
                    listOf(
                        PendingRecitationNotificationDto(
                            recitationId = "pending_rec_1",
                            eventId = "evt_1",
                            studentId = student,
                            studentName = "عبد الرحمن محمد إبراهيم",
                            recitationTitle = "سورة عبس كاملة",
                            recitationDate = "$curYm-12",
                            score = 9.0,
                            maxScore = 10.0,
                            teacherApproved = false
                        )
                    )
                )

            override suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult> =
                Result.success(ApproveRecitationResult.Success("evt_1", recitationId))
        }

        val reportRepo = MockMonthlyReportRepository(studentRepo, gradeRepo, attRepo, recRepo, examRepo).apply {
            runBlocking {
                saveOrUpdateMonthlyReport(
                    studentId = student,
                    year = nowDate.year,
                    month = nowDate.monthValue,
                    teacherNote = "طالب مجتهد وملتزم في التسميع، يحتاج فقط للانتظام في تسليم الواجبات وتقليل التأخير الصباحي."
                )
            }
        }

        val vm = StudentDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("studentId" to student)),
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attRepo,
            recitationRepository = recRepo,
            examRepository = examRepo,
            monthlyReportRepository = reportRepo,
            homeworkRepository = hwRepo,
            paymentRepository = paymentRepo,
            groupRepository = groupRepo,
            notificationEventRepository = notifRepo,
            settingsRepository = settingsRepo
        )
        return student to vm
    }

    private fun buildEmptyEdgeStudentScenario(incompleteHistory: Boolean = false): Pair<String, StudentDetailViewModel> {
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PRIMARY)
        val groupRepo = MockGroupRepository()
        val emptyStudent = Student(
            studentId = "st_empty_1",
            studentCode = "MD-999",
            fullName = "محمد عبد الله صلاح الدين الأيوبي الحسيني",
            gradeId = "grade_primary_4",
            parentPhone = "",
            hasWhatsApp = false,
            alternativePhone = null,
            teacherId = teacherId,
            groupId = null
        )
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = listOf(emptyStudent))
        val baseAttRepo = MockAttendanceRepository()
        val attRepo = if (incompleteHistory) {
            object : AttendanceRepository by baseAttRepo {
                override suspend fun refreshAttendanceForStudent(studentId: String): Result<Unit> =
                    Result.failure(Exception("offline"))
            }
        } else baseAttRepo
        val recRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        val hwRepo = MockHomeworkRepository()
        val paymentRepo = MockPaymentRepository()
        val reportRepo = MockMonthlyReportRepository(studentRepo, gradeRepo, attRepo, recRepo, examRepo)

        val student = emptyStudent.studentId

        val vm = StudentDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("studentId" to student)),
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attRepo,
            recitationRepository = recRepo,
            examRepository = examRepo,
            monthlyReportRepository = reportRepo,
            homeworkRepository = hwRepo,
            paymentRepository = paymentRepo,
            groupRepository = groupRepo,
            settingsRepository = MockSettingsRepository()
        )
        return student to vm
    }

    private fun renderAndCapture(
        studentId: String,
        vm: StudentDetailViewModel,
        themeMode: ThemeMode,
        targetTab: StudentDetailTab? = null,
        fileName: String
    ) {
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = themeMode) {
                StudentDetailScreen(
                    studentId = studentId,
                    onNavigateBack = {},
                    onNavigateToEdit = {},
                    viewModel = vm
                )
            }
        }
        composeTestRule.waitUntil(5_000) {
            !vm.uiState.value.isLoading && vm.uiState.value.student != null
        }
        if (targetTab != null) {
            composeTestRule.runOnUiThread { vm.selectTab(targetTab) }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/$fileName")
    }

    @Test
    fun captureOverviewRich_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.OVERVIEW, "student_detail_overview_rich_light.png")
    }

    @Test
    fun captureOverviewRich_dark() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.DARK, StudentDetailTab.OVERVIEW, "student_detail_overview_rich_dark.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureOverviewRich_w320() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.OVERVIEW, "student_detail_overview_rich_w320.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi", sdk = [36])
    fun captureOverviewRich_w412() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.OVERVIEW, "student_detail_overview_rich_w412.png")
    }

    @Test
    fun captureOverviewEmptyEdge_light() {
        val (id, vm) = buildEmptyEdgeStudentScenario(incompleteHistory = true)
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.OVERVIEW, "student_detail_overview_empty_edge_light.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureOverviewEmptyEdge_w320() {
        val (id, vm) = buildEmptyEdgeStudentScenario(incompleteHistory = true)
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.OVERVIEW, "student_detail_overview_empty_edge_w320.png")
    }

    @Test
    fun captureTabAttendance_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.ATTENDANCE, "student_detail_tab_attendance_light.png")
    }

    @Test
    fun captureTabRecitations_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.RECITATIONS, "student_detail_tab_recitations_light.png")
    }

    @Test
    fun captureTabExams_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.EXAMS, "student_detail_tab_exams_light.png")
    }

    @Test
    fun captureTabHomework_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.HOMEWORK, "student_detail_tab_homework_light.png")
    }

    @Test
    fun captureTabPayments_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.PAYMENTS, "student_detail_tab_payments_light.png")
    }

    @Test
    fun captureTabPayments_dark() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.DARK, StudentDetailTab.PAYMENTS, "student_detail_tab_payments_dark.png")
    }

    @Test
    fun captureTabMonthlyReportComplete_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.MONTHLY_REPORT, "student_detail_tab_monthly_report_complete_light.png")
    }

    @Test
    fun captureTabMonthlyReportInsufficient_light() {
        val (id, vm) = buildEmptyEdgeStudentScenario(incompleteHistory = false)
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.MONTHLY_REPORT, "student_detail_tab_monthly_report_insufficient_light.png")
    }

    @Test
    fun captureTabYearProgress_light() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.LIGHT, StudentDetailTab.YEAR_PROGRESS, "student_detail_tab_year_progress_light.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureTabYearProgress_w320Dark() {
        val (id, vm) = buildRichStudentScenario()
        renderAndCapture(id, vm, ThemeMode.DARK, StudentDetailTab.YEAR_PROGRESS, "student_detail_tab_year_progress_w320_dark.png")
    }
}
