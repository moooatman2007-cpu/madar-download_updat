package com.example.data

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.russhwolf.settings.Settings
import com.russhwolf.settings.SharedPreferencesSettings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.serializer.KotlinXSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

object SupabaseClientProvider {
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun getSettings(): Settings? {
        val ctx = appContext
        return ctx?.let {
            try {
                val encryptedSettings = com.example.data.auth.KeystoreEncryptedSettings(it)
                // Probe encryption/decryption path so environments without AndroidKeyStore (e.g. JVM tests) fallback cleanly.
                encryptedSettings.hasKey("__probe__")
                java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                encryptedSettings
            } catch (t: Throwable) {
                Log.w("SupabaseClient", "AndroidKeyStore unavailable, falling back to SharedPreferencesSettings", t)
                try {
                    val prefs = it.getSharedPreferences("supabase_session", Context.MODE_PRIVATE)
                    SharedPreferencesSettings(prefs)
                } catch (inner: Throwable) {
                    Log.e("SupabaseClient", "Failed to create SharedPreferencesSettings", inner)
                    null
                }
            }
        }
    }

    @Volatile
    private var _mockTeacherId: String? = null

    /**
     * Test-only / Debug-only mock teacher identifier.
     * In release/production builds (BuildConfig.DEBUG == false), this strictly returns null
     * and setters are ignored, guaranteeing identity is sourced exclusively from Supabase Auth.
     */
    var mockTeacherId: String?
        get() = if (BuildConfig.DEBUG) _mockTeacherId else null
        set(value) {
            if (BuildConfig.DEBUG) {
                _mockTeacherId = value
            }
        }

    internal data class EndpointConfigOverride(
        val supabaseUrl: String?,
        val edgeFunctionUrl: String?
    )

    @Volatile
    internal var endpointConfigOverrideForTesting: EndpointConfigOverride? = null

    private fun readBuildConfigSupabaseUrl(): String = try {
        BuildConfig.SUPABASE_URL
    } catch (_: Exception) {
        ""
    }

    private fun readBuildConfigEdgeFunctionUrl(): String = try {
        BuildConfig.SUPABASE_EDGE_FUNCTION_URL
    } catch (_: Exception) {
        ""
    }

    internal fun resolveBaseUrl(rawUrl: String?): String {
        val supabaseUrl = (rawUrl ?: "").trim()
        return if (supabaseUrl.isNotBlank() && !supabaseUrl.contains("placeholder", ignoreCase = true)) {
            supabaseUrl.trimEnd('/')
        } else {
            "https://placeholder.supabase.co"
        }
    }

    val baseUrl: String
        get() = resolveBaseUrl(
            endpointConfigOverrideForTesting?.supabaseUrl ?: readBuildConfigSupabaseUrl()
        )

    /**
     * Resolves an Edge Function endpoint URL deterministically.
     * Extracts the base functions path (/functions/v1) even if configuredUrl
     * accidentally specifies a specific function name (such as /waha-session).
     */
    fun resolveEdgeFunctionUrl(
        configuredUrl: String?,
        baseUrl: String,
        functionName: String
    ): String {
        val cleanName = functionName.trim().trim('/')
        val trimmed = (configuredUrl ?: "").trim().trimEnd('/')
        val functionsPath = "/functions/v1"

        val functionsBaseUrl = if (trimmed.isNotBlank() && !trimmed.contains("placeholder", ignoreCase = true)) {
            val functionsPathIndex = trimmed.indexOf(functionsPath)
            if (functionsPathIndex >= 0) {
                trimmed.substring(0, functionsPathIndex + functionsPath.length)
            } else {
                // SUPABASE_EDGE_FUNCTION_URL may be either the project URL or a
                // function URL. Normalize both forms to the shared Functions API base.
                val knownFunctionNames = listOf(
                    cleanName,
                    "waha-session",
                    "waha-webhook",
                    "studentmanager-notification-worker",
                    "send-subscription-receipt"
                ).filter { it.isNotBlank() }.distinct()

                val projectUrl = knownFunctionNames.fold(trimmed) { candidate, knownName ->
                    candidate.removeSuffix("/$knownName")
                }.trimEnd('/')
                "$projectUrl$functionsPath"
            }
        } else {
            val cleanBase = baseUrl.trim().trimEnd('/')
            if (cleanBase.isNotBlank() && !cleanBase.contains("placeholder", ignoreCase = true)) {
                "$cleanBase$functionsPath"
            } else {
                "https://placeholder.supabase.co$functionsPath"
            }
        }

        return if (cleanName.isNotBlank()) {
            "$functionsBaseUrl/$cleanName"
        } else {
            functionsBaseUrl
        }
    }

    fun getEdgeFunctionUrl(functionName: String): String {
        val configuredUrl = endpointConfigOverrideForTesting?.edgeFunctionUrl
            ?: readBuildConfigEdgeFunctionUrl()
        return resolveEdgeFunctionUrl(configuredUrl, baseUrl, functionName)
    }

    val client: SupabaseClient by lazy {
        val supabaseUrl = try {
            BuildConfig.SUPABASE_URL
        } catch (e: Exception) {
            ""
        }

        val supabaseKey = try {
            BuildConfig.SUPABASE_PUBLISHABLE_KEY
        } catch (e: Exception) {
            ""
        }

        createSupabaseClient(
            supabaseUrl = if (supabaseUrl.isNotBlank()) supabaseUrl else "https://placeholder.supabase.co",
            supabaseKey = if (supabaseKey.isNotBlank()) supabaseKey else "placeholder-key"
        ) {
            requestTimeout = 60.seconds
            val customSettings = getSettings()
            install(Auth) {
                scheme = "studentmanager"
                host = "login-callback"
                defaultRedirectUrl = "studentmanager://login-callback"
                sessionManager = if (customSettings != null) {
                    io.github.jan.supabase.auth.SettingsSessionManager(customSettings)
                } else {
                    try {
                        io.github.jan.supabase.auth.SettingsSessionManager()
                    } catch (t: Throwable) {
                        Log.e("SupabaseClient", "Persistent session storage unavailable, using memory", t)
                        io.github.jan.supabase.auth.MemorySessionManager()
                    }
                }
                codeVerifierCache = if (customSettings != null) {
                    io.github.jan.supabase.auth.SettingsCodeVerifierCache(customSettings)
                } else {
                    try {
                        io.github.jan.supabase.auth.SettingsCodeVerifierCache()
                    } catch (_: Throwable) {
                        io.github.jan.supabase.auth.MemoryCodeVerifierCache()
                    }
                }
            }
            install(Postgrest)
            install(Storage) {
                resumable {
                    cache = if (customSettings != null) {
                        io.github.jan.supabase.storage.resumable.SettingsResumableCache(customSettings)
                    } else {
                        try {
                            io.github.jan.supabase.storage.resumable.SettingsResumableCache()
                        } catch (t: Throwable) {
                            Log.w("SupabaseClient", "Resumable upload settings cache unavailable, using memory", t)
                            io.github.jan.supabase.storage.resumable.MemoryResumableCache()
                        }
                    }
                }
            }
            defaultSerializer = KotlinXSerializer(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
    }
}
