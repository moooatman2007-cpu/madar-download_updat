package com.example.ui.payments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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
import com.example.ui.theme.StudentManagerTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class PaymentManagementScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun createViewModel(): PaymentManagementViewModel {
        val period = YearMonth.now()
        val gradeRepo = MockGradeRepository()
        val students = listOf(
            Student("st_1", "ST-1", "أحمد خالد منصور", "grade_1", "01011111111", teacherId = "t_test", groupId = "grp_a"),
            Student("st_2", "ST-2", "سارة محمود فتحي", "grade_1", "01022222222", teacherId = "t_test", groupId = "grp_a"),
            Student("st_3", "ST-3", "يوسف علي حسن", "grade_2", "01033333333", teacherId = "t_test", groupId = "grp_b")
        )
        val groups = listOf(
            Group("grp_a", "t_test", "grade_1", "مجموعة الفجر", startTime = "16:00", endTime = "17:30"),
            Group("grp_b", "t_test", "grade_2", "مجموعة النور", startTime = "18:00", endTime = "19:30")
        )
        val payments = listOf(
            LessonPayment("p1", "st_1", "t_test", year = period.year, month = period.monthValue, amount = 300.0, paidAmount = 300.0, isPaid = true),
            LessonPayment("p2", "st_2", "t_test", year = period.year, month = period.monthValue, amount = 250.0, paidAmount = 100.0, isPaid = false),
            LessonPayment("p3", "st_3", "t_test", year = period.year, month = period.monthValue, amount = 200.0, paidAmount = 0.0, isPaid = false)
        )

        return PaymentManagementViewModel(
            studentRepository = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students),
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(initialGroups = groups),
            paymentRepository = MockPaymentRepository(payments),
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t_test", fullName = "أستاذ محمد", accountStatus = "active"))
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun RecordPaymentSheetPreviewFrame(viewModel: PaymentManagementViewModel) {
        val sampleRow = PaymentCollectionRow(
            student = Student("st_2", "ST-2", "سارة محمود فتحي", "grade_1", "01022222222", teacherId = "t_test", groupId = "grp_a"),
            gradeName = "الصف الأول الإعدادي",
            groupName = "مجموعة الفجر",
            groupId = "grp_a",
            dueAmount = 250.0,
            paidAmount = 100.0,
            remainingAmount = 150.0
        )
        Box(modifier = Modifier.fillMaxSize()) {
            PaymentManagementScreen(onNavigateBack = {}, viewModel = viewModel)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BottomSheetDefaults.ScrimColor),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        BottomSheetDefaults.DragHandle(
                            width = 36.dp,
                            height = 4.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        RecordPaymentSheetContent(
                            row = sampleRow,
                            busy = false,
                            onDismiss = {},
                            onConfirm = { _, _, _ -> }
                        )
                    }
                }
            }
        }
    }

    @Test
    fun capturePaymentsRedesignedPreviews_lightTheme() {
        val vm = createViewModel()
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/payments_overview_unlocked.png")

        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/payments_students_tab.png")

        composeTestRule.onNodeWithTag("payments_tab_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/payments_history_tab.png")
    }

    @Test
    fun capturePaymentsRedesignedPreview_darkTheme() {
        val vm = createViewModel()
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                PaymentManagementScreen(onNavigateBack = {}, viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/payments_overview_dark.png")
    }

    @Test
    fun captureRecordPaymentBottomSheet_lightTheme() {
        val vm = createViewModel()
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                RecordPaymentSheetPreviewFrame(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/record_payment_sheet_light.png")
    }

    @Test
    fun captureRecordPaymentBottomSheet_darkTheme() {
        val vm = createViewModel()
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                RecordPaymentSheetPreviewFrame(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/record_payment_sheet_dark.png")
    }
}
