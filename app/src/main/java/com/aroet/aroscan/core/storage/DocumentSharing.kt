package com.aroet.aroscan.core.storage

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.aroet.aroscan.core.model.Document
import java.io.File
import java.util.ArrayList

object DocumentSharing {
    fun share(context: Context, documents: List<Document>) {
        require(documents.isNotEmpty()) { "Select a document to share." }
        val uris = ArrayList(documents.map { document ->
            val file = File(requireNotNull(document.pdfPath) { "This document has no saved PDF." })
            require(file.isFile) { "The PDF file could not be found." }
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        })
        val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/pdf"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = ClipData.newUri(context.contentResolver, "Scanned PDF", uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share PDF"))
    }
}
