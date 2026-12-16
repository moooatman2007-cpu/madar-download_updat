package com.example.ui.payments

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.LayoutDirection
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
class GroupCollectionsAndTotalsPrivacyTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun ComposeContentTestRule.enterPinOnKeypad(pin: String) {
        pin.forEach { ch ->
            onNodeWithTag("pin_key_$ch").performClick()
        }
        waitForIdle()
    }

    private fun createPinManager(pin: String = "648291"): FinancialPrivacyPinManager {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "group_privacy_test_${UUID.randomUUID()}"
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        val key = SecretKeySpec(ByteArray(32) { idx -> (idx * 5 + 13).toByte() }, "HmacSHA256")
        return FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider { key },
            teacherIdProvider = { "t_grp" }
        ).apply { createPin(pin, pin) }
    }

    private fun createFixture(): Triple<PaymentManagementViewModel, YearMonth, YearMonth> {
        val current = YearMonth.now()
        val previous = current.minusMonths(1)
        val gradeRepo = MockGradeRepository()
        // Include duplicate st_1 to prove deduplication prevents double-counting,
        // plus one null-group student and one student referencing a deleted/missing group.
        val students = listOf(
            Student("st_1", "ST-1", "أحمد طارق", "grade_1", teacherId = "t_grp", groupId = "grp_1"),
            Student("st_1", "ST-1", "أحمد طارق", "grade_1", teacherId = "t_grp", groupId = "grp_1"),
            Student("st_2", "ST-2", "سلمى وليد", "grade_1", teacherId = "t_grp", groupId = "grp_1"),
            Student("st_3", "ST-3", "كريم عادل", "grade_2", teacherId = "t_grp", groupId = null),
            Student("st_4", "ST-4", "مريم حسن", "grade_2", teacherId = "t_grp", groupId = "deleted_grp_id")
        )
        val groups = listOf(
            Group("grp_1", "t_grp", "grade_1", "مجموعة الأوائل", startTime = "16:00", endTime = "17:30")
        )
        val payments = listOf(
            // Current month:
            // grp_1: st_1 (300/300), st_2 (200/50) => due=500, collected=350, remaining=150, 70%
            LessonPayment("p1", "st_1", "t_grp", year = current.year, month = current.monthValue, amount = 300.0, paidAmount = 300.0, isPaid = true),
            LessonPayment("p2", "st_2", "t_grp", year = current.year, month = current.monthValue, amount = 200.0, paidAmount = 50.0, isPaid = false),
            // __no_group__: st_3 (150/0), st_4 (150/150) => due=300, collected=150, remaining=150, 50%
            LessonPayment("p3", "st_3", "t_grp", year = current.year, month = current.monthValue, amount = 150.0, paidAmount = 0.0, isPaid = false),
            LessonPayment("p4", "st_4", "t_grp", year = current.year, month = current.monthValue, amount = 150.0, paidAmount = 150.0, isPaid = true),
            // Previous month:
            // grp_1: st_1 (200/200), st_2 (200/200) => due=400, collected=400, remaining=0, 100%
            LessonPayment("prev1", "st_1", "t_grp", year = previous.year, month = previous.monthValue, amount = 200.0, paidAmount = 200.0, isPaid = true),
            LessonPayment("prev2", "st_2", "t_grp", year = previous.year, month = previous.monthValue, amount = 200.0, paidAmount = 200.0, isPaid = true)
        )
        val vm = PaymentManagementViewModel(
            studentRepository = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students),
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(initialGroups = groups),
            paymentRepository = MockPaymentRepository(payments, teacherIdProvider = { "t_grp" }),
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t_grp", fullName = "أ. محمود")),
            pinManager = createPinManager("648291")
        )
        return Triple(vm, current, previous)
    }

    @Test
    fun groupTotalsShareSinglePinWithHero_handleUngroupedAndDuplicateStudents_andUpdateOnMonthChange() {
        val (vm, _, _) = createFixture()

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Locked initially: both Hero and Group cards mask monetary sums & %
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_due_amount").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card_grp_1"))
        composeTestRule.onNodeWithTag("group_students_count_grp_1").assert(hasText("2 طالب", substring = true))
        composeTestRule.onNodeWithTag("group_due_grp_1").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("group_collected_grp_1").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("group_remaining_grp_1").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("group_pct_grp_1").assertTextEquals(MASKED_PERCENT)

        // "بدون مجموعة" unifies null groupId and missing/deleted groupId students (2 students)
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card___no_group__"))
        composeTestRule.onNodeWithText("بدون مجموعة").assertIsDisplayed()
        composeTestRule.onNodeWithTag("group_students_count___no_group__").assert(hasText("2 طالب", substring = true))
        composeTestRule.onNodeWithTag("group_due___no_group__").assertTextEquals(MASKED_AMOUNT)

        // While locked, recording partial payment (+50 for st_2) via RecordPaymentBottomSheet works without PIN
        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("record_payment_btn_st_2"))
        composeTestRule.onNodeWithTag("record_payment_btn_st_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("record_payment_amount_input").performTextReplacement("50")
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").performClick()
        composeTestRule.waitForIdle()

        // Return to Overview -> unlock with the single shared PIN from ungrouped card button
        composeTestRule.onNodeWithTag("payments_tab_overview").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_unlock_totals_btn___no_group__"))
        composeTestRule.onNodeWithTag("group_unlock_totals_btn___no_group__").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.enterPinOnKeypad("648291")

        assertTrue(vm.uiState.value.isTotalsUnlocked)

        // Verify Hero totals reflect all students without double-counting duplicate st_1:
        // due = 500 + 300 = 800, collected = 400 + 150 = 550, remaining = 250
        composeTestRule.onNodeWithTag("hero_due_amount").assertTextEquals("800.00 ج.م")
        composeTestRule.onNodeWithTag("hero_collected_amount").assertTextEquals("550.00 ج.م")
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals("250.00 ج.م")

        // Verify grp_1 reflects updated payment (+50 => collected 400, remaining 100, 80%) and no duplicate st_1
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card_grp_1"))
        composeTestRule.onNodeWithTag("group_due_grp_1").assertTextEquals("500.00 ج.م")
        composeTestRule.onNodeWithTag("group_collected_grp_1").assertTextEquals("400.00 ج.م")
        composeTestRule.onNodeWithTag("group_remaining_grp_1").assertTextEquals("100.00 ج.م")
        composeTestRule.onNodeWithTag("group_pct_grp_1").assertTextEquals("80%")

        // Verify "بدون مجموعة" values
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card___no_group__"))
        composeTestRule.onNodeWithTag("group_due___no_group__").assertTextEquals("300.00 ج.م")
        composeTestRule.onNodeWithTag("group_collected___no_group__").assertTextEquals("150.00 ج.م")
        composeTestRule.onNodeWithTag("group_remaining___no_group__").assertTextEquals("150.00 ج.م")
        composeTestRule.onNodeWithTag("group_pct___no_group__").assertTextEquals("50%")

        // Switch to previous month -> group and hero totals update dynamically
        composeTestRule.onNodeWithTag("payments_prev_month_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("payments_hero_card"))
        composeTestRule.onNodeWithTag("hero_due_amount").assertTextEquals("400.00 ج.م")
        composeTestRule.onNodeWithTag("hero_collected_amount").assertTextEquals("400.00 ج.م")
        composeTestRule.onNodeWithTag("hero_remaining_amount").assertTextEquals("0.00 ج.م")

        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card_grp_1"))
        composeTestRule.onNodeWithTag("group_due_grp_1").assertTextEquals("400.00 ج.م")
        composeTestRule.onNodeWithTag("group_collected_grp_1").assertTextEquals("400.00 ج.م")
        composeTestRule.onNodeWithTag("group_remaining_grp_1").assertTextEquals("0.00 ج.م")
        composeTestRule.onNodeWithTag("group_pct_grp_1").assertTextEquals("100%")

        // Lock via Hero toggle -> masks BOTH Hero AND Group cards simultaneously
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("payments_hero_card"))
        composeTestRule.onNodeWithTag("payments_totals_privacy_toggle").performClick()
        composeTestRule.waitForIdle()
        assertFalse(vm.uiState.value.isTotalsUnlocked)
        composeTestRule.onNodeWithTag("hero_due_amount").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card_grp_1"))
        composeTestRule.onNodeWithTag("group_due_grp_1").assertTextEquals(MASKED_AMOUNT)
        composeTestRule.onNodeWithTag("group_pct_grp_1").assertTextEquals(MASKED_PERCENT)
    }

    @Test
    fun darkThemeRtl_rendersOverviewHeroAndGroupCardsCleanly() {
        val (vm, _, _) = createFixture()

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("payments_hero_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("التحصيل حسب المجموعة").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_overview_list")
            .performScrollToNode(hasTestTag("group_collection_card_grp_1"))
        composeTestRule.onNode(
            hasText("مجموعة الأوائل") and hasAnyAncestor(hasTestTag("group_collection_card_grp_1"))
        ).assertIsDisplayed()
        assertEquals(2, vm.uiState.value.rows.count { it.groupId == "grp_1" })
    }
}
