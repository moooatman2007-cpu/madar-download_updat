package com.example.ui.payments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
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
import com.example.core.model.EducationalStages
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.Group
import com.example.core.model.GroupDay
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
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth

/**
 * UI tests covering:
 * - Separate Grade Monthly Fees page inside Collections (all teacher grades visible, no PIN required)
 * - Per-grade price isolation and applying to the selected month/year without altering previous months
 * - Unsaved changes confirmation dialog when navigating back
 * - Stage / Grade / Searchable Group picker filtering & auto-clear
 * - RTL Arabic Light/Dark themes and compact 320dp + large font scaling
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36])
class GradeSubscriptionsAndPickersUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createFixtureViewModel(): Pair<PaymentManagementViewModel, MockPaymentRepository> {
        val currentPeriod = YearMonth.now()
        val previousPeriod = currentPeriod.minusMonths(1)
        val grades = listOf(
            Grade("g_prim6", "السادس الابتدائي", 1, teacherId = "t_ui"),
            Grade("g_prep1", "الأول الإعدادي", 2, teacherId = "t_ui"),
            Grade("g_prep2", "الثاني الإعدادي", 3, teacherId = "t_ui")
        )
        val gradeRepo = MockGradeRepository().apply {
            runBlocking {
                getGrades().first().forEach { deleteGrade(it.id) }
                grades.forEach { addGrade(it) }
            }
        }
        val students = listOf(
            Student("st_p6", "ST-1", "عمر طارق", "g_prim6", teacherId = "t_ui", groupId = "grp_p6"),
            Student("st_prep1", "ST-2", "ندى محمود", "g_prep1", teacherId = "t_ui", groupId = "grp_prep1_a"),
            Student("st_prep2", "ST-3", "حازم وائل", "g_prep2", teacherId = "t_ui", groupId = "grp_prep2_a")
        )
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students)
        val groups = listOf(
            Group("grp_p6", "t_ui", "g_prim6", "مجموعة الصباح", active = true, startTime = "10:00", endTime = "11:30"),
            Group("grp_prep1_a", "t_ui", "g_prep1", "مجموعة الفجر", active = true, startTime = "16:00", endTime = "17:30"),
            Group("grp_prep1_b", "t_ui", "g_prep1", "مجموعة التميز", active = true, startTime = "18:00", endTime = "19:30"),
            Group("grp_prep2_a", "t_ui", "g_prep2", "مجموعة النخبة", active = true, startTime = "20:00", endTime = "21:30")
        )
        val groupDays = listOf(
            GroupDay("t_ui", "grp_prep1_a", "SATURDAY"),
            GroupDay("t_ui", "grp_prep1_b", "SUNDAY")
        )
        val groupRepo = MockGroupRepository(initialGroups = groups, initialGroupDays = groupDays)
        val paymentRepo = MockPaymentRepository(
            initialPayments = listOf(
                LessonPayment(
                    paymentId = "prev_p6",
                    studentId = "st_p6",
                    teacherId = "t_ui",
                    year = previousPeriod.year,
                    month = previousPeriod.monthValue,
                    amount = 120.0,
                    paidAmount = 120.0,
                    isPaid = true
                )
            ),
            initialGradeFees = listOf(
                GradeMonthlyFee("t_ui", "g_prep1", monthlyFee = 250.0, syncStatus = GradeMonthlyFeeSyncStatus.SYNCED),
                GradeMonthlyFee("t_ui", "g_prep2", monthlyFee = 100.0, syncStatus = GradeMonthlyFeeSyncStatus.PENDING)
            ),
            studentRepository = studentRepo,
            teacherIdProvider = { "t_ui" }
        )
        val vm = PaymentManagementViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = groupRepo,
            paymentRepository = paymentRepo,
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t_ui", fullName = "أ. طارق"))
        )
        return vm to paymentRepo
    }

    @Test
    fun separatedGradeFeesPage_loadsAllGradesWithoutPinAndAppliesIndependently() {
        val (vm, paymentRepo) = createFixtureViewModel()
        val prevPeriod = YearMonth.now().minusMonths(1)

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Main screen has only the entry card, NOT inline fee inputs
        composeTestRule.onNodeWithTag("open_grade_subscriptions_btn").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("grade_monthly_fees_screen").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("grade_fee_input_g_prim6").assertCountEquals(0)

        // Open Grade Monthly Fees page without PIN
        composeTestRule.onNodeWithTag("open_grade_subscriptions_btn").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("grade_monthly_fees_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("grade_fees_period_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sub_stage_picker").assertIsDisplayed()

        // All teacher grades load with their exact saved fees
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_card_g_prim6"))
        composeTestRule.onNodeWithTag("grade_fee_input_g_prim6").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))
        )
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_card_g_prep1"))
        composeTestRule.onNodeWithTag("grade_fee_input_g_prep1").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("250.00"))
        )
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_card_g_prep2"))
        composeTestRule.onNodeWithTag("grade_fee_input_g_prep2").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("100.00"))
        )

        // Stage filter narrows to Preparatory only, then returns to All stages
        composeTestRule.onNodeWithTag("sub_stage_picker").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stage_picker_option_${EducationalStages.PREPARATORY}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("grade_fee_card_g_prim6").assertCountEquals(0)
        composeTestRule.onNodeWithTag("grade_fee_card_g_prep1").assertIsDisplayed()

        composeTestRule.onNodeWithTag("sub_stage_picker").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stage_picker_option_all").performClick()
        composeTestRule.waitForIdle()

        // Edit and apply 180 for g_prim6 -> updates g_prim6 only in current month, leaves g_prep1/g_prep2 & prior month untouched
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_save_btn_g_prim6"))
        composeTestRule.onNodeWithTag("grade_fee_input_g_prim6").performTextReplacement("180")
        composeTestRule.onNodeWithTag("grade_fee_save_btn_g_prim6").performClick()
        composeTestRule.waitForIdle()

        assertEquals(180.0, vm.uiState.value.gradeFees["g_prim6"]?.monthlyFee ?: -1.0, 0.001)
        assertEquals(250.0, vm.uiState.value.gradeFees["g_prep1"]?.monthlyFee ?: -1.0, 0.001)
        assertEquals(100.0, vm.uiState.value.gradeFees["g_prep2"]?.monthlyFee ?: -1.0, 0.001)
        assertEquals(180.0, vm.uiState.value.rows.first { it.student.studentId == "st_p6" }.dueAmount, 0.001)
        assertEquals(250.0, vm.uiState.value.rows.first { it.student.studentId == "st_prep1" }.dueAmount, 0.001)
        assertEquals(100.0, vm.uiState.value.rows.first { it.student.studentId == "st_prep2" }.dueAmount, 0.001)

        // Prior month receipt/payment stays completely unchanged (still 120.0, paid=120.0)
        val prevPayment = runBlocking {
            paymentRepo.getPaymentForStudent("st_p6", prevPeriod.year, prevPeriod.monthValue)
        }
        assertEquals(120.0, prevPayment?.amount ?: -1.0, 0.001)
        assertEquals(120.0, prevPayment?.paidAmount ?: -1.0, 0.001)

        // Unsaved changes guard when navigating back
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_input_g_prep2"))
        composeTestRule.onNodeWithTag("grade_fee_input_g_prep2").performTextReplacement("125")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("grade_fees_back_btn").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("unsaved_grade_fees_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stay_on_grade_fees_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("grade_monthly_fees_screen").assertIsDisplayed()

        // Confirm discard & return cleanly to main Collections screen
        composeTestRule.onNodeWithTag("grade_fees_back_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("discard_grade_fees_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_management_screen").assertIsDisplayed()
        // Unsaved fee was NOT saved
        assertEquals(100.0, vm.uiState.value.gradeFees["g_prep2"]?.monthlyFee ?: -1.0, 0.001)
    }

    @Test
    fun scenarios15to17_stageGradeAndSearchableGroupPickersFilterAndAutoClearInUi() {
        val (vm, _) = createFixtureViewModel()

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Filter ViewModel stage to Preparatory for Students tab
        vm.selectStage(EducationalStages.PREPARATORY)
        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()

        // SearchableGroupPickerField -> grp_p6 (primary) MUST NOT be listed; search "التميز"
        composeTestRule.onNodeWithTag("payments_group_filter").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("مجموعة الصباح").assertCountEquals(0)
        composeTestRule.onNodeWithText("مجموعة الفجر").assertIsDisplayed()
        composeTestRule.onNodeWithText("مجموعة التميز").assertIsDisplayed()

        composeTestRule.onNodeWithTag("payments_group_search_input").performTextInput("التميز")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("مجموعة التميز").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("مجموعة الفجر").assertCountEquals(0)

        // Select "مجموعة التميز" (belongs to g_prep1)
        composeTestRule.onNodeWithTag("group_picker_option_grp_prep1_b").performClick()
        composeTestRule.waitForIdle()
        assertEquals("grp_prep1_b", vm.uiState.value.selectedGroupId)

        // Change grade to "الثاني الإعدادي" -> selectedGroupId clears automatically
        composeTestRule.onNodeWithTag("payments_grade_filter").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("الثاني الإعدادي").performClick()
        composeTestRule.waitForIdle()

        assertEquals("g_prep2", vm.uiState.value.selectedGradeId)
        assertNull(vm.uiState.value.selectedGroupId)
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("student_payment_card_st_prep2"))
        composeTestRule.onNodeWithText("حازم وائل").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("ندى محمود").assertCountEquals(0)
    }

    @Test
    fun scenario18_rtlDarkThemeAndCompactSmallScreenRenderCleanlyWithoutPin() {
        val (vm, _) = createFixtureViewModel()

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(density = 1f, fontScale = 1.3f)
                ) {
                    Box(modifier = Modifier.width(320.dp)) {
                        PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("open_grade_subscriptions_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_overview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_students").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_history").assertIsDisplayed()

        composeTestRule.onNodeWithTag("open_grade_subscriptions_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("grade_monthly_fees_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_save_btn_g_prim6"))
        composeTestRule.onNodeWithTag("grade_fee_save_btn_g_prim6").assertIsDisplayed()
    }
}
