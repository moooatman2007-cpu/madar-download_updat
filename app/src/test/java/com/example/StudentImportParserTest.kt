package com.example

import com.example.ui.students.StudentImportParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class StudentImportParserTest {

    @Test
    fun parsesArabicCsvAndQuotedNames() {
        val csv = listOf(
            "اسم الطالب,الصف,رقم ولي الأمر,رقم بديل,واتساب,المجموعة",
            "\"أحمد، محمد\",الصف الأول الابتدائي,01012345678,01112345678,نعم,مجموعة الأحد",
            "\"مريم \"\"نور\"\"\",الصف الثاني الإعدادي,01234567890,,لا,"
        ).joinToString("\n")

        val rows = StudentImportParser.parse(csv.toByteArray(StandardCharsets.UTF_8))

        assertEquals(2, rows.size)
        assertEquals("أحمد، محمد", rows[0].fullName)
        assertEquals("الصف الأول الابتدائي", rows[0].gradeName)
        assertEquals("01012345678", rows[0].parentPhone)
        assertEquals("01112345678", rows[0].alternativePhone)
        assertTrue(rows[0].hasWhatsApp)
        assertEquals("مجموعة الأحد", rows[0].groupName)

        assertEquals("مريم \"نور\"", rows[1].fullName)
        assertFalse(rows[1].hasWhatsApp)
        assertEquals(3, rows[1].sourceRow)
    }

    @Test
    fun parsesXlsxSharedStringsFromFirstWorksheet() {
        val strings = listOf(
            "اسم الطالب", "الصف", "رقم ولي الأمر", "واتساب",
            "يوسف علي", "الصف الثالث الثانوي", "01099887766", "نعم"
        )
        val sharedXml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
            strings.forEach { append("<si><t>${escapeXml(it)}</t></si>") }
            append("</sst>")
        }
        val sheetXml = listOf(
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>",
            "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">",
            "<sheetData>",
            "<row r=\"1\">",
            "<c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c>",
            "<c r=\"C1\" t=\"s\"><v>2</v></c><c r=\"D1\" t=\"s\"><v>3</v></c>",
            "</row>",
            "<row r=\"2\">",
            "<c r=\"A2\" t=\"s\"><v>4</v></c><c r=\"B2\" t=\"s\"><v>5</v></c>",
            "<c r=\"C2\" t=\"s\"><v>6</v></c><c r=\"D2\" t=\"s\"><v>7</v></c>",
            "</row>",
            "</sheetData>",
            "</worksheet>"
        ).joinToString("\n")

        val bytes = zipOf(
            "xl/sharedStrings.xml" to sharedXml,
            "xl/worksheets/sheet1.xml" to sheetXml
        )
        val rows = StudentImportParser.parse(bytes)

        assertEquals(1, rows.size)
        assertEquals("يوسف علي", rows.single().fullName)
        assertEquals("الصف الثالث الثانوي", rows.single().gradeName)
        assertEquals("01099887766", rows.single().parentPhone)
        assertTrue(rows.single().hasWhatsApp)
    }

    @Test
    fun rejectsFileWithoutRequiredColumns() {
        val csv = "الاسم,رقم ولي الأمر\nأحمد,010"
        val result = runCatching {
            StudentImportParser.parse(csv.toByteArray(StandardCharsets.UTF_8))
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("الصف"))
    }

    @Test
    fun restoresLeadingZeroWhenExcelCsvExportsEgyptianMobileAsNumber() {
        val csv = "اسم الطالب,الصف,رقم ولي الأمر\nمحمد علي,الصف الأول الابتدائي,1012345678"
        val row = StudentImportParser.parse(csv.toByteArray(StandardCharsets.UTF_8)).single()
        assertEquals("01012345678", row.parentPhone)
    }

    @Test
    fun parsesUtf16LeCsvExportedBySpreadsheetApps() {
        val csv = "اسم الطالب;الصف;رقم ولي الأمر\nأحمد علي;الصف الأول الابتدائي;01012345678"
        val body = csv.toByteArray(StandardCharsets.UTF_16LE)
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + body

        val row = StudentImportParser.parse(bytes).single()

        assertEquals("أحمد علي", row.fullName)
        assertEquals("الصف الأول الابتدائي", row.gradeName)
        assertEquals("01012345678", row.parentPhone)
    }

    @Test
    fun parsesWindows1256CsvWithPreambleAndArabicHeaderAliases() {
        val csv = listOf(
            "تقرير بيانات الطلاب",
            "",
            "اسم الطالب بالكامل;المرحلة الدراسية;موبايل ولي الأمر",
            "أحمد علي;الصف الأول الابتدائي;01012345678"
        ).joinToString("\r\n")
        val bytes = csv.toByteArray(Charset.forName("windows-1256"))

        val row = StudentImportParser.parse(bytes).single()

        assertEquals("أحمد علي", row.fullName)
        assertEquals("الصف الأول الابتدائي", row.gradeName)
        assertEquals(4, row.sourceRow)
        assertEquals("01012345678", row.parentPhone)
    }

    @Test
    fun selectsFirstVisibleWorksheetInsteadOfAssumingSheetOne() {
        val workbookXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Cover" sheetId="1" state="hidden" r:id="rId1"/>
                <sheet name="Students" sheetId="2" r:id="rId2"/>
              </sheets>
            </workbook>
        """.trimIndent()
        val relationshipsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="worksheet" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Type="worksheet" Target="worksheets/sheet2.xml"/>
            </Relationships>
        """.trimIndent()
        val coverSheet = """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>صفحة تعليمات</t></is></c></row></sheetData>
            </worksheet>
        """.trimIndent()
        val studentSheet = """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>اسم الطالب</t></is></c>
                  <c r="B1" t="inlineStr"><is><t>الصف</t></is></c>
                  <c r="C1" t="inlineStr"><is><t>رقم ولي الأمر</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" t="inlineStr"><is><t>مريم محمد</t></is></c>
                  <c r="B2" t="inlineStr"><is><t>الصف الثاني الإعدادي</t></is></c>
                  <c r="C2" t="inlineStr"><is><t>01234567890</t></is></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val bytes = zipOf(
            "xl/workbook.xml" to workbookXml,
            "xl/_rels/workbook.xml.rels" to relationshipsXml,
            "xl/worksheets/sheet1.xml" to coverSheet,
            "xl/worksheets/sheet2.xml" to studentSheet
        )

        val row = StudentImportParser.parse(bytes).single()

        assertEquals("مريم محمد", row.fullName)
        assertEquals("الصف الثاني الإعدادي", row.gradeName)
        assertEquals("01234567890", row.parentPhone)
    }

    @Test
    fun reportsLegacyXlsFormatClearly() {
        val oldExcelBytes = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )

        val error = runCatching { StudentImportParser.parse(oldExcelBytes) }.exceptionOrNull()

        assertTrue(error?.message.orEmpty().contains("XLS"))
        assertTrue(error?.message.orEmpty().contains("XLSX"))
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(StandardCharsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
