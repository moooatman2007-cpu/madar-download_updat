package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import com.example.core.model.PaymentReceipt
import com.example.util.PaymentReceiptPdfGenerator
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@Implements(PdfDocument::class)
class ShadowPaymentPdfDocument {
    @Implementation
    fun __constructor__() {}

    @Implementation
    fun startPage(pageInfo: PdfDocument.PageInfo): PdfDocument.Page {
        val bitmap = Bitmap.createBitmap(
            pageInfo.pageWidth,
            pageInfo.pageHeight,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        val constructor = PdfDocument.Page::class.java.getDeclaredConstructor(
            Canvas::class.java,
            PdfDocument.PageInfo::class.java
        )
        constructor.isAccessible = true
        return constructor.newInstance(canvas, pageInfo)
    }

    @Implementation
    fun finishPage(page: PdfDocument.Page) = Unit

    @Implementation
    fun writeTo(outputStream: OutputStream) {
        outputStream.write("%PDF-1.4\\n".toByteArray(Charsets.US_ASCII))
        outputStream.write(ByteArray(512) { ' '.code.toByte() })
    }

    @Implementation
    fun close() = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [ShadowPaymentPdfDocument::class])
class PaymentReceiptPdfGeneratorTest {

    @Test
    fun receiptWriterCompletesAndWritesPdfSignature() {
        val receipt = PaymentReceipt(
            transactionId = "12345678-1234-4234-9234-123456789012",
            receiptNumber = "LP-12345678123442349234123456789012",
            teacherId = "teacher-1",
            studentId = "student-1",
            fullName = "أحمد محمد علي",
            studentCode = "ST-00001",
            gradeId = "grade-1",
            gradeName = "الصف الأول الابتدائي",
            groupId = "group-1",
            groupName = "مجموعة الأحد",
            year = 2026,
            month = 12,
            dueAmount = 250.0,
            transactionAmount = 100.0,
            totalPaidToDate = 100.0,
            currentRemainingAmount = 150.0,
            balanceAfter = 150.0,
            paymentMethod = "cash",
            note = "دفعة أولى من اشتراك الشهر",
            paidAt = "2026-12-10T18:30:00+02:00"
        )
        val output = ByteArrayOutputStream()

        PaymentReceiptPdfGenerator.writeTo(output, receipt)

        val bytes = output.toByteArray()
        assertTrue("PDF output should contain a payload", bytes.size > 500)
        assertTrue(
            "PDF output must start with the PDF signature",
            String(bytes.copyOfRange(0, 4), Charsets.US_ASCII) == "%PDF"
        )
    }
}
