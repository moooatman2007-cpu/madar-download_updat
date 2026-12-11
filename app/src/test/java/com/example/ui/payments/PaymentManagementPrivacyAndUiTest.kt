package com.example.ui.payments

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Group
import com.example.core.model.LessonPayment
import com.example.core.model.Student
import com.example.core.model.Teacher
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockSettingsRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.ThemeMode
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinVerifyResult
import com.example.data.security.ReauthAvailability
import com.example.data.security.ReauthResult
import com.example.data.security.TeacherReauthenticator
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowLooper
import java.time.YearMonth
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36])
class PaymentManagementPrivacyAndUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private val prefsName = "test_payments_screen_privacy_prefs"
    private val testKey: SecretKey = SecretKeySpec(
        ByteArray(32) { idx -> (idx + 31).toByte() },
        "HmacSHA256"
    )
    private var nowMs: Long = 1_750_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        ShadowLog.clear()
        nowMs = 1_750_000_000_000L
    }

    private class FakeReauthenticator(
        var availability: ReauthAvailability = ReauthAvailability.Available("teacher@madar.edu", "t_test"),
        var expectedPassword: String = "Madar#2026"
    ) : TeacherReauthenticator {
        override fun checkAvailability(): ReauthAvailability = availability
        override suspend fun verifyTeacherPassword(password: String): ReauthResult {
            return if (availability is ReauthAvailability.Unavailable) {
                ReauthResult.Failed((availability as ReauthAvailability.Unavailable).reasonAr)
            } else if (password == expectedPassword) {
                ReauthResult.Verified
            } else {
                ReauthResult.Failed("كلمة المرور غير صحيحة.")
            }
        }
    }

    private fun createPinManager(failingKeystore: Boolean = false): FinancialPrivacyPinManager {
        return FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider {
                if (failingKeystore) throw SecurityException("Keystore error")
                testKey
            },
            clock = { nowMs }
        )
    }

    private fun createFixtureViewModel(
        pinManager: FinancialPrivacyPinManager = createPinManager(),
        reauthenticator: TeacherReauthenticator = FakeReauthenticator(),
        autoLockDurationMs: Long = 60_000L,
        countdownTickMs: Long = 200L
    ): Pair<PaymentManagementViewModel, MockPaymentRepository> {
        val period = YearMonth.now()
        val gradeRepo = MockGradeRepository()
        val students = listOf(
            Student(
                studentId = "st_1",
                studentCode = "ST-1",
                fullName = "أحمد خالد منصور",
                gradeId = "grade_1",
                parentPhone = "01011111111",
                teacherId = "t_test",
                groupId = "grp_a"
            ),
            Student(
                studentId = "st_2",
                studentCode = "ST-2",
                fullName = "سارة محمود فتحي",
                gradeId = "grade_1",
                parentPhone = "01022222222",
                teacherId = "t_test",
                groupId = "grp_a"
            ),
            Student(
                studentId = "st_3",
                studentCode = "ST-3",
                fullName = "يوسف علي حسن",
                gradeId = "grade_2",
                parentPhone = "01033333333",
                teacherId = "t_test",
                groupId = "grp_b"
            )
        )
        val groups = listOf(
            Group(
                id = "grp_a",
                teacherId = "t_test",
                gradeId = "grade_1",
                name = "مجموعة الفجر",
                startTime = "16:00",
                endTime = "17:30"
            ),
            Group(
                id = "grp_b",
                teacherId = "t_test",
                gradeId = "grade_2",
                name = "مجموعة النور",
                startTime = "18:00",
                endTime = "19:30"
            )
        )
        val initialPayments = listOf(
            LessonPayment(
                paymentId = "pay_1",
                studentId = "st_1",
                teacherId = "t_test",
                year = period.year,
                month = period.monthValue,
                amount = 300.0,
                paidAmount = 300.0,
                isPaid = true
            ),
            LessonPayment(
                paymentId = "pay_2",
                studentId = "st_2",
                teacherId = "t_test",
                year = period.year,
                month = period.monthValue,
                amount = 250.0,
                paidAmount = 100.0,
                isPaid = false
            ),
            LessonPayment(
                paymentId = "pay_3",
                studentId = "st_3",
                teacherId = "t_test",
                year = period.year,
                month = period.monthValue,
                amount = 200.0,
                paidAmount = 0.0,
                isPaid = false
            )
        )
        val paymentRepo = MockPaymentRepository(initialPayments)
        val viewModel = PaymentManagementViewModel(
            studentRepository = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students),
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(initialGroups = groups),
            paymentRepository = paymentRepo,
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(
                Teacher(id = "t_test", fullName = "أستاذ محمد", accountStatus = "active")
            ),
            pinManager = pinManager,
            reauthenticator = reauthenticator,
            clock = { nowMs },
            autoLockDurationMs = autoLockDurationMs,
            countdownTickMs = countdownTickMs
        )
        return viewModel to paymentRepo
    }

    private fun enterPinOnKeypad(pin: String) {
        pin.forEach { digit ->
            composeTestRule.onNodeWithTag("pin_key_$digit").performClick()
        }
        composeTestRule.waitForIdle()
    }

    private fun unlockWithExistingPin(pin: String) {
        composeTestRule.onNodeWithTag("payments_privacy_toggle").performClick()
        composeTestRule.waitForIdle()
        enterPinOnKeypad(pin)
    }

    @Test
    fun firstUse_createsPinWithValidation_unlocksAmounts_andMasksOnNextLaunch() {
        val (vm1, _) = createFixtureViewModel()
        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm1)
            }
        }
        composeTestRule.waitForIdle()

        // Amounts start hidden (remaining 350.00 must NOT appear anywhere)
        composeTestRule.onNodeWithText("المبالغ مخفية برمز الخصوصية").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("350.00", substring = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithText("750.00", substring = true).assertCountEquals(0)

        // Tap Reveal -> First use opens Create PIN dialog
        composeTestRule.onNodeWithTag("payments_privacy_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("أنشئ رمز خصوصية للمبالغ").assertIsDisplayed()

        // Try fewer than 6 digits -> submit disabled
        enterPinOnKeypad("482")
        composeTestRule.onNodeWithTag("pin_submit_btn").assertIsNotEnabled()

        // Clear and try weak PIN 123456 -> rejected with clear error
        composeTestRule.onNodeWithTag("pin_key_clear").performClick()
        enterPinOnKeypad("123456")
        composeTestRule.onNodeWithTag("pin_submit_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_error_banner").assertIsDisplayed()

        // Enter strong PIN 482917 -> step 2 mismatch -> error -> confirm properly -> unlocks!
        composeTestRule.onNodeWithTag("pin_key_clear").performClick()
        enterPinOnKeypad("482917")
        composeTestRule.onNodeWithTag("pin_submit_btn").performClick()
        composeTestRule.waitForIdle()

        // Masked dots never expose digits
        composeTestRule.onAllNodesWithText("482917", substring = true).assertCountEquals(0)

        // Mismatch confirmation
        enterPinOnKeypad("482918")
        composeTestRule.onNodeWithTag("pin_submit_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_error_banner").assertIsDisplayed()

        // Matching confirmation
        enterPinOnKeypad("482917")
        composeTestRule.onNodeWithTag("pin_submit_btn").performClick()
        composeTestRule.waitForIdle()

        // Real totals now visible: due 750.00, collected 400.00, remaining 350.00
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("350.00 ج.م", substring = true).onFirst().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("750.00 ج.م", substring = true).onFirst().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("400.00 ج.م", substring = true).onFirst().assertIsDisplayed()

        // Re-opening screen with a fresh ViewModel (new session) starts LOCKED again!
        val (vm2, _) = createFixtureViewModel()
        assertFalse(vm2.privacyState.value.isAmountsUnlocked)
        assertTrue(vm2.privacyState.value.isPinConfigured)
    }

    @Test
    fun sessionPersistence_remainsUnlockedAcrossTabs_locksOnManualButtonAndBackgroundExit() {
        val pinManager = createPinManager()
        pinManager.createPin("482917", "482917")
        val (vm, _) = createFixtureViewModel(pinManager = pinManager)

        val customLifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        customLifecycleOwner.registry.currentState = Lifecycle.State.RESUMED

        var showScreen by mutableStateOf(true)
        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides customLifecycleOwner) {
                    if (showScreen) {
                        PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Unlock with PIN
        unlockWithExistingPin("482917")
        composeTestRule.onAllNodesWithText("350.00 ج.م").onFirst().assertIsDisplayed()
        assertTrue(vm.privacyState.value.isAmountsUnlocked)

        // Switch between tabs -> session remains unlocked (no re-prompt for PIN)
        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.privacyState.value.isAmountsUnlocked)

        composeTestRule.onNodeWithTag("payments_tab_history").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.privacyState.value.isAmountsUnlocked)

        composeTestRule.onNodeWithTag("payments_tab_overview").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.privacyState.value.isAmountsUnlocked)

        // Advance time by 2 minutes -> session remains unlocked (no 60s auto-lock)
        nowMs += 120_000L
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
        composeTestRule.waitForIdle()
        assertTrue(vm.privacyState.value.isAmountsUnlocked)

        // Tap manual lock button ("قفل المبالغ") -> locks immediately
        composeTestRule.onNodeWithTag("payments_privacy_toggle").performClick()
        composeTestRule.waitForIdle()
        assertFalse(vm.privacyState.value.isAmountsUnlocked)
        composeTestRule.onAllNodesWithText("350.00", substring = true).assertCountEquals(0)

        // Unlock again and send app to background (ON_STOP) -> locks immediately
        unlockWithExistingPin("482917")
        assertTrue(vm.privacyState.value.isAmountsUnlocked)
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()
        assertFalse(vm.privacyState.value.isAmountsUnlocked)
        composeTestRule.onAllNodesWithText("350.00", substring = true).assertCountEquals(0)

        // Resume, unlock, and exit screen (dispose) -> locks immediately
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        unlockWithExistingPin("482917")
        assertTrue(vm.privacyState.value.isAmountsUnlocked)
        showScreen = false
        composeTestRule.waitForIdle()
        assertFalse(vm.privacyState.value.isAmountsUnlocked)
    }

    @Test
    fun wrongPinAndLockout_blocksAccessInUiAndPersistsWithoutHints() {
        val pinManager = createPinManager()
        pinManager.createPin("739152", "739152")
        val (vm, _) = createFixtureViewModel(pinManager = pinManager)

        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payments_privacy_toggle").performClick()
        composeTestRule.waitForIdle()

        // 4 wrong attempts -> error banner without revealing PIN
        repeat(4) {
            enterPinOnKeypad("852741")
            composeTestRule.onNodeWithTag("pin_error_banner").assertIsDisplayed()
            composeTestRule.onAllNodesWithText("739152", substring = true).assertCountEquals(0)
        }

        // 5th wrong attempt -> 30s lockout, keypad disabled
        enterPinOnKeypad("852741")
        composeTestRule.onNodeWithText("تم إيقاف المحاولات مؤقتًا", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("pin_key_7").assertIsNotEnabled()
        assertFalse(vm.privacyState.value.isAmountsUnlocked)
    }

    @Test
    fun forgotPin_requiresRealTeacherReauth_andNeverBypassesWhenUnavailable() {
        val pinManager = createPinManager()
        pinManager.createPin("739152", "739152")

        // Case 1: Re-auth unavailable -> fails safely, no bypass!
        val unavailableReauth = FakeReauthenticator(
            availability = ReauthAvailability.Unavailable("لا توجد جلسة حساب نشطة.")
        )
        val (vmUnavailable, _) = createFixtureViewModel(
            pinManager = pinManager,
            reauthenticator = unavailableReauth
        )
        vmUnavailable.openForgotPinDialog()
        assertEquals(FinancialPrivacyDialogMode.FORGOT_PIN_REAUTH, vmUnavailable.privacyState.value.dialogMode)
        assertFalse(vmUnavailable.privacyState.value.isAmountsUnlocked)
        assertTrue(pinManager.isPinConfigured())

        // Case 2: Valid email session -> wrong password fails safely; valid password clears old PIN and forces creating new PIN
        val validReauth = FakeReauthenticator(
            availability = ReauthAvailability.Available("teacher@madar.edu", "t_test"),
            expectedPassword = "StrongPassword!9"
        )
        val (vm, _) = createFixtureViewModel(pinManager = pinManager, reauthenticator = validReauth)
        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payments_privacy_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_forgot_btn").performClick()
        composeTestRule.waitForIdle()

        // Wrong password keeps PIN protection active
        composeTestRule.onNodeWithTag("reauth_password_input").performTextInput("WrongPass")
        composeTestRule.onNodeWithTag("reauth_verify_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_error_banner").assertIsDisplayed()
        assertFalse(vm.privacyState.value.isAmountsUnlocked)

        // Correct password verifies identity and transitions ONLY to Create New PIN (amounts still locked!)
        composeTestRule.onNodeWithTag("reauth_password_input").performTextReplacement("StrongPassword!9")
        composeTestRule.onNodeWithTag("reauth_verify_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("أنشئ رمز خصوصية للمبالغ").assertIsDisplayed()
        assertFalse(vm.privacyState.value.isAmountsUnlocked)
    }

    @Test
    fun changePinFlow_updatesPinThroughUi() {
        val pinManager = createPinManager()
        pinManager.createPin("482917", "482917")
        val (vm, _) = createFixtureViewModel(pinManager = pinManager)

        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payments_change_pin_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("تغيير رمز الخصوصية").assertIsDisplayed()

        // Step 1: current PIN
        enterPinOnKeypad("482917")
        composeTestRule.onNodeWithTag("pin_submit_btn").performClick()
        composeTestRule.waitForIdle()

        // Step 2: new PIN
        enterPinOnKeypad("917382")
        composeTestRule.onNodeWithTag("pin_submit_btn").performClick()
        composeTestRule.waitForIdle()

        // Step 3: confirm new PIN
        enterPinOnKeypad("917382")
        composeTestRule.onNodeWithTag("pin_submit_btn").performClick()
        composeTestRule.waitForIdle()

        assertTrue(vm.privacyState.value.dialogMode == FinancialPrivacyDialogMode.NONE)
        assertTrue(pinManager.verifyPin("917382") is PinVerifyResult.Success)
    }

    @Test
    fun studentsTab_searchFiltersAndGatedPaymentEditDueGroupCollectAndHistoryWork() {
        val pinManager = createPinManager()
        pinManager.createPin("482917", "482917")
        val (vm, repo) = createFixtureViewModel(pinManager = pinManager)

        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Switch to Students tab
        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()

        // Search by student name
        composeTestRule.onNodeWithTag("payments_student_search").performTextInput("سارة")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("سارة محمود فتحي").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("يوسف علي حسن").assertCountEquals(0)

        // Attempting to record payment while locked -> opens PIN unlock first (no amounts leaked in dialog!)
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("record_payment_btn_st_2"))
        composeTestRule.onNodeWithTag("record_payment_btn_st_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("إظهار المبالغ المحمية").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("150.00", substring = true).assertCountEquals(0)

        // Unlock -> automatically opens RecordPaymentDialog for سارة showing remaining 150.00
        enterPinOnKeypad("482917")
        composeTestRule.onNodeWithText("تسجيل دفعة - سارة محمود فتحي").assertIsDisplayed()
        composeTestRule.onNodeWithTag("record_payment_amount_input").performTextReplacement("50.00")
        composeTestRule.onNodeWithTag("record_payment_note_input").performTextInput("دفعة مجزأة")
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").performClick()
        composeTestRule.waitForIdle()

        // Verify remaining became 100.00
        composeTestRule.onAllNodesWithText("100.00 ج.م").onFirst().assertIsDisplayed()

        // Clear search & toggle overdue filter -> أحمد (paid) excluded, سارة & يوسف shown
        composeTestRule.onNodeWithTag("payments_student_search").performTextReplacement("")
        composeTestRule.onNodeWithTag("payments_overdue_filter").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("أحمد خالد منصور").assertCountEquals(0)
        composeTestRule.onNodeWithText("يوسف علي حسن").assertIsDisplayed()

        // Edit due on يوسف (increase from 200 to 250)
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("edit_due_btn_st_3"))
        composeTestRule.onNodeWithTag("edit_due_btn_st_3").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("edit_due_amount_input").performTextReplacement("250.00")
        composeTestRule.onNodeWithTag("edit_due_confirm_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("250.00 ج.م", substring = true).onFirst().assertIsDisplayed()

        // Switch to History tab -> transaction is visible, and locking masks transaction amount
        composeTestRule.onNodeWithTag("payments_tab_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("+50.00 ج.م").assertIsDisplayed()

        // Hide amounts -> transaction amount masked, tapping Share Receipt requires unlock
        composeTestRule.onNodeWithTag("payments_privacy_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("+50.00 ج.م").assertCountEquals(0)

        val firstTxId = vm.uiState.value.transactions.first().transactionId
        composeTestRule.onNodeWithTag("share_receipt_btn_$firstTxId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("إظهار المبالغ المحمية").assertIsDisplayed()

        // Dismiss dialog, go to Overview, test Group Collection confirmation flow
        composeTestRule.onNodeWithTag("pin_cancel_btn").performClick()
        composeTestRule.onNodeWithTag("payments_tab_overview").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("collect_group_grp_a"))
        composeTestRule.onNodeWithTag("collect_group_grp_a").performClick()
        composeTestRule.waitForIdle()
        enterPinOnKeypad("482917")
        composeTestRule.onAllNodesWithText("تأكيد تحصيل المجموعة").onFirst().assertIsDisplayed()
        composeTestRule.onNodeWithText("إجمالي المبلغ الذي سيتم تحصيله: 100.00 ج.م").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirm_group_collect_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Verify grp_a remaining is now 0 (أحمد skipped, سارة remaining 100 collected)
        val updatedRows = vm.uiState.value.rows.filter { it.groupId == "grp_a" }
        assertTrue(updatedRows.all { it.remainingAmount <= 0.0001 })
        val monthlyPayments = runBlocking {
            repo.getMonthlyPaymentsList(YearMonth.now().year, YearMonth.now().monthValue)
        }
        assertTrue(monthlyPayments.isNotEmpty())

        // Verify PIN never hit Logcat
        val logs = ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg}" }
        assertFalse(logs.contains("482917"))
    }

    @Test
    fun failClosed_onKeystoreError_keepsAmountsHidden() {
        val brokenPinManager = createPinManager(failingKeystore = true)
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putBoolean("pin_configured", true)
            .putString("pin_salt_b64", "AAAAAAAAAAAAAAAAAAAAAA==")
            .putString("pin_hmac_b64", "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=")
            .commit()

        val (vm, _) = createFixtureViewModel(pinManager = brokenPinManager)
        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        unlockWithExistingPin("482917")
        composeTestRule.onNodeWithTag("pin_error_banner").assertIsDisplayed()
        assertFalse(vm.privacyState.value.isAmountsUnlocked)
        composeTestRule.onAllNodesWithText("350.00", substring = true).assertCountEquals(0)
    }

    @Test
    fun smallScreenLargeFont_darkTheme_rendersAllTabsAndHeaderCleanly() {
        val pinManager = createPinManager()
        pinManager.createPin("482917", "482917")
        val (vmSmall, _) = createFixtureViewModel(pinManager = pinManager)

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.3f)) {
                    Box(modifier = Modifier.width(320.dp)) {
                        PaymentManagementScreen(onNavigateBack = {}, viewModel = vmSmall)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("الحسابات والتحصيل").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_overview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_students").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_history").assertIsDisplayed()
    }
}
