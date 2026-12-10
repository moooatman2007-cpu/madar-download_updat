package com.example.ui.students

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

/**
 * Dependency-free reader for Excel OpenXML (.xlsx/.xlsm) and CSV files.
 * It accepts UTF-8, UTF-16 and legacy Arabic Windows-1256 CSV exports.
 * Formulas, formatting and macros are ignored; cached cell values are imported.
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
    private const val MAX_EXPANDED_XLSX_BYTES = 20 * 1024 * 1024
    private const val MAX_HEADER_SCAN_ROWS = 20

    private val legacyXlsSignature = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )

    private val studentNameHeaders = setOf(
        "الاسم", "اسمالطالب", "اسم", "اسمالطالببالكامل", "الاسمبالكامل",
        "اسم الطالب رباعي".let(::normalizeHeader), "studentname", "studentfullname",
        "fullname", "student", "name"
    )

    private val gradeHeaders = setOf(
        "الصف", "الصفالدراسي", "الصفالحالي", "المرحلة", "المرحلةالدراسية",
        "الصفالمستوى", "grade", "gradename", "gradelevel", "class", "classroom",
        "schoolgrade"
    )

    fun parse(bytes: ByteArray): List<StudentImportRawRow> {
        require(bytes.isNotEmpty()) { "الملف فارغ." }
        require(bytes.size <= MAX_IMPORT_BYTES) { "حجم الملف أكبر من 10 ميجابايت." }
        require(!isLegacyXls(bytes)) {
            "الملف بصيغة Excel القديمة XLS. افتحه في Excel أو Google Sheets واحفظه بصيغة XLSX أو CSV."
        }

        val rows = if (isZipFile(bytes)) {
            parseXlsx(bytes)
        } else {
            parseCsv(decodeCsv(bytes))
        }
        return toStudentRows(rows)
    }

    private fun isZipFile(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    private fun isLegacyXls(bytes: ByteArray): Boolean =
        bytes.size >= legacyXlsSignature.size &&
            legacyXlsSignature.indices.all { bytes[it] == legacyXlsSignature[it] }

    private fun decodeCsv(bytes: ByteArray): String {
        require(!isLegacyXls(bytes)) {
            "الملف بصيغة Excel القديمة XLS. احفظه بصيغة XLSX أو CSV ثم أعد المحاولة."
        }

        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }

        // Some CSV providers omit the BOM even though Excel wrote UTF-16.
        if (bytes.size >= 4 && bytes[1] == 0.toByte() && bytes[3] == 0.toByte()) {
            return String(bytes, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[2] == 0.toByte()) {
            return String(bytes, StandardCharsets.UTF_16BE)
        }

        val utf8 = runCatching {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()
        return (utf8 ?: Charset.forName("windows-1256").newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
            .decode(ByteBuffer.wrap(bytes))
            .toString()).removePrefix("\uFEFF")
    }

    private fun detectCsvDelimiter(content: String): Char {
        val candidates = listOf(',', ';', '\t')
        var counts = candidates.associateWith { 0 }.toMutableMap()
        var insideQuotes = false
        var index = 0
        var scannedRecords = 0

        while (index < content.length && scannedRecords < 20) {
            val char = content[index]
            when {
                char == '"' && insideQuotes && index + 1 < content.length && content[index + 1] == '"' -> index++
                char == '"' -> insideQuotes = !insideQuotes
                !insideQuotes && (char == '\n' || char == '\r') -> {
                    if (counts.values.sum() > 0) {
                        return counts.maxByOrNull { it.value }?.key ?: ','
                    }
                    scannedRecords++
                    if (char == '\r' && index + 1 < content.length && content[index + 1] == '\n') index++
                    counts = candidates.associateWith { 0 }.toMutableMap()
                }
                !insideQuotes && counts.containsKey(char) -> counts[char] = counts.getValue(char) + 1
            }
            index++
        }
        return counts.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key ?: ','
    }

    private fun parseCsv(content: String): List<List<String>> {
        val delimiter = detectCsvDelimiter(content)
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
                    rows.add(row.toList())
                    row.clear()
                    if (char == '\r' && i + 1 < content.length && content[i + 1] == '\n') i++
                }
                else -> cell.append(char)
            }
            i++
        }

        require(!insideQuotes) {
            "تنسيق CSV غير صحيح: يوجد نص بين علامتي اقتباس غير مغلقتين."
        }
        if (row.isNotEmpty() || cell.isNotEmpty()) {
            row.add(cell.toString())
            rows.add(row.toList())
        }
        return rows
    }

    private fun parseXlsx(bytes: ByteArray): List<List<String>> {
        val entries = mutableMapOf<String, ByteArray>()
        var expandedBytes = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                val shouldRead = !entry.isDirectory && (
                    name == "xl/sharedStrings.xml" ||
                    name == "xl/workbook.xml" ||
                    name == "xl/_rels/workbook.xml.rels" ||
                    name.matches(Regex("xl/worksheets/sheet\\d+\\.xml"))
                )
                if (shouldRead) {
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        expandedBytes += count
                        require(expandedBytes <= MAX_EXPANDED_XLSX_BYTES) {
                            "محتويات ملف Excel أكبر من الحد المسموح. قلّل حجم الملف أو قسّمه."
                        }
                        output.write(buffer, 0, count)
                    }
                    entries[name] = output.toByteArray()
                }
                zip.closeEntry()
            }
        }

        val worksheetPaths = resolveVisibleWorksheets(entries)
        if (worksheetPaths.isEmpty()) {
            throw IllegalArgumentException("لم أجد ورقة بيانات داخل ملف Excel. تأكد أن الملف بصيغة XLSX سليمة.")
        }

        val sharedStrings = entries["xl/sharedStrings.xml"]
            ?.let { parseSharedStrings(String(it, StandardCharsets.UTF_8)) }
            .orEmpty()
        val parsedWorksheets = worksheetPaths.mapNotNull { sheetPath ->
            entries[sheetPath]?.let { bytes ->
                runCatching {
                    parseWorksheet(String(bytes, StandardCharsets.UTF_8), sharedStrings)
                }.getOrNull()
            }
        }
        return parsedWorksheets.firstOrNull(::containsStudentHeaders)
            ?: parsedWorksheets.firstOrNull()
            ?: throw IllegalArgumentException("تعذر قراءة أوراق ملف Excel.")
    }

    private fun resolveVisibleWorksheets(entries: Map<String, ByteArray>): List<String> {
        val fallback = entries.keys
            .filter { it.matches(Regex("xl/worksheets/sheet\\d+\\.xml")) }
            .sortedBy { it.substringAfter("sheet").substringBefore(".xml").toIntOrNull() ?: Int.MAX_VALUE }

        val workbookXml = entries["xl/workbook.xml"]?.let { String(it, StandardCharsets.UTF_8) }
            ?: return fallback
        val relationshipsXml = entries["xl/_rels/workbook.xml.rels"]?.let { String(it, StandardCharsets.UTF_8) }
            ?: return fallback
        val relationshipIds = visibleSheetRelationshipIds(workbookXml)
        val ordered = relationshipIds.mapNotNull { relationshipId ->
            relationshipTarget(relationshipsXml, relationshipId)
                ?.let(::normalizeWorksheetPath)
                ?.takeIf { entries.containsKey(it) }
        }
        return (ordered + fallback).distinct()
    }

    private fun visibleSheetRelationshipIds(workbookXml: String): List<String> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(workbookXml))
        val ids = mutableListOf<String>()
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "sheet") {
                val state = parser.getAttributeValue(null, "state")
                if (state.isNullOrBlank() || state == "visible") {
                    val relationshipId = parser.getAttributeValue(
                        "http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id"
                    ) ?: parser.getAttributeValue(null, "r:id")
                        ?: parser.getAttributeValue(null, "id")
                    if (!relationshipId.isNullOrBlank()) ids.add(relationshipId)
                }
            }
            parser.next()
        }
        return ids
    }

    private fun relationshipTarget(relationshipsXml: String, relationshipId: String): String? {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(relationshipsXml))
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val targetMode = parser.getAttributeValue(null, "TargetMode")
                if (id == relationshipId && targetMode != "External") {
                    return parser.getAttributeValue(null, "Target")
                }
            }
            parser.next()
        }
        return null
    }

    private fun containsStudentHeaders(rows: List<List<String>>): Boolean =
        rows.take(MAX_HEADER_SCAN_ROWS).any { row ->
            val headers = row.map(::normalizeHeader)
            findHeader(headers, studentNameHeaders) != null && findHeader(headers, gradeHeaders) != null
        }

    private fun normalizeWorksheetPath(target: String): String? {
        if (target.isBlank()) return null
        val initialParts = if (target.startsWith("/")) {
            target.removePrefix("/").split('/')
        } else {
            ("xl/" + target).split('/')
        }
        val normalized = mutableListOf<String>()
        initialParts.forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (normalized.isNotEmpty()) normalized.removeAt(normalized.lastIndex)
                else -> normalized.add(part)
            }
        }
        return normalized.joinToString("/").takeIf { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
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
        if (rows.size < 2) {
            throw IllegalArgumentException("الملف لا يحتوي على صفوف طلاب بعد صف العناوين.")
        }

        val headerCandidates = rows.take(MAX_HEADER_SCAN_ROWS).map { row -> row.map(::normalizeHeader) }
        val headerRowIndex = headerCandidates.indexOfFirst { headers ->
            findHeader(headers, studentNameHeaders) != null && findHeader(headers, gradeHeaders) != null
        }
        if (headerRowIndex < 0) {
            val firstHeaders = rows.first().map(::normalizeHeader)
            if (findHeader(firstHeaders, studentNameHeaders) == null) {
                throw IllegalArgumentException("لم أجد عمود اسم الطالب. استخدم عنوان «اسم الطالب» أو «Student Name».")
            }
            throw IllegalArgumentException("لم أجد عمود الصف الدراسي. استخدم عنوان «الصف» أو «Grade».")
        }

        val headers = headerCandidates[headerRowIndex]
        val nameIndex = findHeader(headers, studentNameHeaders)
            ?: throw IllegalArgumentException("أضف عمودًا بعنوان «اسم الطالب» أو «Student Name».")
        val gradeIndex = findHeader(headers, gradeHeaders)
            ?: throw IllegalArgumentException("أضف عمودًا بعنوان «الصف» أو «Grade».")
        val phoneIndex = findHeader(headers, setOf(
            "رقموليالامر", "موبايلوليالامر", "تليفونوليالامر", "هاتفوليالامر",
            "رقمالهاتف", "رقمالموبايل", "الموبايل", "الهاتف", "التليفون",
            "phone", "parentphone", "parentmobile", "mobile", "phonenumber"
        ))
        val alternativeIndex = findHeader(headers, setOf(
            "رقمبديل", "هاتفبديل", "موبايلبديل", "رقمبديلوليالامر",
            "alternativephone", "secondaryphone", "alternatephone"
        ))
        val whatsAppIndex = findHeader(headers, setOf(
            "واتساب", "رقممتاحعليواتساب", "هللديهواتساب", "whatsapp", "haswhatsapp", "whatsappenabled"
        ))
        val groupIndex = findHeader(headers, setOf(
            "المجموعة", "اسمالمجموعة", "المجموعه", "group", "groupname"
        ))

        val dataRows = rows.withIndex()
            .drop(headerRowIndex + 1)
            .filter { (_, cells) -> cells.any { it.isNotBlank() } }
        require(dataRows.size <= 5_000) {
            "الحد الأقصى للاستيراد 5000 طالب في الدفعة الواحدة. قسّم الملف إلى ملفات أصغر."
        }
        if (dataRows.isEmpty()) {
            throw IllegalArgumentException("لم أجد أي بيانات طلاب أسفل صف العناوين.")
        }

        return dataRows.map { indexedRow ->
            val sourceIndex = indexedRow.index
            val cells = indexedRow.value
            val name = cells.getOrNull(nameIndex).orEmpty().trim()
            val grade = cells.getOrNull(gradeIndex).orEmpty().trim()

            val phone = normalizeEgyptianMobile(cells.getOrNull(phoneIndex ?: -1).orEmpty())
            val whatsAppRaw = cells.getOrNull(whatsAppIndex ?: -1).orEmpty().trim()
            val hasWhatsApp = if (phone.isBlank()) false else parseBoolean(whatsAppRaw, default = true)
            StudentImportRawRow(
                sourceRow = sourceIndex + 1,
                fullName = name,
                gradeName = grade,
                parentPhone = phone,
                alternativePhone = normalizeEgyptianMobile(cells.getOrNull(alternativeIndex ?: -1).orEmpty()).ifBlank { null },
                hasWhatsApp = hasWhatsApp,
                groupName = cells.getOrNull(groupIndex ?: -1).orEmpty().trim().ifBlank { null }
            )
        }
    }

    private fun findHeader(headers: List<String>, aliases: Set<String>): Int? {
        val normalizedAliases = aliases.map(::normalizeHeader).toSet()
        return headers.indexOfFirst { header -> header in normalizedAliases }.takeIf { it >= 0 }
    }

    private fun normalizeHeader(value: String): String = value
        .trim()
        .lowercase()
        .replace("أ", "ا")
        .replace("إ", "ا")
        .replace("آ", "ا")
        .replace("ى", "ي")
        .replace("ة", "ه")
        .replace("ـ", "")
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
