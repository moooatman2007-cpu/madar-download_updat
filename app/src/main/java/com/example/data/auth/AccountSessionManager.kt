package com.example.data.auth

import android.content.Context
import android.util.Log
import com.example.data.SupabaseClientProvider
import com.example.data.repository.RepositoryProvider
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates account session teardown, session epoch tracking, and multi-tenant isolation.
 */
object AccountSessionManager {

    private const val TAG = "AccountSessionManager"
    private val mutex = Mutex()
    private val sessionEpoch = AtomicLong(0L)
    private val _sessionEpochFlow = MutableStateFlow(0L)
    val sessionEpochFlow: StateFlow<Long> = _sessionEpochFlow.asStateFlow()

    @Volatile
    private var activeTeacherId: String? = null

    @Volatile
    private var isTeardownInProgress = false

    fun init(context: Context) {
        LocalOfflineSessionStore.init(context)
    }

    fun getRestorableLocalSession(): LocalSessionSnapshot? =
        LocalOfflineSessionStore.loadRestorableSession()

    fun persistVerifiedSession(
        teacherId: String,
        email: String?,
        accountStatus: String
    ) {
        if (teacherId.isBlank()) return
        setActiveTeacherId(teacherId)
        LocalOfflineSessionStore.saveAuthenticatedSession(
            teacherId = teacherId,
            email = email,
            accountStatus = accountStatus
        )
    }

    fun updateCachedAccountStatus(teacherId: String, status: String) {
        if (teacherId.isBlank()) return
        LocalOfflineSessionStore.updateAccountStatus(teacherId, status)
    }

    fun currentSessionEpoch(): Long = sessionEpoch.get()

    fun setActiveTeacherId(teacherId: String?) {
        val changed = activeTeacherId != teacherId
        activeTeacherId = teacherId
        if (changed) {
            val nextEpoch = sessionEpoch.incrementAndGet()
            _sessionEpochFlow.value = nextEpoch
            runCatching {
                RepositoryProvider.financialPrivacyPinManager?.revokeAllAuthorizations()
            }
            if (!teacherId.isNullOrBlank()) {
                // Resume only the newly authenticated tenant's encrypted chat outbox.
                runCatching { com.example.data.chat.TeacherChatSyncScheduler.schedule() }
                    .onFailure { Log.w(TAG, "Teacher chat sync could not be scheduled for the active session.", it) }
            }
        }
        if (com.example.BuildConfig.DEBUG) Log.d(TAG, "Active teacher set")
    }

    fun getActiveTeacherId(): String? {
        // A live Supabase identity must win over an offline snapshot. This prevents a
        // previous local account from shadowing the currently authenticated account
        // after an account switch or process recreation.
        val remoteUserId = try {
            SupabaseClientProvider.client.auth.currentUserOrNull()?.id
        } catch (_: Exception) {
            null
        }
        return activeTeacherId
            ?: SupabaseClientProvider.mockTeacherId
            ?: remoteUserId
            ?: LocalOfflineSessionStore.loadRestorableSession()?.teacherId
    }

    fun isSessionActive(teacherId: String?): Boolean {
        if (teacherId.isNullOrBlank() || isTeardownInProgress) return false

        val mockId = SupabaseClientProvider.mockTeacherId
        if (mockId != null) {
            return mockId == teacherId
        }

        val remoteId = try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
        if (remoteId != null) {
            if (remoteId != teacherId) return false
            val tracked = activeTeacherId
            return tracked == null || tracked == teacherId
        }

        // Offline startup fallback: allow access strictly when an encrypted, verified local
        // session snapshot matches the requested teacher and account is active.
        val localSnapshot = LocalOfflineSessionStore.loadRestorableSession()
        return localSnapshot != null &&
            !localSnapshot.isExplicitlyLoggedOut &&
            localSnapshot.teacherId == teacherId &&
            localSnapshot.accountStatus == "active"
    }

    /**
     * Shared Session Gate: rejects stale writes if the active teacher session changed or was torn down.
     */
    suspend fun <T> runIfSessionActive(
        teacherId: String,
        block: suspend () -> T
    ): T? {
        if (teacherId.isBlank()) return null
        return mutex.withLock {
            if (!isSessionActive(teacherId)) {
                Log.w(TAG, "runIfSessionActive: Session inactive or teardown in progress for teacher '$teacherId'")
                return@withLock null
            }
            block()
        }
    }

    /** Explicit sign-out: clears all in-memory session caches, bumps session epoch, and signs out remotely. */
    suspend fun logout(@Suppress("UNUSED_PARAMETER") force: Boolean = false): Result<Unit> =
        handleSessionTermination(remoteSignOut = true)

    /** Signs out remotely and clears in-memory session caches (used right after e-mail confirmation). */
    suspend fun endSessionKeepingLocalData(): Result<Unit> =
        handleSessionTermination(remoteSignOut = true)

    /** Involuntary end of session (expiry, revocation, spoofed deep link): clears all in-memory caches immediately. */
    suspend fun onSessionTerminated(): Result<Unit> =
        handleSessionTermination(remoteSignOut = false)

    private suspend fun handleSessionTermination(
        remoteSignOut: Boolean
    ): Result<Unit> = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            try {
                isTeardownInProgress = true
                Log.d(TAG, "Starting session teardown (remoteSignOut=$remoteSignOut); tenant-scoped Room/Outbox preserved")

                val nextEpoch = sessionEpoch.incrementAndGet()
                _sessionEpochFlow.value = nextEpoch
                activeTeacherId = null
                SupabaseClientProvider.mockTeacherId = null
                LocalOfflineSessionStore.clearDurable()

                try {
                    RepositoryProvider.financialPrivacyPinManager?.revokeAllAuthorizations()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to revoke financial PIN authorizations", e)
                }

                try {
                    com.example.data.sync.OutboxSyncScheduler.cancelSync()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to cancel OutboxSyncScheduler", e)
                }

                try {
                    // Keep encrypted, tenant-scoped chat history/outbox for offline recovery,
                    // but never let a background send continue across an account transition.
                    com.example.data.chat.TeacherChatSyncScheduler.cancel()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to cancel TeacherChatSyncScheduler", e)
                }

                try {
                    RepositoryProvider.clearAllSessionCaches()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to clear repository in-memory caches", e)
                }

                if (remoteSignOut) {
                    try {
                        withTimeoutOrNull(3_000L) {
                            com.example.notifications.MadarPushTokenManager.deactivateCurrentToken()
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "FCM token deactivation skipped; logout will continue.", e)
                    }
                    try {
                        SupabaseClientProvider.client.auth.signOut()
                    } catch (e: Exception) {
                        Log.w(TAG, "Remote signOut failed or device offline. In-memory caches cleared.", e)
                    }
                }

                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Fatal error during account session teardown", e)
                Result.failure(e)
            } finally {
                isTeardownInProgress = false
            }
        }
    }
}
