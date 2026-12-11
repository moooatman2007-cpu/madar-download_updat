package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import kotlin.math.ceil

sealed interface PinValidationResult {
    data object Valid : PinValidationResult
    data class Invalid(val messageAr: String) : PinValidationResult
}

sealed interface PinSetupResult {
    data object Success : PinSetupResult
    data class ValidationError(val messageAr: String) : PinSetupResult
    data class SecurityStorageError(val messageAr: String) : PinSetupResult
}

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data object NotConfigured : PinVerifyResult
    data class WrongPin(val remainingAttemptsBeforeLockout: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Long) : PinVerifyResult
    data class SecurityStorageError(val messageAr: String) : PinVerifyResult
}

sealed interface PinChangeResult {
    data object Success : PinChangeResult
    data object NotConfigured : PinChangeResult
    data class CurrentPinWrong(val remainingAttemptsBeforeLockout: Int) : PinChangeResult
    data class LockedOut(val remainingSeconds: Long) : PinChangeResult
    data class NewPinInvalid(val messageAr: String) : PinChangeResult
    data class SecurityStorageError(val messageAr: String) : PinChangeResult
}

data class PinLockoutStatus(
    val isLockedOut: Boolean,
    val remainingSeconds: Long,
    val failedAttempts: Int,
    val lockoutTier: Int
)

/**
 * Local cryptographic manager for the 6-digit financial privacy PIN.
 *
 * Security invariants:
 * - Never stores plaintext PIN or sends it to Room, Outbox, Supabase, DataStore, or Logcat.
 * - Uses a non-exportable Android Keystore HMAC-SHA256 key combined with a random 32-byte salt.
 * - Compares digests in constant time via [MessageDigest.isEqual].
 * - Fails closed if Keystore or stored cryptographic metadata is unavailable or corrupted.
 * - Persists failed attempt counts and progressive lockout deadlines across process restarts.
 */
