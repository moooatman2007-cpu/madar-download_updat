package com.example.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class AppUpdateManifest(
    val packageName: String,
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val releaseNotes: String
)

sealed interface AppUpdateCheckResult {
    data object UpToDate : AppUpdateCheckResult
    data class UpdateAvailable(val manifest: AppUpdateManifest) : AppUpdateCheckResult
}

object AppUpdateManifestParser {
    private const val EXPECTED_PACKAGE_NAME = "com.aistudio.studentmanager.xpseeg"
    private const val EXPECTED_APK_PATH =
        "/moooatman2007-cpu/madar-download_updat/releases/latest/download/Madar-Teacher.apk"

    fun parse(json: String): AppUpdateManifest? = runCatching {
        val root = Json.parseToJsonElement(json).jsonObject
        require(root["schemaVersion"]?.jsonPrimitive?.intOrNull == 1)

        val packageName = root["packageName"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val versionCode = root["versionCode"]?.jsonPrimitive?.intOrNull ?: 0
        val versionName = root["versionName"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val apkUrl = root["apkUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sha256 = root["sha256"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val releaseNotes = root["releaseNotes"]?.jsonPrimitive?.contentOrNull.orEmpty()

        require(packageName == EXPECTED_PACKAGE_NAME)
        require(versionCode > 0)
        require(versionName.isNotBlank() && versionName.length <= 40)
        require(sha256.matches(Regex("^[a-fA-F0-9]{64}$")))
        require(releaseNotes.length <= 2000)

        val uri = URI(apkUrl)
        require(uri.scheme.equals("https", ignoreCase = true))
        require(uri.host.equals("github.com", ignoreCase = true))
        require(uri.path == EXPECTED_APK_PATH)
        require(uri.query == null && uri.fragment == null)

        AppUpdateManifest(
            packageName = packageName,
            versionCode = versionCode,
            versionName = versionName,
            apkUrl = apkUrl,
            sha256 = sha256.lowercase(),
            releaseNotes = releaseNotes
        )
    }.getOrNull()
}

object AppUpdateRepository {
    private const val MANIFEST_URL =
        "https://github.com/moooatman2007-cpu/madar-download_updat/releases/latest/download/madar-update.json"
    private const val MAX_APK_BYTES = 180L * 1024L * 1024L

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkForUpdate(): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(MANIFEST_URL)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Update service returned HTTP ${response.code}")
            }
            val json = response.body?.string()
                ?: throw IOException("Update manifest is empty")
            val manifest = AppUpdateManifestParser.parse(json)
                ?: throw IOException("Update manifest is invalid")
            if (manifest.packageName != BuildConfig.APPLICATION_ID) {
                throw IOException("Update package does not match this app")
            }
            if (manifest.versionCode > BuildConfig.VERSION_CODE) {
                AppUpdateCheckResult.UpdateAvailable(manifest)
            } else {
                AppUpdateCheckResult.UpToDate
            }
        }
    }

    suspend fun downloadUpdate(context: Context, manifest: AppUpdateManifest): File =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val request = Request.Builder()
                .url(manifest.apkUrl)
                .header("Accept", "application/vnd.android.package-archive, application/octet-stream")
                .build()

            val directory = File(appContext.filesDir, "app_updates")
            if (!directory.exists() && !directory.mkdirs()) {
                throw IOException("Cannot create update cache directory")
            }
            val partialFile = File(directory, "Madar-Teacher.apk.part")
            val apkFile = File(directory, "Madar-Teacher.apk")
            partialFile.delete()

            try {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("APK download returned HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("APK download is empty")
                    val contentType = response.header("Content-Type").orEmpty()
                    if (contentType.contains("text/html", ignoreCase = true) ||
                        contentType.contains("application/json", ignoreCase = true)
                    ) {
                        throw IOException("APK download returned an unexpected content type")
                    }
                    if (body.contentLength() > MAX_APK_BYTES) {
                        throw IOException("APK file is too large")
                    }

                    val digest = MessageDigest.getInstance("SHA-256")
                    var totalBytes = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(partialFile).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                totalBytes += count
                                if (totalBytes > MAX_APK_BYTES) {
                                    throw IOException("APK file is too large")
                                }
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                        }
                    }

                    if (totalBytes == 0L) throw IOException("APK file is empty")
                    val actualHash = digest.digest().joinToString("") {
                        "%02x".format(it.toInt() and 0xff)
                    }
                    if (!actualHash.equals(manifest.sha256, ignoreCase = true)) {
                        throw IOException("APK checksum verification failed")
                    }

                    @Suppress("DEPRECATION")
                    val archiveInfo = appContext.packageManager.getPackageArchiveInfo(
                        partialFile.absolutePath,
                        PackageManager.GET_ACTIVITIES
                    ) ?: throw IOException("Downloaded file is not a valid Android package")

                    if (archiveInfo.packageName != BuildConfig.APPLICATION_ID) {
                        throw IOException("Downloaded package name does not match Madar")
                    }
                    val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        archiveInfo.longVersionCode
                    } else {
                        @Suppress("DEPRECATION")
                        archiveInfo.versionCode.toLong()
                    }
                    if (archiveVersionCode != manifest.versionCode.toLong()) {
                        throw IOException("Downloaded app version does not match update manifest")
                    }

                    if (apkFile.exists() && !apkFile.delete()) {
                        throw IOException("Cannot replace previous update file")
                    }
                    if (!partialFile.renameTo(apkFile)) {
                        partialFile.copyTo(apkFile, overwrite = true)
                        partialFile.delete()
                    }
                    apkFile
                }
            } catch (error: Exception) {
                partialFile.delete()
                throw error
            }
        }
}
