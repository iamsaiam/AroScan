package com.aroet.aroscan.core.pdf
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import java.util.UUID
object PdfToJpgConverter {
    fun convertPdfToJpgImages(context: Context, pdfUri: Uri, maxPages: Int = Int.MAX_VALUE): List<File> {
        val count = PdfEngine.read(context, pdfUri) { it.numberOfPages }
        require(count <= maxPages) { "The PDF contains more pages than the requested export limit." }
        val files = mutableListOf<File>()
        try {
            repeat(count) { index ->
                val bitmap = PdfEngine.render(context, pdfUri, index, 2400)
                try {
                    val file = File(context.cacheDir, "page_" + (index + 1) + "_" + UUID.randomUUID() + ".jpg")
                    files.add(file)
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                } finally { bitmap.recycle() }
            }
            return files
        } catch (failure: Throwable) { files.forEach { it.delete() }; throw failure }
    }
}