class FinancialPrivacyPinManager(
    context: Context,
    prefsName: String = DEFAULT_PREFS_NAME,
    private val keyProvider: HmacKeyProvider = AndroidKeystoreHmacKeyProvider(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom()
) {

    fun interface HmacKeyProvider {
        fun getOrCreateHmacKey(): SecretKey
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    fun isPinConfigured(): Boolean {
        val hasSalt = !prefs.getString(KEY_SALT_B64, null).isNullOrBlank()
        val hasDigest = !prefs.getString(KEY_DIGEST_B64, null).isNullOrBlank()
        val flagged = prefs.getBoolean(KEY_CONFIGURED, false)
        return flagged || (hasSalt && hasDigest)
    }

    fun getLockoutStatus(): PinLockoutStatus {
        val now = clock()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        val remainingMs = (lockoutUntil - now).coerceAtLeast(0L)
        val remainingSeconds = if (remainingMs > 0L) ceil(remainingMs / 1000.0).toLong().coerceAtLeast(1L) else 0L
        return PinLockoutStatus(
            isLockedOut = remainingSeconds > 0L,
            remainingSeconds = remainingSeconds,
            failedAttempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0),
            lockoutTier = prefs.getInt(KEY_LOCKOUT_TIER, 0)
        )
    }

    fun validateNewPin(pin: String, confirmPin: String): PinValidationResult {
        if (pin.length != PIN_LENGTH || !pin.all { it in '0'..'9' }) {
            return PinValidationResult.Invalid("يجب أن يتكون رمز الخصوصية من 6 أرقام بالضبط.")
        }
        if (confirmPin.length != PIN_LENGTH || !confirmPin.all { it in '0'..'9' }) {
            return PinValidationResult.Invalid("يرجى تأكيد رمز الخصوصية بإدخال 6 أرقام.")
        }
        if (pin != confirmPin) {
            return PinValidationResult.Invalid("الرمزان غير متطابقين. أعد الإدخال بدقة.")
        }
        if (isWeakPin(pin)) {
            return PinValidationResult.Invalid("هذا الرمز ضعيف ويسهل تخمينه. اختر 6 أرقام غير متكررة أو متسلسلة.")
        }
        return PinValidationResult.Valid
    }

    fun createPin(pin: String, confirmPin: String): PinSetupResult {
        if (isPinConfigured()) {
            return PinSetupResult.ValidationError("يوجد رمز خصوصية مسجّل بالفعل. استخدم خيار تغيير الرمز.")
        }
        return storeValidatedPin(pin, confirmPin)
    }

    fun verifyPin(candidatePin: String): PinVerifyResult {
        if (!isPinConfigured()) {
            return PinVerifyResult.NotConfigured
        }

        val lockout = getLockoutStatus()
        if (lockout.isLockedOut) {
            return PinVerifyResult.LockedOut(lockout.remainingSeconds)
        }

        if (candidatePin.length != PIN_LENGTH || !candidatePin.all { it in '0'..'9' }) {
            return recordFailureResult()
        }

        val saltB64 = prefs.getString(KEY_SALT_B64, null)
        val digestB64 = prefs.getString(KEY_DIGEST_B64, null)
        if (saltB64.isNullOrBlank() || digestB64.isNullOrBlank()) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        val saltBytes = try {
            Base64.decode(saltB64, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }
        val storedDigest = try {
            Base64.decode(digestB64, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        if (saltBytes.size < MIN_SALT_BYTES || storedDigest.size != HMAC_SHA256_BYTES) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        val computedDigest = try {
            computeHmac(saltBytes, candidatePin)
        } catch (_: Throwable) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        return if (MessageDigest.isEqual(computedDigest, storedDigest)) {
            clearLockoutState()
            PinVerifyResult.Success
        } else {
            recordFailureResult()
        }
    }

    fun changePin(currentPin: String, newPin: String, confirmNewPin: String): PinChangeResult {
        if (!isPinConfigured()) {
            return PinChangeResult.NotConfigured
        }
        return when (val verify = verifyPin(currentPin)) {
            is PinVerifyResult.NotConfigured -> PinChangeResult.NotConfigured
            is PinVerifyResult.LockedOut -> PinChangeResult.LockedOut(verify.remainingSeconds)
            is PinVerifyResult.WrongPin -> PinChangeResult.CurrentPinWrong(verify.remainingAttemptsBeforeLockout)
            is PinVerifyResult.SecurityStorageError -> PinChangeResult.SecurityStorageError(verify.messageAr)
            is PinVerifyResult.Success -> {
                if (newPin == currentPin) {
                    return PinChangeResult.NewPinInvalid("يجب أن يختلف الرمز الجديد عن الرمز الحالي.")
                }
                when (val setup = storeValidatedPin(newPin, confirmNewPin)) {
                    is PinSetupResult.Success -> PinChangeResult.Success
                    is PinSetupResult.ValidationError -> PinChangeResult.NewPinInvalid(setup.messageAr)
                    is PinSetupResult.SecurityStorageError -> PinChangeResult.SecurityStorageError(setup.messageAr)
                }
            }
        }
    }

    /**
     * Clears the old PIN material ONLY after caller has verified teacher re-authentication
     * (e.g. via active Supabase Auth credentials). Callers must immediately require creating
     * a new 6-digit PIN and must never reveal protected amounts while unconfigured/locked.
     */
    fun resetPinAfterVerifiedReauth() {
        prefs.edit()
            .remove(KEY_SALT_B64)
            .remove(KEY_DIGEST_B64)
            .putBoolean(KEY_CONFIGURED, false)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
            .putInt(KEY_LOCKOUT_TIER, 0)
            .commit()
    }

    private fun storeValidatedPin(pin: String, confirmPin: String): PinSetupResult {
        when (val validation = validateNewPin(pin, confirmPin)) {
            is PinValidationResult.Invalid -> return PinSetupResult.ValidationError(validation.messageAr)
            is PinValidationResult.Valid -> Unit
        }

        return try {
            val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
            val digest = computeHmac(salt, pin)
            val saved = prefs.edit()
                .putString(KEY_SALT_B64, Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString(KEY_DIGEST_B64, Base64.encodeToString(digest, Base64.NO_WRAP))
                .putBoolean(KEY_CONFIGURED, true)
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                .putInt(KEY_LOCKOUT_TIER, 0)
                .commit()
            if (saved) {
                PinSetupResult.Success
            } else {
                PinSetupResult.SecurityStorageError(STORAGE_ERROR_AR)
            }
        } catch (_: Throwable) {
            PinSetupResult.SecurityStorageError(STORAGE_ERROR_AR)
        }
    }

    private fun computeHmac(salt: ByteArray, pin: String): ByteArray {
        val secretKey = keyProvider.getOrCreateHmacKey()
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(secretKey)
        mac.update(DOMAIN_SEPARATOR)
        mac.update(salt)
        mac.update(':'.code.toByte())
        mac.update(pin.toByteArray(Charsets.UTF_8))
        return mac.doFinal()
    }

    private fun recordFailureResult(): PinVerifyResult {
        val nextAttempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        return if (nextAttempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
            val nextTier = (prefs.getInt(KEY_LOCKOUT_TIER, 0) + 1).coerceAtLeast(1)
            val durationMs = lockoutDurationMsForTier(nextTier)
            val lockoutUntil = clock() + durationMs
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, nextAttempts)
                .putInt(KEY_LOCKOUT_TIER, nextTier)
                .putLong(KEY_LOCKOUT_UNTIL_MS, lockoutUntil)
                .commit()
            val seconds = ceil(durationMs / 1000.0).toLong().coerceAtLeast(1L)
            PinVerifyResult.LockedOut(seconds)
        } else {
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, nextAttempts)
                .commit()
            PinVerifyResult.WrongPin(MAX_ATTEMPTS_BEFORE_LOCKOUT - nextAttempts)
        }
    }

    private fun clearLockoutState() {
        prefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
            .putInt(KEY_LOCKOUT_TIER, 0)
            .commit()
    }

    private class AndroidKeystoreHmacKeyProvider : HmacKeyProvider {
        @Synchronized
        override fun getOrCreateHmacKey(): SecretKey {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_HMAC_SHA256,
                ANDROID_KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN
            )
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        }
    }

    companion object {
        const val PIN_LENGTH = 6
        const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5
        const val DEFAULT_PREFS_NAME = "madar_financial_privacy_prefs"

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "madar_financial_pin_hmac_key"
        private const val HMAC_ALGORITHM = "HmacSHA256"
        private const val HMAC_SHA256_BYTES = 32
        private const val SALT_BYTES = 32
        private const val MIN_SALT_BYTES = 16
        private val DOMAIN_SEPARATOR = "MADAR_FIN_PIN_V1:".toByteArray(Charsets.UTF_8)

        private const val KEY_SALT_B64 = "pin_salt_b64"
        private const val KEY_DIGEST_B64 = "pin_hmac_b64"
        private const val KEY_CONFIGURED = "pin_configured"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL_MS = "lockout_until_ms"
        private const val KEY_LOCKOUT_TIER = "lockout_tier"

        private const val STORAGE_ERROR_AR =
            "تعذر التحقق من وحدة الأمان المحلية. تظل المبالغ مخفية لحمايتك."

        private val WEAK_EXPLICIT_PINS = setOf(
            "000000", "111111", "222222", "333333", "444444",
            "555555", "666666", "777777", "888888", "999999",
            "012345", "123456", "234567", "345678", "456789",
            "987654", "876543", "765432", "654321", "543210",
            "123123", "112233", "121212", "001122", "102030"
        )

        fun lockoutDurationMsForTier(tier: Int): Long = when {
            tier <= 1 -> 30_000L
            tier == 2 -> 60_000L
            tier == 3 -> 120_000L
            tier == 4 -> 300_000L
            tier == 5 -> 600_000L
            else -> 900_000L
        }

        fun isWeakPin(pin: String): Boolean {
            if (pin.length != PIN_LENGTH || !pin.all { it in '0'..'9' }) return true
            if (pin in WEAK_EXPLICIT_PINS) return true
            if (pin.toSet().size == 1) return true
            val digits = pin.map { it.digitToInt() }
            val isAscending = (1 until digits.size).all { digits[it] - digits[it - 1] == 1 }
            val isDescending = (1 until digits.size).all { digits[it - 1] - digits[it] == 1 }
            if (isAscending || isDescending) return true
            val isRepeatingPair = digits[0] == digits[2] && digits[2] == digits[4] &&
                digits[1] == digits[3] && digits[3] == digits[5]
            return isRepeatingPair
        }
    }
}
