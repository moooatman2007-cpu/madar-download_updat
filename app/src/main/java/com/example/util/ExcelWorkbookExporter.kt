package com.example.util

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SpreadsheetSheet(
    val name: String,
    val headers: List<String>,
    val rows: List<List<Any?>> = emptyList()
)

/**
 * Writes a real Office Open XML workbook (.xlsx) without adding a heavy spreadsheet dependency.
 * Text is stored as inline strings, so report values are never interpreted as formulas.
 */
object ExcelWorkbookExporter {
    const val MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    fun createFile(context: Context, fileName: String, sheets: List<SpreadsheetSheet>): File {
        val directory = File(context.cacheDir, "report_exports")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("تعذر إنشاء مجلد حفظ التقارير.")
        }
        val file = File(directory, fileName)
        file.outputStream().buffered().use { output -> write(output, sheets) }
        if (!file.isFile || file.length() < 100L) {
            throw IllegalStateException("تعذر إنشاء ملف Excel صالح.")
        }
        return file
    }

    fun write(output: OutputStream, sheets: List<SpreadsheetSheet>) {
        require(sheets.isNotEmpty()) { "يجب أن يحتوي ملف Excel على ورقة واحدة على الأقل." }
        require(sheets.size <= 20) { "عدد أوراق العمل يتجاوز الحد المدعوم." }

        val uniqueNames = mutableSetOf<String>()
        val preparedNames = sheets.mapIndexed { index, sheet ->
            val base = sheet.name
                .replace(Regex("""[\\/*?:\[\]]"""), " ")
                .trim()
                .ifBlank { "Sheet ${index + 1}" }
                .take(31)
            var candidate = base
            var suffix = 2
            while (!uniqueNames.add(candidate)) {
                val tail = " ($suffix)"
                candidate = base.take(31 - tail.length) + tail
                suffix++
            }
            candidate
        }

        ZipOutputStream(output).use { zip ->
            zip.putText("[Content_Types].xml", contentTypes(sheets.size))
            zip.putText("_rels/.rels", ROOT_RELATIONSHIPS)
            zip.putText("xl/workbook.xml", workbookXml(preparedNames))
            zip.putText("xl/_rels/workbook.xml.rels", workbookRelationships(sheets.size))
            zip.putText("xl/styles.xml", STYLES_XML)
            sheets.forEachIndexed { index, sheet ->
                zip.putText("xl/worksheets/sheet${index + 1}.xml", worksheetXml(sheet))
            }
        }
    }

    private fun ZipOutputStream.putText(path: String, content: String) {
        putNextEntry(ZipEntry(path))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun contentTypes(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        repeat(sheetCount) { index ->
            append("""<Override PartName="/xl/worksheets/sheet${index + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        append("</Types>")
    }

    private fun workbookXml(names: List<String>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("<sheets>")
        names.forEachIndexed { index, name ->
            append("""<sheet name="${escapeXml(name)}" sheetId="${index + 1}" r:id="rId${index + 1}"/>""")
        }
        append("</sheets></workbook>")
    }

    private fun workbookRelationships(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        repeat(sheetCount) { index ->
            append("""<Relationship Id="rId${index + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${index + 1}.xml"/>""")
        }
        append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        append("</Relationships>")
    }

    private fun worksheetXml(sheet: SpreadsheetSheet): String {
        val rows = listOf(sheet.headers.map { it as Any? }) + sheet.rows
        val columnCount = maxOf(sheet.headers.size, rows.maxOfOrNull { it.size } ?: 0, 1)
        val lastColumn = columnName(columnCount)
        val lastRow = maxOf(rows.size, 1)
        return buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            append("""<dimension ref="A1:$lastColumn$lastRow"/>""")
            append("""<sheetViews><sheetView workbookViewId="0" rightToLeft="1"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
            append("""<sheetFormatPr defaultRowHeight="19"/>""")
            append("<sheetData>")
            rows.forEachIndexed { rowIndex, row ->
                append("""<row r="${rowIndex + 1}">""")
                row.take(columnCount).forEachIndexed { columnIndex, value ->
                    if (value != null) {
                        val cellRef = "${columnName(columnIndex + 1)}${rowIndex + 1}"
                        when (value) {
                            is Number -> {
                                val numeric = value.toDouble()
                                if (numeric.isFinite()) {
                                    append("""<c r="$cellRef"><v>$numeric</v></c>""")
                                } else {
                                    append(inlineStringCell(cellRef, value.toString(), rowIndex == 0))
                                }
                            }
                            is Boolean -> append("""<c r="$cellRef" t="b"><v>${if (value) 1 else 0}</v></c>""")
                            else -> append(inlineStringCell(cellRef, value.toString(), rowIndex == 0))
                        }
                    }
                }
                append("</row>")
            }
            append("</sheetData>")
            if (rows.size > 1) append("""<autoFilter ref="A1:$lastColumn$lastRow"/>""")
            append("</worksheet>")
        }
    }

    private fun inlineStringCell(reference: String, value: String, isHeader: Boolean): String {
        val style = if (isHeader) """ s="1"""" else ""
        return """<c r="$reference" t="inlineStr"$style><is><t xml:space="preserve">${escapeXml(value)}</t></is></c>"""
    }

    private fun columnName(column: Int): String {
        var number = column
        val result = StringBuilder()
        while (number > 0) {
            val remainder = (number - 1) % 26
            result.append(('A'.code + remainder).toChar())
            number = (number - 1) / 26
        }
        return result.reverse().toString()
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private val ROOT_RELATIONSHIPS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    private val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="2"><font><sz val="11"/><name val="Arial"/></font><font><b/><color rgb="FFFFFFFF"/><sz val="11"/><name val="Arial"/></font></fonts>
<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF243B64"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/></cellXfs>
</styleSheet>"""
}
