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
import com.example.ui.auth.StrandOtpInput
import com.example.ui.auth.OtpMotionController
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
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xhdpi")
class OtpInputUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `strand field exposes six digit semantics and accepts pasted Arabic numerals`() {
        var value by mutableStateOf("")
        composeRule.setContent {
            StudentManagerTheme {
                StrandOtpInput(
                    value = value,
                    onValueChange = { value = it },
                    enabled = true,
                    isError = false,
                    reduceMotion = false,
                    shakeKey = null
                )
            }
        }

        composeRule.onNodeWithTag("signup_otp_input").assertIsDisplayed()
        composeRule.onNodeWithTag("signup_otp_input").performTextInput("١٢٣٤٥٦")
        composeRule.waitForIdle()

        assertEquals("123456", value)
        composeRule.onNodeWithTag("signup_otp_input")
            .assertContentDescriptionEquals("رمز التحقق، 6 من 6 أرقام")
    }

    @Test
    fun `reduced motion snaps the light path without a comet pulse`() = runTest {
        val controller = OtpMotionController()
        controller.update(count = 4, length = 6, reduceMotion = true)

        assertEquals(0.6f, controller.lineProgress.value, 0.001f)
        assertEquals(0.6f, controller.cometProgress.value, 0.001f)
        assertEquals(1f, controller.pulseProgress.value, 0.001f)
        assertEquals(0f, controller.headOvershootDp.value, 0.001f)
    }

    @Test
    fun `otp normalization rejects non digits and caps length at six`() {
        assertEquals("123456", OtpInputState.normalize("1a2 3-4٥678"))
        assertTrue(OtpInputState.isComplete("123456"))
        assertFalse(OtpInputState.isComplete("12345"))
        assertFalse(OtpInputState.isComplete("12345a"))
    }
}
