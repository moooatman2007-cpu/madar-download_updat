package com.example

import com.example.ui.students.StudentImportParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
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
