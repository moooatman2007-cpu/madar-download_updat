package com.example.ui.students

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

object StudentImportFileReader {
    private const val MAX_IMPORT_BYTES = 10 * 1024 * 1024

    private val EXPORT_MIME_CANDIDATES = listOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "text/csv",
        "text/comma-separated-values",
        "application/csv",
        "text/plain"
    )

    private val UNSUPPORTED_EXTENSIONS = listOf(
        ".pdf", ".doc", ".docx", ".ppt", ".pptx",
        ".jpg", ".jpeg", ".png", ".webp", ".gif",
        ".mp3", ".mp4", ".wav", ".mkv", ".apk"
    )

    fun read(context: Context, uri: Uri): Pair<ByteArray, String> {
        val resolver = context.contentResolver
        val queriedName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            }
        }.getOrNull()

        val rawName = queriedName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "ملف الطلاب"

        val mimeType = runCatching { resolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        val lowerName = rawName.lowercase()

        if (UNSUPPORTED_EXTENSIONS.any { lowerName.endsWith(it) } ||
            mimeType == "application/pdf" ||
            mimeType.startsWith("image/") ||
            mimeType.startsWith("audio/") ||
            mimeType.startsWith("video/")
        ) {
            throw IllegalArgumentException("نوع الملف غير مدعوم. استخدم ملف Excel بصيغة XLSX أو CSV.")
        }

        val (stream, resolvedName) = openStreamWithFallbacks(resolver, uri, rawName, mimeType)
            ?: if (mimeType.startsWith("application/vnd.google-apps.")) {
                throw IllegalArgumentException("الملف المختار من Google Drive بصيغة سحابية. نزّله أو صدّره بصيغة XLSX أو CSV ثم أعد المحاولة.")
            } else {
                throw IllegalArgumentException("تعذر فتح الملف المحدد. جرّب اختيار الملف من «التنزيلات» أو مدير الملفات.")
            }

        val bytes = stream.use { input ->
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

        require(bytes.isNotEmpty()) { "الملف المحدد فارغ." }
        return bytes to resolvedName
    }

    private fun openStreamWithFallbacks(
        resolver: ContentResolver,
        uri: Uri,
        rawName: String,
        mimeType: String
    ): Pair<InputStream, String>? {
        val isVirtualGoogleApp = mimeType.startsWith("application/vnd.google-apps.")
        if (isVirtualGoogleApp) {
            openExportedVirtualStream(resolver, uri, rawName)?.let { return it }
        }

        runCatching { resolver.openInputStream(uri) }.getOrNull()?.let { return it to rawName }

        runCatching { resolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }
            .getOrNull()
            ?.let { return it to rawName }

        runCatching {
            val pfd: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "r") ?: return@runCatching null
            ParcelFileDescriptor.AutoCloseInputStream(pfd)
        }.getOrNull()?.let { return it to rawName }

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

        val stream = runCatching {
            resolver.openTypedAssetFileDescriptor(uri, preferredMime, null)?.createInputStream()
        }.getOrNull() ?: return null

        val resolvedName = when {
            rawName.contains('.') -> rawName
            preferredMime.contains("spreadsheet", ignoreCase = true) -> "$rawName.xlsx"
            preferredMime.contains("csv", ignoreCase = true) -> "$rawName.csv"
            else -> rawName
        }
        return stream to resolvedName
    }
}
