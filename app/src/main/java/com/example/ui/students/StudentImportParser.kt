package com.example.ui.students

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Dependency-free reader for Excel OpenXML (.xlsx/.xlsm) and CSV files.
 * It accepts UTF-8, UTF-16LE/BE and legacy Arabic Windows-1256 CSV exports.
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
    private const val MAX_HEADER_SCAN_ROWS = 25
    private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private val legacyXlsSignature = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
    )

    private val studentNameHeaders = setOf(
        "الاسم", "اسمالطالب", "اسم", "اسمالطالببالكامل", "الاسمبالكامل",
        "اسمالطالبثلاثي", "اسمالطالبررباعي", "اسمالطالبرباعي", "الاسمرباعي", "الاسمثلاثي",
        "studentname", "studentfullname", "fullname", "student", "name"
    )

    private val gradeHeaders = setOf(
        "الصف", "الصفالدراسي", "الصفالحالي", "المرحلة", "المرحلةالدراسية",
        "المرحله", "المرحلهالدراسيه", "الصفالمستوى", "المستوى", "المستوي",
        "grade", "gradename", "gradelevel", "class", "classname", "classroom",
        "schoolgrade", "level", "stage"
    )

    fun parse(bytes: ByteArray, defaultGradeName: String? = null): List<StudentImportRawRow> {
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
        return toStudentRows(rows, defaultGradeName)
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

        // Some CSV exporters write UTF-16 without a BOM.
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

    private fun extractExcelSepDirective(content: String): Pair<Char?, Int> {
        val firstNewline = content.indexOfAny(charArrayOf('\n', '\r'))
        val firstLine = (if (firstNewline >= 0) content.substring(0, firstNewline) else content)
            .removePrefix("\uFEFF")
            .trim()
        val match = Regex("^sep=(.)$", RegexOption.IGNORE_CASE).matchEntire(firstLine)
            ?: return null to 0
        val delimiter = match.groupValues[1].firstOrNull() ?: return null to 0
        var resumeIndex = if (firstNewline >= 0) firstNewline + 1 else content.length
        if (firstNewline >= 0 && content[firstNewline] == '\r' &&
            resumeIndex < content.length && content[resumeIndex] == '\n'
        ) {
            resumeIndex++
        }
        return delimiter to resumeIndex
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
        val (explicitDelimiter, startOffset) = extractExcelSepDirective(content)
        val body = if (startOffset > 0) content.substring(startOffset) else content
        val delimiter = explicitDelimiter ?: detectCsvDelimiter(body)
        val rows = mutableListOf<List<String>>()
        if (startOffset > 0) {
            // Preserve 1-based physical file row numbers when sep= directive occupies line 1.
            rows.add(emptyList())
        }
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var insideQuotes = false
        var i = 0

        while (i < body.length) {
            val char = body[i]
            when {
                char == '"' && insideQuotes && i + 1 < body.length && body[i + 1] == '"' -> {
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
                    if (char == '\r' && i + 1 < body.length && body[i + 1] == '\n') i++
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
        val entries = try {
            readZipViaCentralDirectory(bytes) ?: readZipViaStream(bytes)
        } catch (e: ZipException) {
            throw IllegalArgumentException("ملف Excel تالف أو غير مكتمل. أعد حفظه بصيغة XLSX أو CSV.", e)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("تعذر فتح ملف Excel. تأكد أنه بصيغة XLSX غير تالفة.", e)
        }

        if (entries.containsKey("encryptioninfo") || entries.containsKey("encryptedpackage")) {
            throw IllegalArgumentException("ملف Excel محمي بكلمة مرور. افتحه وأزل الحماية ثم أعد حفظه بصيغة XLSX.")
        }

        val worksheetPaths = resolveVisibleWorksheets(entries)
        if (worksheetPaths.isEmpty()) {
            throw IllegalArgumentException("لم أجد ورقة بيانات داخل ملف Excel. تأكد أن الملف بصيغة XLSX سليمة.")
        }

        val sharedStrings = entries["xl/sharedstrings.xml"]
            ?.let { rawStrings ->
                try {
                    parseSharedStrings(decodeXmlBytes(rawStrings))
                } catch (e: Exception) {
                    throw IllegalArgumentException("ملف Excel تالف أو غير مكتمل. أعد حفظه بصيغة XLSX أو CSV.", e)
                }
            }
            .orEmpty()
        val parsedWorksheets = worksheetPaths.mapNotNull { sheetPath ->
            entries[sheetPath]?.let { sheetBytes ->
                runCatching {
                    parseWorksheet(decodeXmlBytes(sheetBytes), sharedStrings)
                }.getOrNull()
            }
        }
        return parsedWorksheets.firstOrNull { rows ->
            containsStudentHeaders(rows)
        } ?: parsedWorksheets.firstOrNull { it.isNotEmpty() }
            ?: throw IllegalArgumentException("تعذر قراءة أوراق ملف Excel أو أن الورقة فارغة.")
    }

    private fun normalizeZipEntryName(raw: String): String =
        raw.replace('\\', '/').removePrefix("/").lowercase()

    private fun isRelevantXlsxEntry(normalizedName: String): Boolean =
        normalizedName == "encryptioninfo" ||
            normalizedName == "encryptedpackage" ||
            normalizedName == "xl/sharedstrings.xml" ||
            normalizedName == "xl/workbook.xml" ||
            normalizedName == "xl/_rels/workbook.xml.rels" ||
            (normalizedName.startsWith("xl/worksheets/") && normalizedName.endsWith(".xml"))

    private fun readZipViaCentralDirectory(bytes: ByteArray): Map<String, ByteArray>? {
        val tempFile = runCatching { File.createTempFile("madar_import_", ".xlsx") }.getOrNull()
            ?: return null
        return try {
            tempFile.writeBytes(bytes)
            ZipFile(tempFile).use { zipFile ->
                val entries = mutableMapOf<String, ByteArray>()
                var expandedBytes = 0
                val enumEntries = zipFile.entries()
                while (enumEntries.hasMoreElements()) {
                    val entry: ZipEntry = enumEntries.nextElement()
                    val name = normalizeZipEntryName(entry.name)
                    if (!entry.isDirectory && isRelevantXlsxEntry(name)) {
                        zipFile.getInputStream(entry).use { input ->
                            val (data, total) = readLimitedEntry(input, expandedBytes)
                            expandedBytes = total
                            entries[name] = data
                        }
                    }
                }
                entries.takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun readZipViaStream(bytes: ByteArray): Map<String, ByteArray> {
        val entries = mutableMapOf<String, ByteArray>()
        var expandedBytes = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = normalizeZipEntryName(entry.name)
                if (!entry.isDirectory && isRelevantXlsxEntry(name)) {
                    val (data, total) = readLimitedEntry(zip, expandedBytes)
                    expandedBytes = total
                    entries[name] = data
                }
                zip.closeEntry()
            }
        }
        return entries
    }

    private fun readLimitedEntry(input: InputStream, currentTotal: Int): Pair<ByteArray, Int> {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = currentTotal
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_EXPANDED_XLSX_BYTES) {
                "محتويات ملف Excel أكبر من الحد المسموح. قلّل حجم الملف أو قسّمه."
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray() to total
    }

    private fun decodeXmlBytes(bytes: ByteArray): String {
        val raw = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            else -> String(bytes, StandardCharsets.UTF_8)
        }
        return raw.removePrefix("\uFEFF")
    }

    private fun newXmlParser(xml: String): XmlPullParser {
        val parser = Xml.newPullParser()
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true) }
        parser.setInput(StringReader(xml.removePrefix("\uFEFF")))
        return parser
    }

    private fun resolveVisibleWorksheets(entries: Map<String, ByteArray>): List<String> {
        val fallback = entries.keys
            .filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
            .sortedWith(
                compareBy<String>(
                    { path ->
                        Regex("sheet(\\d+)\\.xml$").find(path)?.groupValues?.get(1)?.toIntOrNull()
                            ?: Int.MAX_VALUE
                    },
                    { it }
                )
            )

        val workbookXml = entries["xl/workbook.xml"]?.let(::decodeXmlBytes)
            ?: return fallback
        val relationshipsXml = entries["xl/_rels/workbook.xml.rels"]?.let(::decodeXmlBytes)
            ?: return fallback
        val ordered = runCatching {
            val relationshipIds = visibleSheetRelationshipIds(workbookXml)
            relationshipIds.mapNotNull { relationshipId ->
                relationshipTarget(relationshipsXml, relationshipId)
                    ?.let(::normalizeWorksheetPath)
                    ?.lowercase()
                    ?.takeIf { entries.containsKey(it) }
            }
        }.getOrElse { emptyList() }
        return (ordered + fallback).distinct()
    }

    private fun visibleSheetRelationshipIds(workbookXml: String): List<String> {
        val parser = newXmlParser(workbookXml)
        val ids = mutableListOf<String>()
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "sheet") {
                val state = parser.getAttributeValue(null, "state")
                if (state.isNullOrBlank() || state == "visible") {
                    val relationshipId = parser.getAttributeValue(REL_NS, "id")
                        ?: parser.getAttributeValue(null, "r:id")
                        ?: parser.getAttributeValue(null, "id")
                    if (!relationshipId.isNullOrBlank()) ids.add(relationshipId)
                }
            }
            parser.next()
        }
        return ids
    }

    private fun relationshipTarget(relationshipsXml: String, relationshipId: String): String? {
        val parser = newXmlParser(relationshipsXml)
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
        } || rows.take(MAX_HEADER_SCAN_ROWS).any { row ->
            val headers = row.map(::normalizeHeader)
            findHeader(headers, studentNameHeaders) != null
        }

    private fun normalizeWorksheetPath(target: String): String? {
        if (target.isBlank()) return null
        val cleaned = target.replace('\\', '/')
        val initialParts = if (cleaned.startsWith("/")) {
            cleaned.removePrefix("/").split('/')
        } else {
            ("xl/" + cleaned).split('/')
        }
        val normalized = mutableListOf<String>()
        initialParts.forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (normalized.isNotEmpty()) normalized.removeAt(normalized.lastIndex)
                else -> normalized.add(part)
            }
        }
        return normalized.joinToString("/").takeIf {
            val lower = it.lowercase()
            lower.startsWith("xl/worksheets/") && lower.endsWith(".xml")
        }
    }

    private fun parseSharedStrings(xml: String): List<String> {
        val parser = newXmlParser(xml)
        val values = mutableListOf<String>()
        var inString = false
        var inText = false
        var phoneticDepth = 0
        var current = StringBuilder()

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> {
                        inString = true
                        phoneticDepth = 0
                        current = StringBuilder()
                    }
                    "rPh" -> if (inString) phoneticDepth++
                    "t" -> if (inString && phoneticDepth == 0) inText = true
                }
                XmlPullParser.TEXT -> if (inString && inText && phoneticDepth == 0) {
                    current.append(parser.text)
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                    "si" -> {
                        values.add(current.toString())
                        inString = false
                        inText = false
                        phoneticDepth = 0
                    }
                }
            }
            parser.next()
        }
        return values
    }

    private fun parseWorksheet(xml: String, sharedStrings: List<String>): List<List<String>> {
        val parser = newXmlParser(xml)
        val rows = mutableListOf<List<String>>()
        var currentRow: MutableMap<Int, String>? = null
        var columnIndex = -1
        var lastRowColumnIndex = -1
        var cellType: String? = null
        var value = StringBuilder()
        var inlineText = StringBuilder()
        var readingValue = false
        var readingInlineText = false
        var inInlineString = false
        var phoneticDepth = 0

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> {
                        currentRow = mutableMapOf()
                        lastRowColumnIndex = -1
                    }
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r").orEmpty()
                        val resolvedIndex = columnNumber(ref)
                        columnIndex = if (resolvedIndex >= 0) resolvedIndex else lastRowColumnIndex + 1
                        lastRowColumnIndex = columnIndex
                        cellType = parser.getAttributeValue(null, "t")
                        value = StringBuilder()
                        inlineText = StringBuilder()
                        inInlineString = false
                        phoneticDepth = 0
                    }
                    "is" -> inInlineString = true
                    "rPh" -> if (inInlineString) phoneticDepth++
                    "v" -> readingValue = true
                    "t" -> if ((inInlineString || cellType == "inlineStr") && phoneticDepth == 0) {
                        readingInlineText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (readingValue) value.append(parser.text)
                    if (readingInlineText && phoneticDepth == 0) inlineText.append(parser.text)
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v" -> readingValue = false
                    "t" -> readingInlineText = false
                    "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                    "is" -> {
                        inInlineString = false
                        phoneticDepth = 0
                    }
                    "c" -> {
                        if (columnIndex >= 0) {
                            val resolved = when (cellType) {
                                "s" -> sharedStrings.getOrNull(value.toString().trim().toIntOrNull() ?: -1).orEmpty()
                                "inlineStr" -> inlineText.toString().ifBlank { value.toString() }
                                "str" -> inlineText.toString().ifBlank { value.toString() }
                                "b" -> when (value.toString().trim()) {
                                    "1" -> "نعم"
                                    "0" -> "لا"
                                    else -> value.toString()
                                }
                                else -> if (inInlineString || inlineText.isNotEmpty()) {
                                    inlineText.toString()
                                } else {
                                    value.toString()
                                }
                            }
                            currentRow?.set(columnIndex, resolved)
                        }
                        columnIndex = -1
                        cellType = null
                        inInlineString = false
                        phoneticDepth = 0
                    }
                    "row" -> {
                        val cells = currentRow.orEmpty()
                        val lastColumn = cells.keys.maxOrNull() ?: -1
                        if (lastColumn >= 0) {
                            rows.add((0..lastColumn).map { cells[it].orEmpty() })
                        } else {
                            // Keep empty row slot so sourceRow stays aligned with spreadsheet line numbers.
                            rows.add(emptyList())
                        }
                        currentRow = null
                        lastRowColumnIndex = -1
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

    private fun toStudentRows(
        rows: List<List<String>>,
        defaultGradeName: String?
    ): List<StudentImportRawRow> {
        val nonEmptyRows = rows.count { row -> row.any { it.isNotBlank() } }
        if (nonEmptyRows < 2) {
            throw IllegalArgumentException("الملف لا يحتوي على صفوف طلاب بعد صف العناوين.")
        }

        val headerCandidates = rows.take(MAX_HEADER_SCAN_ROWS).map { row -> row.map(::normalizeHeader) }
        val headerRowIndex = headerCandidates.indexOfFirst { headers ->
            findHeader(headers, studentNameHeaders) != null && findHeader(headers, gradeHeaders) != null
        }.takeIf { it >= 0 } ?: headerCandidates.indexOfFirst { headers ->
            findHeader(headers, studentNameHeaders) != null
        }

        if (headerRowIndex < 0) {
            throw IllegalArgumentException("لم أجد عمود اسم الطالب. استخدم عنوان «اسم الطالب» أو «Student Name».")
        }

        val headers = headerCandidates[headerRowIndex]
        val nameIndex = findHeader(headers, studentNameHeaders)
            ?: throw IllegalArgumentException("أضف عمودًا بعنوان «اسم الطالب» أو «Student Name».")
        val gradeIndex = findHeader(headers, gradeHeaders)
        val resolvedDefaultGrade = defaultGradeName?.trim()?.takeIf { it.isNotBlank() }

        if (gradeIndex == null && resolvedDefaultGrade == null) {
            throw IllegalArgumentException("لم أجد عمود الصف الدراسي. استخدم عنوان «الصف» أو «Grade».")
        }

        val phoneIndex = findHeader(headers, setOf(
            "رقموليالامر", "موبايلوليالامر", "تليفونوليالامر", "هاتفوليالامر", "جوالوليالامر",
            "رقمالهاتف", "رقمالموبايل", "رقمالجوال", "الموبايل", "الهاتف", "التليفون", "الجوال",
            "تليفون", "هاتف", "موبايل", "تواصل", "رقمالتواصل",
            "phone", "parentphone", "parentmobile", "mobile", "phonenumber", "contact", "tel"
        ))
        val alternativeIndex = findHeader(headers, setOf(
            "رقمبديل", "هاتفبديل", "موبايلبديل", "رقمبديلوليالامر", "تليفونبديل", "جوالبديل",
            "alternativephone", "secondaryphone", "alternatephone", "altphone", "otherphone"
        ))
        val whatsAppIndex = findHeader(headers, setOf(
            "واتساب", "واتس", "رقممتاحعليواتساب", "هللديهواتساب", "whatsapp", "haswhatsapp", "whatsappenabled"
        ))
        val groupIndex = findHeader(headers, setOf(
            "المجموعة", "اسمالمجموعة", "المجموعه", "اسمالمجموعه", "مجموعة", "مجموعه", "group", "groupname"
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
            val grade = if (gradeIndex != null) {
                cells.getOrNull(gradeIndex).orEmpty().trim()
            } else {
                resolvedDefaultGrade.orEmpty()
            }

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
        val asciiDigitsValue = value.trim().map { char ->
            when (char) {
                in '٠'..'٩' -> ('0'.code + (char - '٠')).toChar()
                in '۰'..'۹' -> ('0'.code + (char - '۰')).toChar()
                else -> char
            }
        }.joinToString("")

        if (asciiDigitsValue.isBlank()) return ""

        val expandedNumeric = when {
            asciiDigitsValue.matches(Regex("^[+-]?\\d+(?:\\.\\d+)?[eE][+-]?\\d+$")) -> {
                runCatching {
                    BigDecimal(asciiDigitsValue).toPlainString().substringBefore('.')
                }.getOrDefault(asciiDigitsValue)
            }
            asciiDigitsValue.matches(Regex("^\\+?\\d+\\.0+$")) -> {
                asciiDigitsValue.substringBefore('.')
            }
            else -> asciiDigitsValue
        }

        val digits = expandedNumeric.filter { it.isDigit() }
        // Excel may drop the leading zero when an Egyptian mobile is stored as a number.
        return when {
            digits.length == 10 && digits.matches(Regex("1[0125]\\d{8}")) -> "0$digits"
            digits.isNotEmpty() -> (if (expandedNumeric.startsWith("+")) "+" else "") + digits
            else -> value.trim()
        }
    }

    private fun parseBoolean(value: String, default: Boolean): Boolean {
        if (value.isBlank()) return default
        return when (normalizeHeader(value)) {
            "1", "true", "yes", "y", "نعم", "متاح", "موجود", "صح" -> true
            "0", "false", "no", "n", "لا", "غيرمتاح", "غيرموجود", "خطا" -> false
            else -> default
        }
    }
}
