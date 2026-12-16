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
import io.github.jan.supabase.realtime.Realtime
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
                Log.w("SupabaseClient", "AndroidKeyStore unavailable, falling back to SharedPreferencesSettings")
                try {
                    val prefs = it.getSharedPreferences("supabase_session", Context.MODE_PRIVATE)
                    SharedPreferencesSettings(prefs)
                } catch (_: Throwable) {
                    Log.e("SupabaseClient", "Failed to create SharedPreferencesSettings")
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
        val edgeFunctionUrl: String?,
        val publishableKey: String? = null
    )

    @Volatile
    internal var endpointConfigOverrideForTesting: EndpointConfigOverride? = null

    private fun readBuildConfigSupabaseUrl(): String = try {
        BuildConfig.SUPABASE_URL
    } catch (_: Exception) {
        ""
    }

    private fun readBuildConfigPublishableKey(): String = try {
        BuildConfig.SUPABASE_PUBLISHABLE_KEY
    } catch (_: Exception) {
        ""
    }

    private fun readBuildConfigEdgeFunctionUrl(): String = try {
        BuildConfig.SUPABASE_EDGE_FUNCTION_URL
    } catch (_: Exception) {
        ""
    }

    fun getPublishableKey(): String =
        (endpointConfigOverrideForTesting?.publishableKey ?: readBuildConfigPublishableKey()).trim()

    fun getRawSupabaseUrl(): String =
        (endpointConfigOverrideForTesting?.supabaseUrl ?: readBuildConfigSupabaseUrl()).trim()

    fun getRawEdgeFunctionUrl(): String =
        (endpointConfigOverrideForTesting?.edgeFunctionUrl ?: readBuildConfigEdgeFunctionUrl()).trim()

    /**
     * Centralized configuration validation run before initializing SupabaseClient or repositories.
     * Strictly rejects empty, placeholder, insecure HTTP, or secret/service_role values.
     */
    fun validateConfig(enforceExpectedRef: Boolean = true): SupabaseConfigValidationResult {
        val rawUrl = getRawSupabaseUrl()
        val rawKey = getPublishableKey()
        val rawEdge = getRawEdgeFunctionUrl()
        return SupabaseConfigValidator.validate(
            supabaseUrl = rawUrl,
            supabaseKey = rawKey,
            supabaseEdgeUrl = rawEdge,
            expectedProjectRef = SupabaseConfigValidator.EXPECTED_PROJECT_REF,
            enforceExpectedRef = enforceExpectedRef
        )
    }

    fun isConfigured(): Boolean = validateConfig().isValid

    /**
     * Resolves the Supabase base URL without ever silently substituting a placeholder host.
     * Returns an empty string when unconfigured or invalid.
     */
    internal fun resolveBaseUrl(rawUrl: String?): String {
        val supabaseUrl = (rawUrl ?: "").trim().trimEnd('/')
        return if (
            supabaseUrl.isNotBlank() &&
            !supabaseUrl.contains("placeholder", ignoreCase = true) &&
            supabaseUrl.startsWith("https://", ignoreCase = true)
        ) {
            supabaseUrl
        } else {
            ""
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
     * Never returns a placeholder host.
     */
    fun resolveEdgeFunctionUrl(
        configuredUrl: String?,
        baseUrl: String,
        functionName: String
    ): String {
        val cleanName = functionName.trim().trim('/')
        val trimmed = (configuredUrl ?: "").trim().trimEnd('/')

        val functionsBaseUrl = if (
            trimmed.isNotBlank() &&
            !trimmed.contains("placeholder", ignoreCase = true) &&
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            val fv1Index = trimmed.indexOf("/functions/v1")
            if (fv1Index != -1) {
                trimmed.substring(0, fv1Index + "/functions/v1".length)
            } else {
                val strippedHostOrBase = trimmed
                    .removeSuffix("/$cleanName")
                    .removeSuffix("/waha-session")
                    .removeSuffix("/waha-webhook")
                    .removeSuffix("/studentmanager-notification-worker")
                    .removeSuffix("/send-subscription-receipt")
                    .removeSuffix("/subscription-review")
                    .removeSuffix("/subscription-payment-notify")
                    .removeSuffix("/functions")
                    .removeSuffix("/rest/v1")
                    .trimEnd('/')
                "$strippedHostOrBase/functions/v1"
            }
        } else {
            val cleanBase = resolveBaseUrl(baseUrl)
            if (cleanBase.isNotBlank()) {
                "$cleanBase/functions/v1"
            } else {
                return ""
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

    @Volatile
    private var cachedClient: SupabaseClient? = null

    private val clientLock = Any()

    /**
     * Returns the singleton SupabaseClient if configuration is valid, or null without crashing.
     */
    fun getClientOrNull(): SupabaseClient? = try {
        client
    } catch (_: SupabaseConfigurationException) {
        null
    }

    /**
     * Singleton SupabaseClient. Strictly refuses to initialize with missing, placeholder,
     * insecure, or secret/service_role configuration values.
     */
    val client: SupabaseClient
        get() {
            synchronized(clientLock) {
                // Revalidate configuration before returning a cached client. This prevents
                // a stale singleton from bypassing the strict endpoint/key checks.
                val validation = validateConfig(enforceExpectedRef = true)
                if (!validation.isValid) {
                    throw SupabaseConfigurationException(validation)
                }
                cachedClient?.let { return it }
                val supabaseUrl = getRawSupabaseUrl().trimEnd('/')
                val supabaseKey = getPublishableKey()
                val created = createSupabaseClient(
                    supabaseUrl = supabaseUrl,
                    supabaseKey = supabaseKey
                ) {
                    requestTimeout = 60.seconds
                    val customSettings = getSettings()
                    install(Auth) {
                        // Opening a system picker stops the activity. With lifecycle callbacks on,
                        // supabase-kt then resets the session to Initializing, which disrupts the
                        // screen that is waiting for the picker result.
                        enableLifecycleCallbacks = false
                        scheme = "studentmanager"
                        host = "login-callback"
                        defaultRedirectUrl = "studentmanager://login-callback"
                        sessionManager = if (customSettings != null) {
                            io.github.jan.supabase.auth.SettingsSessionManager(customSettings)
                        } else {
                            try {
                                io.github.jan.supabase.auth.SettingsSessionManager()
                            } catch (_: Throwable) {
                                Log.e("SupabaseClient", "Persistent session storage unavailable, using memory")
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
                    install(Realtime)
                    install(Storage) {
                        resumable {
                            cache = if (customSettings != null) {
                                io.github.jan.supabase.storage.resumable.SettingsResumableCache(customSettings)
                            } else {
                                try {
                                    io.github.jan.supabase.storage.resumable.SettingsResumableCache()
                                } catch (_: Throwable) {
                                    Log.w("SupabaseClient", "Resumable upload settings cache unavailable, using memory")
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
                cachedClient = created
                return created
            }
        }
}
