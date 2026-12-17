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
    fun `strand field exposes eight digit semantics and accepts pasted Arabic numerals`() {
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
        composeRule.onNodeWithTag("signup_otp_input").performTextInput("١٢٣٤٥٦٧٨")
        composeRule.waitForIdle()

        assertEquals("12345678", value)
        composeRule.onNodeWithTag("signup_otp_input")
            .assertContentDescriptionEquals("رمز التحقق، 8 من 8 أرقام")
    }

    @Test
    fun `reduced motion snaps the light path without a comet pulse`() = runTest {
        val controller = OtpMotionController()
        controller.update(count = 4, length = 8, reduceMotion = true)

        assertEquals((3f / 7f), controller.lineProgress.value, 0.001f)
        assertEquals((3f / 7f), controller.cometProgress.value, 0.001f)
        assertEquals(1f, controller.pulseProgress.value, 0.001f)
        assertEquals(0f, controller.headOvershootDp.value, 0.001f)
    }

    @Test
    fun `otp normalization rejects non digits and caps length at eight`() {
        assertEquals("12345678", OtpInputState.normalize("1a2 3-4٥678"))
        assertTrue(OtpInputState.isComplete("12345678"))
        assertFalse(OtpInputState.isComplete("1234567"))
        assertFalse(OtpInputState.isComplete("1234567a"))
    }
}
