import java.io.File
import java.util.Base64

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
}

val hasGoogleServicesConfig = listOf(
  "google-services.json",
  "src/debug/google-services.json",
  "src/release/google-services.json"
).any { file(it).exists() }

if (hasGoogleServicesConfig) {
  apply(plugin = libs.plugins.google.services.get().pluginId)
}

fun parseEnvContent(content: String): Map<String, String> {
  val envMap = mutableMapOf<String, String>()
  for (line in content.lines()) {
    val trimmed = line.trim().removePrefix("\uFEFF")
    if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
      val splitIndex = trimmed.indexOf('=')
      if (splitIndex != -1) {
        val key = trimmed.substring(0, splitIndex).trim().removePrefix("\uFEFF")
        val value = trimmed.substring(splitIndex + 1).trim().trim('"', '\'')
        if (key.isNotEmpty()) {
          envMap[key] = value
        }
      }
    }
  }
  return envMap
}

val rootEnvFileRegular = rootProject.layout.projectDirectory.file(".env")
val rootEnvTextProvider = providers.fileContents(rootEnvFileRegular).asText
val rootEnvMap: Map<String, String> = parseEnvContent(rootEnvTextProvider.orNull ?: "")

fun resolveConfigProperty(key: String, envMap: Map<String, String> = rootEnvMap): String {
  val systemEnv = providers.environmentVariable(key).orNull
  if (!systemEnv.isNullOrBlank()) {
    return systemEnv.trim()
  }
  return envMap[key]?.trim() ?: ""
}

val expectedSupabaseProjectRef = "oknpfsvmopdsgsfbbdcs"

val useStagingEnv = providers.gradleProperty("useStagingEnv")
  .map { it.equals("true", ignoreCase = true) }
  .getOrElse(false)
val gradleStagingProjectRef = providers.gradleProperty("STAGING_PROJECT_REF")

val requestedTaskNames = gradle.startParameter.taskNames
val hasReleaseTaskRequested = requestedTaskNames.any {
  it.contains("release", ignoreCase = true)
}

if (hasReleaseTaskRequested && !hasGoogleServicesConfig) {
  throw GradleException(
    "BLOCKED: Release builds require app/google-services.json for the teacher Firebase package 'com.aistudio.studentmanager.xpseeg'. Restore the production Firebase config before building so FCM notifications remain enabled."
  )
}

if (useStagingEnv && hasReleaseTaskRequested) {
  throw GradleException(
    "BLOCKED: '-PuseStagingEnv=true' cannot be used with Release/Production tasks ($requestedTaskNames). Production APK must only target '$expectedSupabaseProjectRef'."
  )
}

val stagingEnvFileRegular = rootProject.layout.projectDirectory.file(".env.staging")
val stagingEnvTextProvider = providers.fileContents(stagingEnvFileRegular).asText
val stagingEnvMap: Map<String, String> = parseEnvContent(stagingEnvTextProvider.orNull ?: "")

fun resolveStagingConfigProperty(
  stagingKey: String,
  fallbackFileKey: String,
  envMap: Map<String, String> = stagingEnvMap
): String {
  val sysStaging = providers.environmentVariable(stagingKey).orNull
  if (!sysStaging.isNullOrBlank()) {
    return sysStaging.trim()
  }
  val fileStaging = envMap[stagingKey]?.trim()
  if (!fileStaging.isNullOrBlank()) {
    return fileStaging
  }
  return envMap[fallbackFileKey]?.trim() ?: ""
}

val resolvedStagingProjectRef: String = (
  gradleStagingProjectRef.orNull?.trim()?.takeIf { it.isNotEmpty() }
    ?: resolveStagingConfigProperty("STAGING_PROJECT_REF", "STAGING_PROJECT_REF")
)

