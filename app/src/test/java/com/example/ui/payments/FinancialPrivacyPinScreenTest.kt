package com.example.ui.payments

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.ThemeMode
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.PinChangeResult
import com.example.data.security.PinSetupResult
import com.example.data.security.PinVerifyResult
import com.example.ui.theme.StudentManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp", sdk = [36])
class FinancialPrivacyPinScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun ComposeContentTestRule.enterDigits(digits: String) {
        digits.forEach { ch ->
            onNodeWithTag("pin_key_$ch").performClick()
        }
        waitForIdle()
    }

    private fun assertDotStates(filledCount: Int) {
        for (i in 0 until FinancialPrivacyPinManager.PIN_LENGTH) {
            val expectedState = if (i < filledCount) "مملوء" else "فارغ"
            composeTestRule.onNodeWithTag("pin_dot_$i").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expectedState)
            )
        }
    }

    private fun createPinManager(
        preconfiguredPin: String? = null
    ): Pair<FinancialPrivacyPinManager, String> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "pin_screen_test_${UUID.randomUUID()}"
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        val key = SecretKeySpec(ByteArray(32) { idx -> (idx * 7 + 19).toByte() }, "HmacSHA256")
        val manager = FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider { key },
            teacherIdProvider = { "teacher_screen_test" }
        )
        if (preconfiguredPin != null) {
            manager.createPin(preconfiguredPin, preconfiguredPin)
        }
        return manager to prefsName
    }

    @Test
    fun pinScreen_hasNoTextFieldOrSoftKeyboardEditableSemantics_inAllModes() {
        var mode by mutableStateOf(PinScreenMode.CREATE)
        composeTestRule.setContent {
            StudentManagerTheme {
                FinancialPrivacyPinScreen(
                    mode = mode,
                    pinError = null,
                    lockoutRemainingSeconds = 0L,
                    onRefreshLockout = {},
                    onClearError = {},
                    onDismiss = {},
                    onCreatePin = { _, _ -> false },
                    onUnlock = { false },
                    onVerifyCurrentPin = { false },
                    onChangePin = { _, _, _ -> false }
                )
            }
        }
        composeTestRule.waitForIdle()

        PinScreenMode.entries.forEach { targetMode ->
            composeTestRule.runOnUiThread { mode = targetMode }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("financial_pin_screen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pin_keypad").assertIsDisplayed()
            composeTestRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
                .assertCountEquals(0)
        }
    }

    @Test
    fun createPinFlow_fillsDots_rejectsWeakAndMismatch_andNeverStoresPlaintextPin() {
        val (manager, prefsName) = createPinManager(preconfiguredPin = null)
        var pinError by mutableStateOf<String?>(null)
        var dismissed = false

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    FinancialPrivacyPinScreen(
                        mode = PinScreenMode.CREATE,
                        pinError = pinError,
                        lockoutRemainingSeconds = 0L,
                        onRefreshLockout = {},
                        onClearError = { pinError = null },
                        onDismiss = { dismissed = true },
                        onCreatePin = { pin, confirm ->
                            when (val res = manager.createPin(pin, confirm)) {
                                is PinSetupResult.Success -> true
                                is PinSetupResult.ValidationError -> {
                                    pinError = res.messageAr
                                    false
                                }
                                is PinSetupResult.SecurityStorageError -> {
                                    pinError = res.messageAr
                                    false
                                }
                            }
                        },
                        onUnlock = { false },
                        onVerifyCurrentPin = { false },
                        onChangePin = { _, _, _ -> false }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إنشاء رمز الخصوصية")
        assertDotStates(filledCount = 0)

        // 1. Weak sequential PIN rejected immediately on 6th digit
        composeTestRule.enterDigits("123456")
        composeTestRule.onNodeWithTag("totals_pin_error").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إنشاء رمز الخصوصية")
        assertDotStates(filledCount = 0)

        // 2. Test backspace and clear buttons on dots
        composeTestRule.enterDigits("482")
        assertDotStates(filledCount = 3)
        composeTestRule.onNodeWithTag("pin_key_backspace").performClick()
        composeTestRule.waitForIdle()
        assertDotStates(filledCount = 2)
        composeTestRule.onNodeWithTag("pin_key_clear").performClick()
        composeTestRule.waitForIdle()
        assertDotStates(filledCount = 0)

        // 3. Valid 6-digit PIN auto-advances to confirmation stage
        composeTestRule.enterDigits("482917")
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("تأكيد رمز الخصوصية")
        assertDotStates(filledCount = 0)

        // 4. Mismatched confirmation shows clear error and clears dots
        composeTestRule.enterDigits("918273")
        composeTestRule.onNodeWithTag("totals_pin_error").assertTextEquals("الرمزان غير متطابقين. أعد المحاولة.")
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("تأكيد رمز الخصوصية")
        assertDotStates(filledCount = 0)

        // 5. Matching confirmation saves PIN and dismisses screen
        composeTestRule.enterDigits("482917")
        assertTrue(dismissed)
        assertTrue(manager.isPinConfigured())
        assertTrue(manager.verifyPin("482917") is PinVerifyResult.Success)

        // 6. Verify SharedPreferences has NO plaintext PIN stored anywhere
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsMap = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).all
        assertTrue(prefsMap.keys.any { it.endsWith("pin_salt_b64") })
        assertTrue(prefsMap.keys.any { it.endsWith("pin_hmac_b64") })
        assertFalse(prefsMap.values.any { it.toString().contains("482917") })
    }

    @Test
    fun unlockFlow_verifiesPin_rejectsWrongPin_andEnforcesLockout() {
        val (manager, _) = createPinManager(preconfiguredPin = "739152")
        var pinError by mutableStateOf<String?>(null)
        var lockoutSeconds by mutableLongStateOf(0L)
        var unlocked = false

        composeTestRule.setContent {
            StudentManagerTheme {
                FinancialPrivacyPinScreen(
                    mode = PinScreenMode.UNLOCK,
                    pinError = pinError,
                    lockoutRemainingSeconds = lockoutSeconds,
                    onRefreshLockout = {
                        lockoutSeconds = manager.getLockoutStatus().remainingSeconds
                    },
                    onClearError = { pinError = null },
                    onDismiss = {},
                    onCreatePin = { _, _ -> false },
                    onUnlock = { candidate ->
                        when (val res = manager.verifyPin(candidate)) {
                            is PinVerifyResult.Success -> {
                                unlocked = true
                                pinError = null
                                lockoutSeconds = 0L
                                true
                            }
                            is PinVerifyResult.WrongPin -> {
                                pinError = "رمز PIN غير صحيح. المحاولات المتبقية: ${res.remainingAttemptsBeforeLockout}"
                                false
                            }
                            is PinVerifyResult.LockedOut -> {
                                lockoutSeconds = res.remainingSeconds
                                pinError = "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد ${res.remainingSeconds} ثانية."
                                false
                            }
                            else -> false
                        }
                    },
                    onVerifyCurrentPin = { false },
                    onChangePin = { _, _, _ -> false }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("إدخال رمز الخصوصية")

        // 4 failed attempts keep PIN locked and show remaining attempts
        repeat(4) {
            composeTestRule.enterDigits("111222")
            assertFalse(unlocked)
            assertDotStates(filledCount = 0)
            composeTestRule.onNodeWithTag("totals_pin_error").assertIsDisplayed()
        }

        // 5th failed attempt triggers brute-force lockout & disables keypad digits
        composeTestRule.enterDigits("111222")
        assertTrue(lockoutSeconds > 0L)
        composeTestRule.onNodeWithTag("pin_key_0").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("pin_key_5").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("pin_key_backspace").assertIsNotEnabled()

        // Verify fresh screen with configured PIN unlocks immediately on 6th digit
        composeTestRule.runOnUiThread {
            lockoutSeconds = 0L
            pinError = null
        }
        manager.resetPinAfterVerifiedReauth()
        manager.createPin("739152", "739152")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pin_key_7").assertIsEnabled()
        composeTestRule.enterDigits("739152")
        assertTrue(unlocked)
    }

    @Test
    fun changePinFlow_verifiesOldPinFirst_rejectsSameAsOld_andUpdatesStoredPin() {
        val (manager, _) = createPinManager(preconfiguredPin = "482917")
        var pinError by mutableStateOf<String?>(null)
        var lockoutSeconds by mutableLongStateOf(0L)
        var dismissed = false

        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    FinancialPrivacyPinScreen(
                        mode = PinScreenMode.CHANGE,
                        pinError = pinError,
                        lockoutRemainingSeconds = lockoutSeconds,
                        onRefreshLockout = {
                            lockoutSeconds = manager.getLockoutStatus().remainingSeconds
                        },
                        onClearError = { pinError = null },
                        onDismiss = { dismissed = true },
                        onCreatePin = { _, _ -> false },
                        onUnlock = { false },
                        onVerifyCurrentPin = { current ->
                            when (val res = manager.verifyPin(current)) {
                                is PinVerifyResult.Success -> {
                                    pinError = null
                                    true
                                }
                                is PinVerifyResult.WrongPin -> {
                                    pinError = "الرمز الحالي غير صحيح. المحاولات المتبقية: ${res.remainingAttemptsBeforeLockout}"
                                    false
                                }
                                is PinVerifyResult.LockedOut -> {
                                    lockoutSeconds = res.remainingSeconds
                                    pinError = "تم قفل المحاولات مؤقتًا."
                                    false
                                }
                                else -> false
                            }
                        },
                        onChangePin = { current, newPin, confirm ->
                            when (val res = manager.changePin(current, newPin, confirm)) {
                                is PinChangeResult.Success -> true
                                is PinChangeResult.CurrentPinWrong -> {
                                    pinError = "الرمز الحالي غير صحيح."
                                    false
                                }
                                is PinChangeResult.NewPinInvalid -> {
                                    pinError = res.messageAr
                                    false
                                }
                                else -> false
                            }
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("تغيير رمز الخصوصية")

        // 1. Wrong current PIN blocks moving to new PIN step
        composeTestRule.enterDigits("999111")
        composeTestRule.onNodeWithTag("totals_pin_error").assertIsDisplayed()
        assertDotStates(filledCount = 0)

        // 2. Correct current PIN unlocks step 2 (enter new PIN)
        composeTestRule.enterDigits("482917")

        // 3. Reusing old PIN rejected locally
        composeTestRule.enterDigits("482917")
        composeTestRule.onNodeWithTag("totals_pin_error")
            .assertTextEquals("يجب أن يختلف الرمز الجديد عن الرمز الحالي.")

        // 4. Valid new PIN -> confirm new PIN
        composeTestRule.enterDigits("839204")
        composeTestRule.onNodeWithTag("pin_screen_title").assertTextEquals("تأكيد رمز الخصوصية")

        composeTestRule.enterDigits("839204")
        assertTrue(dismissed)
        assertTrue(manager.verifyPin("482917") is PinVerifyResult.WrongPin)
        assertTrue(manager.verifyPin("839204") is PinVerifyResult.Success)
    }

    @Test
    fun pinScreen_rendersCleanlyInDarkThemeRtlAndCompact320dpViewport() {
        composeTestRule.setContent {
            StudentManagerTheme(themeMode = ThemeMode.DARK) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(density = 1f, fontScale = 1.25f)
                ) {
                    Box(modifier = Modifier.width(320.dp)) {
                        FinancialPrivacyPinScreen(
                            mode = PinScreenMode.UNLOCK,
                            pinError = null,
                            lockoutRemainingSeconds = 0L,
                            onRefreshLockout = {},
                            onClearError = {},
                            onDismiss = {},
                            onCreatePin = { _, _ -> false },
                            onUnlock = { false },
                            onVerifyCurrentPin = { false },
                            onChangePin = { _, _, _ -> false }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("financial_pin_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pin_dots_row").assertIsDisplayed()
        for (digit in 0..9) {
            composeTestRule.onNodeWithTag("pin_key_$digit").assertIsDisplayed()
        }
        composeTestRule.onNodeWithTag("pin_key_clear").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pin_key_backspace").assertIsDisplayed()
        assertEquals(6, FinancialPrivacyPinManager.PIN_LENGTH)
    }
}
