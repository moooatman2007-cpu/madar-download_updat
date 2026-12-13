package com.example.ui.payments

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.EducationalStages
import com.example.core.model.Group
import com.example.core.model.LessonPayment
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
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinChangeResult
import com.example.data.security.PinSetupResult
import com.example.data.security.PinVerifyResult
import com.example.data.security.ReauthAvailability
import com.example.data.security.ReauthResult
import com.example.data.security.TeacherReauthenticator
import com.example.ui.reports.ReportsScreen
import com.example.ui.reports.ReportsViewModel
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.text.NumberFormat
import java.time.YearMonth
import java.util.Locale
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36])
class FinancialPrivacyUnifiedPinAndPersistenceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var prefsName: String
    private var nowMs: Long = 1_750_000_000_000L

    private val testKey: SecretKey = SecretKeySpec(
        ByteArray(32) { index -> (index * 13 + 5).toByte() },
        "HmacSHA256"
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        prefsName = "unified_pin_test_${UUID.randomUUID()}"
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        AccountSessionManager.setActiveTeacherId("teacher_alpha")
        SupabaseClientProvider.mockTeacherId = "teacher_alpha"
        ShadowLog.clear()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        AccountSessionManager.setActiveTeacherId(null)
        SupabaseClientProvider.mockTeacherId = null
        Dispatchers.resetMain()
    }

    private fun newPinManager(
        customClock: () -> Long = { nowMs },
        keyOverride: SecretKey = testKey
    ): FinancialPrivacyPinManager {
        return FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider { keyOverride },
            clock = customClock
        )
    }

    private fun ComposeContentTestRule.enterPinDigits(pin: String) {
        pin.forEach { ch ->
            onNodeWithTag("pin_key_$ch").performClick()
        }
        waitForIdle()
    }

    private data class OfflineSchoolFixture(
        val teacher: Teacher,
        val gradeRepo: MockGradeRepository,
        val groupRepo: MockGroupRepository,
        val studentRepo: MockStudentRepository,
        val paymentRepo: MockPaymentRepository,
        val teacherRepo: MockTeacherRepository
    )

    private fun buildOfflineFixture(teacherId: String = "teacher_alpha"): OfflineSchoolFixture {
        val period = YearMonth.now()
        val teacher = Teacher(
            id = teacherId,
            fullName = "أستاذ عبد الله",
            educationalStage = EducationalStages.PREPARATORY,
            accountStatus = "active"
        )
        val gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        val students = listOf(
            Student(
                studentId = "st_1",
                studentCode = "101",
                fullName = "أحمد منصور",
                gradeId = "grade_1",
                parentPhone = "01011111111",
                teacherId = teacherId,
                groupId = "grp_1"
            ),
            Student(
                studentId = "st_2",
                studentCode = "102",
                fullName = "سارة خالد",
                gradeId = "grade_1",
                parentPhone = "01022222222",
                teacherId = teacherId,
                groupId = "grp_1"
            )
        )
        val groups = listOf(
            Group(
                id = "grp_1",
                teacherId = teacherId,
                gradeId = "grade_1",
                name = "مجموعة التميز",
                active = true,
                startTime = "16:00",
                endTime = "17:30"
            )
        )
        val payments = listOf(
            LessonPayment(
                paymentId = "pay_1",
                studentId = "st_1",
                teacherId = teacherId,
                year = period.year,
                month = period.monthValue,
                amount = 300.0,
                paidAmount = 300.0,
                isPaid = true
            ),
            LessonPayment(
                paymentId = "pay_2",
                studentId = "st_2",
                teacherId = teacherId,
                year = period.year,
                month = period.monthValue,
                amount = 200.0,
                paidAmount = 40.0,
                isPaid = false
            )
        )
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students)
        val paymentRepo = MockPaymentRepository(
            initialPayments = payments,
            studentRepository = studentRepo,
            teacherIdProvider = { teacherId }
        )
        return OfflineSchoolFixture(
            teacher = teacher,
            gradeRepo = gradeRepo,
            groupRepo = MockGroupRepository(initialGroups = groups),
            studentRepo = studentRepo,
            paymentRepo = paymentRepo,
            teacherRepo = MockTeacherRepository(teacher)
        )
    }

    private fun buildSmartPaymentsViewModel(fixture: OfflineSchoolFixture): SmartPaymentsViewModel {
        return SmartPaymentsViewModel(
            studentRepository = fixture.studentRepo,
            gradeRepository = fixture.gradeRepo,
            groupRepository = fixture.groupRepo,
            paymentRepository = fixture.paymentRepo
        )
    }

    private fun buildReportsViewModel(
        fixture: OfflineSchoolFixture,
        pinManager: FinancialPrivacyPinManager
    ): ReportsViewModel {
        val attendanceRepo = MockAttendanceRepository()
        val recitationRepo = MockRecitationRepository()
        val examRepo = MockExamRepository()
        return ReportsViewModel(
            studentRepository = fixture.studentRepo,
            gradeRepository = fixture.gradeRepo,
            attendanceRepository = attendanceRepo,
            recitationRepository = recitationRepo,
            examRepository = examRepo,
            homeworkRepository = MockHomeworkRepository(),
            groupRepository = fixture.groupRepo,
            teacherRepository = fixture.teacherRepo,
            notificationEventRepository = com.example.data.repository.MockNotificationEventRepository(),
            ioDispatcher = testDispatcher,
            monthlyReportRepository = MockMonthlyReportRepository(
                studentRepository = fixture.studentRepo,
                gradeRepository = fixture.gradeRepo,
                attendanceRepository = attendanceRepo,
                recitationRepository = recitationRepo,
                examRepository = examRepo
            ),
            paymentRepository = fixture.paymentRepo,
            pinManager = pinManager
        )
    }

    @Test
    fun scenario1_2_3_4_and_12_createSavePersistAcrossReopenAndProcessRecreation_neverLeaksBeforeUnlock() {
        val fixture = buildOfflineFixture()
        val firstManager = newPinManager()
        var sessionEpoch by mutableIntStateOf(1)
        var showScreen by mutableStateOf(true)
        var backPressCount = 0

        composeTestRule.setContent {
            StudentManagerTheme {
                if (showScreen) {
                    // Keyed to recreate SmartPaymentsViewModel/UI state cleanly across simulated app restarts
                    val key = sessionEpoch
                    val vm = androidx.compose.runtime.remember(key) { buildSmartPaymentsViewModel(fixture) }
                    val mgr = androidx.compose.runtime.remember(key) { newPinManager() }
                    SmartPaymentsScreen(
                        onNavigateBack = { backPressCount++ },
                        viewModel = vm,
                        pinManager = mgr
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initially unconfigured: must prompt CREATE, NOT reveal collections list or totals
        assertFalse(firstManager.isPinConfigured())
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إنشاء رمز الخصوصية")
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("smart_totals_due").assertCountEquals(0)

        // Scenario 1: create & confirm 6-digit PIN
        composeTestRule.enterPinDigits("482917")
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("تأكيد رمز الخصوصية")
        composeTestRule.enterPinDigits("482917")

        // Saved successfully, confirmation displayed, Area 1 unlocked, Area 2 STILL masked & protected!
        assertTrue(firstManager.isPinConfigured())
        composeTestRule.onNodeWithText("تم حفظ رمز الخصوصية بنجاح.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("smart_payments_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("smart_totals_due", useUnmergedTree = true).assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("smart_totals_paid", useUnmergedTree = true).assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("smart_totals_remaining", useUnmergedTree = true).assertTextEquals(MASKED_AMOUNT)

        // Scenario 2 & 3: simulate closing app / process death & creating brand new PIN manager + screen instance
        composeTestRule.runOnUiThread { showScreen = false }
        composeTestRule.waitForIdle()

        val restartedManager = newPinManager()
        assertTrue("PIN must survive manager recreation / process restart", restartedManager.isPinConfigured())
        assertTrue(restartedManager.verifyPin("482917") is PinVerifyResult.Success)

        composeTestRule.runOnUiThread {
            sessionEpoch = 2
            showScreen = true
        }
        composeTestRule.waitForIdle()

        // Must prompt UNLOCK, NEVER CREATE, and keep collections & totals hidden
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("smart_totals_due").assertCountEquals(0)

        // Scenario 4 & 12: Dismissing Area 1 gate navigates back safely without revealing anything; correct PIN unlocks Area 1
        composeTestRule.onNodeWithTag("pin_screen_close_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, backPressCount)

        composeTestRule.enterPinDigits("482917")
        composeTestRule.onNodeWithTag("smart_payments_screen").assertIsDisplayed()

        // Verify neither plaintext PIN nor any protected total amount leaked to Logcat or prefs
        val prefsMap = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).all
        assertFalse(prefsMap.values.any { it.toString().contains("482917") })
        val logs = ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg}" }
        assertFalse("Plaintext PIN must never be logged", logs.contains("482917"))
    }

    @Test
    fun scenario5_6_7_and_8_independentLocksWithSingleUnifiedPin_betweenCollectionsListAndTotalCollections() {
        val fixture = buildOfflineFixture()
        val pinManager = newPinManager()
        assertTrue(pinManager.createPin("739152", "739152") is PinSetupResult.Success)

        val smartVm = buildSmartPaymentsViewModel(fixture)
        val reportsVm = buildReportsViewModel(fixture, pinManager)
        var backClicks = 0

        val dueFormatted = NumberFormat.getNumberInstance(Locale("ar", "EG")).format(500.0)
        val paidFormatted = NumberFormat.getNumberInstance(Locale("ar", "EG")).format(340.0)
        val remFormatted = NumberFormat.getNumberInstance(Locale("ar", "EG")).format(160.0)

        var activeRoute by mutableStateOf("smart")
        composeTestRule.setContent {
            StudentManagerTheme {
                when (activeRoute) {
                    "smart" -> SmartPaymentsScreen(
                        onNavigateBack = { backClicks++ },
                        viewModel = smartVm,
                        pinManager = pinManager
                    )
                    "reports" -> ReportsScreen(
                        onNavigateToStudentDetail = {},
                        viewModel = reportsVm
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Area 1 gate blocks SmartPaymentsScreen initially
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)

        // Scenario 5: wrong PIN fails & shows error without leaking amounts; 4 fails keep working until 5th locks out
        composeTestRule.enterPinDigits("111222")
        composeTestRule.onNodeWithTag("totals_pin_error").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)

        // Scenario 8a: Unlocking Area 1 (collections list) MUST leave Area 2 (Total Collections) LOCKED & MASKED
        composeTestRule.enterPinDigits("739152")
        composeTestRule.onNodeWithTag("smart_payments_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("smart_payments_totals_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("smart_totals_due", useUnmergedTree = true).assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("smart_totals_paid", useUnmergedTree = true).assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("smart_totals_remaining", useUnmergedTree = true).assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onAllNodesWithText(dueFormatted, substring = true).assertCountEquals(0)

        // Tapping Area 2 unlock opens the SAME PIN prompt for Total Collections; dismissing returns to Area 1 still masked
        composeTestRule.onNodeWithTag("smart_payments_unlock_totals_btn", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")
        composeTestRule.onNodeWithText("أدخل رمز الخصوصية المكون من 6 أرقام لفتح المجموع الكلي للتحصيلات.").assertIsDisplayed()

        composeTestRule.onNodeWithTag("pin_screen_close_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Dismissing Area 2 prompt must NOT exit screen", 0, backClicks)
        composeTestRule.onNodeWithTag("smart_totals_due", useUnmergedTree = true).assertTextEquals(MASKED_AMOUNT)

        // Unlock Area 2 using the SAME PIN -> reveals computed totals
        composeTestRule.onNodeWithTag("smart_payments_unlock_totals_btn", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.enterPinDigits("739152")
        composeTestRule.onNodeWithTag("smart_totals_due").assert(hasText(dueFormatted, substring = true))
        composeTestRule.onNodeWithTag("smart_totals_paid").assert(hasText(paidFormatted, substring = true))
        composeTestRule.onNodeWithTag("smart_totals_remaining").assert(hasText(remFormatted, substring = true))

        // Scenario 8b: Switch to ReportsScreen -> Finance totals are STILL locked independently until verified here too
        composeTestRule.runOnUiThread { activeRoute = "reports" }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("reports_tab_finance").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("finance_privacy_locked_card").assertIsDisplayed()
        assertFalse(reportsVm.uiState.value.financialPrivacy.isUnlocked)

        // Unlock Finance in Reports using the SAME unified PIN
        composeTestRule.onNodeWithTag("finance_unlock_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.enterPinDigits("739152")
        assertTrue(reportsVm.uiState.value.financialPrivacy.isUnlocked)
        composeTestRule.onNodeWithTag("finance_summary_card").assertIsDisplayed()

        // Navigate back to fresh SmartPaymentsScreen while Reports was unlocked:
        // Unlocking Area 2 in Reports MUST NOT bypass Area 1 entry lock on SmartPaymentsScreen!
        composeTestRule.runOnUiThread { activeRoute = "smart" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)
    }

    @Test
    fun scenario5_lockoutAfterFiveWrongAttempts_persistsAcrossManagerRestartAndBlocksUntilTimeout() {
        val manager = newPinManager()
        assertTrue(manager.createPin("628491", "628491") is PinSetupResult.Success)

        var activePinScreen = true
        var pinError by mutableStateOf<String?>(null)
        var lockoutSeconds by mutableStateOf(0L)

        composeTestRule.setContent {
            StudentManagerTheme {
                if (activePinScreen) {
                    FinancialPrivacyPinScreen(
                        mode = PinScreenMode.UNLOCK,
                        pinError = pinError,
                        lockoutRemainingSeconds = lockoutSeconds,
                        onRefreshLockout = { lockoutSeconds = manager.getLockoutStatus().remainingSeconds },
                        onClearError = { pinError = null },
                        onDismiss = { activePinScreen = false },
                        onCreatePin = { _, _ -> false },
                        onUnlock = { candidate ->
                            when (val res = manager.verifyPin(candidate)) {
                                PinVerifyResult.Success -> {
                                    pinError = null
                                    lockoutSeconds = 0L
                                    true
                                }
                                is PinVerifyResult.WrongPin -> {
                                    pinError = "خطأ (${res.remainingAttemptsBeforeLockout})"
                                    false
                                }
                                is PinVerifyResult.LockedOut -> {
                                    lockoutSeconds = res.remainingSeconds
                                    pinError = "مقفل ${res.remainingSeconds}"
                                    false
                                }
                                else -> false
                            }
                        },
                        onVerifyCurrentPin = { false },
                        onChangePin = { _, _, _ -> false }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        repeat(4) {
            composeTestRule.enterPinDigits("999111")
            composeTestRule.onNodeWithTag("totals_pin_error").assertIsDisplayed()
        }
        // 5th failed attempt locks out
        composeTestRule.enterPinDigits("999111")
        assertTrue(lockoutSeconds >= 29L)
        composeTestRule.onNodeWithTag("pin_key_6").assertIsNotEnabled()

        // Recreate manager (simulated app restart): still locked out even with the correct PIN
        val restarted = newPinManager()
        assertTrue(restarted.verifyPin("628491") is PinVerifyResult.LockedOut)

        // After advancing past lockout, correct PIN unlocks cleanly
        nowMs += 35_000L
        assertTrue(restarted.verifyPin("628491") is PinVerifyResult.Success)
    }

    @Test
    fun scenario9_and_11_changingPinUpdatesUnifiedPinAcrossAllAreas_whileOffline() {
        val fixture = buildOfflineFixture()
        val pinManager = newPinManager()
        assertTrue(pinManager.createPin("482917", "482917") is PinSetupResult.Success)

        val smartVm = buildSmartPaymentsViewModel(fixture)
        val reportsVm = buildReportsViewModel(fixture, pinManager)

        var route by mutableStateOf("smart")
        composeTestRule.setContent {
            StudentManagerTheme {
                when (route) {
                    "smart" -> SmartPaymentsScreen(
                        onNavigateBack = {},
                        viewModel = smartVm,
                        pinManager = pinManager
                    )
                    "reports" -> ReportsScreen(
                        onNavigateToStudentDetail = {},
                        viewModel = reportsVm
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Unlock Area 1 with initial PIN
        composeTestRule.enterPinDigits("482917")
        composeTestRule.onNodeWithTag("smart_payments_screen").assertIsDisplayed()

        // Change PIN via top bar button -> current (482917) -> new (839204) -> confirm (839204)
        composeTestRule.onNodeWithTag("smart_payments_change_pin_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("تغيير رمز الخصوصية")
        composeTestRule.enterPinDigits("482917")
        composeTestRule.enterPinDigits("839204")
        composeTestRule.enterPinDigits("839204")

        composeTestRule.onNodeWithText("تم تغيير رمز الخصوصية بنجاح وتحديثه لجميع الأقسام المحمية.").assertIsDisplayed()

        // Old PIN must immediately fail and new PIN must unlock Area 2 (Total Collections)
        composeTestRule.onNodeWithTag("smart_payments_unlock_totals_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.enterPinDigits("482917")
        composeTestRule.onNodeWithTag("totals_pin_error").assertIsDisplayed()
        composeTestRule.enterPinDigits("839204")
        composeTestRule.onNodeWithTag("smart_totals_due").assert(hasText("ج.م", substring = true))

        // Same new PIN immediately applies to Reports Finance area offline
        composeTestRule.runOnUiThread { route = "reports" }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reports_tab_finance").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("finance_unlock_button").performClick()
        composeTestRule.waitForIdle()

        // Old PIN rejected, new PIN unlocks Reports Finance
        composeTestRule.enterPinDigits("482917")
        assertFalse(reportsVm.uiState.value.financialPrivacy.isUnlocked)
        composeTestRule.enterPinDigits("839204")
        assertTrue(reportsVm.uiState.value.financialPrivacy.isUnlocked)
    }

    @Test
    fun scenario10_teacherAccountIsolation_andLifecycleRelock_andReauthFailClosedOffline() {
        val manager = newPinManager()

        // 1. Teacher A sets PIN 482917
        AccountSessionManager.setActiveTeacherId("teacher_a_iso")
        assertTrue(manager.createPin("482917", "482917") is PinSetupResult.Success)
        assertTrue(manager.isPinConfigured())

        // 2. Switch to Teacher B -> Teacher A's PIN MUST NOT be visible or valid
        AccountSessionManager.setActiveTeacherId("teacher_b_iso")
        assertFalse("Teacher B must not inherit Teacher A PIN", manager.isPinConfigured())
        assertTrue(manager.verifyPin("482917") is PinVerifyResult.NotConfigured)

        // Teacher B creates distinct PIN 739152
        assertTrue(manager.createPin("739152", "739152") is PinSetupResult.Success)
        assertTrue(manager.verifyPin("739152") is PinVerifyResult.Success)
        assertTrue(manager.verifyPin("482917") is PinVerifyResult.WrongPin)

        // 3. Switch back to Teacher A -> Teacher A's PIN is intact and Teacher B's PIN fails
        AccountSessionManager.setActiveTeacherId("teacher_a_iso")
        assertTrue(manager.isPinConfigured())
        assertTrue(manager.verifyPin("482917") is PinVerifyResult.Success)
        assertTrue(manager.verifyPin("739152") is PinVerifyResult.WrongPin)

        // 4. Lifecycle ON_STOP automatically locks BOTH Area 1 and Area 2 in SmartPaymentsScreen,
        // and switching account forces re-lock
        val fixtureA = buildOfflineFixture("teacher_a_iso")
        val vmA = buildSmartPaymentsViewModel(fixtureA)
        SupabaseClientProvider.mockTeacherId = "teacher_a_iso"

        val customLifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        }

        // Offline/failing reauthenticator tests fail-closed Forgot-PIN behavior
        var allowReauth by mutableStateOf(false)
        val fakeReauth = object : TeacherReauthenticator {
            override fun checkAvailability(): ReauthAvailability =
                if (allowReauth) ReauthAvailability.Available("teacher@madar.test", "teacher_a_iso")
                else ReauthAvailability.Unavailable("لا يمكن إعادة ضبط الرمز بدون اتصال موثق.")

            override suspend fun verifyTeacherPassword(password: String): ReauthResult =
                if (allowReauth && password == "CorrectPass1!") ReauthResult.Verified
                else ReauthResult.Failed("كلمة المرور غير صحيحة أو الجهاز غير متصل.")
        }

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides customLifecycleOwner) {
                    SmartPaymentsScreen(
                        onNavigateBack = {},
                        viewModel = vmA,
                        pinManager = manager,
                        reauthenticator = fakeReauth
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Unlock Area 1 + Area 2
        composeTestRule.enterPinDigits("482917")
        composeTestRule.onNodeWithTag("smart_payments_unlock_totals_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.enterPinDigits("482917")
        composeTestRule.onNodeWithTag("smart_totals_due").assert(hasText("ج.م", substring = true))

        // Backgrounding (ON_STOP) relocks both Area 1 and Area 2 immediately
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)

        // Forgot PIN fails closed when unavailable offline (keeps old PIN intact)
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_forgot_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_forgot_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("لا يمكن إعادة ضبط الرمز بدون اتصال موثق.").assertIsDisplayed()
        composeTestRule.onNodeWithText("إغلاق").performClick()
        composeTestRule.waitForIdle()
        assertTrue(manager.verifyPin("482917") is PinVerifyResult.Success)

        // Verified re-authentication resets PIN and forces creating a new PIN without leaking data
        allowReauth = true
        composeTestRule.onNodeWithTag("pin_forgot_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_reauth_password_input").performTextInput("CorrectPass1!")
        composeTestRule.onNodeWithTag("pin_reauth_confirm_btn").performClick()
        composeTestRule.waitForIdle()

        assertFalse(manager.isPinConfigured())
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إنشاء رمز الخصوصية")
        composeTestRule.onAllNodesWithTag("smart_payments_screen").assertCountEquals(0)
    }
}
