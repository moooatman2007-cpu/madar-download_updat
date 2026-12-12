package com.example.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextDirectionHeuristics
import com.example.core.model.PaymentReceipt
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.NumberFormat
import java.util.Locale

object PaymentReceiptPdfGenerator {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 44

    fun createCacheFile(context: Context, receipt: PaymentReceipt): File {
        val directory = File(context.cacheDir, "payment_receipts").apply { mkdirs() }
        val safeName = receipt.receiptNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(directory, "$safeName.pdf")
        FileOutputStream(file).use { writeTo(it, receipt) }
        return file
    }

    fun writeTo(outputStream: OutputStream, receipt: PaymentReceipt) {
        val document = PdfDocument()
        try {
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
            )
            drawReceipt(page.canvas, receipt)
            document.finishPage(page)
            document.writeTo(outputStream)
        } finally {
            document.close()
        }
    }

    private fun drawReceipt(canvas: Canvas, receipt: PaymentReceipt) {
        canvas.drawColor(0xFFFFFFFF.toInt())

        val navy = 0xFF172554.toInt()
        val indigo = 0xFF4F46E5.toInt()
        val muted = 0xFF64748B.toInt()
        val line = 0xFFE2E8F0.toInt()
        val pale = 0xFFF1F5F9.toInt()
        val green = 0xFF047857.toInt()

        val header = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navy }
        canvas.drawRoundRect(
            RectF(MARGIN.toFloat(), 34f, PAGE_WIDTH - MARGIN.toFloat(), 155f),
            18f,
            18f,
            header
        )
        drawText(canvas, "مدار", PAGE_WIDTH - MARGIN - 22f, 82f, 29f, 0xFFFFFFFF.toInt(), true)
        drawText(canvas, "إيصال تحصيل", PAGE_WIDTH - MARGIN - 22f, 119f, 18f, 0xFFE0E7FF.toInt(), true)
        drawText(canvas, receipt.receiptNumber, MARGIN + 22f, 87f, 13f, 0xFFFFFFFF.toInt(), false)
        drawText(canvas, formatDate(receipt.paidAt), MARGIN + 22f, 119f, 11f, 0xFFCBD5E1.toInt(), false)

        var y = 190f
        drawSectionTitle(canvas, "بيانات الطالب", PAGE_WIDTH - MARGIN.toFloat(), y, indigo)
        y += 22f
        drawInfoCard(canvas, MARGIN.toFloat(), y, PAGE_WIDTH - MARGIN * 2f, 104f, pale, line)
        drawText(canvas, receipt.fullName, PAGE_WIDTH - MARGIN - 18f, y + 30f, 17f, navy, true)
        drawText(canvas, "كود الطالب: ${receipt.studentCode.ifBlank { "—" }}", PAGE_WIDTH - MARGIN - 18f, y + 57f, 11f, muted, true)
        drawText(canvas, "الصف: ${receipt.gradeName.ifBlank { "—" }}", PAGE_WIDTH - MARGIN - 18f, y + 82f, 11f, muted, true)
        drawText(canvas, "المجموعة: ${receipt.groupName ?: "—"}", MARGIN + 18f, y + 57f, 11f, muted, false)
        drawText(canvas, "الفترة: ${monthName(receipt.month)} ${receipt.year}", MARGIN + 18f, y + 82f, 11f, muted, false)

        y += 135f
        drawSectionTitle(canvas, "تفاصيل التحصيل", PAGE_WIDTH - MARGIN.toFloat(), y, indigo)
        y += 22f
        val rows = listOf(
            "قيمة الاشتراك الشهري" to money(receipt.dueAmount),
            "المبلغ المحصل في هذه العملية" to money(receipt.transactionAmount),
            "إجمالي ما تم تحصيله حتى هذه الدفعة" to money(receipt.totalPaidToDate),
            "المتبقي بعد هذه الدفعة" to money(receipt.balanceAfter)
        )
        rows.forEachIndexed { index, row ->
            val rowY = y + index * 46f
            if (index == 1) {
                drawInfoCard(canvas, MARGIN.toFloat(), rowY - 29f, PAGE_WIDTH - MARGIN * 2f, 42f, 0xFFF5F3FF.toInt(), line)
            }
            val color = if (index == 1) green else navy
            drawText(canvas, row.first, PAGE_WIDTH - MARGIN - 14f, rowY, 12f, muted, true)
            drawText(canvas, row.second, MARGIN + 14f, rowY, 13f, color, false)
            if (index != rows.lastIndex) {
                val separator = Paint(Paint.ANTI_ALIAS_FLAG).also { paint ->
                    paint.setColor(line)
                    paint.setStrokeWidth(1f)
                }
                canvas.drawLine(MARGIN.toFloat(), rowY + 18f, PAGE_WIDTH - MARGIN.toFloat(), rowY + 18f, separator)
            }
        }

        y += rows.size * 46f + 12f
        drawSectionTitle(canvas, "طريقة الدفع", PAGE_WIDTH - MARGIN.toFloat(), y, indigo)
        y += 24f
        drawText(canvas, paymentMethodLabel(receipt.paymentMethod), PAGE_WIDTH - MARGIN - 4f, y, 13f, navy, true)
        if (!receipt.note.isNullOrBlank()) {
            y += 34f
            drawSectionTitle(canvas, "ملاحظات", PAGE_WIDTH - MARGIN.toFloat(), y, indigo)
            y += 12f
            drawParagraph(canvas, receipt.note, MARGIN.toFloat(), y, PAGE_WIDTH - MARGIN * 2, 54f, muted, 11f)
        }

        val footerY = PAGE_HEIGHT - 92f
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line; strokeWidth = 1f }
        canvas.drawLine(MARGIN.toFloat(), footerY, PAGE_WIDTH - MARGIN.toFloat(), footerY, footerPaint)
        drawText(canvas, "تم إنشاء هذا الإيصال بواسطة تطبيق مدار لإدارة المدرسين.", PAGE_WIDTH / 2f, footerY + 28f, 10f, muted, true, center = true)
        drawText(canvas, "احتفظ بالإيصال للرجوع إلى تفاصيل عملية التحصيل.", PAGE_WIDTH / 2f, footerY + 49f, 9f, muted, true, center = true)
    }

    private fun drawSectionTitle(canvas: Canvas, text: String, x: Float, y: Float, color: Int) {
        drawText(canvas, text, x, y, 15f, color, true)
    }

    private fun drawInfoCard(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, fill: Int, border: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
        canvas.drawRoundRect(RectF(left, top, left + width, top + height), 12f, 12f, paint)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = border
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(RectF(left, top, left + width, top + height), 12f, 12f, stroke)
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        baselineY: Float,
        size: Float,
        color: Int,
        bold: Boolean,
        center: Boolean = false
    ) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val left: Float
        val width: Int
        val alignment: Layout.Alignment
        when {
            center -> {
                left = MARGIN.toFloat()
                width = PAGE_WIDTH - MARGIN * 2
                alignment = Layout.Alignment.ALIGN_CENTER
            }
            x >= PAGE_WIDTH / 2f -> {
                left = MARGIN.toFloat()
                width = (x - MARGIN).toInt().coerceAtLeast(1)
                alignment = Layout.Alignment.ALIGN_NORMAL
            }
            else -> {
                left = x
                width = (PAGE_WIDTH - MARGIN - x).toInt().coerceAtLeast(1)
                alignment = Layout.Alignment.ALIGN_OPPOSITE
            }
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(alignment)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(left, baselineY - size - 4f)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawParagraph(
        canvas: Canvas,
        text: String,
        left: Float,
        top: Float,
        width: Int,
        maxHeight: Float,
        color: Int,
        size: Float
    ) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(left, top)
        canvas.clipRect(0f, 0f, width.toFloat(), maxHeight)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun money(value: Double): String =
        NumberFormat.getNumberInstance(Locale("ar", "EG")).format(value) + " ج.م"

    private fun formatDate(value: String): String = try {
        java.time.OffsetDateTime.parse(value).format(
            java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd - HH:mm", Locale("ar", "EG"))
        )
    } catch (_: Exception) {
        value
    }

    private fun paymentMethodLabel(value: String): String = when (value) {
        "cash" -> "نقدي"
        "bank_transfer" -> "تحويل بنكي"
        "mobile_wallet" -> "محفظة إلكترونية"
        else -> "أخرى"
    }

    private fun monthName(month: Int): String = listOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
    ).getOrElse(month - 1) { "شهر $month" }
}
