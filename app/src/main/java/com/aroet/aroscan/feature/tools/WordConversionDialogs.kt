package com.aroet.aroscan.feature.tools

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import com.aroet.aroscan.core.designsystem.applyAroEdgeToEdge
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val WORD_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
private data class WordInputInfo(val name: String, val size: Long?, val supported: Boolean)
private data class WordPdfSuccess(val location: String, val documentId: String, val pages: Int, val bytes: Long)
private data class PdfWordSuccess(val location: String, val file: File, val bytes: Long)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordToPdfDialog(
    initialUri: Uri?,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit,
    onViewInFiles: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf(initialUri) }
    var input by remember { mutableStateOf<WordInputInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<WordPdfSuccess?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save the converted PDF on Android 9 and earlier." }
    val progress = remember { MutableStateFlow(0f) }
    val progressValue by progress.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedUri = uri
            input = null
            result = null
            error = null
        }
    }
    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: run { input = null; return@LaunchedEffect }
        input = null
        input = withContext(Dispatchers.IO) {
            val metadata = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0).orEmpty() to if (cursor.isNull(1)) null else cursor.getLong(1)
                    else "Word document" to null
                }
            }.getOrNull() ?: ("Word document" to null)
            val name = metadata.first.ifBlank { "Word document" }
            val mime = context.contentResolver.getType(uri)
            WordInputInfo(name, metadata.second, name.endsWith(".docx", true) || name.endsWith(".doc", true) || mime == "application/msword" || mime == WORD_MIME)
        }
    }

    fun convert() {
        val uri = selectedUri ?: return
        val current = input ?: return
        if (busy || !current.supported) return
        busy = true
        error = null
        progress.value = 0f
        scope.launch {
            var output: File? = null
            try {
                val converted = withContext(Dispatchers.IO) {
                    ToolRunner.run(context, "word_to_pdf", listOf(uri), ToolOptions(), onProgress = { fraction -> progress.value = (fraction * .76f).coerceIn(0f, .76f) })
                }
                val pdfFile = checkNotNull(converted.file) { "The PDF could not be created." }
                output = pdfFile
                val base = current.name.substringBeforeLast('.', current.name).ifBlank { "Word document" }
                val fileName = "$base.pdf"
                val location = ToolRunner.savePdfToolOutputToDevice(context, pdfFile, fileName, "application/pdf", "Word to PDF") { fraction ->
                    progress.value = .76f + fraction * .14f
                }
                val imported = withContext(Dispatchers.IO) {
                    val pages = PdfEngine.read(context, Uri.fromFile(pdfFile)) { it.numberOfPages }
                    val document = DocumentStore(context).importPdfFile(pdfFile, base, pages, "PDF") { fraction -> progress.value = .90f + fraction * .09f }
                    pages to document
                }
                progress.value = 1f
                result = WordPdfSuccess(location, imported.second.id, imported.first, pdfFile.length())
                pdfFile.delete()
                onLibraryUpdated()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The Word document could not be converted."
                output?.delete()
            } finally { busy = false }
        }
    }

    val pageColor = MaterialTheme.colorScheme.background
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.applyAroEdgeToEdge(view, pageColor.luminance() > .5f)
    }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(), containerColor = pageColor,
            topBar = { TopAppBar(title = { Text("Word to PDF") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor), navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) },
            bottomBar = {
                if (result == null && !busy) Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    val canConvert = selectedUri != null && input?.supported == true
                    Button(
                        enabled = canConvert,
                        onClick = { withLegacyStorageAccess { convert() } },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (canConvert) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (canConvert) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        contentPadding = PaddingValues(vertical = 15.dp)
                    ) { Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.width(8.dp)); Text("Convert to PDF") }
                }
            }
        ) { padding ->
            when {
                busy -> ConversionProgress(Modifier.fillMaxSize().padding(padding), "Creating your PDF", progressValue)
                result != null -> Column(Modifier.fillMaxSize().padding(padding).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    ConversionSuccessIcon()
                    Text("Word document converted", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
                    Text("${result!!.pages} ${if (result!!.pages == 1) "page" else "pages"} · ${android.text.format.Formatter.formatShortFileSize(context, result!!.bytes)}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    SavedLocation(result!!.location)
                    Button(onClick = { onDismiss(); onOpenDocument(result!!.documentId) }, modifier = Modifier.fillMaxWidth().padding(top = 18.dp), shape = RoundedCornerShape(8.dp)) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text("Open converted PDF") }
                    OutlinedButton(onClick = { onDismiss(); onViewInFiles() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Text("View in Files") }
                    TextButton(onClick = { result = null; selectedUri = null; input = null; error = null }) { Text("Convert another document") }
                }
                selectedUri == null -> Box(Modifier.fillMaxSize().padding(padding).padding(20.dp), contentAlignment = Alignment.Center) {
                    WordPickerCard(null, null, enabled = true, onChoose = { picker.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword")) }, onRemove = {})
                }
                else -> LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item { WordPickerCard(input?.name, input?.size, enabled = !busy, onChoose = { picker.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword")) }, onRemove = { selectedUri = null; input = null; error = null }) }
                    item {
                        Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Conversion details", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("DOCX images are placed near their source paragraphs; images from older DOC files are retained after the text. Spacing, columns and page layout are rebuilt and may differ from the original.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (input?.supported == false) item { Text("Choose a .doc or .docx Word file.", color = MaterialTheme.colorScheme.error) }
                    error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfToWordDialog(
    initialUri: Uri?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf(initialUri) }
    var inputName by remember { mutableStateOf("Document.pdf") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<PdfWordSuccess?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save the Word file on Android 9 and earlier." }
    val progress = remember { MutableStateFlow(0f) }
    val progressValue by progress.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedUri = uri
            result?.file?.delete()
            result = null
            error = null
        }
    }
    LaunchedEffect(selectedUri) {
        val uri = selectedUri ?: run { inputName = "Document.pdf"; return@LaunchedEffect }
        inputName = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: "Document.pdf"
        }
    }
    DisposableEffect(result?.file) { val temporary = result?.file; onDispose { temporary?.delete() } }

    fun convert() {
        val uri = selectedUri ?: return
        if (busy) return
        busy = true
        error = null
        progress.value = 0f
        scope.launch {
            var output: File? = null
            try {
                val converted = withContext(Dispatchers.IO) {
                    ToolRunner.run(context, "pdf_to_word", listOf(uri), ToolOptions(language = "eng"), onProgress = { fraction -> progress.value = (fraction * .78f).coerceIn(0f, .78f) })
                }
                val docxFile = checkNotNull(converted.file) { "The Word document could not be created." }
                output = docxFile
                val base = inputName.substringBeforeLast('.', inputName).ifBlank { "Document" }
                val fileName = "$base.docx"
                val location = ToolRunner.savePdfToolOutputToDevice(context, docxFile, fileName, WORD_MIME, "PDF to Word") { fraction -> progress.value = .78f + fraction * .20f }
                result = PdfWordSuccess(location, docxFile, docxFile.length())
                progress.value = 1f
                output = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The PDF could not be converted to Word."
                output?.delete()
            } finally { busy = false }
        }
    }
    fun shareWordFile(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = WORD_MIME
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Word document"))
        }.onFailure { error = it.localizedMessage ?: "The Word file could not be shared." }
    }

    val pageColor = MaterialTheme.colorScheme.background
    val view = LocalView.current
    SideEffect { val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect; window.applyAroEdgeToEdge(view, pageColor.luminance() > .5f) }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(), containerColor = pageColor,
            topBar = { TopAppBar(title = { Text("PDF to Word") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor), navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) },
            bottomBar = { if (result == null && !busy) Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                val canConvert = selectedUri != null
                Button(enabled = canConvert, onClick = { withLegacyStorageAccess { convert() } }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (canConvert) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (canConvert) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                    ), contentPadding = PaddingValues(vertical = 15.dp)) {
                    Icon(Icons.Default.Description, null); Spacer(Modifier.width(8.dp)); Text("Convert to Word")
                }
            } }
        ) { padding ->
            when {
                busy -> ConversionProgress(Modifier.fillMaxSize().padding(padding), "Creating your Word document", progressValue)
                result != null -> Column(Modifier.fillMaxSize().padding(padding).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    ConversionSuccessIcon()
                    Text("Word document ready", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
                    Text("DOCX · ${android.text.format.Formatter.formatShortFileSize(context, result!!.bytes)}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    SavedLocation(result!!.location)
                    Button(onClick = { shareWordFile(result!!.file) }, modifier = Modifier.fillMaxWidth().padding(top = 18.dp), shape = RoundedCornerShape(8.dp)) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text("Share Word document") }
                    TextButton(onClick = { result?.file?.delete(); result = null; selectedUri = null; error = null }) { Text("Convert another PDF") }
                }
                selectedUri == null -> Box(Modifier.fillMaxSize().padding(padding).padding(20.dp), contentAlignment = Alignment.Center) {
                    PdfFilePickerCard(null, enabled = true, onChoose = { picker.launch(arrayOf("application/pdf")) }, onRemove = {})
                }
                else -> LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item { PdfFilePickerCard(selectedUri, enabled = !busy, onChoose = { picker.launch(arrayOf("application/pdf")) }, onRemove = { selectedUri = null; error = null }) }
                    item {
                        Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Faithful page previews + editable text", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("A visual copy of each PDF page is included first, followed by editable text when extraction or offline OCR finds it. Page appearance is closely preserved; the separate text transcript is easy to edit. Larger PDFs create larger DOCX files and may need splitting.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                }
            }
        }
    }
}

@Composable
private fun WordPickerCard(name: String?, bytes: Long?, enabled: Boolean, onChoose: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    if (name == null) {
        Card(onClick = onChoose, enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.FolderOpen, null, Modifier.padding(16.dp).size(34.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                Text("Select a Word document", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Choose a DOC or DOCX file from your phone storage.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onChoose, enabled = enabled, shape = RoundedCornerShape(8.dp)) { Icon(Icons.Default.Description, null); Spacer(Modifier.width(8.dp)); Text("Choose Word file") }
            }
        }
    } else {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.Description, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${name.substringAfterLast('.', "Word file").uppercase()} · ${bytes?.let { android.text.format.Formatter.formatShortFileSize(context, it) } ?: "Word document"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(enabled = enabled, onClick = onChoose) { Text("Change") }
                IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Default.Close, "Remove document") }
            }
        }
    }
}

@Composable
private fun ConversionProgress(modifier: Modifier, title: String, progress: Float) {
    Column(modifier.padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp))
        Text("Preparing pages and saving a copy…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 24.dp))
        Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun ConversionSuccessIcon() {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.CheckCircle, null, Modifier.padding(18.dp).size(38.dp), tint = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun SavedLocation(location: String) {
    Card(Modifier.fillMaxWidth().padding(top = 24.dp), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Saved on your device", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(location, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
