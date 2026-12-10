package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import com.example.ui.students.StudentImportFileReader
import com.example.ui.students.StudentImportParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudentImportParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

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
                <sheet name="Cover" sheetId="1" r:id="rId1"/>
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

    @Test
    fun parsesTabDelimiterAndExcelSepDirectivePreservingLineNumbers() {
        val sepCsv = listOf(
            "sep=;",
            "Student Name;Grade;Parent Phone;Group",
            "خالد حسن;الصف الأول الإعدادي;01055556666;مجموعة السبت"
        ).joinToString("\n")
        val sepRow = StudentImportParser.parse(sepCsv.toByteArray(StandardCharsets.UTF_8)).single()
        assertEquals("خالد حسن", sepRow.fullName)
        assertEquals(3, sepRow.sourceRow)
        assertEquals("مجموعة السبت", sepRow.groupName)

        val tabCsv = "Full Name\tClass\tPhone\nسارة محمود\tالصف الأول الإعدادي\t01122334455"
        val tabRow = StudentImportParser.parse(tabCsv.toByteArray(StandardCharsets.UTF_8)).single()
        assertEquals("سارة محمود", tabRow.fullName)
        assertEquals("01122334455", tabRow.parentPhone)
    }

    @Test
    fun parsesUtf16BeCsvAndScientificOrDecimalPhoneNumbers() {
        val csv = listOf(
            "اسم الطالب,الصف,رقم ولي الأمر,رقم بديل",
            "كريم طارق,الصف الثاني الابتدائي,1.012345678E+09,1198765432.0"
        ).joinToString("\n")
        val bytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + csv.toByteArray(StandardCharsets.UTF_16BE)

        val row = StudentImportParser.parse(bytes).single()

        assertEquals("كريم طارق", row.fullName)
        assertEquals("01012345678", row.parentPhone)
        assertEquals("01198765432", row.alternativePhone)
    }

    @Test
    fun usesDefaultGradeNameOnlyWhenGradeColumnMissing() {
        val csvWithoutGrade = "اسم الطالب,رقم ولي الأمر\nنور الهدى,01011112222"
        val rows = StudentImportParser.parse(
            bytes = csvWithoutGrade.toByteArray(StandardCharsets.UTF_8),
            defaultGradeName = "الصف الثالث الإعدادي"
        )
        assertEquals("الصف الثالث الإعدادي", rows.single().gradeName)

        // When grade column exists and cell is blank, it must NOT silently guess defaultGradeName.
        val csvWithBlankGradeCell = "اسم الطالب,الصف,رقم ولي الأمر\nنور الهدى,,01011112222"
        val rowsWithGradeCol = StudentImportParser.parse(
            bytes = csvWithBlankGradeCell.toByteArray(StandardCharsets.UTF_8),
            defaultGradeName = "الصف الثالث الإعدادي"
        )
        assertEquals("", rowsWithGradeCol.single().gradeName)
    }

    @Test
    fun parsesNamespacedXlsxCustomSheetPathSkippingPhoneticAndReadingBooleanAndSequentialCells() {
        val sharedStringsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <x:sst xmlns:x="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <x:si><x:t>عمر شريف</x:t><x:rPh sb="0" eb="3"><x:t>EXTRA_PHONETIC</x:t></x:rPh></x:si>
            </x:sst>
        """.trimIndent()
        val workbookXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <x:workbook xmlns:x="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <x:sheets>
                <x:sheet name="Roster" sheetId="1" r:id="rId9"/>
              </x:sheets>
            </x:workbook>
        """.trimIndent()
        val relsXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId9" Type="worksheet" Target="worksheets/students.xml"/>
            </Relationships>
        """.trimIndent()
        val sheetXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <x:worksheet xmlns:x="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <x:sheetData>
                <x:row r="1">
                  <x:c t="inlineStr"><x:is><x:t>اسم الطالب</x:t></x:is></x:c>
                  <x:c t="inlineStr"><x:is><x:t>الصف</x:t></x:is></x:c>
                  <x:c t="inlineStr"><x:is><x:t>رقم ولي الأمر</x:t></x:is></x:c>
                  <x:c t="inlineStr"><x:is><x:t>واتساب</x:t></x:is></x:c>
                </x:row>
                <x:row r="2">
                  <x:c t="s"><x:v>0</x:v></x:c>
                  <x:c t="inlineStr"><x:is><x:t>الصف الأول الثانوي</x:t></x:is></x:c>
                  <x:c><x:v>1044445555</x:v></x:c>
                  <x:c t="b"><x:v>0</x:v></x:c>
                </x:row>
              </x:sheetData>
            </x:worksheet>
        """.trimIndent()

        val bytes = zipOf(
            "xl/sharedStrings.xml" to sharedStringsXml,
            "xl/workbook.xml" to workbookXml,
            "xl/_rels/workbook.xml.rels" to relsXml,
            "xl/worksheets/students.xml" to sheetXml
        )
        val row = StudentImportParser.parse(bytes).single()

        assertEquals("عمر شريف", row.fullName)
        assertEquals("الصف الأول الثانوي", row.gradeName)
        assertEquals("01044445555", row.parentPhone)
        assertFalse(row.hasWhatsApp)
    }

    @Test
    fun rejectsCorruptZipAndEncryptedWorkbookClearly() {
        val corruptZip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x7F, 0x11)
        val corruptErr = runCatching { StudentImportParser.parse(corruptZip) }.exceptionOrNull()
        assertTrue(corruptErr != null && corruptErr.message.orEmpty().isNotBlank())

        val encryptedBytes = zipOf("EncryptedPackage" to "locked", "EncryptionInfo" to "meta")
        val encryptedErr = runCatching { StudentImportParser.parse(encryptedBytes) }.exceptionOrNull()
        assertTrue(encryptedErr?.message.orEmpty().contains("كلمة مرور"))
    }

    @Test
    fun keepsMalformedDataRowsWithExactSourceRowNumbers() {
        val csv = listOf(
            "اسم الطالب,الصف,رقم ولي الأمر",
            ",الصف الأول الابتدائي,01012345678",
            "أحمد كامل,,01112345678",
            "",
            "سلمى أيمن,الصف الأول الابتدائي,01212345678"
        ).joinToString("\n")

        val rows = StudentImportParser.parse(csv.toByteArray(StandardCharsets.UTF_8))
        assertEquals(3, rows.size)
        assertEquals(2, rows[0].sourceRow)
        assertEquals("", rows[0].fullName)
        assertEquals(3, rows[1].sourceRow)
        assertEquals("", rows[1].gradeName)
        assertEquals(5, rows[2].sourceRow)
        assertEquals("سلمى أيمن", rows[2].fullName)
    }

    @Test
    fun fileReaderReadsFileAndVirtualGoogleSheetsContentProvidersAndRejectsUnsupported() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val csvFile = tempFolder.newFile("roster.csv").apply {
            writeText("اسم الطالب,الصف\nياسين,الصف الأول الابتدائي", StandardCharsets.UTF_8)
        }
        val (readBytes, readName) = StudentImportFileReader.read(context, Uri.fromFile(csvFile))
        assertEquals("roster.csv", readName)
        assertEquals("ياسين", StudentImportParser.parse(readBytes).single().fullName)

        val pdfFile = tempFolder.newFile("notes.pdf").apply { writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46)) }
        val pdfErr = runCatching { StudentImportFileReader.read(context, Uri.fromFile(pdfFile)) }.exceptionOrNull()
        assertTrue(pdfErr?.message.orEmpty().contains("غير مدعوم"))

        val emptyFile = tempFolder.newFile("empty.csv").apply { writeBytes(ByteArray(0)) }
        val emptyErr = runCatching { StudentImportFileReader.read(context, Uri.fromFile(emptyFile)) }.exceptionOrNull()
        assertTrue(emptyErr?.message.orEmpty().contains("فارغ"))

        // Virtual Drive spreadsheet provider exported via openTypedAssetFileDescriptor
        val exportedFile = tempFolder.newFile("drive_export.csv").apply {
            writeText("اسم الطالب,الصف\nملك خالد,الصف الثاني الإعدادي", StandardCharsets.UTF_8)
        }
        FakeVirtualDriveProvider.targetFile = exportedFile
        val providerInfo = ProviderInfo().apply {
            authority = "com.example.test.virtualdrive"
            exported = false
        }
        Robolectric.buildContentProvider(FakeVirtualDriveProvider::class.java).create(providerInfo)

        val virtualUri = Uri.parse("content://com.example.test.virtualdrive/document/sheet_1")
        val (virtualBytes, virtualName) = StudentImportFileReader.read(context, virtualUri)
        assertTrue(virtualName.endsWith(".csv"))
        assertEquals("ملك خالد", StudentImportParser.parse(virtualBytes).single().fullName)

        // Unsupported Office/OpenDocument extensions are rejected with Arabic message
        val odsFile = tempFolder.newFile("sheet.ods").apply { writeBytes(zipOf("content.xml" to "<xml/>")) }
        val odsErr = runCatching { StudentImportFileReader.read(context, Uri.fromFile(odsFile)) }.exceptionOrNull()
        assertTrue(odsErr?.message.orEmpty().contains("غير مدعوم"))
    }

    @Test
    fun rejectsMalformedSharedStringsXmlWithArabicMessage() {
        val badXlsx = zipOf(
            "xl/sharedStrings.xml" to "<sst><si><t>broken",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData><row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c></row></sheetData></worksheet>"
        )
        val err = runCatching { StudentImportParser.parse(badXlsx) }.exceptionOrNull()
        assertTrue(err != null && err.message.orEmpty().any { it in '\u0600'..'\u06FF' })
    }

    class FakeVirtualDriveProvider : ContentProvider() {
        companion object {
            var targetFile: File? = null
        }

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
                addRow(arrayOf("Google Sheet Export"))
            }
        }

        override fun getType(uri: Uri): String = "application/vnd.google-apps.spreadsheet"

        override fun getStreamTypes(uri: Uri, mimeTypeFilter: String): Array<String> =
            arrayOf("text/csv")

        override fun openTypedAssetFile(
            uri: Uri,
            mimeTypeFilter: String,
            opts: Bundle?
        ): AssetFileDescriptor {
            val file = requireNotNull(targetFile)
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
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
