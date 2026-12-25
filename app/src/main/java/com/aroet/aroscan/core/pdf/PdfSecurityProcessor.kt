package com.aroet.aroscan.core.pdf
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.File

object PdfSecurityProcessor {
    /** Places a handwritten image on the first page; this is not a certificate signature. */
    fun signPdfDocument(context: Context, pdfUri: Uri, signatureBitmap: Bitmap, fileName: String = "Signed.pdf"): File =
        PdfEngine.sign(context, pdfUri, signatureBitmap, 0)
    fun addWatermarkToPdf(context: Context, pdfUri: Uri, watermarkText: String = "CONFIDENTIAL", fileName: String = "Watermarked.pdf"): File =
        PdfEngine.watermark(context, pdfUri, watermarkText)
    fun lockPdfWithPassword(context: Context, pdfUri: Uri, passcode: String, fileName: String = "Locked.pdf"): File =
        PdfEngine.protect(context, pdfUri, passcode)
    fun unlockPdfWithPassword(context: Context, pdfUri: Uri, passcode: String, fileName: String = "Unlocked.pdf"): File =
        PdfEngine.unlock(context, pdfUri, passcode)
}
