package com.aroet.aroscan.feature.tools

import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aroet.aroscan.core.pdf.PdfEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PdfPickerMetadata(val name: String = "", val bytes: Long? = null, val pages: Int? = null, val error: Boolean = false)

@Composable
fun PdfFilePickerCard(
    uri: Uri?,
    enabled: Boolean,
    onChoose: () -> Unit,
    onRemove: () -> Unit,
    description: String = "Browse your phone storage and choose a PDF file."
) {
    val context = LocalContext.current
    val metadata = produceState(PdfPickerMetadata(), uri) {
        val selected = uri ?: run { value = PdfPickerMetadata(); return@produceState }
        value = PdfPickerMetadata(name = "Reading PDF details…")
        value = withContext(Dispatchers.IO) {
            try {
                val query = context.contentResolver.query(selected, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                val (name, bytes) = query?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(0).orEmpty() to if (cursor.isNull(1)) null else cursor.getLong(1)
                    } else "Document.pdf" to null
                } ?: ("Document.pdf" to null)
                val pages = PdfEngine.read(context, selected) { it.numberOfPages }
                PdfPickerMetadata(name.ifBlank { "Document.pdf" }, bytes, pages)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                PdfPickerMetadata(name = "PDF could not be opened", error = true)
            }
        }
    }
    if (uri == null) {
        Card(
            onClick = onChoose,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.padding(15.dp).size(30.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text("Select a PDF file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onChoose, enabled = enabled, shape = RoundedCornerShape(8.dp)) {
                    Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.size(8.dp)); Text("Choose PDF")
                }
            }
        }
    } else {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(Icons.Default.PictureAsPdf, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(metadata.value.name.ifBlank { "Reading PDF details…" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val detail = when {
                        metadata.value.error -> "Choose another PDF"
                        metadata.value.pages == null -> "Checking pages…"
                        else -> "${metadata.value.pages} ${if (metadata.value.pages == 1) "page" else "pages"} · ${metadata.value.bytes?.let { android.text.format.Formatter.formatShortFileSize(context, it) } ?: "PDF file"}"
                    }
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = if (metadata.value.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(enabled = enabled, onClick = onChoose, shape = RoundedCornerShape(8.dp)) { Text("Change") }
                IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Default.Close, "Remove PDF") }
            }
        }
    }
}
