package com.aroet.aroscan.core.pdf
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri

object PdfImportProcessor {
    fun renderPdfPagesFromUri(context: Context, pdfUri: Uri, maxPages: Int = Int.MAX_VALUE): List<Bitmap> {
        val count = PdfEngine.read(context, pdfUri) { it.numberOfPages }
        require(count <= maxPages) { "This document has " + count + " pages. Import the PDF into the library to process every page." }
        val result = mutableListOf<Bitmap>()
        try {
            repeat(count) { result.add(PdfEngine.render(context, pdfUri, it)) }
            return result
        } catch (failure: Throwable) { result.forEach { it.recycle() }; throw failure }
    }
}
