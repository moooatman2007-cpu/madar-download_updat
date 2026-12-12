package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.AttendanceSummary
import com.example.core.model.EducationalStages
import com.example.core.model.Exam
import com.example.core.model.ExamSummary
import com.example.core.model.Group
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentTransaction
import com.example.core.model.Recitation
import com.example.core.model.RecitationSummary
import com.example.core.model.Student
import com.example.core.model.StudentMonthlyPerformance
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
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
import com.example.data.repository.ThemeMode
import com.example.ui.student_detail.ActivityType
import com.example.ui.student_detail.MonthlyReportTier
import com.example.ui.student_detail.StatusLevel
import com.example.ui.student_detail.StudentDetailScreen
import com.example.ui.student_detail.StudentDetailTab
import com.example.ui.student_detail.StudentDetailViewModel
import com.example.ui.student_detail.StudentRecordAnalyzer
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudentDetailRedesignTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var db: AppDatabase
    private val teacherId = "teacher_detail_redesign_test"
    private val today = LocalDate.of(2026, 12, 10)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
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
        Dispatchers.resetMain()
    }

    // =====================================================
    // 1. ANALYZER LOGIC & GUARDRAILS
    // =====================================================

    @Test
    fun attendanceRateUnifiesPresentAndLateAndDeduplicatesRecords() {
        val attendance = listOf(
            // Duplicate date 2026-12-01: newer updatedAt is PRESENT, older is ABSENT
            Attendance("a1", "s1", date = "2026-12-01", status = AttendanceStatus.ABSENT, updatedAt = 100L),
            Attendance("a2", "s1", date = "2026-12-01T14:00:00Z", status = AttendanceStatus.PRESENT, updatedAt = 200L),
            Attendance("a3", "s1", date = "2026-12-02", status = AttendanceStatus.LATE, updatedAt = 200L),
            Attendance("a4", "s1", date = "2026-12-03", status = AttendanceStatus.ABSENT, updatedAt = 200L)
        )
        val metrics = StudentRecordAnalyzer.overviewMetrics(
            today = today,
            attendance = attendance,
            exams = emptyList(),
            recitations = emptyList(),
            homework = emptyList(),
            payments = emptyList()
        )
        // 3 unique days in window: 1 PRESENT + 1 LATE = 2 attended / 3 = 66%
        assertEquals(2, metrics.attendancePresent)
        assertEquals(1, metrics.attendanceLate)
        assertEquals(1, metrics.attendanceAbsent)
        assertEquals(66, metrics.attendanceRate)

        val yearProgress = StudentRecordAnalyzer.schoolYear(
            today = today,
            attendance = attendance,
            exams = emptyList(),
            recitations = emptyList(),
            homework = emptyList()
        )
        assertEquals(1, yearProgress.size)
        assertEquals(66, yearProgress.single().attendanceRate)
    }

    @Test
    fun divisionByZeroMaxScoreAndTimestampBoundariesAreSafelyHandled() {
        val exams = listOf(
            Exam("e1", "s1", date = "2026-09-30T23:59:59Z", examName = "صفر", score = 10.0, maxScore = 0.0),
            Exam("e2", "s1", date = "2026-09-25", examName = "صحيح", score = 18.0, maxScore = 20.0)
        )
        val recitations = listOf(
            Recitation("r1", "s1", date = "2026-09-28", title = "تسميع صفر", content = "", score = 5.0, maxScore = 0.0)
        )
        val metrics = StudentRecordAnalyzer.overviewMetrics(
            today = today,
            attendance = emptyList(),
            exams = exams,
            recitations = recitations,
            homework = emptyList(),
            payments = emptyList()
        )
        // Only valid exam (18/20 = 90%) contributes; zero-max recitation produces null average instead of NaN/Infinity
        assertEquals(90, metrics.examAverage)
        assertNull(metrics.recitationAverage)

        val year = StudentRecordAnalyzer.schoolYear(
            today = today,
            attendance = emptyList(),
            exams = exams,
            recitations = recitations,
            homework = emptyList()
        )
        assertEquals(listOf("2026-09"), year.map { it.month.toString() })
        assertEquals(90, year.single().examAverage)
        assertNull(year.single().recitationAverage)
    }

    @Test
    fun monthlyReportEvaluationRespectsMissingPillarsAndOfflineFallbacks() {
        // 0 pillars -> INSUFFICIENT_DATA, overallScore == null
        val zero = StudentRecordAnalyzer.monthlyReportEvaluation(
            performance = null,
            attendances = emptyList(),
            recitations = emptyList(),
            exams = emptyList()
        )
        assertEquals(MonthlyReportTier.INSUFFICIENT_DATA, zero.tier)
        assertNull(zero.overallScore)
        assertEquals(0, zero.activePillarsCount)
        assertFalse(zero.isComplete)
        assertEquals("بيانات غير كافية لإصدار تقييم نهائي", zero.ratingText)

        // 1 pillar -> INSUFFICIENT_DATA, overallScore == null
        val onePillar = StudentRecordAnalyzer.monthlyReportEvaluation(
            performance = null,
            attendances = listOf(Attendance("a1", "s1", date = "2026-12-01", status = AttendanceStatus.PRESENT)),
            recitations = emptyList(),
            exams = emptyList()
        )
        assertEquals(MonthlyReportTier.INSUFFICIENT_DATA, onePillar.tier)
        assertNull(onePillar.overallScore)
        assertEquals(1, onePillar.activePillarsCount)

        // 2 pillars (attendance 100% weight 0.3, exams 80% weight 0.3 -> avg 90%) -> partial score, isComplete = false
        val twoPillars = StudentRecordAnalyzer.monthlyReportEvaluation(
            performance = null,
            attendances = listOf(Attendance("a1", "s1", date = "2026-12-01", status = AttendanceStatus.LATE)),
            recitations = emptyList(),
            exams = listOf(Exam("e1", "s1", date = "2026-12-05", examName = "تقييم", score = 40.0, maxScore = 50.0))
        )
        assertEquals(2, twoPillars.activePillarsCount)
        assertFalse(twoPillars.isComplete)
        assertNotNull(twoPillars.overallScore)
        assertEquals(90f, twoPillars.overallScore!!, 0.1f)
        assertEquals(MonthlyReportTier.EXCELLENT, twoPillars.tier)

        // 3 pillars -> full 0.3 / 0.4 / 0.3 weighting & isComplete = true
        val threePillars = StudentRecordAnalyzer.monthlyReportEvaluation(
            performance = null,
            attendances = listOf(Attendance("a1", "s1", date = "2026-12-01", status = AttendanceStatus.PRESENT)),
            recitations = listOf(Recitation("r1", "s1", date = "2026-12-02", title = "تسميع", content = "البقرة", score = 9.0, maxScore = 10.0)),
            exams = listOf(Exam("e1", "s1", date = "2026-12-05", examName = "امتحان", score = 40.0, maxScore = 50.0))
        )
        // 100*0.3 + 90*0.4 + 80*0.3 = 30 + 36 + 24 = 90
        assertEquals(3, threePillars.activePillarsCount)
        assertTrue(threePillars.isComplete)
        assertEquals(90f, threePillars.overallScore!!, 0.1f)
    }

    @Test
    fun statusSummaryPreventsFalseExcellentOnPaymentOnlyAndPreventsFakeOverdue() {
        val paymentOnly = listOf(
            LessonPayment("p1", "s1", teacherId, year = 2026, month = 11, amount = 0.0, paidAmount = 0.0, isPaid = false),
            LessonPayment("p2", "s1", teacherId, year = 2026, month = 12, amount = 300.0, paidAmount = 300.0, isPaid = true)
        )
        val metrics = StudentRecordAnalyzer.overviewMetrics(
            today = today,
            attendance = emptyList(),
            exams = emptyList(),
            recitations = emptyList(),
            homework = emptyList(),
            payments = paymentOnly
        )
        val followUp = StudentRecordAnalyzer.followUp(
            today = today,
            attendance = emptyList(),
            exams = emptyList(),
            recitations = emptyList(),
            homework = emptyList(),
            payments = paymentOnly
        )
        // Month 11 has amount == 0.0 so it must NOT trigger overdue payment alert
        assertEquals(0, metrics.overduePaymentMonths)
        assertTrue(followUp.items.isEmpty())

        val status = StudentRecordAnalyzer.studentStatusSummary(metrics, followUp)
        // Payment-only should be GOOD ("مستقر ومنتظم"), not EXCELLENT without academic/attendance pillars
        assertEquals(StatusLevel.GOOD, status.overallLevel)
    }

    @Test
    fun recentActivityTimelineMergesAllDomainsAndTransactionsNewestFirst() {
        val tx = PaymentTransaction(
            transactionId = "tx_1",
            teacherId = teacherId,
            studentId = "s1",
            monthlyPaymentId = "p1",
            year = 2026,
            month = 12,
            amount = 250.0,
            paymentMethod = "cash",
            note = "إيصال ديسمبر",
            idempotencyKey = "k1",
            paidAt = "2026-12-09T12:00:00Z",
            createdAt = 5000L
        )
        val timeline = StudentRecordAnalyzer.recentActivityTimeline(
            attendance = listOf(Attendance("a1", "s1", date = "2026-12-08", status = AttendanceStatus.PRESENT)),
            exams = listOf(Exam("e1", "s1", date = "2026-12-07", examName = "امتحان الجبر", score = 19.0, maxScore = 20.0)),
            recitations = listOf(Recitation("r1", "s1", date = "2026-12-10", title = "تسميع النبأ", content = "كاملة", score = 10.0, maxScore = 10.0)),
            homework = listOf(Homework("h1", "s1", date = "2026-12-06", title = "واجب 1", status = HomeworkStatus.COMPLETED)),
            payments = emptyList(),
            transactions = listOf(tx),
            limit = 10
        )
        assertEquals(5, timeline.size)
        assertEquals(ActivityType.RECITATION, timeline[0].type)
        assertEquals(ActivityType.PAYMENT, timeline[1].type)
        assertEquals(ActivityType.ATTENDANCE, timeline[2].type)
        assertEquals(ActivityType.EXAM, timeline[3].type)
        assertEquals(ActivityType.HOMEWORK, timeline[4].type)
    }

    // =====================================================
    // 2. VIEWMODEL STATE ISOLATION & LIFECYCLE TESTS
    // =====================================================

    @Test
    fun viewModel_switchingStudentClearsStaleDataAndMonthSwitchClearsStalePayment() = runTest(testDispatcher) {
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo)
        val attRepo = MockAttendanceRepository()
        val recRepo = MockRecitationRepository()
        val baseExamRepo = MockExamRepository()
        val hwRepo = MockHomeworkRepository()
        val paymentRepo = MockPaymentRepository()
        val groupRepo = MockGroupRepository()

        val s1 = studentRepo.addStudent("سيف الإسلام أحمد", "prep_1", "01011111111", true, null).getOrThrow().data
        val s2 = studentRepo.addStudent("زياد طارق محمود", "prep_1", "01022222222", false, null).getOrThrow().data

        // Inject a zero-maxScore exam directly via ExamRepository delegation to test division-by-zero safety
        val zeroMaxExamRepo = object : com.example.data.repository.ExamRepository by baseExamRepo {
            override fun getExamsForStudent(studentId: String) = kotlinx.coroutines.flow.flowOf(
                if (studentId == s1.studentId) {
                    listOf(
                        Exam(
                            examId = "e_zero",
                            studentId = s1.studentId,
                            date = "2026-11-14",
                            examName = "اختبار بدون درجة عظمى",
                            subject = "عام",
                            score = 10.0,
                            maxScore = 0.0
                        )
                    )
                } else {
                    emptyList()
                }
            )
        }
        val reportRepo = MockMonthlyReportRepository(studentRepo, gradeRepo, attRepo, recRepo, zeroMaxExamRepo)

        paymentRepo.setPaymentStatus(s1.studentId, 2026, 11, true, 300.0)
        attRepo.recordOrUpdateAttendance(s1.studentId, "2026-11-12", AttendanceStatus.PRESENT, null)

        val vm = StudentDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("studentId" to s1.studentId)),
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attRepo,
            recitationRepository = recRepo,
            examRepository = zeroMaxExamRepo,
            monthlyReportRepository = reportRepo,
            homeworkRepository = hwRepo,
            paymentRepository = paymentRepo,
            groupRepository = groupRepo,
            settingsRepository = MockSettingsRepository()
        )
        advanceUntilIdle()

        assertEquals(s1.studentId, vm.uiState.value.student?.studentId)
        assertTrue(vm.uiState.value.isPaymentPaid)
        assertEquals(1, vm.uiState.value.paymentTransactions.size)
        assertEquals(0f, vm.uiState.value.examSummary.averagePercentage, 0.001f)

        // Navigate to next month (2026-12) where student 1 has no payment
        vm.navigateMonth(1)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isPaymentPaid)
        assertNull(vm.uiState.value.monthlyPayment)

        // Switch to student 2 — stale student 1 payments/transactions/attendances must be cleared
        vm.loadStudent(s2.studentId)
        advanceUntilIdle()
        assertEquals(s2.studentId, vm.uiState.value.student?.studentId)
        assertTrue(vm.uiState.value.attendances.isEmpty())
        assertTrue(vm.uiState.value.studentPaymentHistory.isEmpty())
        assertTrue(vm.uiState.value.paymentTransactions.isEmpty())
        assertFalse(vm.uiState.value.isPaymentPaid)
    }

    // =====================================================
    // 3. COMPOSE UI INTERACTION TESTS
    // =====================================================

    @Test
    fun studentDetailScreen_tabsOverflowDeleteFollowUpAndPaymentGuardsWork() = runTest(testDispatcher) {
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        val group = Group("grp_1", teacherId, "prep_1", "مجموعة التفوق", active = true, startTime = "10:00:00", endTime = "11:30:00")
        val groupRepo = MockGroupRepository(initialGroups = listOf(group))
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo)
        val attRepo = MockAttendanceRepository()
        val recRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        val hwRepo = MockHomeworkRepository()
        val paymentRepo = MockPaymentRepository()
        val reportRepo = MockMonthlyReportRepository(studentRepo, gradeRepo, attRepo, recRepo, examRepo)

        val student = studentRepo.addStudent("مروان حسام الدين", "prep_1", "01055551234", true, "01199998888")
            .getOrThrow().data
        studentRepo.updateStudent(student.copy(groupId = group.id))

        // Seed 3 recent absences in current month so Smart Follow-Up generates an attendance alert
        val now = LocalDate.now()
        val ym = String.format(java.util.Locale.US, "%04d-%02d", now.year, now.monthValue)
        attRepo.recordOrUpdateAttendance(student.studentId, "$ym-01", AttendanceStatus.ABSENT, null)
        attRepo.recordOrUpdateAttendance(student.studentId, "$ym-02", AttendanceStatus.ABSENT, null)
        attRepo.recordOrUpdateAttendance(student.studentId, "$ym-03", AttendanceStatus.ABSENT, null)

        // Paid payment for current month -> toggle_payment_button must remain disabled
        paymentRepo.setPaymentStatus(student.studentId, now.year, now.monthValue, true, 250.0)

        val vm = StudentDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("studentId" to student.studentId)),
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
        advanceUntilIdle()

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                StudentDetailScreen(
                    studentId = student.studentId,
                    onNavigateBack = {},
                    onNavigateToEdit = {},
                    viewModel = vm
                )
            }
        }
        advanceUntilIdle()
        composeTestRule.waitForIdle()

        // Hero Header & Overview cards displayed
        composeTestRule.onNodeWithTag("student_hero_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_detail_tabs").assertIsDisplayed()
        composeTestRule.onNodeWithTag("overview_status_summary_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("student_follow_up_card").performScrollTo().assertIsDisplayed()

        // Clicking Smart Follow-Up action switches tab to ATTENDANCE
        composeTestRule.onNodeWithTag("follow_up_action_attendance").performScrollTo().performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        assertEquals(StudentDetailTab.ATTENDANCE, vm.uiState.value.selectedTab)
        composeTestRule.onNodeWithTag("attendance_summary_card").performScrollTo().assertIsDisplayed()

        // Switch to PAYMENTS tab -> verify paid non-reversal guard & edit amount dialog
        composeTestRule.onNodeWithTag("tab_payments").performScrollTo().performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("toggle_payment_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("edit_payment_amount_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_amount_input").assertIsDisplayed()
        composeTestRule.onNodeWithText("إلغاء").performClick()
        composeTestRule.waitForIdle()

        // Switch to MONTHLY_REPORT -> insufficient data (only 1 pillar: attendance) shows neutral dash
        composeTestRule.onNodeWithTag("tab_monthly_report").performScrollTo().performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("report_overall_score_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("بيانات غير كافية لإصدار تقييم نهائي").performScrollTo().assertIsDisplayed()

        // Switch to YEAR_PROGRESS -> renders chart card
        composeTestRule.onNodeWithTag("tab_year_progress").performScrollTo().performClick()
        advanceUntilIdle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("student_year_progress").performScrollTo().assertIsDisplayed()

        // Overflow menu -> Delete opens confirmation sheet
        composeTestRule.onNodeWithTag("detail_more_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_delete_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.uiState.value.showDeleteBottomSheet)
    }
}
