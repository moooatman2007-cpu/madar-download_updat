package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.core.model.Student
import com.google.zxing.common.BitMatrix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object BarcodePdfExporter {

    // Standard A4 dimensions in points (72 points = 1 inch)
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 20
    private const val CARDS_PER_ROW = 2
    private const val CARDS_PER_COL = 4
    private const val CARDS_PER_PAGE = CARDS_PER_ROW * CARDS_PER_COL

    suspend fun generatePdfFile(context: Context, students: List<Student>): File? {
        if (students.isEmpty()) return null
        val appContext = context.applicationContext

        return withContext(Dispatchers.Default) {
            val pdfDocument = PdfDocument()
            try {
                val totalPages = (students.size + CARDS_PER_PAGE - 1) / CARDS_PER_PAGE

                for (pageIndex in 0 until totalPages) {
                    ensureActive()

                    val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageIndex + 1).create()
                    val page = pdfDocument.startPage(pageInfo)
                    val canvas = page.canvas

                    // Background
                    canvas.drawColor(Color.WHITE)

                    val startIndex = pageIndex * CARDS_PER_PAGE
                    val endIndex = minOf(startIndex + CARDS_PER_PAGE, students.size)
                    val pageStudents = students.subList(startIndex, endIndex)

                    drawPageContent(canvas, pageStudents)

                    pdfDocument.finishPage(page)
                }

                ensureActive()

                withContext(Dispatchers.IO) {
                    val outputFile = File.createTempFile("students_barcodes_", ".pdf", appContext.cacheDir)
                    FileOutputStream(outputFile).use { fos ->
                        pdfDocument.writeTo(fos)
                        fos.flush()
                    }
                    outputFile
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                null
            } finally {
                try {
                    pdfDocument.close()
                } catch (_: Exception) {}
            }
        }
    }

    private fun drawPageContent(canvas: Canvas, pageStudents: List<Student>) {
        val usableWidth = PAGE_WIDTH - (2 * MARGIN)
        val usableHeight = PAGE_HEIGHT - (2 * MARGIN)
        val cardWidth = usableWidth / CARDS_PER_ROW
        val cardHeight = usableHeight / CARDS_PER_COL

        val cardBorderPaint = Paint().apply {
            color = Color.LTGRAY
            style = Paint.Style.STROKE
            strokeWidth = 1f
            isAntiAlias = true
        }

        val namePaint = Paint().apply {
            color = Color.BLACK
            textSize = 13f
            isFakeBoldText = true
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }

        val codePaint = Paint().apply {
            color = Color.DKGRAY
            textSize = 10f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }

        for (i in pageStudents.indices) {
            val student = pageStudents[i]
            val row = i / CARDS_PER_ROW
            val col = i % CARDS_PER_ROW

            val left = MARGIN + col * cardWidth + 8f
            val top = MARGIN + row * cardHeight + 8f
            val right = left + cardWidth - 16f
            val bottom = top + cardHeight - 16f

            // Card outline
            val cardRect = RectF(left, top, right, bottom)
            canvas.drawRoundRect(cardRect, 10f, 10f, cardBorderPaint)

            // Render directly into the PDF canvas as vector bars/modules.
            // This avoids bitmap embedding/rendering differences between PDF viewers.
            val barcodeCode = student.studentCode.trim()
            val barcodeBounds = RectF(
                left + 20f,
                top + 16f,
                right - 20f,
                top + (cardHeight * 0.53f)
            )

            if (barcodeCode.isNotBlank()) {
                val code128Matrix = BarcodeGenerator.generateCode128BitMatrix(
                    content = barcodeCode,
                    width = 1200,
                    height = 360
                )

                if (code128Matrix != null) {
                    drawLinearBarcodeMatrix(canvas, code128Matrix, barcodeBounds)
                } else {
                    val qrMatrix = BarcodeGenerator.generateQRCodeBitMatrix(
                        content = barcodeCode,
                        size = 320
                    )
                    if (qrMatrix != null) {
                        drawQrBarcodeMatrix(canvas, qrMatrix, barcodeBounds)
                    } else {
                        val errorPaint = Paint().apply {
                            color = Color.RED
                            textSize = 10f
                            textAlign = Paint.Align.CENTER
                            isAntiAlias = true
                        }
                        canvas.drawText(
                            "تعذر إنشاء الباركود",
                            (left + right) / 2f,
                            top + cardHeight * 0.42f,
                            errorPaint
                        )
                    }
                }
            }

            // Student Name
            val nameY = top + (cardHeight * 0.65f)
            val centerX = left + (cardWidth - 16f) / 2f
            val nameText = if (student.fullName.length > 28) student.fullName.take(26) + ".." else student.fullName
            canvas.drawText(nameText, centerX, nameY, namePaint)

            // Student Code
            val codeY = nameY + 16f
            canvas.drawText(barcodeCode.ifBlank { "بدون كود" }, centerX, codeY, codePaint)
        }
    }

    private fun drawLinearBarcodeMatrix(
        canvas: Canvas,
        matrix: BitMatrix,
        bounds: RectF
    ) {
        val whitePaint = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val blackPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
            isFilterBitmap = false
        }
        canvas.drawRect(bounds, whitePaint)

        val row = matrix.height / 2
        val moduleWidth = bounds.width() / matrix.width.toFloat()
        var x = 0
        while (x < matrix.width) {
            if (!matrix.get(x, row)) {
                x++
                continue
            }
            val runStart = x
            while (x < matrix.width && matrix.get(x, row)) x++
            val left = bounds.left + runStart * moduleWidth
            val right = bounds.left + x * moduleWidth
            canvas.drawRect(left, bounds.top, right, bounds.bottom, blackPaint)
        }
    }

    private fun drawQrBarcodeMatrix(
        canvas: Canvas,
        matrix: BitMatrix,
        bounds: RectF
    ) {
        val whitePaint = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
        val blackPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
            isFilterBitmap = false
        }

        val side = minOf(bounds.width(), bounds.height())
        val left = bounds.centerX() - side / 2f
        val top = bounds.centerY() - side / 2f
        val moduleWidth = side / matrix.width.toFloat()
        val moduleHeight = side / matrix.height.toFloat()
        val qrBounds = RectF(left, top, left + side, top + side)
        canvas.drawRect(qrBounds, whitePaint)

        for (y in 0 until matrix.height) {
            var x = 0
            while (x < matrix.width) {
                if (!matrix.get(x, y)) {
                    x++
                    continue
                }
                val runStart = x
                while (x < matrix.width && matrix.get(x, y)) x++
                canvas.drawRect(
                    left + runStart * moduleWidth,
                    top + y * moduleHeight,
                    left + x * moduleWidth,
                    top + (y + 1) * moduleHeight,
                    blackPaint
                )
            }
        }
    }

    fun printBarcodes(context: Context, students: List<Student>) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            Toast.makeText(context, "الطباعة غير مدعومة على هذا الجهاز", Toast.LENGTH_SHORT).show()
            return
        }

        val appContext = context.applicationContext
        val jobName = "Student_Barcodes_Print"

        printManager.print(jobName, object : PrintDocumentAdapter() {
            private val adapterScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
            private var pdfFile: File? = null

            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }

                val layoutJob = adapterScope.launch {
                    try {
                        val file = generatePdfFile(appContext, students)
                        pdfFile = file

                        if (file == null) {
                            callback?.onLayoutFailed("فشل إعداد ملف الطباعة")
                            return@launch
                        }

                        val totalPages = (students.size + CARDS_PER_PAGE - 1) / CARDS_PER_PAGE
                        val info = PrintDocumentInfo.Builder("students_barcodes.pdf")
                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .setPageCount(totalPages)
                            .build()

                        callback?.onLayoutFinished(info, true)
                    } catch (e: CancellationException) {
                        callback?.onLayoutCancelled()
                    } catch (e: Exception) {
                        callback?.onLayoutFailed(e.localizedMessage ?: "حدث خطأ أثناء إعداد مستند الطباعة")
                    }
                }

                cancellationSignal?.setOnCancelListener {
                    layoutJob.cancel()
                }
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onWriteCancelled()
                    return
                }

                if (pdfFile == null || destination == null) {
                    callback?.onWriteFailed("فشل إعداد ملف الطباعة")
                    return
                }

                val writeJob = adapterScope.launch(Dispatchers.IO) {
                    try {
                        pdfFile!!.inputStream().use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                val buffer = ByteArray(8192)
                                var bytesRead: Int
                                while (input.read(buffer).also { bytesRead = it } >= 0) {
                                    if (cancellationSignal?.isCanceled == true) {
                                        withContext(Dispatchers.Main) {
                                            callback?.onWriteCancelled()
                                        }
                                        return@launch
                                    }
                                    output.write(buffer, 0, bytesRead)
                                }
                                output.flush()
                            }
                        }
                        withContext(Dispatchers.Main) {
                            val count = (students.size + CARDS_PER_PAGE - 1) / CARDS_PER_PAGE
                            val safePages = if (count > 0) arrayOf(PageRange(0, count - 1)) else arrayOf(PageRange(0, 0))
                            callback?.onWriteFinished(safePages)
                        }
                    } catch (e: CancellationException) {
                        withContext(Dispatchers.Main) {
                            callback?.onWriteCancelled()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            callback?.onWriteFailed(e.localizedMessage ?: "حدث خطأ أثناء كتابة ملف الطباعة")
                        }
                    } finally {
                        try {
                            destination.close()
                        } catch (_: Exception) {}
                    }
                }

                cancellationSignal?.setOnCancelListener {
                    writeJob.cancel()
                }
            }

            override fun onFinish() {
                super.onFinish()
                adapterScope.cancel()
            }
        }, null)
    }

    /**
     * Prints a high-resolution, full-page QR code card for an individual student using Android Print Framework.
     * Generates the PDF document safely on a background thread and closes the stream properly so that
     * the Android Print Spooler receives EOF and does not show a blank page.
     */
    fun printStudentQr(context: Context, student: Student, gradeName: String? = null) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            Toast.makeText(context, "الطباعة غير مدعومة على هذا الجهاز", Toast.LENGTH_SHORT).show()
            return
        }

        val cleanCode = student.studentCode.trim().ifBlank { "ST" }
        val jobName = "QR_${cleanCode}"

        printManager.print(jobName, object : PrintDocumentAdapter() {
            private val adapterScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
            private var pageHeight = 842
            private var pageWidth = 595

            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback?,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onLayoutCancelled()
                    return
                }

                newAttributes?.mediaSize?.let { size ->
                    pageWidth = (size.widthMils * 72 / 1000).coerceAtLeast(300)
                    pageHeight = (size.heightMils * 72 / 1000).coerceAtLeast(400)
                }

                val info = PrintDocumentInfo.Builder("${cleanCode}_QR.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build()

                callback?.onLayoutFinished(info, newAttributes != oldAttributes)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor?,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback?.onWriteCancelled()
                    return
                }

                if (destination == null) {
                    callback?.onWriteFailed("فشل إعداد ملف الطباعة")
                    return
                }

                val writeJob = adapterScope.launch(Dispatchers.IO) {
                    val pdfDocument = PdfDocument()
                    try {
                        if (cancellationSignal?.isCanceled == true) {
                            withContext(Dispatchers.Main) { callback?.onWriteCancelled() }
                            return@launch
                        }

                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
                        val page = pdfDocument.startPage(pageInfo)
                        val canvas = page.canvas

                        // Pure white background
                        canvas.drawColor(Color.WHITE)

                        // Generate complete card bitmap
                        val cardBitmap = BarcodeGenerator.generateStudentQrCardBitmap(
                            student = student,
                            gradeName = gradeName,
                            width = 800,
                            height = 1000
                        )

                        // Draw centered on page
                        val scale = minOf(
                            (pageWidth - 48f) / cardBitmap.width,
                            (pageHeight - 64f) / cardBitmap.height
                        ).coerceAtMost(1f)

                        val drawnWidth = cardBitmap.width * scale
                        val drawnHeight = cardBitmap.height * scale
                        val left = (pageWidth - drawnWidth) / 2f
                        val top = (pageHeight - drawnHeight) / 2f

                        val destRect = RectF(left, top, left + drawnWidth, top + drawnHeight)
                        canvas.drawBitmap(cardBitmap, null, destRect, null)

                        pdfDocument.finishPage(page)

                        if (cancellationSignal?.isCanceled == true) {
                            withContext(Dispatchers.Main) { callback?.onWriteCancelled() }
                            return@launch
                        }

                        // Write to destination and safely close the stream to send EOF to the print pipe
                        FileOutputStream(destination.fileDescriptor).use { outputStream ->
                            pdfDocument.writeTo(outputStream)
                            outputStream.flush()
                        }

                        withContext(Dispatchers.Main) {
                            callback?.onWriteFinished(arrayOf(PageRange(0, 0)))
                        }
                    } catch (e: CancellationException) {
                        withContext(Dispatchers.Main) {
                            callback?.onWriteCancelled()
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        withContext(Dispatchers.Main) {
                            callback?.onWriteFailed(e.localizedMessage ?: "حدث خطأ أثناء طباعة رمز QR")
                        }
                    } finally {
                        try {
                            pdfDocument.close()
                        } catch (_: Exception) {}
                        try {
                            destination.close()
                        } catch (_: Exception) {}
                    }
                }

                cancellationSignal?.setOnCancelListener {
                    writeJob.cancel()
                }
            }

            override fun onFinish() {
                super.onFinish()
                adapterScope.cancel()
            }
        }, null)
    }

    fun sharePdf(context: Context, pdfFile: File) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "تصدير Barcodes الطلاب PDF").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "حدث خطأ أثناء فتح ملف PDF", Toast.LENGTH_SHORT).show()
        }
    }
}
