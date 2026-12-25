package com.aroet.aroscan.core.pdf
import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

object PdfToPptConverter {
    fun convertPdfToPowerPoint(context: Context, pdfUri: Uri, fileName: String = "Presentation.pptx"): File =
        File(context.cacheDir, UUID.randomUUID().toString() + ".pptx").also { OfficePackages.pptx(context, it, pdfUri) }
}
