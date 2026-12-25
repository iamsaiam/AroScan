package com.aroet.aroscan.core.pdf
import android.content.Context
import android.net.Uri
import java.io.File

object PdfToolsProcessor {
    fun mergePdfFiles(context: Context, pdfUris: List<Uri>, fileName: String = "Merged.pdf"): File = PdfEngine.merge(context, pdfUris)
    fun splitPdfFile(context: Context, pdfUri: Uri): List<File> =
        (0 until PdfEngine.read(context, pdfUri) { it.numberOfPages }).map { PdfEngine.organize(context, pdfUri, listOf(it)) }
    fun compressPdfFile(context: Context, pdfUri: Uri, compressionQuality: Int = 65, fileName: String = "Compressed.pdf"): File =
        PdfEngine.compress(context, pdfUri, compressionQuality)
    fun organizePdfPages(context: Context, pdfUri: Uri, rotationDegrees: Int = 90, fileName: String = "Organized.pdf"): File =
        PdfEngine.organize(context, pdfUri, (0 until PdfEngine.read(context, pdfUri) { it.numberOfPages }).toList(), rotationDegrees)
}
