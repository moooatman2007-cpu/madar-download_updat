package com.example.notifications

import android.content.Context
import android.util.Log
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.resume

/**
 * Registers the current Android FCM token against the authenticated teacher.
 * The Supabase RPC derives user_id from auth.uid(); no teacher ID is accepted from the client.
 */
object MadarPushTokenManager {
    private const val TAG = "MadarPushTokenManager"

    @Volatile
    private var appContext: Context? = null

    private val registrationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun scheduleSyncForCurrentSession() {
        registrationScope.launch {
            syncCurrentToken()
        }
    }

    suspend fun syncCurrentToken(): Boolean = withContext(Dispatchers.IO) {
        if (!isFirebaseConfigured()) return@withContext false
        val token = fetchCurrentToken() ?: return@withContext false
        syncSpecificToken(token)
    }

    suspend fun syncSpecificToken(token: String): Boolean = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty() || !isFirebaseConfigured()) return@withContext false

        try {
            val user = SupabaseClientProvider.client.auth.currentUserOrNull()
                ?: return@withContext false
            if (!AccountSessionManager.isSessionActive(user.id)) return@withContext false

            val params = buildJsonObject {
                put("p_device_token", cleanToken)
                put("p_platform", "android")
            }
            SupabaseClientProvider.client.postgrest.rpc(
                "upsert_push_notification_token",
                parameters = params
            )

            if (!AccountSessionManager.isSessionActive(user.id)) {
                return@withContext false
            }
            Log.i(TAG, "FCM token registered for authenticated teacher (token omitted).")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "FCM token registration deferred: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * Best-effort token deactivation before an explicit remote sign-out.
     * Logout is never blocked indefinitely if the device is offline.
     */
    suspend fun deactivateCurrentToken() = withContext(Dispatchers.IO) {
        if (!isFirebaseConfigured()) return@withContext
        val user = SupabaseClientProvider.client.auth.currentUserOrNull()
            ?: return@withContext
        val token = fetchCurrentToken() ?: return@withContext
        val params = buildJsonObject {
            put("p_device_token", token)
        }
        SupabaseClientProvider.client.postgrest.rpc(
            "deactivate_push_notification_token",
            parameters = params
        )
        Log.i(TAG, "FCM token deactivated for authenticated teacher.")
    }

    private fun isFirebaseConfigured(): Boolean {
        val context = appContext ?: return false
        return try {
            FirebaseApp.getApps(context).isNotEmpty()
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun fetchCurrentToken(): String? = suspendCancellableCoroutine { continuation ->
        try {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (!continuation.isActive) return@addOnCompleteListener
                val token = if (task.isSuccessful) {
                    task.result?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                continuation.resume(token)
            }
        } catch (_: Throwable) {
            if (continuation.isActive) continuation.resume(null)
        }
    }
}
