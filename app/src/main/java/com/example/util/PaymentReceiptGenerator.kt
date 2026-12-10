package com.example.util

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Environment
import com.example.core.model.PaymentTransaction
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object PaymentReceiptGenerator {
    fun generate(
        context: Context,
        transaction: PaymentTransaction,
        studentName: String,
        gradeName: String,
        groupName: String,
        dueAmount: Double,
        paidBefore: Double
    ): Result<File> = runCatching {
        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
            "MadarReceipts"
        ).apply { if (!exists() && !mkdirs()) error("تعذر إنشاء مجلد الإيصالات.") }
        val safeId = transaction.transactionId.replace(Regex("[^A-Za-z0-9_-]"), "").take(24)
        val file = File(directory, "Madar-Receipt-$safeId.pdf")
        val document = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = document.startPage(pageInfo)
            val canvas = page.canvas
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(30, 64, 175)
                textSize = 28f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }
            val normal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(31, 41, 55)
                textSize = 17f
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                textAlign = Paint.Align.RIGHT
            }
            val muted = Paint(normal).apply {
                color = android.graphics.Color.DKGRAY
                textSize = 13f
            }
            val right = 540f
            canvas.drawText("إيصال تحصيل - مدار", right, 90f, title)
            canvas.drawText("رقم الإيصال: ${transaction.transactionId.take(12)}", right, 135f, muted)
            canvas.drawText("تاريخ التحصيل: ${transaction.paidAt.take(16).replace('T', ' ')}", right, 165f, normal)
            canvas.drawLine(55f, 190f, 540f, 190f, muted)
            canvas.drawText("بيانات الطالب", right, 235f, title)
            canvas.drawText("اسم الطالب: $studentName", right, 275f, normal)
            canvas.drawText("الصف: $gradeName", right, 310f, normal)
            canvas.drawText("المجموعة: $groupName", right, 345f, normal)
            canvas.drawText("الفترة: ${transaction.month}/${transaction.year}", right, 380f, normal)
            canvas.drawLine(55f, 410f, 540f, 410f, muted)
            canvas.drawText("تفاصيل الدفعة", right, 455f, title)
            canvas.drawText("المبلغ المستحق: ${money(dueAmount)} ج.م", right, 495f, normal)
            canvas.drawText("المحصل قبل العملية: ${money(paidBefore)} ج.م", right, 530f, normal)
            canvas.drawText("قيمة هذه الدفعة: ${money(transaction.amount)} ج.م", right, 565f, normal)
            canvas.drawText("المتبقي بعد العملية: ${money((dueAmount - paidBefore - transaction.amount).coerceAtLeast(0.0))} ج.م", right, 600f, normal)
            canvas.drawText("طريقة الدفع: ${methodLabel(transaction.paymentMethod)}", right, 635f, normal)
            transaction.note?.takeIf { it.isNotBlank() }?.let { canvas.drawText("ملاحظات: $it", right, 670f, normal) }
            canvas.drawLine(55f, 730f, 540f, 730f, muted)
            val footer = Paint(muted).apply { textAlign = Paint.Align.CENTER; textSize = 14f }
            canvas.drawText("شكرًا لكم", 297f, 770f, footer)
            document.finishPage(page)
            FileOutputStream(file).use { document.writeTo(it) }
        } finally {
            document.close()
        }
        file
    }

    private fun methodLabel(method: String): String = when (method) {
        "cash" -> "نقدي"
        "bank_transfer" -> "تحويل بنكي"
        "mobile_wallet" -> "محفظة إلكترونية"
        else -> "أخرى"
    }

    private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)
}
