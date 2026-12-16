package com.example.data.auth

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.russhwolf.settings.Settings
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Non-secret encrypted local session snapshot used strictly for Offline-First startup
 * after a real authenticated login has already been verified online.
 * Never stores passwords or plaintext auth tokens.
 */
@Serializable
data class LocalSessionSnapshot(
    val teacherId: String,
    val email: String? = null,
    val accountStatus: String = "pending",
    val lastVerifiedAtMs: Long = 0L,
    val isExplicitlyLoggedOut: Boolean = false
)

interface LocalOfflineSessionStoreContract {
    fun saveAuthenticatedSession(
        teacherId: String,
        email: String?,
        accountStatus: String,
        verifiedAtMs: Long = System.currentTimeMillis()
    )

    suspend fun saveAuthenticatedSessionDurable(
        teacherId: String,
        email: String?,
        accountStatus: String,
        verifiedAtMs: Long = System.currentTimeMillis()
    ): Boolean {
        saveAuthenticatedSession(teacherId, email, accountStatus, verifiedAtMs)
        return true
    }

    fun updateAccountStatus(
        teacherId: String,
        accountStatus: String,
        verifiedAtMs: Long = System.currentTimeMillis()
    )

    fun loadRestorableSession(): LocalSessionSnapshot?

    fun clear()

    suspend fun clearDurable(): Boolean {
        clear()
        return true
    }
}

object LocalOfflineSessionStore : LocalOfflineSessionStoreContract {
    private const val TAG = "LocalOfflineSession"
    private const val STORAGE_KEY = "madar_offline_session_snapshot_v1"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var settingsBacking: Settings? = null

    @Volatile
    private var hasInitializedSettings: Boolean = false

    @Volatile
    private var memoryFallback: LocalSessionSnapshot? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun resolveSettings(): Settings? {
        settingsBacking?.let { return it }
        if (hasInitializedSettings) return null
        val ctx = appContext ?: return null
        return synchronized(this) {
            settingsBacking?.let { return@synchronized it }
            if (hasInitializedSettings) return@synchronized null
            hasInitializedSettings = true
            try {
                val encrypted = KeystoreEncryptedSettings(ctx)
                encrypted.hasKey("__offline_session_probe__")
                settingsBacking = encrypted
                encrypted
            } catch (error: Throwable) {
                Log.e(TAG, "Encrypted local session storage is unavailable.", error)
                if (BuildConfig.DEBUG) {
                    null
                } else {
                    // Fail closed in production: never persist session metadata in plaintext SharedPreferences.
                    null
                }
            }
        }
    }

    /** Test-only hook to inject a custom backing Settings or reset in-memory state. */
    fun setSettingsForTesting(settings: Settings?) {
        settingsBacking = settings
        hasInitializedSettings = settings != null
        memoryFallback = null
    }

    override fun saveAuthenticatedSession(
        teacherId: String,
        email: String?,
        accountStatus: String,
        verifiedAtMs: Long
    ) {
        if (teacherId.isBlank()) return
        val snapshot = LocalSessionSnapshot(
            teacherId = teacherId.trim(),
            email = email?.trim()?.takeIf { it.isNotBlank() },
            accountStatus = accountStatus.trim().ifBlank { "pending" },
            lastVerifiedAtMs = verifiedAtMs,
            isExplicitlyLoggedOut = false
        )
        persist(snapshot, commitSynchronously = false)
    }

    override suspend fun saveAuthenticatedSessionDurable(
        teacherId: String,
        email: String?,
        accountStatus: String,
        verifiedAtMs: Long
    ): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (teacherId.isBlank()) return@withContext false
        val snapshot = LocalSessionSnapshot(
            teacherId = teacherId.trim(),
            email = email?.trim()?.takeIf { it.isNotBlank() },
            accountStatus = accountStatus.trim().ifBlank { "pending" },
            lastVerifiedAtMs = verifiedAtMs,
            isExplicitlyLoggedOut = false
        )
        persist(snapshot, commitSynchronously = true)
    }

    override fun updateAccountStatus(
        teacherId: String,
        accountStatus: String,
        verifiedAtMs: Long
    ) {
        if (teacherId.isBlank()) return
        val existing = loadRestorableSession()
        val base = if (existing?.teacherId == teacherId) existing else LocalSessionSnapshot(teacherId = teacherId)
        persist(
            base.copy(
                accountStatus = accountStatus.trim().ifBlank { "pending" },
                lastVerifiedAtMs = verifiedAtMs,
                isExplicitlyLoggedOut = false
            ),
            commitSynchronously = false
        )
    }

    override fun loadRestorableSession(): LocalSessionSnapshot? {
        val raw = try {
            resolveSettings()?.getStringOrNull(STORAGE_KEY)
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to read encrypted local session snapshot.", error)
            null
        }
        val snapshot = if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString<LocalSessionSnapshot>(raw) }.getOrNull()
        } else {
            memoryFallback
        }
        return snapshot?.takeIf { !it.isExplicitlyLoggedOut && it.teacherId.isNotBlank() }
    }

    override fun clear() {
        memoryFallback = null
        try {
            resolveSettings()?.remove(STORAGE_KEY)
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to clear encrypted local session snapshot.", error)
        }
    }

    override suspend fun clearDurable(): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        memoryFallback = null
        val backing = resolveSettings() ?: return@withContext true
        try {
            if (backing is KeystoreEncryptedSettings) {
                backing.removeCommit(STORAGE_KEY)
            } else {
                backing.remove(STORAGE_KEY)
                true
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to clear encrypted local session snapshot.", error)
            false
        }
    }

    private fun persist(snapshot: LocalSessionSnapshot, commitSynchronously: Boolean): Boolean {
        memoryFallback = snapshot
        val backing = resolveSettings() ?: return false
        return try {
            val encoded = json.encodeToString(snapshot)
            if (commitSynchronously && backing is KeystoreEncryptedSettings) {
                backing.putStringCommit(STORAGE_KEY, encoded)
            } else {
                backing.putString(STORAGE_KEY, encoded)
                true
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to persist encrypted local session snapshot.", error)
            false
        }
    }
}
