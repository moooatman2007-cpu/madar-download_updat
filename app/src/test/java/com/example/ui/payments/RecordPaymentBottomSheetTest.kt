package com.example.ui.payments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.example.core.model.Student
import com.example.data.repository.ThemeMode
import com.example.ui.theme.StudentManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36])
class RecordPaymentBottomSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleRow(
        due: Double = 150.0,
        paid: Double = 0.0
    ) = PaymentCollectionRow(
        student = Student(
            studentId = "st_sample",
            studentCode = "ST-10",
            fullName = "عبدالرحمن طارق محمد",
            gradeId = "grade_1",
            parentPhone = "01099999999",
            teacherId = "t_test",
            groupId = "grp_a"
        ),
        gradeName = "الصف الأول الإعدادي",
        groupName = "مجموعة الفجر",
        groupId = "grp_a",
        dueAmount = due,
        paidAmount = paid,
        remainingAmount = (due - paid).coerceAtLeast(0.0)
    )

    @Test
    fun modalBottomSheet_rendersAllSectionsWithin85PercentHeight_andStartsEmpty() {
        var confirmedAmount: Double? = -1.0
        var confirmedMethod: String? = null
        var confirmedNote: String? = "unset"

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                Box(modifier = Modifier.fillMaxSize().testTag("test_viewport")) {
                    RecordPaymentBottomSheet(
                        row = sampleRow(due = 150.0, paid = 50.0),
                        busy = false,
                        onDismiss = {},
                        onConfirm = { amount, method, note ->
                            confirmedAmount = amount
                            confirmedMethod = method
                            confirmedNote = note
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("تسجيل دفعة").assertIsDisplayed()
        composeTestRule.onNodeWithText("عبدالرحمن طارق محمد").assertIsDisplayed()
        composeTestRule.onNodeWithTag("record_payment_close_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("record_payment_summary_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("150.00 ج.م").assertIsDisplayed()
        composeTestRule.onNodeWithText("50.00 ج.م").assertIsDisplayed()
        composeTestRule.onNodeWithText("100.00 ج.م").assertIsDisplayed()
        composeTestRule.onNodeWithText("المبلغ المستلم الآن").assertIsDisplayed()
        composeTestRule.onNodeWithText("اتركه فارغًا لتحصيل كامل المبلغ المتبقي.").assertIsDisplayed()
        composeTestRule.onNodeWithText("تحصيل كامل المتبقي · 100.00 ج.م").assertIsDisplayed()

        // Payment method chips
        composeTestRule.onNodeWithTag("payment_method_chip_cash").assertIsSelected()
        composeTestRule.onNodeWithTag("payment_method_chip_bank_transfer").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_method_chip_mobile_wallet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payment_method_chip_other").assertIsDisplayed()

        composeTestRule.onNodeWithTag("record_payment_note_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").assertIsDisplayed().assertIsEnabled()
        composeTestRule.onNodeWithTag("record_payment_cancel_btn").assertIsDisplayed().assertIsEnabled()

        // Verify height <= 85% of viewport
        val viewportBounds = composeTestRule.onNodeWithTag("test_viewport").getUnclippedBoundsInRoot()
        val sheetBounds = composeTestRule.onNodeWithTag("record_payment_sheet_container").getUnclippedBoundsInRoot()
        assertTrue(
            "Sheet height (${sheetBounds.height}) must not exceed 85% of viewport (${viewportBounds.height * 0.85f})",
            sheetBounds.height <= viewportBounds.height * 0.85f + 1.dp
        )

        // Confirm with empty input + selected method -> null amount (full remaining)
        composeTestRule.onNodeWithTag("payment_method_chip_mobile_wallet").performClick()
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").performClick()
        composeTestRule.waitForIdle()

        assertNull(confirmedAmount)
        assertEquals("mobile_wallet", confirmedMethod)
        assertNull(confirmedNote)
    }

    @Test
    fun keyboardConstrainedAndNarrowRtlViewport_keepsConfirmAndCancelVisibleAndClickable() {
        var confirmed = false

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(density = 1f, fontScale = 1.2f)
                ) {
                    // Simulate narrow 320dp screen with IME open (~440dp height left above keyboard)
                    Box(
                        modifier = Modifier
                            .width(320.dp)
                            .height(440.dp)
                            .windowInsetsPadding(WindowInsets(bottom = 0))
                            .testTag("constrained_viewport")
                    ) {
                        RecordPaymentSheetContent(
                            row = sampleRow(due = 250.0, paid = 100.0),
                            busy = false,
                            onDismiss = {},
                            onConfirm = { _, _, _ -> confirmed = true }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val rootBounds = composeTestRule.onRoot().getUnclippedBoundsInRoot()
        val confirmBounds = composeTestRule.onNodeWithTag("record_payment_confirm_btn").getUnclippedBoundsInRoot()
        val cancelBounds = composeTestRule.onNodeWithTag("record_payment_cancel_btn").getUnclippedBoundsInRoot()

        assertTrue(
            "Confirm button bottom (${confirmBounds.bottom}) clipped past root (${rootBounds.bottom})",
            confirmBounds.bottom <= rootBounds.bottom + 1.dp
        )
        assertTrue(
            "Cancel button bottom (${cancelBounds.bottom}) clipped past root (${rootBounds.bottom})",
            cancelBounds.bottom <= rootBounds.bottom + 1.dp
        )

        composeTestRule.onNodeWithTag("record_payment_confirm_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(confirmed)
    }

    @Test
    fun closeAndCancelButtonsTriggerDismiss_andInvalidAmountDisablesConfirm() {
        var dismissCount = 0

        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.LIGHT) {
                RecordPaymentSheetContent(
                    row = sampleRow(due = 200.0, paid = 50.0),
                    busy = false,
                    onDismiss = { dismissCount++ },
                    onConfirm = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("record_payment_amount_input").performTextReplacement("200")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("record_payment_confirm_btn").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("record_payment_close_btn").performClick()
        composeTestRule.onNodeWithTag("record_payment_cancel_btn").performClick()
        composeTestRule.waitForIdle()

        assertEquals(2, dismissCount)
    }
}
