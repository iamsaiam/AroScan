package com.aroet.aroscan.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

object PdfGenerator {

    private const val TAG = "PdfGenerator"

    // Standard A4 dimensions at High-DPI 300 Resolution (595 x 842 pt for PDF standard)
    private const val A4_WIDTH_POINTS = 595
    private const val A4_HEIGHT_POINTS = 842

    fun writeTo(file: File, bitmaps: List<Bitmap>) {
        require(bitmaps.isNotEmpty())
        val document = PdfDocument()
        try {
            bitmaps.forEachIndexed { index, bitmap ->
                val landscape = bitmap.width > bitmap.height
                val width = if (landscape) A4_HEIGHT_POINTS else A4_WIDTH_POINTS
                val height = if (landscape) A4_WIDTH_POINTS else A4_HEIGHT_POINTS
                val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
                page.canvas.drawColor(android.graphics.Color.WHITE)
                val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
                val left = (width - bitmap.width * scale) / 2f
                val top = (height - bitmap.height * scale) / 2f
                page.canvas.drawBitmap(bitmap, null,
                    android.graphics.RectF(left, top, left + bitmap.width * scale, top + bitmap.height * scale),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                document.finishPage(page)
            }
            file.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    /**
     * Converts a list of high-resolution bitmaps into a single, high-clarity PDF file.
     */
    fun generatePdfFromBitmaps(
        context: Context,
        pageBitmaps: List<Bitmap>,
        pdfFileName: String = "Scanned_Document_${System.currentTimeMillis()}.pdf"
    ): File? {
        if (pageBitmaps.isEmpty()) return null

        val pdfDocument = PdfDocument()

        try {
            for (index in pageBitmaps.indices) {
                val bitmap = pageBitmaps[index]

                // Create A4 Page Specification
                val pageInfo = PdfDocument.PageInfo.Builder(
                    A4_WIDTH_POINTS,
                    A4_HEIGHT_POINTS,
                    index + 1
                ).create()

                val page = pdfDocument.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

                // Scale & center bitmap within A4 bounds
                val scale = Math.min(
                    A4_WIDTH_POINTS.toFloat() / bitmap.width.toFloat(),
                    A4_HEIGHT_POINTS.toFloat() / bitmap.height.toFloat()
                )

                val scaledWidth = bitmap.width * scale
                val scaledHeight = bitmap.height * scale
                val left = (A4_WIDTH_POINTS - scaledWidth) / 2f
                val top = (A4_HEIGHT_POINTS - scaledHeight) / 2f

                val destRect = android.graphics.RectF(left, top, left + scaledWidth, top + scaledHeight)
                canvas.drawBitmap(bitmap, null, destRect, paint)

                pdfDocument.finishPage(page)
            }

            // Save PDF File in app storage
            val outputDir = File(context.cacheDir, "generated_pdfs").apply { if (!exists()) mkdirs() }
            val pdfFile = File(outputDir, pdfFileName)

            FileOutputStream(pdfFile).use { out ->
                pdfDocument.writeTo(out)
            }

            Log.i(TAG, "Successfully generated PDF: ${pdfFile.absolutePath} (${pdfFile.length() / 1024} KB)")
            return pdfFile

        } catch (e: IOException) {
            Log.e(TAG, "Failed to write PDF document: ${e.message}", e)
            return null
        } finally {
            pdfDocument.close()
        }
    }
}
