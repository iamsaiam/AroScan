package com.aroet.aroscan.feature.tools
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aroet.aroscan.core.model.Document
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashDialog(onDismiss: () -> Unit, onLibraryUpdated: () -> Unit) {
    val context = LocalContext.current
    val store = remember { DocumentStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var documents by remember { mutableStateOf<List<Document>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Document?>(null) }
    fun perform(action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                documents = withContext(Dispatchers.IO) { action(); store.trashed() }
                onLibraryUpdated()
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "Trash could not be updated."
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { documents = withContext(Dispatchers.IO) { store.trashed() } }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Trash") }, navigationIcon = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Close") } }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("Deleted documents remain here for 30 days. Restore a document to return it to your library.") }
                error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (documents.isEmpty() && !busy) item { Text("Trash is empty.") }
                items(documents, key = { it.id }) { document ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(document.title); Text(document.pageCount.toString() + " pages")
                            Row {
                                TextButton(enabled = !busy, onClick = { perform { store.restoreTrashed(document.id) } }) { Text("Restore") }
                                TextButton(enabled = !busy, onClick = { deleting = document }) { Text("Delete permanently") }
                            }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { document ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete permanently?") },
            text = { Text(document.title + " will be removed from this device. Exported backups are kept.") },
            confirmButton = { TextButton(onClick = { deleting = null; perform { store.deleteTrashed(document.id) } }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}
