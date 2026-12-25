package com.aroet.aroscan.core.storage

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.aroet.aroscan.core.pdf.PdfEngine
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream

object DocumentPrinting {
    fun print(context: Context, pdf: File, title: String) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print(title, object : PrintDocumentAdapter() {
            private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            private var pages = 0
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancellation: CancellationSignal,
                callback: LayoutResultCallback, extras: Bundle?) {
                val job = scope.launch {
                    try {
                        pages = withContext(Dispatchers.IO) { PdfEngine.read(context, Uri.fromFile(pdf)) { it.numberOfPages } }
                        if (cancellation.isCanceled) callback.onLayoutCancelled()
                        else callback.onLayoutFinished(PrintDocumentInfo.Builder(title + ".pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), true)
                    } catch (cancelled: CancellationException) { callback.onLayoutCancelled() }
                    catch (failure: Exception) { callback.onLayoutFailed(failure.localizedMessage) }
                }
                cancellation.setOnCancelListener { job.cancel() }
            }
            override fun onWrite(ranges: Array<out PageRange>, destination: ParcelFileDescriptor, cancellation: CancellationSignal, callback: WriteResultCallback) {
                val job = scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val selected = (0 until pages).filter { index -> ranges.any { index in it.start..it.end } }
                            val output = if (selected.size == pages) pdf else PdfEngine.organize(context, Uri.fromFile(pdf), selected)
                            try { FileOutputStream(destination.fileDescriptor).use { target -> output.inputStream().use { it.copyTo(target) } } }
                            finally { if (output != pdf) output.delete() }
                        }
                        if (cancellation.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(ranges)
                    } catch (cancelled: CancellationException) { callback.onWriteCancelled() }
                    catch (failure: Exception) { callback.onWriteFailed(failure.localizedMessage) }
                }
                cancellation.setOnCancelListener { job.cancel() }
            }
            override fun onFinish() { scope.cancel() }
        }, PrintAttributes.Builder().build())
    }
}
