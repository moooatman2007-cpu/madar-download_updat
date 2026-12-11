package com.example.ui.payments

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.EducationalStages
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.Group
import com.example.core.model.GroupDay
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/**
 * UI & Privacy tests covering mandatory scenarios 15-19:
 * - Stage / Grade / Searchable Group picker filtering & auto-clear
 * - RTL Arabic Light/Dark themes and compact 320dp + large font scaling
 * - 6-digit PIN privacy enforcement across GradeMonthlyFeesScreen & PaymentManagementScreen
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36])
class GradeSubscriptionsAndPickersUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private val prefsName = "test_grade_subscriptions_ui_prefs"
    private val testKey = SecretKeySpec(ByteArray(32) { (it + 17).toByte() }, "HmacSHA256")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun createPinManager(): FinancialPrivacyPinManager {
        return FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider { testKey }
        )
    }

    private fun createFixtureViewModel(pinManager: FinancialPrivacyPinManager = createPinManager()): PaymentManagementViewModel {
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
            initialGradeFees = listOf(
                GradeMonthlyFee("t_ui", "g_prep1", monthlyFee = 250.0, syncStatus = GradeMonthlyFeeSyncStatus.SYNCED),
                GradeMonthlyFee("t_ui", "g_prep2", monthlyFee = 100.0, syncStatus = GradeMonthlyFeeSyncStatus.PENDING)
            ),
            studentRepository = studentRepo,
            teacherIdProvider = { "t_ui" }
        )
        return PaymentManagementViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = groupRepo,
            paymentRepository = paymentRepo,
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t_ui", fullName = "أ. طارق")),
            pinManager = pinManager
        )
    }

    private fun enterPin(pin: String) {
        pin.forEach { d ->
            composeTestRule.onNodeWithTag("pin_key_$d").performClick()
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun scenario19_gradeFeesScreenEnforcesPinPrivacyThenAllowsConfiguringFees() {
        val pinManager = createPinManager().apply { createPin("482917", "482917") }
        val vm = createFixtureViewModel(pinManager)

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Open «إعداد اشتراكات الصفوف» while LOCKED
        composeTestRule.onNodeWithTag("open_grade_subscriptions_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("grade_monthly_fees_screen").assertIsDisplayed()

        // Privacy strictly enforced: neither 250.00 nor 100.00 appears while locked
        composeTestRule.onAllNodesWithText("250.00", substring = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithText("100.00", substring = true).assertCountEquals(0)
        composeTestRule.onNodeWithTag("grade_fees_unlock_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Unlock with 6-digit PIN
        enterPin("482917")

        // Configured amounts are now visible
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_card_g_prep1"))
        composeTestRule.onNodeWithText("الاشتراك الحالي: 250.00 ج.م").assertIsDisplayed()

        // Configure previously unconfigured primary grade g_prim6 -> 180 EGP and save
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_card_g_prim6"))
        composeTestRule.onNodeWithTag("grade_fee_input_g_prim6").performTextReplacement("180")
        composeTestRule.onNodeWithTag("grade_fee_save_btn_g_prim6").performClick()
        composeTestRule.waitForIdle()

        assertEquals(180.0, vm.uiState.value.gradeFees["g_prim6"]?.monthlyFee ?: -1.0, 0.001)
        assertEquals(180.0, vm.uiState.value.rows.first { it.student.studentId == "st_p6" }.dueAmount, 0.001)
    }

    @Test
    fun scenarios15to17_stageGradeAndSearchableGroupPickersFilterAndAutoClearInUi() {
        val pinManager = createPinManager().apply { createPin("482917", "482917") }
        val vm = createFixtureViewModel(pinManager)

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Go to Students & Collections tab
        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()

        // Scenario 16: Open SearchableGroupPickerField -> grp_p6 (primary) MUST NOT be listed; search "التميز"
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

        // Scenario 17: Change grade to "الثاني الإعدادي" -> selectedGroupId clears automatically
        composeTestRule.onNodeWithTag("payments_grade_filter").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("الثاني الإعدادي").performClick()
        composeTestRule.waitForIdle()

        assertEquals("g_prep2", vm.uiState.value.selectedGradeId)
        assertNull(vm.uiState.value.selectedGroupId)
        composeTestRule.onNodeWithText("حازم وائل").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("ندى محمود").assertCountEquals(0)
    }

    @Test
    fun scenario18_rtlDarkThemeAndCompactSmallScreenRenderCleanly() {
        val pinManager = createPinManager().apply { createPin("482917", "482917") }
        val vm = createFixtureViewModel(pinManager)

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

        // Button "إعداد اشتراكات الصفوف" is visible and accessible on compact screen dark RTL
        composeTestRule.onNodeWithTag("open_grade_subscriptions_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("إعداد اشتراكات الصفوف").assertIsDisplayed()
        composeTestRule.onNodeWithTag("grade_fees_list").performScrollToNode(hasTestTag("grade_fee_card_g_prep1"))
        composeTestRule.onNodeWithText("الأول الإعدادي").assertIsDisplayed()

        // Privacy stays enforced even in Dark Mode RTL
        composeTestRule.onAllNodesWithText("250.00", substring = true).assertCountEquals(0)

        // Navigate back inside screen works cleanly
        composeTestRule.onNodeWithTag("grade_fees_back_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payment_management_screen").assertIsDisplayed()
    }
}
