package com.example.data.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FinancialPrivacyPinManagerTest {

    private lateinit var context: Context
    private var nowMs: Long = 1_700_000_000_000L
    private val testKey: SecretKey = SecretKeySpec(
        ByteArray(32) { index -> (index * 7 + 13).toByte() },
        "HmacSHA256"
    )
    private val prefsName = "test_financial_privacy_prefs"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        ShadowLog.clear()
    }

    private fun createManager(
        failingKeystore: Boolean = false,
        teacherId: String? = "teacher_pin_unit"
    ): FinancialPrivacyPinManager {
        val provider = FinancialPrivacyPinManager.HmacKeyProvider {
            if (failingKeystore) throw SecurityException("Keystore unavailable")
            testKey
        }
        return FinancialPrivacyPinManager(
            context = context,
            prefsName = prefsName,
            keyProvider = provider,
            clock = { nowMs },
            teacherIdProvider = { teacherId }
        )
    }

    @Test
    fun pinSetup_rejectsShortLongMismatchAndWeakPins() {
        val manager = createManager()
        assertFalse(manager.isPinConfigured())

        // Too short & too long
        assertTrue(manager.createPin("12345", "12345") is PinSetupResult.ValidationError)
        assertTrue(manager.createPin("1234567", "1234567") is PinSetupResult.ValidationError)
        assertTrue(manager.createPin("12a456", "12a456") is PinSetupResult.ValidationError)

        // Mismatch confirmation
        assertTrue(manager.createPin("482913", "482914") is PinSetupResult.ValidationError)

        // Weak PINs
        listOf("000000", "111111", "999999", "123456", "654321", "234567", "876543", "121212", "123123")
            .forEach { weak ->
                val result = manager.createPin(weak, weak)
                assertTrue("Weak PIN '$weak' must be rejected", result is PinSetupResult.ValidationError)
            }

        assertFalse(manager.isPinConfigured())
    }

    @Test
    fun pinSetupAndVerify_storesOnlySaltedHmacNeverPlaintextOrLogcat() {
        val manager = createManager()
        val secretPin = "482917"

        val setup = manager.createPin(secretPin, secretPin)
        assertTrue(setup is PinSetupResult.Success)
        assertTrue(manager.isPinConfigured())

        // Verify SharedPreferences never stores the plaintext PIN
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val serializedValues = prefs.all.values.joinToString("|") { it?.toString().orEmpty() }
        assertFalse("Plaintext PIN must never be stored in SharedPreferences", serializedValues.contains(secretPin))
        val saltKey = prefs.all.keys.firstOrNull { it.endsWith("pin_salt_b64") }
        val digestKey = prefs.all.keys.firstOrNull { it.endsWith("pin_hmac_b64") }
        assertNotNull(saltKey)
        assertNotNull(digestKey)
        assertNotNull(prefs.getString(saltKey!!, null))
        assertNotNull(prefs.getString(digestKey!!, null))

        // Verify correct and wrong PINs
        assertTrue(manager.verifyPin("482918") is PinVerifyResult.WrongPin)
        assertTrue(manager.verifyPin(secretPin) is PinVerifyResult.Success)

        // Verify nothing in ShadowLog contains the PIN
        val logs = ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg}" }
        assertFalse("PIN must never be written to Logcat", logs.contains(secretPin))
    }

    @Test
    fun bruteForceProtection_locksFor30sAfterFiveWrongAttemptsAndEscalatesUpTo15MinutesPersistingRestart() {
        val manager = createManager()
        assertTrue(manager.createPin("739152", "739152") is PinSetupResult.Success)

        // First 4 failures warn with decreasing remaining attempts
        for (attempt in 1..4) {
            val result = manager.verifyPin("000000")
            assertTrue(result is PinVerifyResult.WrongPin)
            assertEquals(5 - attempt, (result as PinVerifyResult.WrongPin).remainingAttemptsBeforeLockout)
        }

        // 5th failure triggers 30s lockout
        val fifth = manager.verifyPin("000000")
        assertTrue(fifth is PinVerifyResult.LockedOut)
        assertEquals(30L, (fifth as PinVerifyResult.LockedOut).remainingSeconds)

        // Even correct PIN must be blocked during lockout, AND lockout survives a fresh manager instance (restart)
        val restartedManager = createManager()
        val blockedRestarted = restartedManager.verifyPin("739152")
        assertTrue(blockedRestarted is PinVerifyResult.LockedOut)
        assertTrue((blockedRestarted as PinVerifyResult.LockedOut).remainingSeconds in 1L..30L)

        // Advance past 30s -> 6th failure -> 60s -> 120s -> 300s -> 600s -> 900s (15 min cap)
        val expectedLockoutsSec = listOf(60L, 120L, 300L, 600L, 900L, 900L)
        var currentLockoutSec = 30L
        expectedLockoutsSec.forEach { expectedSec ->
            nowMs += (currentLockoutSec + 1L) * 1000L
            val nextFail = restartedManager.verifyPin("000000")
            assertTrue("Expected lockout on repeated failure", nextFail is PinVerifyResult.LockedOut)
            assertEquals(expectedSec, (nextFail as PinVerifyResult.LockedOut).remainingSeconds)
            currentLockoutSec = expectedSec
        }

        // Wait past final lockout, then succeed -> resets failure counters
        nowMs += 901_000L
        assertTrue(restartedManager.verifyPin("739152") is PinVerifyResult.Success)
        assertFalse(restartedManager.getLockoutStatus().isLockedOut)
        assertEquals(0, restartedManager.getLockoutStatus().failedAttempts)
    }

    @Test
    fun storageCorruptionAndKeystoreFailure_failClosed() {
        val manager = createManager()
        assertTrue(manager.createPin("592741", "592741") is PinSetupResult.Success)

        // Corrupt digest in SharedPreferences
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val digestKey = prefs.all.keys.first { it.endsWith("pin_hmac_b64") }
        prefs.edit()
            .putString(digestKey, "corrupted-invalid-digest")
            .commit()

        val corruptedResult = manager.verifyPin("592741")
        assertTrue("Corrupted storage must fail closed", corruptedResult is PinVerifyResult.SecurityStorageError)

        // Keystore failure on fresh valid record must also fail closed
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(createManager(failingKeystore = false).createPin("592741", "592741") is PinSetupResult.Success)
        val keystoreBrokenManager = createManager(failingKeystore = true)
        assertTrue(keystoreBrokenManager.verifyPin("592741") is PinVerifyResult.SecurityStorageError)
    }

    @Test
    fun changePin_requiresValidCurrentPinEnforcesLockoutAndRejectsSameOrWeakNewPin() {
        val manager = createManager()
        assertTrue(manager.createPin("369258", "369258") is PinSetupResult.Success)

        // Wrong current PIN fails and increments lockout counter
        val wrongCurrent = manager.changePin("111111", "482759", "482759")
        assertTrue(wrongCurrent is PinChangeResult.CurrentPinWrong)
        assertEquals(4, (wrongCurrent as PinChangeResult.CurrentPinWrong).remainingAttemptsBeforeLockout)

        // Same PIN as current rejected
        val samePin = manager.changePin("369258", "369258", "369258")
        assertTrue(samePin is PinChangeResult.NewPinInvalid)

        // Weak new PIN rejected
        val weakNew = manager.changePin("369258", "123456", "123456")
        assertTrue(weakNew is PinChangeResult.NewPinInvalid)

        // Valid change succeeds and old PIN stops working
        val changed = manager.changePin("369258", "846293", "846293")
        assertTrue(changed is PinChangeResult.Success)
        assertTrue(manager.verifyPin("369258") is PinVerifyResult.WrongPin)
        assertTrue(manager.verifyPin("846293") is PinVerifyResult.Success)
    }
}
