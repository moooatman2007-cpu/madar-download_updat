package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.auth.AccountSessionManager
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

enum class FinancialAuthorizationScope {
    COLLECTIONS_LIST,
    FINANCIAL_TOTALS,
    FINANCIAL_EXPORT
}

class FinancialAuthorizationGrant internal constructor(
    internal val tokenId: String,
    val teacherId: String,
    internal val sessionEpoch: Long,
    internal val pinVersion: Long,
    val scope: FinancialAuthorizationScope,
    val expiresAtMs: Long
)

sealed interface PinAuthorizeSetupResult {
    data class Success(val grant: FinancialAuthorizationGrant) : PinAuthorizeSetupResult
    data class ValidationError(val messageAr: String) : PinAuthorizeSetupResult
    data class SecurityStorageError(val messageAr: String) : PinAuthorizeSetupResult
}

sealed interface PinAuthorizeVerifyResult {
    data class Success(val grant: FinancialAuthorizationGrant) : PinAuthorizeVerifyResult
    data object NotConfigured : PinAuthorizeVerifyResult
    data class WrongPin(val remainingAttemptsBeforeLockout: Int) : PinAuthorizeVerifyResult
    data class LockedOut(val remainingSeconds: Long) : PinAuthorizeVerifyResult
    data class SecurityStorageError(val messageAr: String) : PinAuthorizeVerifyResult
}

