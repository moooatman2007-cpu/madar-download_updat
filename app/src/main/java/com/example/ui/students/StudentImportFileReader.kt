package com.example.ui.students

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

object StudentImportFileReader {
    private const val TAG = "StudentImportReader"
    private const val MAX_IMPORT_BYTES = 10 * 1024 * 1024

    private fun reportStage(
        stage: String,
        onProgress: (String) -> Unit,
        startedAtNanos: Long
    ) {
        onProgress(stage)
        val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000L
        Log.d(TAG, "$stage (elapsedMs=$elapsedMs, thread=${Thread.currentThread().name})")
    }

    private val EXPORT_MIME_CANDIDATES = listOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "text/csv",
        "text/comma-separated-values",
        "application/csv",
        "text/plain"
    )

    private val LEGACY_XLS_SIGNATURE = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )

    private val UNSUPPORTED_EXTENSIONS = listOf(
        ".pdf", ".doc", ".docx", ".ppt", ".pptx",
        ".ods", ".odt", ".odp", ".xlsb", ".numbers",
        ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".svg", ".heic",
        ".mp3", ".mp4", ".wav", ".mkv", ".m4a", ".ogg", ".avi", ".mov", ".webm",
        ".rar", ".7z", ".html", ".htm", ".json", ".apk", ".exe"
    )

    private val UNSUPPORTED_MIME_PREFIXES = listOf(
        "image/",
        "audio/",
        "video/",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.",
        "application/vnd.openxmlformats-officedocument.presentationml."
    )

    private val UNSUPPORTED_MIME_TYPES = setOf(
        "application/pdf",
        "application/msword",
        "application/vnd.ms-powerpoint",
        "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.text",
        "application/vnd.ms-excel.sheet.binary.macroenabled.12",
        "application/json",
        "application/x-rar-compressed",
        "application/vnd.rar",
        "application/x-7z-compressed",
        "application/vnd.android.package-archive",
        "text/html"
    )

    fun read(
        context: Context,
        uri: Uri,
        onProgress: (String) -> Unit = {}
    ): Pair<ByteArray, String> {
        val startedAtNanos = System.nanoTime()
        val resolver = context.contentResolver
        reportStage("جارٍ فحص معلومات الملف...", onProgress, startedAtNanos)
        val queriedName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            }
        }.getOrNull()

        val rawName = queriedName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringAfterLast(':')
                ?.takeIf { it.isNotBlank() }
            ?: "ملف الطلاب"

        reportStage("جارٍ فتح الملف من مدير الملفات...", onProgress, startedAtNanos)
        val mimeType = runCatching { resolver.getType(uri) }
            .getOrNull()
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .orEmpty()
        val lowerName = rawName.lowercase()
        val extension = lowerName.substringAfterLast('.', "")

        if (UNSUPPORTED_EXTENSIONS.any { lowerName.endsWith(it) } ||
            mimeType in UNSUPPORTED_MIME_TYPES ||
            UNSUPPORTED_MIME_PREFIXES.any { mimeType.startsWith(it) }
        ) {
            throw IllegalArgumentException("نوع الملف غير مدعوم. استخدم ملف Excel بصيغة XLSX أو CSV.")
        }

        val (stream, candidateName) = try {
            openStreamWithFallbacks(resolver, uri, rawName, mimeType, onProgress, startedAtNanos)
        } catch (se: SecurityException) {
            throw IllegalArgumentException("تعذر الوصول إلى الملف بسبب انتهاء صلاحية الإذن. أعد اختيار الملف من الجهاز.", se)
        } ?: if (mimeType.startsWith("application/vnd.google-apps.")) {
            throw IllegalArgumentException("الملف المختار من Google Drive بصيغة سحابية. نزّله أو صدّره بصيغة XLSX أو CSV ثم أعد المحاولة.")
        } else {
            throw IllegalArgumentException("تعذر فتح الملف المحدد. جرّب اختيار الملف من «التنزيلات» أو مدير الملفات.")
        }

        reportStage("جارٍ تحميل محتوى الملف...", onProgress, startedAtNanos)
        val bytes = try {
            stream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_IMPORT_BYTES) { "حجم الملف أكبر من 10 ميجابايت." }
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
        } catch (se: SecurityException) {
            throw IllegalArgumentException("تعذر قراءة الملف بسبب انتهاء صلاحية الإذن. أعد اختيار الملف من الجهاز.", se)
        } catch (ioe: IOException) {
            throw IllegalArgumentException("تعذر قراءة محتوى الملف. تأكد أن الملف محفوظ على الجهاز وغير تالف ثم أعد المحاولة.", ioe)
        }

        require(bytes.isNotEmpty()) { "الملف المحدد فارغ." }
        reportStage("اكتمل تحميل الملف، جارٍ فحص صيغة Excel أو CSV...", onProgress, startedAtNanos)

        val isZip = bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
        val isLegacyXls = bytes.size >= LEGACY_XLS_SIGNATURE.size &&
            LEGACY_XLS_SIGNATURE.indices.all { idx -> bytes[idx] == LEGACY_XLS_SIGNATURE[idx] }

        require(extension != "xls" && !isLegacyXls) {
            "الملف بصيغة Excel القديمة XLS. افتحه في Excel أو Google Sheets واحفظه بصيغة XLSX أو CSV ثم أعد المحاولة."
        }

        val openXmlMimeTypes = setOf(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-excel.sheet.macroenabled.12"
        )
        if (extension in setOf("xlsx", "xlsm") || mimeType in openXmlMimeTypes) {
            require(isZip) { "ملف Excel غير مكتمل أو تالف. أعد حفظه بصيغة XLSX." }
        }

        val resolvedName = when {
            candidateName.contains('.') -> candidateName
            isZip -> "$candidateName.xlsx"
            else -> "$candidateName.csv"
        }
        reportStage("اكتمل تحميل الملف بنجاح.", onProgress, startedAtNanos)
        return bytes to resolvedName
    }

    private fun openStreamWithFallbacks(
        resolver: ContentResolver,
        uri: Uri,
        rawName: String,
        mimeType: String,
        onProgress: (String) -> Unit,
        startedAtNanos: Long
    ): Pair<InputStream, String>? {
        val isVirtualGoogleApp = mimeType.startsWith("application/vnd.google-apps.")
        if (isVirtualGoogleApp) {
            reportStage("جارٍ تجهيز نسخة قابلة للقراءة من Google Drive...", onProgress, startedAtNanos)
            openExportedVirtualStream(resolver, uri, rawName)?.let { return it }
        }

        var securityFailure: SecurityException? = null

        try {
            reportStage("جارٍ فتح تدفق الملف...", onProgress, startedAtNanos)
            resolver.openInputStream(uri)?.let { return it to rawName }
        } catch (se: SecurityException) {
            securityFailure = se
        } catch (_: Throwable) {
            // Try fallback descriptor strategies below.
        }

        try {
            reportStage("جارٍ تجربة طريقة فتح بديلة للملف...", onProgress, startedAtNanos)
            val afd = resolver.openAssetFileDescriptor(uri, "r")
            if (afd != null) {
                return try {
                    afd.createInputStream() to rawName
                } catch (t: Throwable) {
                    runCatching { afd.close() }
                    throw t
                }
            }
        } catch (se: SecurityException) {
            securityFailure = securityFailure ?: se
        } catch (_: Throwable) {
            // Continue to next fallback.
        }

        try {
            val pfd: ParcelFileDescriptor? = resolver.openFileDescriptor(uri, "r")
            if (pfd != null) {
                return ParcelFileDescriptor.AutoCloseInputStream(pfd) to rawName
            }
        } catch (se: SecurityException) {
            securityFailure = securityFailure ?: se
        } catch (_: Throwable) {
            // Continue to next fallback.
        }

        if (uri.scheme.equals("file", ignoreCase = true)) {
            val filePath = uri.path
            if (!filePath.isNullOrBlank()) {
                val file = File(filePath)
                if (file.exists() && file.canRead()) {
                    runCatching { FileInputStream(file) }.getOrNull()?.let { return it to rawName }
                }
            }
        }

        openExportedVirtualStream(resolver, uri, rawName)?.let { return it }
        if (securityFailure != null) throw securityFailure
        return null
    }

    private fun openExportedVirtualStream(
        resolver: ContentResolver,
        uri: Uri,
        rawName: String
    ): Pair<InputStream, String>? {
        val streamTypes = runCatching { resolver.getStreamTypes(uri, "*/*") }.getOrNull().orEmpty()
        if (streamTypes.isEmpty()) return null

        val preferredMime = EXPORT_MIME_CANDIDATES.firstOrNull { candidate ->
            streamTypes.any { it.equals(candidate, ignoreCase = true) }
        } ?: streamTypes.firstOrNull {
            it.contains("spreadsheet", ignoreCase = true) ||
                it.contains("excel", ignoreCase = true) ||
                it.contains("csv", ignoreCase = true)
        } ?: return null

        val afd = runCatching {
            resolver.openTypedAssetFileDescriptor(uri, preferredMime, null)
        }.getOrNull() ?: return null

        val stream = try {
            afd.createInputStream()
        } catch (t: Throwable) {
            runCatching { afd.close() }
            return null
        }

        val resolvedName = when {
            rawName.contains('.') -> rawName
            preferredMime.contains("spreadsheet", ignoreCase = true) -> "$rawName.xlsx"
            preferredMime.contains("csv", ignoreCase = true) -> "$rawName.csv"
            else -> rawName
        }
        return stream to resolvedName
    }
}
