package com.aroet.aroscan.core.pdf
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.tom_roush.pdfbox.rendering.PDFRenderer
import java.io.File
import java.util.UUID
import kotlin.math.sqrt

object LongImageExporter {
    fun export(context: Context, uri: Uri): File = PdfEngine.read(context, uri) { pdf ->
        require(pdf.numberOfPages > 0)
        val ratios = (0 until pdf.numberOfPages).map { number ->
            val page = pdf.getPage(number)
            val box = page.cropBox
            if ((page.rotation % 180 + 180) % 180 == 90) box.width / box.height else box.height / box.width
        }
        val totalRatio = ratios.sum()
        val width = minOf(1400f, sqrt(16_000_000f / totalRatio), 16000f / totalRatio).toInt()
        require(width >= 100) { "Too many pages for a readable long image. Export page images as ZIP instead." }
        val height = (totalRatio * width).toInt().coerceAtLeast(1)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            canvas.drawColor(Color.WHITE)
            val renderer = PDFRenderer(pdf)
            var top = 0f
            ratios.forEachIndexed { index, ratio ->
                val box = pdf.getPage(index).cropBox
                val bitmap = renderer.renderImage(index, width.toFloat() / minOf(box.width, box.height))
                val bottom = top + width * ratio
                try { canvas.drawBitmap(bitmap, null, RectF(0f, top, width.toFloat(), bottom), Paint(Paint.FILTER_BITMAP_FLAG)) }
                finally { bitmap.recycle() }
                top = bottom
            }
            File(context.cacheDir, "Long_image_" + UUID.randomUUID() + ".jpg").also { file ->
                file.outputStream().use { check(output.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            }
        } finally { output.recycle() }
    }
}
