package com.example

import com.example.util.ExcelWorkbookExporter
import com.example.util.SpreadsheetSheet
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ExcelWorkbookExporterTest {

    @Test
    fun createsValidRtlXlsxWithArabicTextAndNumericValues() {
        val output = ByteArrayOutputStream()
        ExcelWorkbookExporter.write(
            output,
            listOf(
                SpreadsheetSheet(
                    name = "كشف التحصيل",
                    headers = listOf("اسم الطالب", "المستحق", "المحصل"),
                    rows = listOf(listOf("أحمد علي", 500.0, 250.0))
                )
            )
        )

        val entries = readEntries(output.toByteArray())
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        val sheet = entries["xl/worksheets/sheet1.xml"].orEmpty()
        assertTrue(sheet.contains("rightToLeft=\"1\""))
        assertTrue(sheet.contains("أحمد علي"))
        assertTrue(sheet.contains("<v>500.0</v>"))
        assertTrue(sheet.contains("<v>250.0</v>"))
    }

    @Test
    fun escapesXmlAndMakesSheetNamesUniqueAndExcelSafe() {
        val output = ByteArrayOutputStream()
        ExcelWorkbookExporter.write(
            output,
            listOf(
                SpreadsheetSheet("A/B", listOf("الاسم"), listOf(listOf("<طالب & 1>"))),
                SpreadsheetSheet("A/B", listOf("الاسم"), listOf(listOf("طالب 2")))
            )
        )

        val entries = readEntries(output.toByteArray())
        val workbook = entries["xl/workbook.xml"].orEmpty()
        assertTrue(workbook.contains("A B"))
        assertTrue(workbook.contains("A B (2)"))
        assertTrue(entries["xl/worksheets/sheet1.xml"].orEmpty().contains("&lt;طالب &amp; 1&gt;"))
    }

    private fun readEntries(bytes: ByteArray): Map<String, String> {
        val entries = mutableMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return entries
    }
}
