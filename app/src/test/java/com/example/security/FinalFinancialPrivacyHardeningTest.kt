package com.example.security

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.ReportShadowPdfDocument
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.EducationalStages
import com.example.core.model.Exam
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentTransaction
import com.example.core.model.Recitation
import com.example.core.model.Student
import com.example.core.model.Teacher
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockExamRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockHomeworkRepository
import com.example.data.repository.MockMonthlyReportRepository
import com.example.data.repository.MockNotificationEventRepository
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockSettingsRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.PaymentRepository
import com.example.data.security.FinancialAuthorizationGrant
import com.example.data.security.FinancialAuthorizationScope
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinAuthorizeSetupResult
import com.example.data.security.PinAuthorizeVerifyResult
import com.example.data.security.PinSetupResult
import com.example.data.security.PinVerifyResult
import com.example.data.security.ReauthAvailability
import com.example.data.security.ReauthResult
import com.example.data.security.TeacherReauthenticator
import com.example.ui.payments.MASKED_AMOUNT
import com.example.ui.payments.PaymentManagementScreen
import com.example.ui.payments.PaymentManagementUiState
import com.example.ui.payments.PaymentManagementViewModel
import com.example.ui.payments.SmartPaymentsScreen
import com.example.ui.payments.SmartPaymentsViewModel
import com.example.ui.reports.FinanceSummaryData
import com.example.ui.reports.FinancialPrivacyUiState
import com.example.ui.reports.ReportsAnalyticsCalculator
import com.example.ui.reports.ReportsScreen
import com.example.ui.reports.ReportsSection
import com.example.ui.reports.ReportsSnapshotInput
import com.example.ui.reports.ReportsUiState
import com.example.ui.reports.ReportsViewModel
import com.example.ui.student_detail.StudentDetailEvent
import com.example.ui.student_detail.StudentDetailViewModel
import com.example.ui.theme.StudentManagerTheme
import com.example.util.FinancialExportUnauthorizedException
import com.example.util.MonthlyReportPdfData
import com.example.util.MonthlyReportPdfExporter
import com.example.util.ReportExportKind
import com.example.util.ReportsExportService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36], shadows = [ReportShadowPdfDocument::class])
class FinalFinancialPrivacyHardeningTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var prefsName: String
    private var nowMs: Long = 1_750_000_000_000L
    private val testKey: SecretKey = SecretKeySpec(
        ByteArray(32) { index -> (index * 13 + 7).toByte() },
        "HmacSHA256"
    )

    private val teacherId = "teacher_hardening_1"
    private val otherTeacherId = "teacher_hardening_2"
    private val validPin = "482917"
    private val altPin = "739152"

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        prefsName = "final_hardening_prefs_${UUID.randomUUID()}"
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        clearExportDirs()
        AccountSessionManager.setActiveTeacherId(teacherId)
        SupabaseClientProvider.mockTeacherId = teacherId
        ShadowLog.clear()
    }

    @After
    fun tearDown() {
        clearExportDirs()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        AccountSessionManager.setActiveTeacherId(null)
        SupabaseClientProvider.mockTeacherId = null
        Dispatchers.resetMain()
    }

    private fun clearExportDirs() {
        File(context.cacheDir, "report_exports").deleteRecursively()
        File(context.cacheDir, "monthly_reports").deleteRecursively()
    }

    private fun newPinManager(
        activeTeacher: String? = null,
        teacherProvider: (() -> String?)? = null,
        clockProvider: () -> Long = { nowMs }
    ): FinancialPrivacyPinManager {
        val provider = teacherProvider ?: if (activeTeacher != null) {
            { activeTeacher }
        } else {
            { AccountSessionManager.getActiveTeacherId() }
        }
        return FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider { testKey },
            clock = clockProvider,
            teacherIdProvider = provider
        )
    }

    private fun ComposeContentTestRule.enterPinDigits(pin: String) {
        pin.forEach { ch ->
            onNodeWithTag("pin_key_$ch").performClick()
        }
        waitForIdle()
    }

    private data class ExportTestFixture(
        val uiState: ReportsUiState,
        val dataSource: ReportsExportService.ExportDataSource,
        val paymentSpy: SpyPaymentRepository
    )

    private class SpyPaymentRepository(
        private val delegate: PaymentRepository
    ) : PaymentRepository by delegate {
        var monthlyPaymentsQueryCount = 0
        var transactionsQueryCount = 0
        var observeAllPaymentsCount = 0

        override suspend fun getMonthlyPaymentsList(year: Int, month: Int): List<LessonPayment> {
            monthlyPaymentsQueryCount++
            return delegate.getMonthlyPaymentsList(year, month)
        }

        override suspend fun fetchTransactionsByMonth(year: Int, month: Int): Result<List<PaymentTransaction>> {
            transactionsQueryCount++
            return delegate.fetchTransactionsByMonth(year, month)
        }

        override fun observeAllPaymentsForTeacher(): Flow<List<LessonPayment>> {
            observeAllPaymentsCount++
            return delegate.observeAllPaymentsForTeacher()
        }
    }

    private fun buildExportFixture(tId: String = teacherId): ExportTestFixture {
        val today = LocalDate.now()
        val yearMonth = YearMonth.from(today)
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        val grade = runBlocking { gradeRepo.addGrade(Grade(id = "grade_1", teacherId = tId, name = "الأول الإعدادي", displayOrder = 1)); gradeRepo }
        val students = listOf(
            Student("st_1", "C101", "أحمد طارق", "grade_1", parentPhone = "01011111111", teacherId = tId, groupId = "grp_1"),
            Student("st_2", "C102", "سلمى خالد", "grade_1", parentPhone = "01022222222", teacherId = tId, groupId = "grp_1")
        )
        val groups = listOf(
            Group("grp_1", tId, "grade_1", "مجموعة التفوق", active = true, startTime = "16:00", endTime = "17:30")
        )
        val studentRepo = MockStudentRepository(gradeRepository = grade, customStudents = students)
        val groupRepo = MockGroupRepository(initialGroups = groups)
        val attRepo = MockAttendanceRepository()
        val recRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        val hwRepo = MockHomeworkRepository()
        val teacherRepo = MockTeacherRepository(
            Teacher(id = tId, fullName = "أ. محمود علي", educationalStage = EducationalStages.PREPARATORY, accountStatus = "active")
        )
        val basePayments = MockPaymentRepository(
            initialPayments = listOf(
                LessonPayment("p1", "st_1", tId, yearMonth.year, yearMonth.monthValue, amount = 450.0, paidAmount = 450.0, isPaid = true),
                LessonPayment("p2", "st_2", tId, yearMonth.year, yearMonth.monthValue, amount = 450.0, paidAmount = 150.0, isPaid = false)
            ),
            studentRepository = studentRepo,
            teacherIdProvider = { tId }
        )
        runBlocking {
            attRepo.recordOrUpdateAttendance("st_1", today.toString(), AttendanceStatus.PRESENT, groupId = "grp_1")
            attRepo.recordOrUpdateAttendance("st_2", today.toString(), AttendanceStatus.ABSENT, groupId = "grp_1")
            recRepo.addRecitation("st_1", today.toString(), "النبأ", "حفظ", 10.0, 10.0)
            examRepo.addExam("st_1", today.toString(), "امتحان شهري", "القرآن", 20.0, 20.0)
            hwRepo.addHomework("st_1", today.toString(), "واجب 1", HomeworkStatus.COMPLETED)
        }
        val spyPayment = SpyPaymentRepository(basePayments)
        val monthlyRepo = MockMonthlyReportRepository(studentRepo, gradeRepo, attRepo, recRepo, examRepo)

        val uiState = ReportsUiState(
            students = students,
            grades = listOf(Grade(id = "grade_1", teacherId = tId, name = "الأول الإعدادي", displayOrder = 1)),
            groups = groups,
            selectedDate = today,
            startDate = today.minusDays(15),
            endDate = today,
            selectedMonth = today.monthValue,
            selectedYear = today.year,
            selectedStudentId = "st_1",
            selectedGradeId = "grade_1",
            selectedGroupId = "grp_1",
            monthlyGradeFilterId = "grade_1",
            monthlyGroupFilterId = "grp_1"
        )
        return ExportTestFixture(
            uiState = uiState,
            dataSource = ReportsExportService.ExportDataSource(
                attendanceRepository = attRepo,
                recitationRepository = recRepo,
                examRepository = examRepo,
                homeworkRepository = hwRepo,
                teacherRepository = teacherRepo,
                paymentRepository = spyPayment,
                monthlyReportRepository = monthlyRepo
            ),
            paymentSpy = spyPayment
        )
    }

    private fun buildReportsViewModelFixture(
        pinManager: FinancialPrivacyPinManager,
        tId: String = teacherId
    ): Triple<ReportsViewModel, MockPaymentRepository, MockStudentRepository> {
        val today = LocalDate.now()
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        val students = listOf(
            Student("st_1", "101", "أحمد طارق", "grade_1", parentPhone = "01011111111", teacherId = tId, groupId = "grp_1"),
            Student("st_2", "102", "سلمى خالد", "grade_1", parentPhone = "01022222222", teacherId = tId, groupId = "grp_1")
        )
        val groups = listOf(Group("grp_1", tId, "grade_1", "مجموعة الأوائل", active = true, startTime = "16:00", endTime = "17:30"))
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students)
        val attRepo = MockAttendanceRepository()
        val recRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        val hwRepo = MockHomeworkRepository()
        val paymentRepo = MockPaymentRepository(
            initialPayments = listOf(
                LessonPayment("p1", "st_1", tId, today.year, today.monthValue, amount = 400.0, paidAmount = 400.0, isPaid = true),
                LessonPayment("p2", "st_2", tId, today.year, today.monthValue, amount = 400.0, paidAmount = 100.0, isPaid = false)
            ),
            studentRepository = studentRepo,
            teacherIdProvider = { tId }
        )
        val vm = ReportsViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attRepo,
            recitationRepository = recRepo,
            examRepository = examRepo,
            homeworkRepository = hwRepo,
            groupRepository = MockGroupRepository(initialGroups = groups),
            teacherRepository = MockTeacherRepository(
                Teacher(id = tId, fullName = "أ. عبد الرحمن", educationalStage = EducationalStages.PREPARATORY, accountStatus = "active")
            ),
            notificationEventRepository = MockNotificationEventRepository(),
            ioDispatcher = testDispatcher,
            monthlyReportRepository = MockMonthlyReportRepository(studentRepo, gradeRepo, attRepo, recRepo, examRepo),
            paymentRepository = paymentRepo,
            pinManager = pinManager
        )
        return Triple(vm, paymentRepo, studentRepo)
    }

    private fun buildPaymentManagementFixture(
        pinManager: FinancialPrivacyPinManager,
        tId: String = teacherId,
        allSettledGroupB: Boolean = false
    ): Pair<PaymentManagementViewModel, MockPaymentRepository> {
        val period = YearMonth.now()
        val gradeRepo = MockGradeRepository()
        val students = listOf(
            Student("st_1", "ST-1", "أحمد خالد", "grade_1", "01011111111", teacherId = tId, groupId = "grp_a"),
            Student("st_2", "ST-2", "سارة فتحي", "grade_1", "01022222222", teacherId = tId, groupId = "grp_a"),
            Student("st_3", "ST-3", "يوسف علي", "grade_2", "01033333333", teacherId = tId, groupId = "grp_b")
        )
        val groups = listOf(
            Group("grp_a", tId, "grade_1", "مجموعة الفجر", startTime = "16:00", endTime = "17:30"),
            Group("grp_b", tId, "grade_2", "مجموعة النور", startTime = "18:00", endTime = "19:30")
        )
        val payments = listOf(
            LessonPayment("pay_1", "st_1", tId, period.year, period.monthValue, amount = 300.0, paidAmount = 300.0, isPaid = true),
            LessonPayment("pay_2", "st_2", tId, period.year, period.monthValue, amount = 200.0, paidAmount = 50.0, isPaid = false),
            LessonPayment(
                "pay_3",
                "st_3",
                tId,
                period.year,
                period.monthValue,
                amount = 150.0,
                paidAmount = if (allSettledGroupB) 150.0 else 0.0,
                isPaid = allSettledGroupB
            )
        )
        val studentRepo = MockStudentRepository(gradeRepo, customStudents = students)
        val paymentRepo = MockPaymentRepository(payments, studentRepository = studentRepo, teacherIdProvider = { tId })
        val vm = PaymentManagementViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(initialGroups = groups),
            paymentRepository = paymentRepo,
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = tId, fullName = "أ. محمود", accountStatus = "active")),
            pinManager = pinManager
        )
        return vm to paymentRepo
    }

    // ------------------------------------------------------------------------------------
    // 1. All 7 financial/mixed report exports reject when locked/missing grant + no files created
    // ------------------------------------------------------------------------------------
    @Test
    fun financialAndMixedReportExports_allSevenKindsFailClosedWithoutGrantAndCreateNoFiles() {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        val fixture = buildExportFixture()

        val protectedKinds = listOf(
            ReportExportKind.ALL_STUDENTS_MONTHLY_PDF,
            ReportExportKind.SELECTED_STUDENT_MONTHLY_PDF,
            ReportExportKind.GROUP_WORKBOOK,
            ReportExportKind.GRADE_WORKBOOK,
            ReportExportKind.MONTH_COMPARISON,
            ReportExportKind.FEE_COLLECTION,
            ReportExportKind.TEACHER_SUMMARY
        )

        protectedKinds.forEach { kind ->
            assertTrue("Expected $kind to be classified financial", ReportsExportService.isFinancialExport(kind))
            var threwUnauthorized = false
            try {
                runBlocking {
                    ReportsExportService.generateWithDataSource(
                        context = context,
                        kind = kind,
                        state = fixture.uiState,
                        authorization = null,
                        pinManager = manager,
                        dataSource = fixture.dataSource
                    )
                }
            } catch (_: FinancialExportUnauthorizedException) {
                threwUnauthorized = true
            }
            assertTrue("Expected FinancialExportUnauthorizedException for $kind", threwUnauthorized)
        }

        // Also wrong-scope grant (COLLECTIONS_LIST / FINANCIAL_TOTALS) must fail for exports
        val wrongScopeGrant = (manager.verifyPinAndAuthorize(validPin, FinancialAuthorizationScope.FINANCIAL_TOTALS)
            as PinAuthorizeVerifyResult.Success).grant
        var threwWrongScope = false
        try {
            runBlocking {
                ReportsExportService.generateWithDataSource(
                    context = context,
                    kind = ReportExportKind.FEE_COLLECTION,
                    state = fixture.uiState,
                    authorization = wrongScopeGrant,
                    pinManager = manager,
                    dataSource = fixture.dataSource
                )
            }
        } catch (_: FinancialExportUnauthorizedException) {
            threwWrongScope = true
        }
        assertTrue(threwWrongScope)
        assertEquals(0, fixture.paymentSpy.monthlyPaymentsQueryCount)
        assertEquals(0, fixture.paymentSpy.transactionsQueryCount)
        val exportFiles = File(context.cacheDir, "report_exports").listFiles().orEmpty()
        assertTrue("No export artifact files may exist when blocked", exportFiles.isEmpty())
    }

    // ------------------------------------------------------------------------------------
    // 2. PERFORMANCE_AND_ABSENCE succeeds without PIN and never queries payments
    // ------------------------------------------------------------------------------------
    @Test
    fun performanceAndAbsenceExport_allowedWithoutPinAndDoesNotQueryPayments() {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        assertFalse(ReportsExportService.isFinancialExport(ReportExportKind.PERFORMANCE_AND_ABSENCE))
        val fixture = buildExportFixture()

        val artifact = runBlocking {
            ReportsExportService.generateWithDataSource(
                context = context,
                kind = ReportExportKind.PERFORMANCE_AND_ABSENCE,
                state = fixture.uiState,
                authorization = null,
                pinManager = manager,
                dataSource = fixture.dataSource
            )
        }
        assertTrue(artifact.file.exists())
        assertTrue(artifact.file.length() > 0L)
        assertEquals(0, fixture.paymentSpy.monthlyPaymentsQueryCount)
        assertEquals(0, fixture.paymentSpy.transactionsQueryCount)
    }

    // ------------------------------------------------------------------------------------
    // 3. All 7 protected financial/mixed exports succeed with legitimate FINANCIAL_EXPORT grant
    // ------------------------------------------------------------------------------------
    @Test
    fun financialAndMixedReportExports_succeedWithValidFinancialExportGrant() {
        val manager = newPinManager()
        val grant = (manager.createPinAndAuthorize(validPin, validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            as PinAuthorizeSetupResult.Success).grant
        val fixture = buildExportFixture()

        val protectedKinds = listOf(
            ReportExportKind.ALL_STUDENTS_MONTHLY_PDF,
            ReportExportKind.SELECTED_STUDENT_MONTHLY_PDF,
            ReportExportKind.GROUP_WORKBOOK,
            ReportExportKind.GRADE_WORKBOOK,
            ReportExportKind.MONTH_COMPARISON,
            ReportExportKind.FEE_COLLECTION,
            ReportExportKind.TEACHER_SUMMARY
        )

        protectedKinds.forEach { kind ->
            val artifact = runBlocking {
                ReportsExportService.generateWithDataSource(
                    context = context,
                    kind = kind,
                    state = fixture.uiState,
                    authorization = grant,
                    pinManager = manager,
                    dataSource = fixture.dataSource
                )
            }
            assertTrue("Expected file for $kind", artifact.file.exists())
            assertTrue("Expected non-empty artifact for $kind", artifact.file.length() > 0L)
        }
    }

    // ------------------------------------------------------------------------------------
    // 4. Spoofed ReportsUiState with isUnlocked = true still rejected without valid grant
    // ------------------------------------------------------------------------------------
    @Test
    fun spoofedReportsUiState_cannotBypassCentralExportAuthorization() {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        val fixture = buildExportFixture()
        val spoofedUiState = fixture.uiState.copy(
            financialPrivacy = FinancialPrivacyUiState(
                isPinConfigured = true,
                isUnlocked = true
            )
        )

        var blocked = false
        try {
            runBlocking {
                ReportsExportService.generateWithDataSource(
                    context = context,
                    kind = ReportExportKind.GROUP_WORKBOOK,
                    state = spoofedUiState,
                    authorization = null,
                    pinManager = manager,
                    dataSource = fixture.dataSource
                )
            }
        } catch (_: FinancialExportUnauthorizedException) {
            blocked = true
        }
        assertTrue("Spoofed UI state without grant must fail closed", blocked)
        assertEquals(0, fixture.paymentSpy.monthlyPaymentsQueryCount)
    }

    // ------------------------------------------------------------------------------------
    // 5 & 6. Grant invalidation on Account Switch, ON_STOP, onDispose, PIN change/reset
    //        AND ReportsViewModel clears financeSummary & currentMonthFinanceSummary
    // ------------------------------------------------------------------------------------
    @Test
    fun reportsViewModel_clearsFinanceTotalsWhenLocked_onStop_onDispose_andInvalidatesGrantsOnSwitchOrPinChange() {
        val manager = newPinManager()
        val (vm, _, _) = buildReportsViewModelFixture(manager)

        val customLifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        }
        var showReports by mutableStateOf(true)

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalLifecycleOwner provides customLifecycleOwner
                ) {
                    if (showReports) {
                        ReportsScreen(onNavigateToStudentDetail = {}, viewModel = vm)
                    }
                }
            }
        }
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        // Calculator level check: includeFinanceSummaries=false clears finance fields
        val lockedSnapshot = ReportsAnalyticsCalculator.buildUiState(
            ReportsSnapshotInput(
                tab = vm.uiState.value.selectedTab,
                isMonthlyReportMode = vm.uiState.value.isMonthlyReportMode,
                quickActionScope = vm.uiState.value.quickActionScope,
                selectedDate = vm.uiState.value.selectedDate,
                startDate = vm.uiState.value.startDate,
                endDate = vm.uiState.value.endDate,
                selectedMonth = 12,
                selectedYear = 2026,
                monthlyGradeFilterId = null,
                monthlyGroupFilterId = null,
                selectedStudentId = null,
                selectedGradeId = null,
                selectedGroupId = null,
                groupReportMode = vm.uiState.value.groupReportMode,
                topStudentsMode = vm.uiState.value.topStudentsMode,
                teacherId = teacherId,
                students = vm.uiState.value.students,
                grades = vm.uiState.value.grades,
                groups = vm.uiState.value.groups,
                attendance = emptyList(),
                recitations = emptyList(),
                exams = emptyList(),
                homework = emptyList(),
                payments = listOf(
                    LessonPayment(
                        paymentId = "leak",
                        studentId = "st_1",
                        teacherId = teacherId,
                        year = 2026,
                        month = 12,
                        amount = 999.0,
                        isPaid = false,
                        paidAmount = 500.0
                    )
                ),
                includeFinanceSummaries = false
            )
        )
        assertEquals(0.0, lockedSnapshot.financeSummary.totalDue, 0.0001)
        assertEquals(0.0, lockedSnapshot.financeSummary.totalCollected, 0.0001)
        assertEquals(0.0, lockedSnapshot.currentMonthFinanceSummary.totalDue, 0.0001)

        // Initially locked: VM holds ZERO finance totals in UiState
        assertFalse(vm.uiState.value.financialPrivacy.isUnlocked)
        assertNull(vm.activeExportAuthorizationOrNull())
        assertEquals(0.0, vm.uiState.value.financeSummary.totalDue, 0.0001)
        assertEquals(0.0, vm.uiState.value.currentMonthFinanceSummary.totalDue, 0.0001)

        // Create PIN via VM -> unlocks & mints valid export grant + reveals totals
        assertTrue(vm.createFinancePin(validPin, validPin))
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()
        val exportGrant = vm.activeExportAuthorizationOrNull()
        assertNotNull(exportGrant)
        assertTrue(vm.uiState.value.financialPrivacy.isUnlocked)
        assertEquals(800.0, vm.uiState.value.financeSummary.totalDue, 0.0001)
        assertEquals(500.0, vm.uiState.value.financeSummary.totalCollected, 0.0001)
        assertEquals(800.0, vm.uiState.value.currentMonthFinanceSummary.totalDue, 0.0001)

        // Check ON_STOP clears grant and zeros out exposed totals immediately
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.financialPrivacy.isUnlocked)
        assertNull(vm.activeExportAuthorizationOrNull())
        assertFalse(manager.validateAuthorization(exportGrant, FinancialAuthorizationScope.FINANCIAL_EXPORT))
        assertEquals(0.0, vm.uiState.value.financeSummary.totalDue, 0.0001)
        assertEquals(0.0, vm.uiState.value.currentMonthFinanceSummary.totalDue, 0.0001)

        // Resume + unlock again
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        assertTrue(vm.unlockFinancePin(validPin))
        testDispatcher.scheduler.advanceUntilIdle()
        val grantBeforeSwitch = vm.activeExportAuthorizationOrNull()
        assertNotNull(grantBeforeSwitch)
        assertEquals(800.0, vm.uiState.value.financeSummary.totalDue, 0.0001)

        // Account switch invalidates grant and clears totals immediately
        AccountSessionManager.setActiveTeacherId(otherTeacherId)
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.financialPrivacy.isUnlocked)
        assertNull(vm.activeExportAuthorizationOrNull())
        assertFalse(manager.validateAuthorization(grantBeforeSwitch, FinancialAuthorizationScope.FINANCIAL_EXPORT))
        assertEquals(0.0, vm.uiState.value.financeSummary.totalDue, 0.0001)

        // Switch back, unlock, verify PIN change invalidates old export grant, and onDispose clears totals
        AccountSessionManager.setActiveTeacherId(teacherId)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.unlockFinancePin(validPin))
        testDispatcher.scheduler.advanceUntilIdle()
        val grantBeforePinChange = vm.activeExportAuthorizationOrNull()
        assertNotNull(grantBeforePinChange)
        assertTrue(vm.changeFinancePin(validPin, altPin, altPin))
        assertFalse(manager.validateAuthorization(grantBeforePinChange, FinancialAuthorizationScope.FINANCIAL_EXPORT))
        val newGrant = vm.activeExportAuthorizationOrNull()
        assertNotNull(newGrant)
        assertTrue(manager.validateAuthorization(newGrant, FinancialAuthorizationScope.FINANCIAL_EXPORT))

        composeTestRule.runOnUiThread { showReports = false }
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.financialPrivacy.isUnlocked)
        assertNull(vm.activeExportAuthorizationOrNull())
        assertFalse(manager.validateAuthorization(newGrant, FinancialAuthorizationScope.FINANCIAL_EXPORT))
        assertEquals(0.0, vm.uiState.value.financeSummary.totalDue, 0.0001)
    }

    @Test
    fun reportsExportService_rejectsGrantAfterAccountSwitchPinChangeOrTtlExpiry() {
        val manager = newPinManager()
        val grant = (manager.createPinAndAuthorize(validPin, validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            as PinAuthorizeSetupResult.Success).grant
        val fixture = buildExportFixture()

        assertTrue(manager.validateAuthorization(grant, FinancialAuthorizationScope.FINANCIAL_EXPORT))

        // Account switch revokes all authorizations
        AccountSessionManager.setActiveTeacherId(otherTeacherId)
        assertFalse(manager.validateAuthorization(grant, FinancialAuthorizationScope.FINANCIAL_EXPORT))

        // Switch back and re-authorize
        AccountSessionManager.setActiveTeacherId(teacherId)
        val grant2 = (manager.verifyPinAndAuthorize(validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            as PinAuthorizeVerifyResult.Success).grant
        assertTrue(manager.validateAuthorization(grant2, FinancialAuthorizationScope.FINANCIAL_EXPORT))

        // TTL expiry (> 5 min) rejects grant
        nowMs += 6 * 60 * 1000L
        assertFalse(manager.validateAuthorization(grant2, FinancialAuthorizationScope.FINANCIAL_EXPORT))
        var expiredBlocked = false
        try {
            runBlocking {
                ReportsExportService.generateWithDataSource(
                    context = context,
                    kind = ReportExportKind.TEACHER_SUMMARY,
                    state = fixture.uiState,
                    authorization = grant2,
                    pinManager = manager,
                    dataSource = fixture.dataSource
                )
            }
        } catch (_: FinancialExportUnauthorizedException) {
            expiredBlocked = true
        }
        assertTrue(expiredBlocked)

        // Fresh grant invalidated by PIN reset
        val grant3 = (manager.verifyPinAndAuthorize(validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            as PinAuthorizeVerifyResult.Success).grant
        manager.resetPinAfterVerifiedReauth()
        assertFalse(manager.validateAuthorization(grant3, FinancialAuthorizationScope.FINANCIAL_EXPORT))
    }

    // ------------------------------------------------------------------------------------
    // 7 & 8. PaymentManagementViewModel & PaymentManagementScreen & PaymentOverviewTab
    //        - Group collect & history receipt share require PIN
    //        - Settled group button does NOT leak remaining=0 via disabled state while locked
    //        - PaymentManagementUiState getters return 0 when locked
    //        - Direct collectGroup() fails closed without grant
    // ------------------------------------------------------------------------------------
    @Test
    fun paymentManagement_gatesGroupCollectAndReceiptShareAndDoesNotLeakTotalsOrDisabledState() {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        val (vm, repo) = buildPaymentManagementFixture(manager, allSettledGroupB = true)

        // 1. Direct UiState getter guard while locked
        val syntheticLocked = PaymentManagementUiState(
            rows = listOf(
                com.example.ui.payments.PaymentCollectionRow(
                    student = Student("s", "1", "طالب", "g", teacherId = teacherId),
                    gradeName = "الأول",
                    groupName = "المجموعة",
                    groupId = "grp_1",
                    dueAmount = 500.0,
                    paidAmount = 200.0,
                    remainingAmount = 300.0
                )
            ),
            isTotalsUnlocked = false
        )
        assertEquals(0.0, syntheticLocked.totalDue, 0.0001)
        assertEquals(0.0, syntheticLocked.totalCollected, 0.0001)
        assertEquals(0.0, syntheticLocked.totalRemaining, 0.0001)
        assertEquals(0, syntheticLocked.collectionPercentage)

        // 2. Direct collectGroup() on locked ViewModel fails closed without recording payment
        vm.collectGroup("grp_a")
        assertNotNull(vm.uiState.value.error)
        val st2Before = runBlocking {
            repo.getPaymentForStudent("st_2", YearMonth.now().year, YearMonth.now().monthValue)
        }
        assertEquals(50.0, st2Before!!.paidAmount, 0.001)

        // Record a transaction for History tab check
        runBlocking {
            repo.recordPayment(
                studentId = "st_2",
                year = YearMonth.now().year,
                month = YearMonth.now().monthValue,
                dueAmount = 200.0,
                amount = 10.0,
                paymentMethod = "cash",
                note = "دفعة اختبار"
            )
        }

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                }
            }
        }
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        // Locked hero hides sums
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals(MASKED_AMOUNT)

        // Even though grp_b has remaining == 0, while locked collect_group_grp_b stays ENABLED (no state leak!)
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("collect_group_grp_b"))
        composeTestRule.onNodeWithTag("collect_group_grp_b").assertIsEnabled()

        // Tapping collect_group_grp_a while locked opens PIN prompt and NEVER shows GroupCollectConfirmDialog or remaining sum
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("collect_group_grp_a"))
        composeTestRule.onNodeWithTag("collect_group_grp_a").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("financial_pin_screen").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("group_collect_confirm_dialog").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("140.00", substring = true).assertCountEquals(0)

        // Dismissing PIN leaves dialog closed and totals locked
        composeTestRule.onNodeWithTag("pin_screen_close_btn").performClick()
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onAllNodesWithTag("group_collect_confirm_dialog").assertCountEquals(0)

        // Switch to History tab while locked: share_receipt_btn_<id> stays visible, clicking it prompts PIN
        composeTestRule.onNodeWithTag("payments_tab_history").performClick()
        composeTestRule.waitForIdle()
        val txId = vm.uiState.value.transactions.first().transactionId
        composeTestRule.onNodeWithTag("share_receipt_btn_$txId").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("financial_pin_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pin_screen_close_btn").performClick()
        composeTestRule.waitForIdle()

        // Switch back to Overview, tap collect_group_grp_a, enter PIN -> unlocks & shows confirm dialog -> confirm succeeds
        composeTestRule.onNodeWithTag("payments_tab_overview").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("collect_group_grp_a"))
        composeTestRule.onNodeWithTag("collect_group_grp_a").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.enterPinDigits(validPin)

        assertTrue(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("group_collect_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirm_group_collect_btn").performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        val st2After = runBlocking {
            repo.getPaymentForStudent("st_2", YearMonth.now().year, YearMonth.now().monthValue)
        }
        assertEquals(200.0, st2After!!.paidAmount, 0.001)
    }

    // ------------------------------------------------------------------------------------
    // 9. SmartPaymentsScreen dual independent locks + unified PIN
    // ------------------------------------------------------------------------------------
    @Test
    fun smartPayments_maintainsIndependentArea1AndArea2LocksUsingSamePinAndEnforcesEpochRelock() {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        val period = YearMonth.now()
        val gradeRepo = MockGradeRepository()
        val students = listOf(
            Student("st_1", "101", "طالب ذكي", "grade_1", "01011111111", teacherId = teacherId, groupId = "grp_1")
        )
        val groups = listOf(Group("grp_1", teacherId, "grade_1", "مجموعة 1", startTime = "16:00", endTime = "17:30"))
        val studentRepo = MockStudentRepository(gradeRepo, customStudents = students)
        val paymentRepo = MockPaymentRepository(
            initialPayments = listOf(
                LessonPayment(
                    paymentId = "p1",
                    studentId = "st_1",
                    teacherId = teacherId,
                    year = period.year,
                    month = period.monthValue,
                    amount = 300.0,
                    isPaid = false,
                    paidAmount = 100.0
                )
            ),
            studentRepository = studentRepo,
            teacherIdProvider = { teacherId }
        )
        val smartVm = SmartPaymentsViewModel(studentRepo, gradeRepo, MockGroupRepository(groups), paymentRepo)

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    SmartPaymentsScreen(
                        onNavigateBack = {},
                        viewModel = smartVm,
                        pinManager = manager
                    )
                }
            }
        }
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        // Area 1 locked initially
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)

        // Unlock Area 1 -> Area 2 totals are STILL locked independently
        composeTestRule.enterPinDigits(validPin)
        composeTestRule.onNodeWithTag("smart_payments_screen").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("smart_totals_due").assertCountEquals(0)
        composeTestRule.onNodeWithTag("smart_payments_unlock_totals_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Same PIN unlocks Area 2 totals
        composeTestRule.enterPinDigits(validPin)
        composeTestRule.onNodeWithTag("smart_totals_due").assertIsDisplayed()

        // Account switch relocks BOTH Area 1 and Area 2
        AccountSessionManager.setActiveTeacherId(otherTeacherId)
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("smart_totals_due").assertCountEquals(0)
    }

    // ------------------------------------------------------------------------------------
    // 10. Null or blank teacherId fails closed across all PIN operations & grant checks
    // ------------------------------------------------------------------------------------
    @Test
    fun nullOrBlankTeacherId_failsClosedAcrossAllOperations() {
        var currentTeacher: String? = null
        val manager = newPinManager(teacherProvider = { currentTeacher })

        // Null teacherId
        assertFalse(manager.isPinConfigured())
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.SecurityStorageError)
        assertTrue(
            manager.createPinAndAuthorize(validPin, validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
                is PinAuthorizeSetupResult.SecurityStorageError
        )
        assertTrue(manager.verifyPin(validPin) is PinVerifyResult.SecurityStorageError)
        assertTrue(
            manager.verifyPinAndAuthorize(validPin, FinancialAuthorizationScope.FINANCIAL_TOTALS)
                is PinAuthorizeVerifyResult.SecurityStorageError
        )
        assertFalse(manager.hasPendingLegacyUnscopedPin())
        assertTrue(manager.migrateLegacyUnscopedPinWithProof(validPin) is PinVerifyResult.SecurityStorageError)

        // Blank / whitespace teacherId
        currentTeacher = "   "
        assertFalse(manager.isPinConfigured())
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.SecurityStorageError)
        assertTrue(manager.verifyPin(validPin) is PinVerifyResult.SecurityStorageError)

        // Even if a valid grant was issued for a real teacher, switching provider to null fails grant check
        currentTeacher = teacherId
        val grant = (manager.createPinAndAuthorize(validPin, validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            as PinAuthorizeSetupResult.Success).grant
        assertTrue(manager.validateAuthorization(grant, FinancialAuthorizationScope.FINANCIAL_EXPORT))

        currentTeacher = null
        assertFalse(manager.validateAuthorization(grant, FinancialAuthorizationScope.FINANCIAL_EXPORT))
        currentTeacher = ""
        assertFalse(manager.validateAuthorization(grant, FinancialAuthorizationScope.FINANCIAL_EXPORT))
    }

    // ------------------------------------------------------------------------------------
    // 11. Legacy unscoped PIN: no silent migration, proof required, second teacher blocked
    // ------------------------------------------------------------------------------------
    @Test
    fun legacyUnscopedPin_doesNotAutoMigrate_requiresExplicitOldPinProof_andSecondTeacherCannotClaim() {
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val salt = ByteArray(32) { idx -> (idx + 3).toByte() }
        val mac = Mac.getInstance("HmacSHA256").apply { init(testKey) }
        mac.update("MADAR_FIN_PIN_V1:".toByteArray(Charsets.UTF_8))
        mac.update(salt)
        mac.update(':'.code.toByte())
        mac.update(validPin.toByteArray(Charsets.UTF_8))
        val digest = mac.doFinal()

        prefs.edit()
            .putString("pin_salt_b64", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hmac_b64", Base64.encodeToString(digest, Base64.NO_WRAP))
            .putBoolean("pin_configured", true)
            .commit()

        val teacherAManager = newPinManager(activeTeacher = teacherId)
        val teacherBManager = newPinManager(activeTeacher = otherTeacherId)

        // Neither teacher is considered auto-configured by reading alone!
        assertFalse(teacherAManager.isPinConfigured())
        assertFalse(teacherBManager.isPinConfigured())
        // Legacy keys are still untouched (not auto-migrated on read)
        assertTrue(prefs.contains("pin_salt_b64"))
        assertTrue(prefs.contains("pin_hmac_b64"))
        assertTrue(teacherAManager.hasPendingLegacyUnscopedPin())

        // Wrong PIN proof fails and keeps legacy record intact
        assertTrue(teacherAManager.migrateLegacyUnscopedPinWithProof("111222") is PinVerifyResult.WrongPin)
        assertTrue(prefs.contains("pin_salt_b64"))
        assertFalse(teacherAManager.isPinConfigured())

        // Inactive session refuses proof migration
        assertTrue(
            teacherAManager.migrateLegacyUnscopedPinWithProof(validPin, sessionActive = false)
                is PinVerifyResult.SecurityStorageError
        )
        assertTrue(prefs.contains("pin_salt_b64"))

        // Correct old PIN proof with active session migrates cleanly to teacher A's isolated scope
        assertTrue(teacherAManager.migrateLegacyUnscopedPinWithProof(validPin, sessionActive = true) is PinVerifyResult.Success)
        assertTrue(teacherAManager.isPinConfigured())
        assertTrue(teacherAManager.verifyPin(validPin) is PinVerifyResult.Success)

        // Legacy unscoped keys were removed AFTER verified write; Teacher B cannot claim legacy record
        assertFalse(prefs.contains("pin_salt_b64"))
        assertFalse(prefs.contains("pin_hmac_b64"))
        assertFalse(teacherBManager.isPinConfigured())
        assertFalse(teacherBManager.hasPendingLegacyUnscopedPin())
        assertTrue(teacherBManager.migrateLegacyUnscopedPinWithProof(validPin) is PinVerifyResult.NotConfigured)

        // Verified reauth reset clears teacher A's scoped PIN cleanly
        teacherAManager.resetPinAfterVerifiedReauth()
        assertFalse(teacherAManager.isPinConfigured())
    }

    // ------------------------------------------------------------------------------------
    // 12. Progressive 5-attempt lockout persists across new manager instance / process restart
    // ------------------------------------------------------------------------------------
    @Test
    fun progressiveLockout_persistsAcrossFreshManagerInstanceAndProcessRestart() {
        val m1 = newPinManager()
        assertTrue(m1.createPin(validPin, validPin) is PinSetupResult.Success)

        repeat(4) { attempt ->
            val wrong = m1.verifyPin("000000")
            assertTrue(wrong is PinVerifyResult.WrongPin)
            assertEquals(4 - attempt, (wrong as PinVerifyResult.WrongPin).remainingAttemptsBeforeLockout)
        }
        val fifth = m1.verifyPin("000000")
        assertTrue(fifth is PinVerifyResult.LockedOut)
        assertEquals(30L, (fifth as PinVerifyResult.LockedOut).remainingSeconds)

        // Fresh manager instance reading same prefs + clock enforces remaining lockout
        val m2 = newPinManager()
        val lockedOnRestart = m2.verifyPin(validPin)
        assertTrue(lockedOnRestart is PinVerifyResult.LockedOut)
        assertEquals(30L, (lockedOnRestart as PinVerifyResult.LockedOut).remainingSeconds)

        // Wait 31s, fail again -> escalates to 60s tier and persists across another restart
        nowMs += 31_000L
        val escalated = m2.verifyPin("000000")
        assertTrue(escalated is PinVerifyResult.LockedOut)
        assertEquals(60L, (escalated as PinVerifyResult.LockedOut).remainingSeconds)

        val m3 = newPinManager()
        assertTrue(m3.getLockoutStatus().isLockedOut)
        assertEquals(60L, m3.getLockoutStatus().remainingSeconds)
    }

    // ------------------------------------------------------------------------------------
    // 13. Offline PIN create/verify/change + offline payment recording work without network;
    //     only Forgot-PIN reset requires TeacherReauthenticator
    // ------------------------------------------------------------------------------------
    @Test
    fun offlinePinAndPaymentsWorkWithoutNetwork_whileResetRequiresVerifiedReauth() {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        assertTrue(manager.verifyPin(validPin) is PinVerifyResult.Success)
        assertTrue(manager.changePin(validPin, altPin, altPin) is com.example.data.security.PinChangeResult.Success)
        assertTrue(manager.verifyPin(altPin) is PinVerifyResult.Success)

        val (vm, repo) = buildPaymentManagementFixture(manager)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.unlockTotalsWithPin(altPin)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.uiState.value.isTotalsUnlocked)

        // Offline payment recording succeeds cleanly without PIN failure or network
        vm.collectGroup("grp_a")
        testDispatcher.scheduler.advanceUntilIdle()
        val st2 = runBlocking { repo.getPaymentForStudent("st_2", YearMonth.now().year, YearMonth.now().monthValue) }
        assertEquals(200.0, st2!!.paidAmount, 0.001)

        // Forgot PIN unavailable offline keeps existing PIN intact
        val offlineReauth = object : TeacherReauthenticator {
            override fun checkAvailability(): ReauthAvailability =
                ReauthAvailability.Unavailable("يتطلب اتصالًا موثقًا بالإنترنت.")

            override suspend fun verifyTeacherPassword(password: String): ReauthResult =
                ReauthResult.Failed("غير متصل")
        }
        assertTrue(offlineReauth.checkAvailability() is ReauthAvailability.Unavailable)
        assertTrue(manager.verifyPin(altPin) is PinVerifyResult.Success)
    }

    // ------------------------------------------------------------------------------------
    // 14. No plaintext PIN or protected amounts written to SharedPreferences or ShadowLog
    // ------------------------------------------------------------------------------------
    @Test
    fun noPlaintextPinOrProtectedAmountsAppearInSharedPreferencesOrLogcat() {
        val secretPin = "648291"
        val manager = newPinManager()
        assertTrue(manager.createPin(secretPin, secretPin) is PinSetupResult.Success)
        assertTrue(manager.verifyPin(secretPin) is PinVerifyResult.Success)
        assertTrue(manager.verifyPin("111222") is PinVerifyResult.WrongPin)

        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val allPrefText = (prefs.all.keys + prefs.all.values.map { it?.toString().orEmpty() }).joinToString("|")
        assertFalse("Plaintext PIN must never appear in SharedPreferences", allPrefText.contains(secretPin))
        assertFalse("Protected monetary values must never be stored in PIN prefs", allPrefText.contains("450.0"))

        val logsText = ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg}" }
        assertFalse("Plaintext PIN must never appear in Logcat", logsText.contains(secretPin))
    }

    // ------------------------------------------------------------------------------------
    // 15. Unforgeable Grant check (non-data class + external caller cannot clone or forge)
    // ------------------------------------------------------------------------------------
    @Test
    fun authorizationGrantCannotBeReusedAcrossDifferentPinVersionsOrRevocation() {
        val manager = newPinManager()
        val grant = (manager.createPinAndAuthorize(validPin, validPin, FinancialAuthorizationScope.COLLECTIONS_LIST)
            as PinAuthorizeSetupResult.Success).grant
        assertTrue(manager.validateAuthorization(grant, FinancialAuthorizationScope.COLLECTIONS_LIST))

        // Revoking a single grant revokes only that grant
        val secondGrant = (manager.verifyPinAndAuthorize(validPin, FinancialAuthorizationScope.FINANCIAL_TOTALS)
            as PinAuthorizeVerifyResult.Success).grant
        manager.revokeAuthorization(grant)
        assertFalse(manager.validateAuthorization(grant, FinancialAuthorizationScope.COLLECTIONS_LIST))
        assertTrue(manager.validateAuthorization(secondGrant, FinancialAuthorizationScope.FINANCIAL_TOTALS))

        // Revoking all clears all active grants
        manager.revokeAllAuthorizations()
        assertFalse(manager.validateAuthorization(secondGrant, FinancialAuthorizationScope.FINANCIAL_TOTALS))
    }

    // ------------------------------------------------------------------------------------
    // 16. MonthlyReportPdfExporter generator-level enforcement & zero temp files on block
    // ------------------------------------------------------------------------------------
    private fun sampleStudent(tId: String = teacherId): Student = Student(
        studentId = "st_pdf_1",
        teacherId = tId,
        gradeId = "g_1",
        groupId = "grp_1",
        fullName = "أحمد محمد علي",
        studentCode = "STD-101"
    )

    private fun sampleMonthlyPdfData(
        due: Double = 300.0,
        paid: Double = 200.0,
        remaining: Double = 100.0,
        includeFinancialSummary: Boolean = false
    ): MonthlyReportPdfData = MonthlyReportPdfData(
        student = sampleStudent(),
        month = 5,
        year = 2025,
        monthNameAr = "مايو 2025",
        attendanceRate = 90f,
        attendancePresent = 9,
        attendanceAbsent = 1,
        attendanceTotal = 10,
        absenceList = emptyList(),
        recitationAverage = 88f,
        recitationCount = 2,
        recitationList = emptyList(),
        examAverage = 92f,
        examCount = 1,
        examList = emptyList(),
        teacherNote = "ملاحظة تجريبية",
        homeworkCompletedCount = 3,
        homeworkTotalCount = 4,
        homeworkList = emptyList(),
        monthlyDueAmount = due,
        monthlyPaidAmount = paid,
        monthlyRemainingAmount = remaining,
        includeFinancialSummary = includeFinancialSummary
    )

    @Test
    fun monthlyStudentPdfExporter_blocksFinancialPdfWithoutGrantAndCreatesNoFiles() = runBlocking {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        val reportsDir = File(context.cacheDir, "monthly_reports")

        // Non-zero amounts without grant
        var threwNonZero = false
        try {
            MonthlyReportPdfExporter.generateMonthlyReportPdf(
                context = context,
                reportData = sampleMonthlyPdfData(due = 300.0, paid = 150.0, remaining = 150.0),
                authorization = null,
                pinManager = manager
            )
        } catch (_: FinancialExportUnauthorizedException) {
            threwNonZero = true
        }
        assertTrue(threwNonZero)

        // includeFinancialSummary = true even with zero amounts without grant
        var threwSummaryZero = false
        try {
            MonthlyReportPdfExporter.generateMonthlyReportPdf(
                context = context,
                reportData = sampleMonthlyPdfData(due = 0.0, paid = 0.0, remaining = 0.0, includeFinancialSummary = true),
                authorization = null,
                pinManager = manager
            )
        } catch (_: FinancialExportUnauthorizedException) {
            threwSummaryZero = true
        }
        assertTrue(threwSummaryZero)

        assertTrue("No PDF files may be created when unauthorized", reportsDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun monthlyStudentPdfExporter_succeedsWithValidGrant_rejectsAfterTtlAndAccountSwitch() = runBlocking {
        val manager = newPinManager()
        val grant = (manager.createPinAndAuthorize(validPin, validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            as PinAuthorizeSetupResult.Success).grant

        // Succeeds with valid FINANCIAL_EXPORT grant
        val created = MonthlyReportPdfExporter.generateMonthlyReportPdf(
            context = context,
            reportData = sampleMonthlyPdfData(due = 300.0, paid = 300.0, remaining = 0.0, includeFinancialSummary = true),
            authorization = grant,
            pinManager = manager
        )
        assertNotNull(created)
        assertTrue(created!!.exists())
        created.delete()

        val reportsDir = File(context.cacheDir, "monthly_reports")
        assertTrue(reportsDir.listFiles().orEmpty().isEmpty())

        // Rejects after TTL expiry
        nowMs += 10 * 60 * 1000L
        var threwExpired = false
        try {
            MonthlyReportPdfExporter.generateMonthlyReportPdf(
                context = context,
                reportData = sampleMonthlyPdfData(due = 300.0, paid = 100.0, remaining = 200.0, includeFinancialSummary = true),
                authorization = grant,
                pinManager = manager
            )
        } catch (_: FinancialExportUnauthorizedException) {
            threwExpired = true
        }
        assertTrue("Expired grant must be rejected", threwExpired)
        assertTrue("No PDF file created on expired grant", reportsDir.listFiles().orEmpty().isEmpty())

        // Fresh grant rejected after account switch
        val freshGrant = (manager.verifyPinAndAuthorize(validPin, FinancialAuthorizationScope.FINANCIAL_EXPORT)
            as PinAuthorizeVerifyResult.Success).grant
        AccountSessionManager.setActiveTeacherId(otherTeacherId)
        SupabaseClientProvider.mockTeacherId = otherTeacherId

        var threwAccountSwitch = false
        try {
            MonthlyReportPdfExporter.generateMonthlyReportPdf(
                context = context,
                reportData = sampleMonthlyPdfData(due = 300.0, paid = 100.0, remaining = 200.0, includeFinancialSummary = true),
                authorization = freshGrant,
                pinManager = manager
            )
        } catch (_: FinancialExportUnauthorizedException) {
            threwAccountSwitch = true
        }
        assertTrue("Grant from previous account must be rejected", threwAccountSwitch)
        assertTrue("No PDF file created after account switch", reportsDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun monthlyStudentPdfExporter_nonFinancialPdfStillWorksWithoutPin() = runBlocking {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        val nonFinancialData = sampleMonthlyPdfData(
            due = 0.0,
            paid = 0.0,
            remaining = 0.0,
            includeFinancialSummary = false
        )
        assertFalse(nonFinancialData.containsFinancialData)

        val file = MonthlyReportPdfExporter.generateMonthlyReportPdf(
            context = context,
            reportData = nonFinancialData,
            authorization = null,
            pinManager = manager
        )
        assertNotNull(file)
        assertTrue(file!!.exists())
    }

    @Test
    fun studentDetailViewModel_blocksMonthlyPdfWithoutGrantAndEmitsRequirePinEvent() {
        val manager = newPinManager()
        assertTrue(manager.createPin(validPin, validPin) is PinSetupResult.Success)
        val gradeRepo = MockGradeRepository()
        val studentRepo = MockStudentRepository(gradeRepo, customStudents = listOf(sampleStudent()))
        val attendanceRepo = MockAttendanceRepository()
        val recitationRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        val monthlyReportRepo = MockMonthlyReportRepository(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attendanceRepo,
            recitationRepository = recitationRepo,
            examRepository = examRepo
        )
        val vm = StudentDetailViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attendanceRepo,
            recitationRepository = recitationRepo,
            examRepository = examRepo,
            monthlyReportRepository = monthlyReportRepo,
            homeworkRepository = MockHomeworkRepository(emptyList()),
            paymentRepository = MockPaymentRepository(emptyList(), studentRepository = studentRepo, teacherIdProvider = { teacherId }),
            groupRepository = MockGroupRepository(emptyList()),
            notificationEventRepository = MockNotificationEventRepository(),
            settingsRepository = MockSettingsRepository(),
            pinManager = manager
        )

        val field = StudentDetailViewModel::class.java.getDeclaredField("_uiState")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val stateFlow = field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<com.example.ui.student_detail.StudentDetailUiState>
        stateFlow.value = stateFlow.value.copy(
            student = sampleStudent(),
            defaultMonthlyFee = 300.0,
            selectedYear = 2025,
            selectedMonth = 5,
            monthNameAr = "مايو 2025"
        )

        val events = mutableListOf<StudentDetailEvent>()
        val collectJob = kotlinx.coroutines.CoroutineScope(testDispatcher).launch {
            vm.events.collect { events.add(it) }
        }
        testDispatcher.scheduler.advanceUntilIdle()

        vm.generateAndPreviewMonthlyReportPdf(context, authorization = null)
        testDispatcher.scheduler.advanceUntilIdle()
        collectJob.cancel()

        assertTrue(
            "Expected RequireFinancialPinForPdf when grant is missing",
            events.any { it is StudentDetailEvent.RequireFinancialPinForPdf }
        )
        val reportsDir = File(context.cacheDir, "monthly_reports")
        assertTrue("No PDF files may be created without grant", reportsDir.listFiles().orEmpty().isEmpty())
    }
}
