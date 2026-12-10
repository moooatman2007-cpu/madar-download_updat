package com.example.ui.students

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

/**
 * Small dependency-free reader for Excel .xlsx files and UTF-8 CSV files.
 * The importer deliberately reads values only; formulas, formatting and macros are ignored.
 */
data class StudentImportRawRow(
    val sourceRow: Int,
    val fullName: String,
    val gradeName: String,
    val parentPhone: String,
    val alternativePhone: String?,
    val hasWhatsApp: Boolean,
    val groupName: String?
)

object StudentImportParser {
    private const val MAX_IMPORT_BYTES = 10 * 1024 * 1024

    fun parse(bytes: ByteArray): List<StudentImportRawRow> {
        require(bytes.isNotEmpty()) { "الملف فارغ." }
        require(bytes.size <= MAX_IMPORT_BYTES) { "حجم الملف أكبر من 10 ميجابايت." }

        val rows = if (bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            parseXlsx(bytes)
        } else {
            val csv = String(bytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
            parseCsv(csv)
        }
        return toStudentRows(rows)
    }

    private fun parseCsv(content: String): List<List<String>> {
        val firstLine = content.lineSequence().firstOrNull().orEmpty()
        val delimiter = listOf(',', ';', '\t')
            .maxByOrNull { candidate -> firstLine.count { it == candidate } }
            ?.takeIf { candidate -> firstLine.count { it == candidate } > 0 }
            ?: ','

        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var insideQuotes = false
        var i = 0

        while (i < content.length) {
            val char = content[i]
            when {
                char == '"' && insideQuotes && i + 1 < content.length && content[i + 1] == '"' -> {
                    cell.append('"')
                    i++
                }
                char == '"' -> insideQuotes = !insideQuotes
                char == delimiter && !insideQuotes -> {
                    row.add(cell.toString())
                    cell.setLength(0)
                }
                (char == '\n' || char == '\r') && !insideQuotes -> {
                    row.add(cell.toString())
                    cell.setLength(0)
                    if (row.any { it.isNotBlank() }) rows.add(row.toList())
                    row.clear()
                    if (char == '\r' && i + 1 < content.length && content[i + 1] == '\n') i++
                }
                else -> cell.append(char)
            }
            i++
        }

        row.add(cell.toString())
        if (row.any { it.isNotBlank() }) rows.add(row.toList())
        return rows
    }

    private fun parseXlsx(bytes: ByteArray): List<List<String>> {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && (
                    entry.name == "xl/sharedStrings.xml" ||
                    entry.name.matches(Regex("xl/worksheets/sheet\\d+\\.xml"))
                )) {
                    val output = ByteArrayOutputStream()
                    zip.copyTo(output)
                    entries[entry.name] = output.toByteArray()
                }
                zip.closeEntry()
            }
        }

        val sheetPath = entries.keys
            .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { it.substringAfter("sheet").substringBefore(".xml").toIntOrNull() ?: Int.MAX_VALUE }
            .firstOrNull()
            ?: throw IllegalArgumentException("لم أجد ورقة بيانات داخل ملف Excel.")

        val sharedStrings = entries["xl/sharedStrings.xml"]
            ?.let { parseSharedStrings(String(it, StandardCharsets.UTF_8)) }
            .orEmpty()
        return parseWorksheet(String(entries.getValue(sheetPath), StandardCharsets.UTF_8), sharedStrings)
    }

    private fun parseSharedStrings(xml: String): List<String> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        val values = mutableListOf<String>()
        var inString = false
        var inText = false
        var current = StringBuilder()

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> {
                        inString = true
                        current = StringBuilder()
                    }
                    "t" -> if (inString) inText = true
                }
                XmlPullParser.TEXT -> if (inString && inText) current.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "si" -> {
                        values.add(current.toString())
                        inString = false
                        inText = false
                    }
                }
            }
            parser.next()
        }
        return values
    }

    private fun parseWorksheet(xml: String, sharedStrings: List<String>): List<List<String>> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        val rows = mutableListOf<List<String>>()
        var currentRow: MutableMap<Int, String>? = null
        var columnIndex = -1
        var cellType: String? = null
        var value = StringBuilder()
        var inlineText = StringBuilder()
        var readingValue = false
        var readingInlineText = false

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> currentRow = mutableMapOf()
                    "c" -> {
                        columnIndex = columnNumber(parser.getAttributeValue(null, "r").orEmpty())
                        cellType = parser.getAttributeValue(null, "t")
                        value = StringBuilder()
                        inlineText = StringBuilder()
                    }
                    "v" -> readingValue = true
                    "t" -> if (cellType == "inlineStr") readingInlineText = true
                }
                XmlPullParser.TEXT -> {
                    if (readingValue) value.append(parser.text)
                    if (readingInlineText) inlineText.append(parser.text)
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v" -> readingValue = false
                    "t" -> readingInlineText = false
                    "c" -> {
                        if (columnIndex >= 0) {
                            val resolved = when (cellType) {
                                "s" -> sharedStrings.getOrNull(value.toString().toIntOrNull() ?: -1).orEmpty()
                                "inlineStr", "str" -> inlineText.toString().ifBlank { value.toString() }
                                else -> value.toString()
                            }
                            currentRow?.set(columnIndex, resolved)
                        }
                        columnIndex = -1
                        cellType = null
                    }
                    "row" -> {
                        val cells = currentRow.orEmpty()
                        val lastColumn = cells.keys.maxOrNull() ?: -1
                        if (lastColumn >= 0) {
                            rows.add((0..lastColumn).map { cells[it].orEmpty() })
                        }
                        currentRow = null
                    }
                }
            }
            parser.next()
        }
        return rows
    }

    private fun columnNumber(cellReference: String): Int {
        val letters = cellReference.takeWhile { it.isLetter() }.uppercase()
        if (letters.isBlank()) return -1
        var result = 0
        letters.forEach { char ->
            result = result * 26 + (char - 'A' + 1)
        }
        return result - 1
    }

    private fun toStudentRows(rows: List<List<String>>): List<StudentImportRawRow> {
        if (rows.size < 2) throw IllegalArgumentException("الملف لا يحتوي على صفوف طلاب بعد صف العناوين.")
        require(rows.size <= 5_001) { "الحد الأقصى للاستيراد 5000 طالب في الدفعة الواحدة. قسّم الملف إلى ملفات أصغر." }
        val headers = rows.first().map(::normalizeHeader)
        val nameIndex = findHeader(headers, setOf("الاسم", "اسمالطالب", "اسم", "studentname", "fullname", "name"))
            ?: throw IllegalArgumentException("أضف عمودًا بعنوان «اسم الطالب» أو «Student Name».")
        val gradeIndex = findHeader(headers, setOf("الصف", "الصفالدراسي", "الصفالحالي", "grade", "gradename", "class"))
            ?: throw IllegalArgumentException("أضف عمودًا بعنوان «الصف» أو «Grade».")
        val phoneIndex = findHeader(headers, setOf("رقموليالامر", "هاتفوليالامر", "رقمالهاتف", "رقمالموبايل", "الهاتف", "phone", "parentphone", "mobile"))
        val alternativeIndex = findHeader(headers, setOf("رقمبديل", "هاتفبديل", "alternativephone", "secondaryphone"))
        val whatsAppIndex = findHeader(headers, setOf("واتساب", "whatsapp", "haswhatsapp"))
        val groupIndex = findHeader(headers, setOf("المجموعة", "اسمالمجموعة", "group", "groupname"))

        return rows.drop(1).mapIndexedNotNull { index, cells ->
            val name = cells.getOrNull(nameIndex).orEmpty().trim()
            val grade = cells.getOrNull(gradeIndex).orEmpty().trim()
            if (name.isBlank() && grade.isBlank() && cells.all { it.isBlank() }) return@mapIndexedNotNull null

            val phone = normalizeEgyptianMobile(cells.getOrNull(phoneIndex ?: -1).orEmpty())
            val whatsAppRaw = cells.getOrNull(whatsAppIndex ?: -1).orEmpty().trim()
            val hasWhatsApp = if (phone.isBlank()) false else parseBoolean(whatsAppRaw, default = true)
            StudentImportRawRow(
                sourceRow = index + 2,
                fullName = name,
                gradeName = grade,
                parentPhone = phone,
                alternativePhone = normalizeEgyptianMobile(cells.getOrNull(alternativeIndex ?: -1).orEmpty()).ifBlank { null },
                hasWhatsApp = hasWhatsApp,
                groupName = cells.getOrNull(groupIndex ?: -1).orEmpty().trim().ifBlank { null }
            )
        }
    }

    private fun findHeader(headers: List<String>, aliases: Set<String>): Int? =
        headers.indexOfFirst { header -> header in aliases }.takeIf { it >= 0 }

    private fun normalizeHeader(value: String): String = value
        .trim()
        .lowercase()
        .replace("أ", "ا")
        .replace("إ", "ا")
        .replace("آ", "ا")
        .replace("ى", "ي")
        .filter { it.isLetterOrDigit() }

    private fun normalizeEgyptianMobile(value: String): String {
        val digits = value.map { char ->
            when (char) {
                in '٠'..'٩' -> ('0'.code + (char - '٠')).toChar()
                in '۰'..'۹' -> ('0'.code + (char - '۰')).toChar()
                else -> char
            }
        }.filter { it.isDigit() }.joinToString("")
        // Excel may drop the leading zero when an Egyptian mobile is stored as a number.
        return when {
            digits.length == 10 && digits.matches(Regex("1[0125]\\d{8}")) -> "0$digits"
            digits.isNotEmpty() -> (if (value.trim().startsWith("+")) "+" else "") + digits
            else -> value.trim()
        }
    }

    private fun parseBoolean(value: String, default: Boolean): Boolean {
        if (value.isBlank()) return default
        return when (value.trim().lowercase()) {
            "1", "true", "yes", "y", "نعم", "متاح", "موجود" -> true
            "0", "false", "no", "n", "لا", "غيرمتاح", "غيرموجود" -> false
            else -> default
        }
    }
}
