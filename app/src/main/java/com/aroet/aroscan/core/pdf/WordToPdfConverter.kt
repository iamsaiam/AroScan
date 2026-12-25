package com.aroet.aroscan.core.pdf
import android.content.Context
import android.net.Uri
import java.io.File

object WordToPdfConverter {
    /** Reflows DOCX text into PDF; original Office page layout is not retained. */
    fun convertWordToPdf(context: Context, wordUri: Uri, fileName: String = "Word.pdf"): File =
        PdfEngine.output(context, "Word").also { OfficePackages.textPdf(it, OfficePackages.documentText(context, wordUri)) }
}