fun validateSupabaseConfig(
  supabaseUrl: String,
  supabaseKey: String,
  supabaseEdgeUrl: String,
  hasEnvFile: Boolean,
  hasSystemEnvUrl: Boolean = false,
  targetProjectRef: String = expectedSupabaseProjectRef,
  isStagingMode: Boolean = false
): List<String> {
  val errors = mutableListOf<String>()
  val envFileLabel = if (isStagingMode) ".env.staging" else ".env"

  if (isStagingMode) {
    if (targetProjectRef.isBlank()) {
      errors.add("Missing or empty 'STAGING_PROJECT_REF' (set it in '.env.staging', STAGING_PROJECT_REF env var, or -PSTAGING_PROJECT_REF=...).")
    } else if (targetProjectRef == expectedSupabaseProjectRef) {
      errors.add("'STAGING_PROJECT_REF' must NOT equal Production project ref '$expectedSupabaseProjectRef'.")
    }
  }

  if (!hasEnvFile && !hasSystemEnvUrl) {
    errors.add("Missing root '$envFileLabel' file. Builds require a real '$envFileLabel' file or environment variables containing Supabase client configuration${if (targetProjectRef.isNotBlank()) " for project '$targetProjectRef'" else ""}.")
  }

  if (supabaseUrl.isBlank()) {
    errors.add("Missing or empty '${if (isStagingMode) "STAGING_SUPABASE_URL" else "SUPABASE_URL"}' (set it in root '$envFileLabel' or environment variables).")
  } else if (supabaseUrl.contains("placeholder", ignoreCase = true)) {
    errors.add("'SUPABASE_URL' contains a placeholder value.")
  } else if (!supabaseUrl.startsWith("https://")) {
    errors.add("'SUPABASE_URL' must start with 'https://'.")
  } else if (isStagingMode && supabaseUrl.contains(expectedSupabaseProjectRef)) {
    errors.add("BLOCKED: Staging 'SUPABASE_URL' must NOT point to Production project ref '$expectedSupabaseProjectRef'.")
  } else if (targetProjectRef.isNotBlank() && !supabaseUrl.contains(targetProjectRef)) {
    errors.add("'SUPABASE_URL' does not match expected Supabase project ref '$targetProjectRef'.")
  }

  if (supabaseKey.isBlank()) {
    errors.add("Missing or empty '${if (isStagingMode) "STAGING_SUPABASE_PUBLISHABLE_KEY" else "SUPABASE_PUBLISHABLE_KEY"}' (set it in root '$envFileLabel' or environment variables).")
  } else if (supabaseKey.contains("placeholder", ignoreCase = true)) {
    errors.add("'SUPABASE_PUBLISHABLE_KEY' contains a placeholder value.")
  } else if (supabaseKey.startsWith("sb_secret_", ignoreCase = true) || supabaseKey.contains("service_role", ignoreCase = true)) {
    errors.add("'SUPABASE_PUBLISHABLE_KEY' must not be a secret/service_role key.")
  }

  if (supabaseEdgeUrl.isBlank()) {
    errors.add("Missing or empty '${if (isStagingMode) "STAGING_SUPABASE_EDGE_FUNCTION_URL" else "SUPABASE_EDGE_FUNCTION_URL"}' (set it in root '$envFileLabel' or environment variables).")
  } else if (supabaseEdgeUrl.contains("placeholder", ignoreCase = true)) {
    errors.add("'SUPABASE_EDGE_FUNCTION_URL' contains a placeholder value.")
  } else if (!supabaseEdgeUrl.startsWith("https://")) {
    errors.add("'SUPABASE_EDGE_FUNCTION_URL' must start with 'https://'.")
  } else if (isStagingMode && supabaseEdgeUrl.contains(expectedSupabaseProjectRef)) {
    errors.add("BLOCKED: Staging 'SUPABASE_EDGE_FUNCTION_URL' must NOT point to Production project ref '$expectedSupabaseProjectRef'.")
  } else if (targetProjectRef.isNotBlank() && !supabaseEdgeUrl.contains(targetProjectRef)) {
    errors.add("'SUPABASE_EDGE_FUNCTION_URL' does not match expected Supabase project ref '$targetProjectRef'.")
  }

  return errors
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.studentmanager.xpseeg"
    minSdk = 24
    targetSdk = 36
    // CI sets VERSION_CODE (must increase on every Play upload)
    versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toIntOrNull() ?: 202612103
    versionName = providers.environmentVariable("VERSION_NAME").orNull?.takeIf { it.isNotBlank() } ?: "1.0.9"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    val useStagingConfigForDebug = useStagingEnv && !hasReleaseTaskRequested
    val resolvedSupabaseUrl = if (useStagingConfigForDebug) {
      resolveStagingConfigProperty("STAGING_SUPABASE_URL", "SUPABASE_URL")
    } else {
      resolveConfigProperty("SUPABASE_URL")
    }
    val resolvedSupabasePublishableKey = if (useStagingConfigForDebug) {
      resolveStagingConfigProperty("STAGING_SUPABASE_PUBLISHABLE_KEY", "SUPABASE_PUBLISHABLE_KEY")
    } else {
      resolveConfigProperty("SUPABASE_PUBLISHABLE_KEY")
    }
    val resolvedSupabaseEdgeFunctionUrl = (if (useStagingConfigForDebug) {
      resolveStagingConfigProperty("STAGING_SUPABASE_EDGE_FUNCTION_URL", "SUPABASE_EDGE_FUNCTION_URL")
    } else {
      resolveConfigProperty("SUPABASE_EDGE_FUNCTION_URL")
    }).trim().trimEnd('/').let { rawEdge ->
      when {
        rawEdge.isBlank() || rawEdge.contains("placeholder", ignoreCase = true) -> rawEdge
        rawEdge.contains("/functions/v1") -> rawEdge.substring(0, rawEdge.indexOf("/functions/v1") + "/functions/v1".length)
        else -> "${rawEdge.removeSuffix("/functions").removeSuffix("/rest/v1").trimEnd('/')}/functions/v1"
      }
    }

    buildConfigField("String", "SUPABASE_URL", "\"$resolvedSupabaseUrl\"")
    buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$resolvedSupabasePublishableKey\"")
    buildConfigField("String", "SUPABASE_EDGE_FUNCTION_URL", "\"$resolvedSupabaseEdgeFunctionUrl\"")
  }


  signingConfigs {
    val releaseKeystorePath = providers.environmentVariable("KEYSTORE_PATH").orNull ?: "${rootDir}/my-upload-key.jks"
    val releaseStorePassword = providers.environmentVariable("STORE_PASSWORD").orNull ?: ""
    val releaseKeyAlias = providers.environmentVariable("KEY_ALIAS").orNull ?: "upload"
    val releaseKeyPassword = providers.environmentVariable("KEY_PASSWORD").orNull?.takeIf { it.isNotBlank() } ?: releaseStorePassword

    create("release") {
      storeFile = file(releaseKeystorePath)
      storePassword = releaseStorePassword
      keyAlias = releaseKeyAlias
      keyPassword = releaseKeyPassword
    }
    // Optional: only used when a shared debug.keystore exists (it is git-ignored).
    // Otherwise AGP falls back to the default ~/.android/debug.keystore.
    create("debugConfig") {
      val sharedDebugKeystore = file("${rootDir}/debug.keystore")
      if (sharedDebugKeystore.exists()) {
        storeFile = sharedDebugKeystore
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // STRICT: Release builds MUST ONLY use the production release signing configuration.
      // Under NO circumstances is debugConfig allowed as a fallback.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      val debugConfig = signingConfigs.getByName("debugConfig")
      if (debugConfig.storeFile != null) signingConfig = debugConfig
    }
  }
  compileOptions {
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      isReturnDefaultValues = true
      all {
        it.maxHeapSize = "1024m"
        // Robolectric downloads android-all-instrumented at test runtime. Maven Central
        // can return HTTP 429 when many test classes request the same SDK concurrently.
        // Use Google's Maven Central mirror, following Robolectric's own CI configuration.
        // Override with ROBOLECTRIC_DEPENDENCY_REPO_URL only when a mirror is unavailable.
        it.systemProperty(
          "robolectric.dependency.repo.url",
          providers.environmentVariable("ROBOLECTRIC_DEPENDENCY_REPO_URL")
            .orElse("https://maven-central.storage-download.googleapis.com/maven2/")
            .get()
        )
        it.systemProperty("robolectric.dependency.repo.id", "googleMavenCentral")
        // Keep CI failures actionable: include the full assertion and Compose semantics diff.
        it.testLogging {
          events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
          exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
          showExceptions = true
          showCauses = true
          showStackTraces = true
        }
        it.reports.junitXml.required.set(true)
        it.reports.html.required.set(true)
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

val rawSysSupabaseUrl = providers.environmentVariable("SUPABASE_URL")
val rawSysSupabaseKey = providers.environmentVariable("SUPABASE_PUBLISHABLE_KEY")
val rawSysSupabaseEdge = providers.environmentVariable("SUPABASE_EDGE_FUNCTION_URL")
val rawSysStagingRef = providers.environmentVariable("STAGING_PROJECT_REF")
val rawSysStagingUrl = providers.environmentVariable("STAGING_SUPABASE_URL")
val rawSysStagingKey = providers.environmentVariable("STAGING_SUPABASE_PUBLISHABLE_KEY")
val rawSysStagingEdge = providers.environmentVariable("STAGING_SUPABASE_EDGE_FUNCTION_URL")

val verifySupabaseConfig = tasks.register("verifySupabaseConfig") {
  description = "Validates that required Supabase client settings are configured without placeholders and match the selected environment (Production or Staging Debug)."
  group = "verification"

  val envTextProvider = rootEnvTextProvider
  val stagingTextProvider = stagingEnvTextProvider
  val isStaging = useStagingEnv
  val gradleStagingRefProvider = gradleStagingProjectRef
  val sysUrlProvider = rawSysSupabaseUrl
  val sysKeyProvider = rawSysSupabaseKey
  val sysEdgeProvider = rawSysSupabaseEdge
  val sysStagingRefProvider = rawSysStagingRef
  val sysStagingUrlProvider = rawSysStagingUrl
  val sysStagingKeyProvider = rawSysStagingKey
  val sysStagingEdgeProvider = rawSysStagingEdge
  val prodRef = expectedSupabaseProjectRef

  doFirst {
    fun parseLocalEnv(content: String): Map<String, String> {
      val map = mutableMapOf<String, String>()
      for (line in content.lines()) {
        val trimmed = line.trim().removePrefix("\uFEFF")
        if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
          val idx = trimmed.indexOf('=')
          if (idx != -1) {
            val k = trimmed.substring(0, idx).trim().removePrefix("\uFEFF")
            val v = trimmed.substring(idx + 1).trim().trim('"', '\'')
            if (k.isNotEmpty()) map[k] = v
          }
        }
      }
      return map
    }

    val rawEnvText = if (isStaging) stagingTextProvider.orNull else envTextProvider.orNull
    val hasEnv = rawEnvText != null
    val envMap = parseLocalEnv(rawEnvText ?: "")
    val envFileLabel = if (isStaging) ".env.staging" else ".env"

    fun resolveLocal(sysPrimary: String?, primaryKey: String, fallbackKey: String = primaryKey): String {
      val s = sysPrimary?.trim() ?: ""
      if (s.isNotEmpty()) return s
      val primaryVal = envMap[primaryKey]?.trim() ?: ""
      if (primaryVal.isNotEmpty()) return primaryVal
      return envMap[fallbackKey]?.trim() ?: ""
    }

    val targetRef = if (isStaging) {
      gradleStagingRefProvider.orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: resolveLocal(sysStagingRefProvider.orNull, "STAGING_PROJECT_REF")
    } else {
      prodRef
    }

    val u = if (isStaging) {
      resolveLocal(sysStagingUrlProvider.orNull, "STAGING_SUPABASE_URL", "SUPABASE_URL")
    } else {
      resolveLocal(sysUrlProvider.orNull, "SUPABASE_URL")
    }
    val k = if (isStaging) {
      resolveLocal(sysStagingKeyProvider.orNull, "STAGING_SUPABASE_PUBLISHABLE_KEY", "SUPABASE_PUBLISHABLE_KEY")
    } else {
      resolveLocal(sysKeyProvider.orNull, "SUPABASE_PUBLISHABLE_KEY")
    }
    val e = if (isStaging) {
      resolveLocal(sysStagingEdgeProvider.orNull, "STAGING_SUPABASE_EDGE_FUNCTION_URL", "SUPABASE_EDGE_FUNCTION_URL")
    } else {
      resolveLocal(sysEdgeProvider.orNull, "SUPABASE_EDGE_FUNCTION_URL")
    }

    val errors = mutableListOf<String>()
    if (isStaging) {
      if (targetRef.isBlank()) {
        errors.add("Missing or empty 'STAGING_PROJECT_REF' (set it in '.env.staging', STAGING_PROJECT_REF env var, or -PSTAGING_PROJECT_REF=...).")
      } else if (targetRef == prodRef) {
        errors.add("'STAGING_PROJECT_REF' must NOT equal Production project ref '$prodRef'.")
      }
    }

    val hasSysUrl = if (isStaging) {
      sysStagingUrlProvider.orNull?.isNotBlank() == true
    } else {
      sysUrlProvider.orNull?.isNotBlank() == true
    }

    if (!hasEnv && !hasSysUrl) {
      errors.add("Missing root '$envFileLabel' file. Provide '$envFileLabel' at the project root or set environment variables${if (targetRef.isNotBlank()) " for Supabase project '$targetRef'" else ""}.")
    }
    if (u.isBlank()) {
      errors.add("Missing or empty '${if (isStaging) "STAGING_SUPABASE_URL" else "SUPABASE_URL"}' in '$envFileLabel' or environment variables.")
    } else if (u.contains("placeholder", ignoreCase = true)) {
      errors.add("'SUPABASE_URL' contains a placeholder value.")
    } else if (!u.startsWith("https://")) {
      errors.add("'SUPABASE_URL' must start with 'https://'.")
    } else if (isStaging && u.contains(prodRef)) {
      errors.add("BLOCKED: Staging 'SUPABASE_URL' must NOT target Production project ref '$prodRef'.")
    } else if (targetRef.isNotBlank() && !u.contains(targetRef)) {
      errors.add("'SUPABASE_URL' must target Supabase project ref '$targetRef'.")
    }

    if (k.isBlank()) {
      errors.add("Missing or empty '${if (isStaging) "STAGING_SUPABASE_PUBLISHABLE_KEY" else "SUPABASE_PUBLISHABLE_KEY"}' in '$envFileLabel' or environment variables.")
    } else if (k.contains("placeholder", ignoreCase = true)) {
      errors.add("'SUPABASE_PUBLISHABLE_KEY' contains a placeholder value.")
    } else if (k.startsWith("sb_secret_", ignoreCase = true) || k.contains("service_role", ignoreCase = true)) {
      errors.add("'SUPABASE_PUBLISHABLE_KEY' must not be a secret or service_role key.")
    } else {
      val isPublishable = k.startsWith("sb_publishable_") && k.length > "sb_publishable_".length
      val isJwt = k.split('.').size == 3 && k.startsWith("eyJ")
      if (!isPublishable && !isJwt) {
        errors.add("'SUPABASE_PUBLISHABLE_KEY' must be a valid sb_publishable_ key or legacy anon JWT key.")
      }
      if (isJwt) {
        val decodedPayload = runCatching {
          val p = k.split('.')[1]
          val padded = p + "=".repeat((4 - p.length % 4) % 4)
          String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
        }.getOrDefault("")
        if (decodedPayload.contains("\"role\":\"service_role\"", ignoreCase = true) ||
            decodedPayload.contains("\"role\": \"service_role\"", ignoreCase = true)) {
          errors.add("'SUPABASE_PUBLISHABLE_KEY' JWT has role 'service_role' which is forbidden in the APK.")
        }
        val refMatch = Regex(""""ref"\s*:\s*"([^"]+)"""").find(decodedPayload)?.groupValues?.getOrNull(1)
        if (!refMatch.isNullOrBlank() && targetRef.isNotBlank() && refMatch != targetRef) {
          errors.add("'SUPABASE_PUBLISHABLE_KEY' JWT ref does not match target Supabase project ref '$targetRef'.")
        }
      }
    }

    if (e.isBlank()) {
      errors.add("Missing or empty '${if (isStaging) "STAGING_SUPABASE_EDGE_FUNCTION_URL" else "SUPABASE_EDGE_FUNCTION_URL"}' in '$envFileLabel' or environment variables.")
    } else if (e.contains("placeholder", ignoreCase = true)) {
      errors.add("'SUPABASE_EDGE_FUNCTION_URL' contains a placeholder value.")
    } else if (!e.startsWith("https://")) {
      errors.add("'SUPABASE_EDGE_FUNCTION_URL' must start with 'https://'.")
    } else if (isStaging && e.contains(prodRef)) {
      errors.add("BLOCKED: Staging 'SUPABASE_EDGE_FUNCTION_URL' must NOT target Production project ref '$prodRef'.")
    } else if (targetRef.isNotBlank() && !e.contains(targetRef)) {
      errors.add("'SUPABASE_EDGE_FUNCTION_URL' must target Supabase project ref '$targetRef'.")
    } else if (!e.trimEnd('/').endsWith("/functions/v1")) {
      errors.add("'SUPABASE_EDGE_FUNCTION_URL' must end with '/functions/v1'.")
    }

    if (errors.isNotEmpty()) {
      val modeLabel = if (isStaging) "STAGING DEBUG" else "PRODUCTION"
      val errorMessage = buildString {
        appendLine()
        appendLine("==================================================================================")
        appendLine("❌ SUPABASE CONFIGURATION CHECK FAILED [$modeLabel] (NO PLACEHOLDER / EMPTY BUILDCONFIG):")
        appendLine("==================================================================================")
        errors.forEachIndexed { index, err ->
          appendLine("  [${index + 1}] $err")
        }
        appendLine("==================================================================================")
        appendLine("Configure ${if (isStaging) "STAGING_PROJECT_REF, STAGING_SUPABASE_URL, STAGING_SUPABASE_PUBLISHABLE_KEY, and STAGING_SUPABASE_EDGE_FUNCTION_URL in '.env.staging'" else "SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, and SUPABASE_EDGE_FUNCTION_URL in '.env'"}")
        appendLine("==================================================================================")
      }
      throw GradleException(errorMessage)
    }
  }
}

val verifyLiveEdgeFunctionIntegration = tasks.register("verifyLiveEdgeFunctionIntegration") {
  description = "Integration verification task: validates live .env / .env.staging Edge Function endpoints."
  group = "verification"
  dependsOn(verifySupabaseConfig)

  val envTextProvider = rootEnvTextProvider
  val stagingTextProvider = stagingEnvTextProvider
  val isStaging = useStagingEnv
  val gradleStagingRefProvider = gradleStagingProjectRef
  val sysUrlProvider = rawSysSupabaseUrl
  val sysEdgeProvider = rawSysSupabaseEdge
  val sysStagingRefProvider = rawSysStagingRef
  val sysStagingUrlProvider = rawSysStagingUrl
  val sysStagingEdgeProvider = rawSysStagingEdge
  val prodRef = expectedSupabaseProjectRef

  doFirst {
    fun parseLocalEnv(content: String): Map<String, String> {
      val map = mutableMapOf<String, String>()
      for (line in content.lines()) {
        val trimmed = line.trim().removePrefix("\uFEFF")
        if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
          val idx = trimmed.indexOf('=')
          if (idx != -1) {
            val k = trimmed.substring(0, idx).trim().removePrefix("\uFEFF")
            val v = trimmed.substring(idx + 1).trim().trim('"', '\'')
            if (k.isNotEmpty()) map[k] = v
          }
        }
      }
      return map
    }

    val rawText = if (isStaging) stagingTextProvider.orNull else envTextProvider.orNull
    val envMap = parseLocalEnv(rawText ?: "")
    val targetRef = if (isStaging) {
      gradleStagingRefProvider.orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: sysStagingRefProvider.orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: envMap["STAGING_PROJECT_REF"]?.trim()
        ?: ""
    } else {
      prodRef
    }
    val liveBaseUrl = (if (isStaging) {
      sysStagingUrlProvider.orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: envMap["STAGING_SUPABASE_URL"]?.trim()?.takeIf { it.isNotEmpty() }
        ?: envMap["SUPABASE_URL"]?.trim()
    } else {
      sysUrlProvider.orNull?.trim()?.takeIf { it.isNotEmpty() } ?: envMap["SUPABASE_URL"]?.trim()
    } ?: "").trimEnd('/')
    val liveEdgeUrl = (if (isStaging) {
      sysStagingEdgeProvider.orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: envMap["STAGING_SUPABASE_EDGE_FUNCTION_URL"]?.trim()?.takeIf { it.isNotEmpty() }
        ?: envMap["SUPABASE_EDGE_FUNCTION_URL"]?.trim()
    } else {
      sysEdgeProvider.orNull?.trim()?.takeIf { it.isNotEmpty() } ?: envMap["SUPABASE_EDGE_FUNCTION_URL"]?.trim()
    } ?: "").trimEnd('/')

    val expectedFunctionsPrefix = if (liveEdgeUrl.contains("/functions/v1")) {
      liveEdgeUrl.substring(0, liveEdgeUrl.indexOf("/functions/v1") + "/functions/v1".length)
    } else {
      "$liveBaseUrl/functions/v1"
    }

    listOf("studentmanager-notification-worker", "waha-session", "waha-webhook").forEach { fn ->
      val endpoint = "$expectedFunctionsPrefix/$fn"
      if (
        !endpoint.startsWith("https://") ||
        (isStaging && endpoint.contains(prodRef)) ||
        targetRef.isBlank() ||
        !endpoint.contains(targetRef) ||
        endpoint.contains("placeholder", ignoreCase = true)
      ) {
        throw GradleException("Invalid live Edge Function integration endpoint for '$fn': $endpoint")
      }
    }
  }
}

val verifyReleasePreconditions = tasks.register("verifyReleasePreconditions") {
  description = "Validates that all production release preconditions (signing keystore, passwords, and .env Supabase credentials) are properly satisfied."
  group = "verification"
  dependsOn(verifySupabaseConfig)

  val isStaging = useStagingEnv
  val rootDirPath = rootDir.absolutePath
  val keystorePathProvider = providers.environmentVariable("KEYSTORE_PATH")
  val storePasswordProvider = providers.environmentVariable("STORE_PASSWORD")
  val keyAliasProvider = providers.environmentVariable("KEY_ALIAS")
  val keyPasswordProvider = providers.environmentVariable("KEY_PASSWORD")

  doFirst {
    val errors = mutableListOf<String>()
    if (isStaging) {
      errors.add("Release builds are strictly forbidden when '-PuseStagingEnv=true' is active.")
    }

    // 1. Keystore file check
    val releaseKeystorePath = keystorePathProvider.orNull ?: "$rootDirPath/my-upload-key.jks"
    val keystoreFile = File(releaseKeystorePath)
    if (!keystoreFile.exists()) {
      errors.add("Production Keystore file missing at: ${keystoreFile.absolutePath} (Set KEYSTORE_PATH env var or place 'my-upload-key.jks' in root directory).")
    }

    // 2. STORE_PASSWORD check
    val storePassword = storePasswordProvider.orNull
    if (storePassword.isNullOrBlank()) {
      errors.add("Missing or empty 'STORE_PASSWORD' environment variable.")
    }

    // 3. KEY_ALIAS check
    val keyAlias = keyAliasProvider.orNull ?: "upload"
    if (keyAlias.isBlank()) {
      errors.add("Missing or empty 'KEY_ALIAS' environment variable.")
    }

    // 4. KEY_PASSWORD check
    val keyPassword = keyPasswordProvider.orNull ?: storePassword
    if (keyPassword.isNullOrBlank()) {
      errors.add("Missing or empty 'KEY_PASSWORD' environment variable.")
    }

    if (errors.isNotEmpty()) {
      val errorMessage = buildString {
        appendLine()
        appendLine("==================================================================================")
        appendLine("❌ PRODUCTION BUILD SAFETY GATE FAILED:")
        appendLine("==================================================================================")
        errors.forEachIndexed { index, err ->
          appendLine("  [${index + 1}] $err")
        }
        appendLine("==================================================================================")
        appendLine("Release build cannot proceed with missing or invalid production credentials.")
        appendLine("Please provide the required keystore and .env configurations before building release.")
        appendLine("==================================================================================")
      }
      throw GradleException(errorMessage)
    }
  }
}

val requireSupabaseConfigForDebug = providers.gradleProperty("requireSupabaseConfig")
  .map { it.equals("true", ignoreCase = true) }
  .getOrElse(false)

// Keep verifySupabaseConfig strict for all Release builds and whenever -PrequireSupabaseConfig=true
// is passed. Allow local/preview Debug builds to proceed without .env so the app compiles and
// surfaces SupabaseConfigErrorScreen safely at runtime instead of using placeholder credentials.
if (requireSupabaseConfigForDebug) {
  tasks.matching {
    it.name in listOf(
      "preDebugBuild",
      "generateDebugBuildConfig",
      "compileDebugKotlin",
      "assembleDebug",
      "packageDebug",
      "installDebug",
      "bundleDebug"
    )
  }.configureEach {
    dependsOn(verifySupabaseConfig)
  }
}

tasks.matching {
  it.name in listOf(
    "preReleaseBuild",
    "generateReleaseBuildConfig",
    "compileReleaseKotlin",
    "bundleRelease",
    "assembleRelease",
    "packageReleaseBundle",
    "signReleaseBundle",
    "validateSigningRelease"
  )
}.configureEach {
  dependsOn(verifyReleasePreconditions)
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  coreLibraryDesugaring(libs.desugar.jdk.libs)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.mlkit.barcode.scanning)
  implementation(libs.zxing.core)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // Encrypt the full local teacher Room database; the passphrase is wrapped by Android Keystore.
  implementation("net.zetetic:sqlcipher-android:4.21.0@aar")
  implementation("androidx.sqlite:sqlite:2.7.0")
  implementation(libs.coil.compose)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.messaging)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(platform(libs.supabase.bom))
  implementation(libs.supabase.postgrest)
  implementation(libs.supabase.auth)
  implementation(libs.supabase.storage)
  implementation(libs.supabase.realtime)
  implementation(libs.ktor.client.okhttp)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.androidx.work.testing)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  ksp(libs.androidx.room.compiler)
}
