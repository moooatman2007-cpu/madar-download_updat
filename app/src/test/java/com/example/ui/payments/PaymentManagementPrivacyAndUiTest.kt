package com.example.ui.payments

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36])
class PaymentManagementPrivacyAndUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun ComposeContentTestRule.enterPinOnKeypad(pin: String) {
        pin.forEach { ch ->
            onNodeWithTag("pin_key_$ch").performClick()
        }
        waitForIdle()
    }

    private fun createTestPinManager(preconfiguredPin: String? = null): FinancialPrivacyPinManager {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "test_totals_pin_${UUID.randomUUID()}"
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        val key = SecretKeySpec(ByteArray(32) { idx -> (idx * 11 + 3).toByte() }, "HmacSHA256")
        val manager = FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider { key },
            teacherIdProvider = { "t_test" }
        )
        if (preconfiguredPin != null) {
            manager.createPin(preconfiguredPin, preconfiguredPin)
        }
        return manager
    }

    private fun createFixtureViewModel(
        pinManager: FinancialPrivacyPinManager = createTestPinManager()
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
                amount = 100.0,
                paidAmount = 40.0,
                isPaid = false
            ),
            LessonPayment(
                paymentId = "pay_3",
                studentId = "st_3",
                teacherId = "t_test",
                year = period.year,
                month = period.monthValue,
                amount = 100.0,
                paidAmount = 0.0,
                isPaid = false
            )
        )
        val paymentRepo = MockPaymentRepository(initialPayments, teacherIdProvider = { "t_test" })
        val viewModel = PaymentManagementViewModel(
            studentRepository = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students),
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(initialGroups = groups),
            paymentRepository = paymentRepo,
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(
                Teacher(id = "t_test", fullName = "أستاذ محمد", accountStatus = "active")
            ),
            pinManager = pinManager
        )
        return viewModel to paymentRepo
    }

    @Test
    fun heroAndGroupTotalsAreHiddenUntilPinUnlocked_whileStudentAndCollectionFlowsStayAccessible() {
        val pinManager = createTestPinManager(preconfiguredPin = "739152")
        val (vm, _) = createFixtureViewModel(pinManager)
        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // 1. Before PIN: hero totals + percentage are masked
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("hero_due_amount").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("hero_collected_amount").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithText(MASKED_PERCENT).assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_totals_privacy_toggle").assertIsDisplayed()

        // Group card shows name + student count, while group totals + percentage are masked behind same PIN
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card_grp_a"))
        composeTestRule.onNodeWithText("مجموعة الفجر").assertIsDisplayed()
        composeTestRule.onNodeWithTag("group_students_count_grp_a").assert(hasText("2 طالب", substring = true))
        composeTestRule.onNodeWithTag("group_due_grp_a").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("group_collected_grp_a").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("group_remaining_grp_a").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("group_pct_grp_a").assertTextEquals(MASKED_PERCENT)
        composeTestRule.onNodeWithTag("group_unlock_totals_btn_grp_a").assertIsDisplayed()

        // Tapping unlock from the group card opens the phone-lock PIN screen
        composeTestRule.onNodeWithTag("group_unlock_totals_btn_grp_a").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("financial_pin_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")

        // Wrong PIN keeps totals hidden, shows error, and resets indicator dots
        composeTestRule.enterPinOnKeypad("111222")
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("totals_pin_error").assertIsDisplayed()

        // 2. Correct PIN auto-unlocks on 6th digit and reveals BOTH hero and group totals
        composeTestRule.enterPinOnKeypad("739152")

        assertTrue(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onAllNodesWithTag("financial_pin_screen").assertCountEquals(0)
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals("160.00 ج.م")
        composeTestRule.onNodeWithTag("hero_due_amount").assertTextEquals("500.00 ج.م")
        composeTestRule.onNodeWithTag("hero_collected_amount").assertTextEquals("340.00 ج.م")

        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card_grp_a"))
        composeTestRule.onNodeWithTag("group_due_grp_a").assertTextEquals("400.00 ج.م")
        composeTestRule.onNodeWithTag("group_collected_grp_a").assertTextEquals("340.00 ج.م")
        composeTestRule.onNodeWithTag("group_remaining_grp_a").assertTextEquals("60.00 ج.م")
        composeTestRule.onNodeWithTag("group_pct_grp_a").assertTextEquals("85%")
    }

    @Test
    fun studentAmountsAndPaymentRecordingAndReceiptsWorkWithoutPinWhileTotalsLocked() {
        val pinManager = createTestPinManager(preconfiguredPin = "739152")
        val (vm, repo) = createFixtureViewModel(pinManager)
        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Totals start locked
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals(MASKED_AMOUNT)

        // Switch to Students tab while Totals are still locked
        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()

        // Student amounts (due, paid, remaining) remain completely visible while totals are locked
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("record_payment_btn_st_2"))
        composeTestRule.onNode(
            hasText("100.00") and hasAnyAncestor(hasTestTag("student_payment_card_st_2"))
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasText("40.00") and hasAnyAncestor(hasTestTag("student_payment_card_st_2"))
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasText("60.00") and hasAnyAncestor(hasTestTag("student_payment_card_st_2"))
        ).assertIsDisplayed()

        // No edit-due button on any student card; only "تسجيل دفع"
        composeTestRule.onAllNodesWithTag("edit_due_btn_st_1").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("edit_due_btn_st_2").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("edit_due_btn_st_3").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("تعديل المستحقات", substring = true).assertCountEquals(0)

        // Paid student st_1 has disabled record_payment_btn_st_1
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("record_payment_btn_st_1"))
        composeTestRule.onNodeWithTag("record_payment_btn_st_1").assertIsNotEnabled()

        // Record full remaining (blank field) for st_2 WITHOUT entering PIN
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("record_payment_btn_st_2"))
        composeTestRule.onNodeWithTag("record_payment_btn_st_2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(
            hasText("تسجيل دفعة") and hasAnyAncestor(hasTestTag("record_payment_sheet_container"))
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasText("سارة محمود فتحي") and hasAnyAncestor(hasTestTag("record_payment_sheet_container"))
        ).assertIsDisplayed()
        // Payment sheet summary amounts and input are visible without any PIN prompt
        composeTestRule.onNode(
            hasText("100.00 ج.م") and hasAnyAncestor(hasTestTag("summary_due_metric"))
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasText("40.00 ج.م") and hasAnyAncestor(hasTestTag("summary_paid_metric"))
        ).assertIsDisplayed()
        composeTestRule.onNode(
            hasText("60.00 ج.م") and hasAnyAncestor(hasTestTag("summary_remaining_metric"))
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag("record_payment_amount_input").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))
        )
        // Validation rejects 0 or > remaining (60)
        composeTestRule.onNodeWithTag("record_payment_amount_input").performTextReplacement("0")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("record_payment_amount_input").performTextReplacement("75")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").assertIsNotEnabled()

        // Clear back to BLANK and confirm -> collects ONLY remaining 60.00
        composeTestRule.onNodeWithTag("record_payment_amount_input").performTextReplacement("")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        val s2After = vm.uiState.value.rows.first { it.student.studentId == "st_2" }
        assertEquals(100.0, s2After.paidAmount, 0.001)
        assertEquals(0.0, s2After.remainingAmount, 0.001)

        // Record partial payment (90) for st_3 WITHOUT entering PIN
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("record_payment_btn_st_3"))
        composeTestRule.onNodeWithTag("record_payment_btn_st_3").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("record_payment_amount_input").performTextReplacement("90")
        composeTestRule.onNodeWithTag("payment_method_chip_bank_transfer").performClick()
        composeTestRule.onNodeWithTag("record_payment_note_input").performTextInput("دفعة أولى")
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        val s3Partial = vm.uiState.value.rows.first { it.student.studentId == "st_3" }
        assertEquals(90.0, s3Partial.paidAmount, 0.001)
        assertEquals(10.0, s3Partial.remainingAmount, 0.001)

        // History tab remains accessible, while receipt PDF sharing is also gated behind PIN when totals are locked
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("payments_tab_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("+90.00 ج.م").assertIsDisplayed()
        composeTestRule.onNodeWithText("+60.00 ج.م").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("حفظ / مشاركة الإيصال PDF").onFirst().assertIsDisplayed()

        // Back to Overview tab: totals are STILL locked; tapping group collect prompts for PIN first (no totalRemaining leak)
        composeTestRule.onNodeWithTag("payments_tab_overview").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals(MASKED_AMOUNT)

        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("collect_group_grp_b"))
        composeTestRule.onNodeWithTag("collect_group_grp_b").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("financial_pin_screen").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("إجمالي المبلغ الذي سيتم تحصيله: 10.00 ج.م").assertCountEquals(0)

        composeTestRule.enterPinOnKeypad("739152")
        assertTrue(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("group_collect_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirm_group_collect_btn").performClick()
        composeTestRule.waitForIdle()

        val monthlyPayments = runBlocking {
            repo.getMonthlyPaymentsList(YearMonth.now().year, YearMonth.now().monthValue)
        }
        assertTrue(monthlyPayments.all { it.remainingAmount <= 0.0001 })
    }

    @Test
    fun collectFullRemainingButtonFillsRemainingInDialog() {
        val (vm, _) = createFixtureViewModel()
        composeTestRule.setContent {
            StudentManagerTheme {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("record_payment_btn_st_2"))
        composeTestRule.onNodeWithTag("record_payment_btn_st_2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("تحصيل كامل المتبقي · 60.00 ج.م").assertIsDisplayed()
        composeTestRule.onNodeWithTag("collect_full_remaining_btn").performClick()
        composeTestRule.waitForIdle()
        // Tapping quick-fill populates input ONLY and does NOT confirm automatically
        composeTestRule.onNodeWithTag("record_payment_sheet_container").assertIsDisplayed()
        composeTestRule.onNodeWithTag("record_payment_amount_input").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("60.00"))
        )
        assertEquals(40.0, vm.uiState.value.rows.first { it.student.studentId == "st_2" }.paidAmount, 0.001)

        composeTestRule.onNodeWithTag("record_payment_confirm_btn").performClick()
        composeTestRule.waitForIdle()

        val s2After = vm.uiState.value.rows.first { it.student.studentId == "st_2" }
        assertEquals(100.0, s2After.paidAmount, 0.001)
        assertEquals(0.0, s2After.remainingAmount, 0.001)
    }

    @Test
    fun setupPinWhenUnconfigured_unlocksTotals_andRelocksOnBackgroundAndLeavingScreen() {
        val pinManager = createTestPinManager(preconfiguredPin = null)
        val (vm, _) = createFixtureViewModel(pinManager)
        val customLifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        }
        var showPaymentsScreen by mutableStateOf(true)

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides customLifecycleOwner) {
                    if (showPaymentsScreen) {
                        PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                    } else {
                        Text("شاشة أخرى")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initially unconfigured & locked -> tap unlock opens phone-lock Setup screen
        assertFalse(vm.uiState.value.isPinConfigured)
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("payments_totals_privacy_toggle").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إنشاء رمز الخصوصية")
        composeTestRule.enterPinOnKeypad("482917")
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("تأكيد رمز الخصوصية")
        composeTestRule.enterPinOnKeypad("482917")

        assertTrue(vm.uiState.value.isPinConfigured)
        assertTrue(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals("160.00 ج.م")

        // 6a. App goes to background (ON_STOP) -> totals automatically re-lock
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals(MASKED_AMOUNT)

        // Unlock again with configured PIN via keypad
        composeTestRule.runOnUiThread {
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            customLifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payments_totals_privacy_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")
        composeTestRule.enterPinOnKeypad("482917")
        assertTrue(vm.uiState.value.isTotalsUnlocked)

        // 6b. Leaving Collections screen -> onDispose automatically re-locks totals
        composeTestRule.runOnUiThread {
            showPaymentsScreen = false
        }
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.isTotalsUnlocked)

        // Returning to Collections screen shows masked totals again
        composeTestRule.runOnUiThread {
            showPaymentsScreen = true
        }
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals(MASKED_AMOUNT)
    }

    @Test
    fun smallScreenLargeFont_darkTheme_rendersAllTabsAndHeaderCleanly() {
        val (vmSmall, _) = createFixtureViewModel()

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(density = 1f, fontScale = 1.3f)
                ) {
                    Box(modifier = Modifier.width(320.dp)) {
                        PaymentManagementScreen(onNavigateBack = {}, viewModel = vmSmall)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("الحسابات والتحصيل").assertIsDisplayed()
        composeTestRule.onNodeWithTag("open_grade_subscriptions_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_overview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_students").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_history").assertIsDisplayed()
    }
}
