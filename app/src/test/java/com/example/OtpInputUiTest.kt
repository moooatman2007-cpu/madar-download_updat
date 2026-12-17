package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import com.example.ui.auth.OtpInputState
import com.example.ui.auth.OtpMotionController
import com.example.ui.auth.VerificationSealOtpInput
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h780dp-xhdpi")
class OtpInputUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `verification seal exposes eight digit semantics and accepts pasted Arabic numerals`() {
        var value by mutableStateOf("")
        composeRule.setContent {
            StudentManagerTheme {
                VerificationSealOtpInput(
                    value = value,
                    onValueChange = { value = it },
                    enabled = true,
                    isVerifying = false,
                    isSuccess = false,
                    errorGeneration = 0,
                    reduceMotion = false,
                    successColor = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                    onErrorDrainComplete = {},
                    onSuccessAnimationFinished = {}
                )
            }
        }

        composeRule.onNodeWithTag("signup_otp_input").performTextInput("١٢٣٤٥٦٧٨")
        composeRule.waitForIdle()

        assertEquals("12345678", value)
        composeRule.onNodeWithTag("signup_otp_input")
            .assertContentDescriptionEquals("رمز التحقق، 8 من 8 أرقام")
    }

    @Test
    fun `reduced motion snaps arcs without pulse or shake`() = runTest {
        val controller = OtpMotionController(length = 8)
        controller.updateTyping(
            count = 5,
            reduceMotion = true,
            isVerifying = false,
            isSuccess = false
        )

        for (i in 0 until 5) {
            assertEquals(1f, controller.arcFills[i].value, 0.001f)
        }
        for (i in 5 until 8) {
            assertEquals(0f, controller.arcFills[i].value, 0.001f)
        }
        assertEquals(0f, controller.nextArcPulse.value, 0.001f)
        assertEquals(0f, controller.errorShakeDp.value, 0.001f)
    }

    @Test
    fun `reduced motion success completes circle and checkmark immediately`() = runTest {
        val controller = OtpMotionController(length = 8)
        controller.playSuccessSequence(reduceMotion = true)

        assertEquals(1f, controller.gapCloseProgress.value, 0.001f)
        assertEquals(1f, controller.digitsCollapseProgress.value, 0.001f)
        assertEquals(1f, controller.checkTrimProgress.value, 0.001f)
    }

    @Test
    fun `otp normalization rejects non digits, caps length at eight, and masks email`() {
        assertEquals("12345678", OtpInputState.normalize("1a2 3-4٥67890"))
        assertTrue(OtpInputState.isComplete("12345678"))
        assertFalse(OtpInputState.isComplete("1234567"))
        assertFalse(OtpInputState.isComplete("1234567a"))
        assertEquals("te****@madar.app", OtpInputState.maskEmail("teacher@madar.app"))
    }
}