sealed interface PinAuthorizeChangeResult {
    data class Success(val grant: FinancialAuthorizationGrant) : PinAuthorizeChangeResult
    data object NotConfigured : PinAuthorizeChangeResult
    data class CurrentPinWrong(val remainingAttemptsBeforeLockout: Int) : PinAuthorizeChangeResult
    data class LockedOut(val remainingSeconds: Long) : PinAuthorizeChangeResult
    data class NewPinInvalid(val messageAr: String) : PinAuthorizeChangeResult
    data class SecurityStorageError(val messageAr: String) : PinAuthorizeChangeResult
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
 * - Isolates PIN verifiers, lockout counters, and Keystore key aliases per authenticated teacher ID.
 * - Fails closed when active teacher ID is null or blank (no unscoped fallback or implicit claim).
 * - Requires explicit old-PIN proof (or verified Supabase re-auth reset) to migrate legacy unscoped PINs.
 * - Issues unforgeable short-lived scoped authorization grants bound to teacherId, sessionEpoch, and pinVersion.
 * - Performs read-back + HMAC verification before reporting setup, change, or migration success.
 * - Compares digests in constant time via [MessageDigest.isEqual].
 * - Persists failed attempt counts and progressive lockout deadlines across process restarts.
 */
class FinancialPrivacyPinManager(
    context: Context,
    prefsName: String = DEFAULT_PREFS_NAME,
    private val keyProvider: HmacKeyProvider = DEFAULT_KEY_PROVIDER,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val teacherIdProvider: () -> String? = { AccountSessionManager.getActiveTeacherId() },
    private val sessionEpochProvider: () -> Long = { AccountSessionManager.currentSessionEpoch() },
    private val grantTtlMs: Long = DEFAULT_GRANT_TTL_MS
) {

    fun interface HmacKeyProvider {
        fun getOrCreateHmacKey(): SecretKey
    }

    private data class PinStorageScope(
        val teacherId: String,
        val scopeHash: String,
        val prefPrefix: String,
        val keystoreAlias: String,
        val isLegacyAlias: Boolean = false
    ) {
        fun key(baseKey: String): String = "$prefPrefix$baseKey"
    }

    private data class GrantRecord(
        val tokenId: String,
        val teacherId: String,
        val sessionEpoch: Long,
        val pinVersion: Long,
        val scope: FinancialAuthorizationScope,
        val expiresAtMs: Long
    )

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val activeGrants = mutableMapOf<String, GrantRecord>()

    @Synchronized
    fun isPinConfigured(): Boolean {
        val scope = resolveReadScope() ?: return false
        return isScopeConfigured(scope)
    }

    private fun isScopeConfigured(scope: PinStorageScope): Boolean {
        val hasSalt = !prefs.getString(scope.key(KEY_SALT_B64), null).isNullOrBlank()
        val hasDigest = !prefs.getString(scope.key(KEY_DIGEST_B64), null).isNullOrBlank()
        val flagged = prefs.getBoolean(scope.key(KEY_CONFIGURED), false)
        return flagged || (hasSalt && hasDigest)
    }

    @Synchronized
    fun getLockoutStatus(): PinLockoutStatus {
        val scope = resolveReadScope() ?: return PinLockoutStatus(
            isLockedOut = false,
            remainingSeconds = 0L,
            failedAttempts = 0,
            lockoutTier = 0
        )
        return lockoutStatusForPrefix(scope.prefPrefix)
    }

    private fun lockoutStatusForPrefix(prefix: String): PinLockoutStatus {
        val now = clock()
        val lockoutUntil = prefs.getLong("${prefix}$KEY_LOCKOUT_UNTIL_MS", 0L)
        val remainingMs = (lockoutUntil - now).coerceAtLeast(0L)
        val remainingSeconds = if (remainingMs > 0L) ceil(remainingMs / 1000.0).toLong().coerceAtLeast(1L) else 0L
        return PinLockoutStatus(
            isLockedOut = remainingSeconds > 0L,
            remainingSeconds = remainingSeconds,
            failedAttempts = prefs.getInt("${prefix}$KEY_FAILED_ATTEMPTS", 0),
            lockoutTier = prefs.getInt("${prefix}$KEY_LOCKOUT_TIER", 0)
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

    @Synchronized
    fun createPin(pin: String, confirmPin: String): PinSetupResult {
        val writeScope = resolveWriteScope()
            ?: return PinSetupResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
        if (isScopeConfigured(writeScope)) {
            return PinSetupResult.ValidationError("يوجد رمز خصوصية مسجّل بالفعل. استخدم خيار تغيير الرمز.")
        }
        return storeValidatedPin(writeScope, pin, confirmPin)
    }

    @Synchronized
    fun createPinAndAuthorize(
        pin: String,
        confirmPin: String,
        authorizationScope: FinancialAuthorizationScope
    ): PinAuthorizeSetupResult {
        return when (val res = createPin(pin, confirmPin)) {
            PinSetupResult.Success -> {
                val scope = resolveReadScope()
                    ?: return PinAuthorizeSetupResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
                PinAuthorizeSetupResult.Success(issueGrantLocked(scope, authorizationScope))
            }
            is PinSetupResult.ValidationError -> PinAuthorizeSetupResult.ValidationError(res.messageAr)
            is PinSetupResult.SecurityStorageError -> PinAuthorizeSetupResult.SecurityStorageError(res.messageAr)
        }
    }

    @Synchronized
    fun verifyPin(candidatePin: String): PinVerifyResult {
        val scope = resolveReadScope()
            ?: return PinVerifyResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
        if (!isScopeConfigured(scope)) {
            return PinVerifyResult.NotConfigured
        }

        val lockout = lockoutStatusForPrefix(scope.prefPrefix)
        if (lockout.isLockedOut) {
            return PinVerifyResult.LockedOut(lockout.remainingSeconds)
        }

        if (candidatePin.length != PIN_LENGTH || !candidatePin.all { it in '0'..'9' }) {
            return recordFailureResult(scope.prefPrefix)
        }

        val saltB64 = prefs.getString(scope.key(KEY_SALT_B64), null)
        val digestB64 = prefs.getString(scope.key(KEY_DIGEST_B64), null)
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
            computeHmac(
                salt = saltBytes,
                pin = candidatePin,
                keystoreAlias = scope.keystoreAlias,
                allowKeyCreation = false
            )
        } catch (_: Throwable) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        return if (MessageDigest.isEqual(computedDigest, storedDigest)) {
            clearLockoutState(scope.prefPrefix)
            PinVerifyResult.Success
        } else {
            recordFailureResult(scope.prefPrefix)
        }
    }

    @Synchronized
    fun verifyPinAndAuthorize(
        candidatePin: String,
        authorizationScope: FinancialAuthorizationScope
    ): PinAuthorizeVerifyResult {
        return when (val res = verifyPin(candidatePin)) {
            PinVerifyResult.Success -> {
                val scope = resolveReadScope()
                    ?: return PinAuthorizeVerifyResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
                PinAuthorizeVerifyResult.Success(issueGrantLocked(scope, authorizationScope))
            }
            PinVerifyResult.NotConfigured -> PinAuthorizeVerifyResult.NotConfigured
            is PinVerifyResult.WrongPin -> PinAuthorizeVerifyResult.WrongPin(res.remainingAttemptsBeforeLockout)
            is PinVerifyResult.LockedOut -> PinAuthorizeVerifyResult.LockedOut(res.remainingSeconds)
            is PinVerifyResult.SecurityStorageError -> PinAuthorizeVerifyResult.SecurityStorageError(res.messageAr)
        }
    }

    @Synchronized
    fun changePin(currentPin: String, newPin: String, confirmNewPin: String): PinChangeResult {
        val readScope = resolveReadScope()
            ?: return PinChangeResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
        if (!isScopeConfigured(readScope)) {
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
                val writeScope = resolveWriteScope()
                    ?: return PinChangeResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
                when (val setup = storeValidatedPin(writeScope, newPin, confirmNewPin)) {
                    is PinSetupResult.Success -> PinChangeResult.Success
                    is PinSetupResult.ValidationError -> PinChangeResult.NewPinInvalid(setup.messageAr)
                    is PinSetupResult.SecurityStorageError -> PinChangeResult.SecurityStorageError(setup.messageAr)
                }
            }
        }
    }

    @Synchronized
    fun changePinAndAuthorize(
        currentPin: String,
        newPin: String,
        confirmNewPin: String,
        authorizationScope: FinancialAuthorizationScope
    ): PinAuthorizeChangeResult {
        return when (val res = changePin(currentPin, newPin, confirmNewPin)) {
            PinChangeResult.Success -> {
                val scope = resolveReadScope()
                    ?: return PinAuthorizeChangeResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
                PinAuthorizeChangeResult.Success(issueGrantLocked(scope, authorizationScope))
            }
            PinChangeResult.NotConfigured -> PinAuthorizeChangeResult.NotConfigured
            is PinChangeResult.CurrentPinWrong -> PinAuthorizeChangeResult.CurrentPinWrong(res.remainingAttemptsBeforeLockout)
            is PinChangeResult.LockedOut -> PinAuthorizeChangeResult.LockedOut(res.remainingSeconds)
            is PinChangeResult.NewPinInvalid -> PinAuthorizeChangeResult.NewPinInvalid(res.messageAr)
            is PinChangeResult.SecurityStorageError -> PinAuthorizeChangeResult.SecurityStorageError(res.messageAr)
        }
    }

    /**
     * Checks whether a legacy unscoped PIN record exists on device and has not yet been claimed
     * or cleared by another teacher. Never migrates automatically without explicit verification.
     */
    @Synchronized
    fun hasPendingLegacyUnscopedPin(): Boolean {
        val scope = resolveReadScope() ?: return false
        if (hasAnyMaterial(scope.prefPrefix)) return false
        if (!hasValidLegacyUnscopedRecord()) return false
        val legacyOwner = prefs.getString(KEY_LEGACY_OWNER_SCOPE, null)
        return legacyOwner == null || legacyOwner == scope.scopeHash
    }

    /**
     * Explicit proof-based migration from legacy unscoped PIN to the active teacher's isolated scope.
     * Verifies [oldPin] against the legacy HMAC record first, persists & verifies a newly keyed
     * verifier under the teacher's isolated scope + Keystore alias, and removes legacy keys ONLY
     * after integrity read-back succeeds.
     */
    @Synchronized
    fun migrateLegacyUnscopedPinWithProof(
        oldPin: String,
        sessionActive: Boolean = true
    ): PinVerifyResult {
        val writeScope = resolveWriteScope()
            ?: return PinVerifyResult.SecurityStorageError(MISSING_TEACHER_ERROR_AR)
        if (!sessionActive) {
            return PinVerifyResult.SecurityStorageError("تتطلب ترقية رمز الخصوصية جلسة حساب نشطة وموثقة.")
        }
        if (hasAnyMaterial(writeScope.prefPrefix)) {
            return PinVerifyResult.SecurityStorageError("يوجد رمز خصوصية معيّن بالفعل لهذا الحساب.")
        }
        if (!hasValidLegacyUnscopedRecord()) {
            return PinVerifyResult.NotConfigured
        }
        val legacyOwner = prefs.getString(KEY_LEGACY_OWNER_SCOPE, null)
        if (legacyOwner != null && legacyOwner != writeScope.scopeHash) {
            return PinVerifyResult.NotConfigured
        }

        val legacyLockout = lockoutStatusForPrefix("")
        if (legacyLockout.isLockedOut) {
            return PinVerifyResult.LockedOut(legacyLockout.remainingSeconds)
        }

        if (oldPin.length != PIN_LENGTH || !oldPin.all { it in '0'..'9' }) {
            return recordFailureResult("")
        }

        val legacySaltB64 = prefs.getString(KEY_SALT_B64, null)
        val legacyDigestB64 = prefs.getString(KEY_DIGEST_B64, null)
        if (legacySaltB64.isNullOrBlank() || legacyDigestB64.isNullOrBlank()) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        val saltBytes = try {
            Base64.decode(legacySaltB64, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }
        val storedDigest = try {
            Base64.decode(legacyDigestB64, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        if (saltBytes.size < MIN_SALT_BYTES || storedDigest.size != HMAC_SHA256_BYTES) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        val computedLegacyDigest = try {
            computeHmac(
                salt = saltBytes,
                pin = oldPin,
                keystoreAlias = KEY_ALIAS,
                allowKeyCreation = false
            )
        } catch (_: Throwable) {
            return PinVerifyResult.SecurityStorageError(STORAGE_ERROR_AR)
        }

        if (!MessageDigest.isEqual(computedLegacyDigest, storedDigest)) {
            return recordFailureResult("")
        }

        val nextVersion = prefs.getLong(writeScope.key(KEY_PIN_VERSION), 0L) + 1L
        val migrated = try {
            val newSalt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
            val newDigest = computeHmac(
                salt = newSalt,
                pin = oldPin,
                keystoreAlias = writeScope.keystoreAlias,
                allowKeyCreation = true
            )
            val newSaltB64 = Base64.encodeToString(newSalt, Base64.NO_WRAP)
            val newDigestB64 = Base64.encodeToString(newDigest, Base64.NO_WRAP)

            val savedScoped = prefs.edit()
                .putString(writeScope.key(KEY_SALT_B64), newSaltB64)
                .putString(writeScope.key(KEY_DIGEST_B64), newDigestB64)
                .putBoolean(writeScope.key(KEY_CONFIGURED), true)
                .putBoolean(writeScope.key(KEY_USES_LEGACY_ALIAS), false)
                .putLong(writeScope.key(KEY_PIN_VERSION), nextVersion)
                .putInt(writeScope.key(KEY_FAILED_ATTEMPTS), 0)
                .putLong(writeScope.key(KEY_LOCKOUT_UNTIL_MS), 0L)
                .putInt(writeScope.key(KEY_LOCKOUT_TIER), 0)
                .commit()

            if (!savedScoped || !verifyStoredPinIntegrity(writeScope, newSaltB64, newDigestB64, oldPin)) {
                rollbackStoredPin(writeScope, null, null, prevConfigured = false, prevLegacyAlias = false, prevPinVersion = 0L)
                false
            } else {
                true
            }
        } catch (_: Throwable) {
            rollbackStoredPin(writeScope, null, null, prevConfigured = false, prevLegacyAlias = false, prevPinVersion = 0L)
            false
        }

        if (!migrated) {
            return PinVerifyResult.SecurityStorageError(STORAGE_SAVE_ERROR_AR)
        }

        prefs.edit()
            .putString(KEY_LEGACY_OWNER_SCOPE, writeScope.scopeHash)
            .remove(KEY_SALT_B64)
            .remove(KEY_DIGEST_B64)
            .remove(KEY_CONFIGURED)
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCKOUT_UNTIL_MS)
            .remove(KEY_LOCKOUT_TIER)
            .commit()
        activeGrants.clear()
        return PinVerifyResult.Success
    }

    /**
     * Validates that [grant] was legitimately minted by this manager for the active teacher,
     * current session epoch, current PIN version, matching scope, and has not expired or been revoked.
     */
    @Synchronized
    fun validateAuthorization(
        grant: FinancialAuthorizationGrant?,
        requiredScope: FinancialAuthorizationScope
    ): Boolean {
        pruneExpiredGrantsLocked()
        if (grant == null) return false
        val scope = resolveReadScope() ?: return false
        if (!isScopeConfigured(scope)) return false
        if (lockoutStatusForPrefix(scope.prefPrefix).isLockedOut) return false

        val record = activeGrants[grant.tokenId] ?: return false
        val currentEpoch = sessionEpochProvider()
        val currentVersion = currentPinVersionLocked(scope)
        val now = clock()

        val valid = record.teacherId == scope.teacherId &&
            grant.teacherId == scope.teacherId &&
            record.scope == requiredScope &&
            grant.scope == requiredScope &&
            record.sessionEpoch == currentEpoch &&
            grant.sessionEpoch == currentEpoch &&
            record.pinVersion == currentVersion &&
            grant.pinVersion == currentVersion &&
            grant.expiresAtMs == record.expiresAtMs &&
            now <= record.expiresAtMs

        if (!valid) {
            activeGrants.remove(grant.tokenId)
        }
        return valid
    }

    @Synchronized
    fun revokeAuthorization(grant: FinancialAuthorizationGrant?) {
        if (grant != null) {
            activeGrants.remove(grant.tokenId)
        }
    }

    @Synchronized
    fun revokeAllAuthorizations() {
        activeGrants.clear()
    }

    /**
     * Clears the old PIN material ONLY after caller has verified teacher re-authentication
     * (e.g. via active Supabase Auth credentials). Callers must immediately require creating
     * a new 6-digit PIN and must never reveal protected amounts while unconfigured/locked.
     */
    @Synchronized
    fun resetPinAfterVerifiedReauth() {
        activeGrants.clear()
        val scope = resolveReadScope() ?: return
        val nextVersion = prefs.getLong(scope.key(KEY_PIN_VERSION), 0L) + 1L
        val editor = prefs.edit()
            .remove(scope.key(KEY_SALT_B64))
            .remove(scope.key(KEY_DIGEST_B64))
            .remove(scope.key(KEY_USES_LEGACY_ALIAS))
            .putBoolean(scope.key(KEY_CONFIGURED), false)
            .putLong(scope.key(KEY_PIN_VERSION), nextVersion)
            .putInt(scope.key(KEY_FAILED_ATTEMPTS), 0)
            .putLong(scope.key(KEY_LOCKOUT_UNTIL_MS), 0L)
            .putInt(scope.key(KEY_LOCKOUT_TIER), 0)

        val legacyOwner = prefs.getString(KEY_LEGACY_OWNER_SCOPE, null)
        if (!hasAnyMaterial(scope.prefPrefix) &&
            hasValidLegacyUnscopedRecord() &&
            (legacyOwner == null || legacyOwner == scope.scopeHash)
        ) {
            editor
                .putString(KEY_LEGACY_OWNER_SCOPE, scope.scopeHash)
                .remove(KEY_SALT_B64)
                .remove(KEY_DIGEST_B64)
                .remove(KEY_CONFIGURED)
                .remove(KEY_FAILED_ATTEMPTS)
                .remove(KEY_LOCKOUT_UNTIL_MS)
                .remove(KEY_LOCKOUT_TIER)
        }

        editor.commit()
    }

    private fun storeValidatedPin(
        scope: PinStorageScope,
        pin: String,
        confirmPin: String
    ): PinSetupResult {
        when (val validation = validateNewPin(pin, confirmPin)) {
            is PinValidationResult.Invalid -> return PinSetupResult.ValidationError(validation.messageAr)
            is PinValidationResult.Valid -> Unit
        }

        val prevSalt = prefs.getString(scope.key(KEY_SALT_B64), null)
        val prevDigest = prefs.getString(scope.key(KEY_DIGEST_B64), null)
        val prevConfigured = prefs.getBoolean(scope.key(KEY_CONFIGURED), false)
        val prevLegacyAlias = prefs.getBoolean(scope.key(KEY_USES_LEGACY_ALIAS), false)
        val prevPinVersion = prefs.getLong(scope.key(KEY_PIN_VERSION), 0L)
        val nextPinVersion = prevPinVersion + 1L

        return try {
            val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
            val digest = computeHmac(
                salt = salt,
                pin = pin,
                keystoreAlias = scope.keystoreAlias,
                allowKeyCreation = true
            )
            val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            val digestB64 = Base64.encodeToString(digest, Base64.NO_WRAP)

            val saved = prefs.edit()
                .putString(scope.key(KEY_SALT_B64), saltB64)
                .putString(scope.key(KEY_DIGEST_B64), digestB64)
                .putBoolean(scope.key(KEY_CONFIGURED), true)
                .putBoolean(scope.key(KEY_USES_LEGACY_ALIAS), false)
                .putLong(scope.key(KEY_PIN_VERSION), nextPinVersion)
                .putInt(scope.key(KEY_FAILED_ATTEMPTS), 0)
                .putLong(scope.key(KEY_LOCKOUT_UNTIL_MS), 0L)
                .putInt(scope.key(KEY_LOCKOUT_TIER), 0)
                .commit()

            if (!saved || !verifyStoredPinIntegrity(scope, saltB64, digestB64, pin)) {
                rollbackStoredPin(scope, prevSalt, prevDigest, prevConfigured, prevLegacyAlias, prevPinVersion)
                return PinSetupResult.SecurityStorageError(STORAGE_SAVE_ERROR_AR)
            }
            activeGrants.clear()
            PinSetupResult.Success
        } catch (_: Throwable) {
            rollbackStoredPin(scope, prevSalt, prevDigest, prevConfigured, prevLegacyAlias, prevPinVersion)
            PinSetupResult.SecurityStorageError(STORAGE_SAVE_ERROR_AR)
        }
    }

    private fun verifyStoredPinIntegrity(
        scope: PinStorageScope,
        expectedSaltB64: String,
        expectedDigestB64: String,
        pin: String
    ): Boolean {
        if (!prefs.getBoolean(scope.key(KEY_CONFIGURED), false)) return false
        val persistedSaltB64 = prefs.getString(scope.key(KEY_SALT_B64), null) ?: return false
        val persistedDigestB64 = prefs.getString(scope.key(KEY_DIGEST_B64), null) ?: return false
        if (persistedSaltB64 != expectedSaltB64 || persistedDigestB64 != expectedDigestB64) return false

        val decodedSalt = runCatching { Base64.decode(persistedSaltB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val decodedDigest = runCatching { Base64.decode(persistedDigestB64, Base64.NO_WRAP) }.getOrNull() ?: return false
        if (decodedSalt.size < MIN_SALT_BYTES || decodedDigest.size != HMAC_SHA256_BYTES) return false

        val recomputed = runCatching {
            computeHmac(
                salt = decodedSalt,
                pin = pin,
                keystoreAlias = scope.keystoreAlias,
                allowKeyCreation = false
            )
        }.getOrNull() ?: return false
        return MessageDigest.isEqual(recomputed, decodedDigest)
    }

    private fun rollbackStoredPin(
        scope: PinStorageScope,
        prevSalt: String?,
        prevDigest: String?,
        prevConfigured: Boolean,
        prevLegacyAlias: Boolean,
        prevPinVersion: Long
    ) {
        prefs.edit().apply {
            if (prevSalt != null) putString(scope.key(KEY_SALT_B64), prevSalt) else remove(scope.key(KEY_SALT_B64))
            if (prevDigest != null) putString(scope.key(KEY_DIGEST_B64), prevDigest) else remove(scope.key(KEY_DIGEST_B64))
            putBoolean(scope.key(KEY_CONFIGURED), prevConfigured)
            if (prevLegacyAlias) putBoolean(scope.key(KEY_USES_LEGACY_ALIAS), true) else remove(scope.key(KEY_USES_LEGACY_ALIAS))
            if (prevPinVersion > 0L) putLong(scope.key(KEY_PIN_VERSION), prevPinVersion) else remove(scope.key(KEY_PIN_VERSION))
        }.commit()
    }

    private fun currentPinVersionLocked(scope: PinStorageScope): Long =
        prefs.getLong(scope.key(KEY_PIN_VERSION), 0L).coerceAtLeast(1L)

    private fun issueGrantLocked(
        scope: PinStorageScope,
        authorizationScope: FinancialAuthorizationScope
    ): FinancialAuthorizationGrant {
        pruneExpiredGrantsLocked()
        val tokenBytes = ByteArray(16).also { random.nextBytes(it) }
        val tokenId = Base64.encodeToString(tokenBytes, Base64.NO_WRAP or Base64.URL_SAFE)
        val epoch = sessionEpochProvider()
        val pinVersion = currentPinVersionLocked(scope)
        val expiresAtMs = clock() + grantTtlMs.coerceAtLeast(1L)
        val record = GrantRecord(
            tokenId = tokenId,
            teacherId = scope.teacherId,
            sessionEpoch = epoch,
            pinVersion = pinVersion,
            scope = authorizationScope,
            expiresAtMs = expiresAtMs
        )
        activeGrants[tokenId] = record
        return FinancialAuthorizationGrant(
            tokenId = tokenId,
            teacherId = record.teacherId,
            sessionEpoch = record.sessionEpoch,
            pinVersion = record.pinVersion,
            scope = record.scope,
            expiresAtMs = record.expiresAtMs
        )
    }

    private fun pruneExpiredGrantsLocked() {
        val now = clock()
        val iterator = activeGrants.entries.iterator()
        while (iterator.hasNext()) {
            if (now > iterator.next().value.expiresAtMs) {
                iterator.remove()
            }
        }
    }

    private fun normalizedTeacherId(): String? =
        teacherIdProvider()?.trim()?.takeIf { it.isNotBlank() }

    private fun resolveReadScope(): PinStorageScope? {
        val teacherId = normalizedTeacherId() ?: return null
        val scopeHash = sha256Hex16(teacherId)
        val scopedPrefix = "t_${scopeHash}_"
        val scopedAlias = "${KEY_ALIAS}_$scopeHash"
        val usesLegacyAlias = prefs.getBoolean("$scopedPrefix$KEY_USES_LEGACY_ALIAS", false)
        return PinStorageScope(
            teacherId = teacherId,
            scopeHash = scopeHash,
            prefPrefix = scopedPrefix,
            keystoreAlias = if (usesLegacyAlias) KEY_ALIAS else scopedAlias,
            isLegacyAlias = usesLegacyAlias
        )
    }

    private fun resolveWriteScope(): PinStorageScope? {
        val teacherId = normalizedTeacherId() ?: return null
        val scopeHash = sha256Hex16(teacherId)
        return PinStorageScope(
            teacherId = teacherId,
            scopeHash = scopeHash,
            prefPrefix = "t_${scopeHash}_",
            keystoreAlias = "${KEY_ALIAS}_$scopeHash",
            isLegacyAlias = false
        )
    }

    private fun hasAnyMaterial(prefix: String): Boolean {
        return prefs.getBoolean("$prefix$KEY_CONFIGURED", false) ||
            !prefs.getString("$prefix$KEY_SALT_B64", null).isNullOrBlank() ||
            !prefs.getString("$prefix$KEY_DIGEST_B64", null).isNullOrBlank()
    }

    private fun hasValidLegacyUnscopedRecord(): Boolean {
        val flagged = prefs.getBoolean(KEY_CONFIGURED, false)
        val salt = prefs.getString(KEY_SALT_B64, null)
        val digest = prefs.getString(KEY_DIGEST_B64, null)
        return flagged && !salt.isNullOrBlank() && !digest.isNullOrBlank()
    }

    private fun computeHmac(
        salt: ByteArray,
        pin: String,
        keystoreAlias: String,
        allowKeyCreation: Boolean
    ): ByteArray {
        val secretKey = if (keyProvider !== DEFAULT_KEY_PROVIDER) {
            keyProvider.getOrCreateHmacKey()
        } else {
            AndroidKeystoreHmacKeyProvider.getKey(keystoreAlias, allowKeyCreation)
        }
        return signPayload(secretKey, salt, pin)
    }

    private fun signPayload(secretKey: SecretKey, salt: ByteArray, pin: String): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(secretKey)
        mac.update(DOMAIN_SEPARATOR)
        mac.update(salt)
        mac.update(':'.code.toByte())
        mac.update(pin.toByteArray(Charsets.UTF_8))
        return mac.doFinal()
    }

    private fun recordFailureResult(prefix: String): PinVerifyResult {
        val nextAttempts = prefs.getInt("${prefix}$KEY_FAILED_ATTEMPTS", 0) + 1
        return if (nextAttempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
            val nextTier = (prefs.getInt("${prefix}$KEY_LOCKOUT_TIER", 0) + 1).coerceAtLeast(1)
            val durationMs = lockoutDurationMsForTier(nextTier)
            val lockoutUntil = clock() + durationMs
            prefs.edit()
                .putInt("${prefix}$KEY_FAILED_ATTEMPTS", nextAttempts)
                .putInt("${prefix}$KEY_LOCKOUT_TIER", nextTier)
                .putLong("${prefix}$KEY_LOCKOUT_UNTIL_MS", lockoutUntil)
                .commit()
            val seconds = ceil(durationMs / 1000.0).toLong().coerceAtLeast(1L)
            PinVerifyResult.LockedOut(seconds)
        } else {
            prefs.edit()
                .putInt("${prefix}$KEY_FAILED_ATTEMPTS", nextAttempts)
                .commit()
            PinVerifyResult.WrongPin(MAX_ATTEMPTS_BEFORE_LOCKOUT - nextAttempts)
        }
    }

    private fun clearLockoutState(prefix: String) {
        prefs.edit()
            .putInt("${prefix}$KEY_FAILED_ATTEMPTS", 0)
            .putLong("${prefix}$KEY_LOCKOUT_UNTIL_MS", 0L)
            .putInt("${prefix}$KEY_LOCKOUT_TIER", 0)
            .commit()
    }

    private object AndroidKeystoreHmacKeyProvider {
        @Synchronized
        fun getKey(alias: String, allowCreation: Boolean): SecretKey {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = runCatching {
                (keyStore.getKey(alias, null) as? SecretKey)
                    ?: (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
            }.getOrNull()

            if (existing != null) {
                if (!allowCreation) {
                    return existing
                }
                // Verify existing key can actually initialize Mac before reusing it during setup/change.
                val usable = runCatching {
                    Mac.getInstance(HMAC_ALGORITHM).apply { init(existing) }
                }.isSuccess
                if (usable) return existing
                runCatching { keyStore.deleteEntry(alias) }
            }

            if (!allowCreation) {
                throw SecurityException("Missing or unrecoverable Keystore key for alias")
            }

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_HMAC_SHA256,
                ANDROID_KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                alias,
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
        const val DEFAULT_GRANT_TTL_MS = 5 * 60 * 1000L

        private val DEFAULT_KEY_PROVIDER = HmacKeyProvider {
            AndroidKeystoreHmacKeyProvider.getKey(KEY_ALIAS, allowCreation = true)
        }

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
        private const val KEY_USES_LEGACY_ALIAS = "uses_legacy_alias"
        private const val KEY_LEGACY_OWNER_SCOPE = "legacy_owner_scope"
        private const val KEY_PIN_VERSION = "pin_version"

        private const val STORAGE_ERROR_AR =
            "تعذر التحقق من وحدة الأمان المحلية. تظل المبالغ مخفية لحمايتك."
        private const val STORAGE_SAVE_ERROR_AR =
            "تعذر تأكيد حفظ رمز الخصوصية في وحدة الأمان المحلية. أعد المحاولة."
        private const val MISSING_TEACHER_ERROR_AR =
            "لا توجد جلسة معلم نشطة. تظل البيانات المالية مقفلة لحمايتك."

        private val WEAK_EXPLICIT_PINS = setOf(
            "000000", "111111", "222222", "333333", "444444",
            "555555", "666666", "777777", "888888", "999999",
            "012345", "123456", "234567", "345678", "456789",
            "987654", "876543", "765432", "654321", "543210",
            "123123", "112233", "121212", "001122", "102030"
        )

        private fun sha256Hex16(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }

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

