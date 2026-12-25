package com.aroet.aroscan.feature.tools

import android.graphics.Bitmap
import android.net.Uri
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.aroet.aroscan.core.ads.AroBannerAd
import com.aroet.aroscan.core.designsystem.components.rememberFileExporter
import com.aroet.aroscan.core.ocr.LanguageTools
import com.aroet.aroscan.core.ocr.OfflineOcr
import com.aroet.aroscan.core.scanning.ScanImageProcessor
import com.aroet.aroscan.core.storage.DocumentStore
import com.aroet.aroscan.feature.editor.MarkupDialog
import com.aroet.aroscan.feature.editor.drawMarkup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class Tool(val id: String, val name: String, val group: String, val icon: ImageVector, val note: String = "", val mode: String? = null)
private data class OcrLanguageOption(val code: String, val label: String)

private fun ocrLanguageLabel(code: String): String = when (code) {
    "eng" -> "English"
    "ben" -> "বাংলা · Bengali"
    "hin" -> "हिन्दी · Hindi"
    "ara" -> "العربية · Arabic"
    "fra" -> "Français · French"
    "deu" -> "Deutsch · German"
    "spa" -> "Español · Spanish"
    "jpn" -> "日本語 · Japanese"
    "chi_sim" -> "简体中文 · Chinese (Simplified)"
    "chi_tra" -> "繁體中文 · Chinese (Traditional)"
    "rus" -> "Русский · Russian"
    "urd" -> "اردو · Urdu"
    else -> "Installed language · $code"
}

private fun ocrLanguageOptions(installedCodes: List<String>): List<OcrLanguageOption> = buildList {
    if ("eng" in installedCodes) add(OcrLanguageOption("eng", "English"))
    if ("ben" in installedCodes) add(OcrLanguageOption("ben", "বাংলা · Bengali"))
    if ("eng" in installedCodes && "ben" in installedCodes) add(OcrLanguageOption("eng+ben", "English + বাংলা"))
    installedCodes.filterNot { it == "eng" || it == "ben" }.forEach { add(OcrLanguageOption(it, ocrLanguageLabel(it))) }
}

private val tools = listOf(
    Tool("batch", "Batch scan", "Capture", Icons.Default.Collections, mode = "BATCH"),
    Tool("erase", "Smart erase", "Capture", Icons.Default.AutoFixHigh, mode = "SMART_ERASE"),
    Tool("slides", "Slides", "Capture", Icons.Default.Slideshow, mode = "SLIDES"),
    Tool("whiteboard", "Whiteboard", "Capture", Icons.Default.Dashboard, mode = "WHITEBOARD"),
    Tool("translate", "Translate", "Utilities", Icons.Default.Translate, mode = "TRANSLATE"),
    Tool("pdf_merge", "Merge PDF", "PDF", Icons.AutoMirrored.Filled.MergeType),
    Tool("split_all", "Split PDF", "PDF", Icons.Default.ContentCut),
    Tool("pdf_compress", "Compress PDF", "PDF", Icons.Default.Compress, "Compresses embedded photos while preserving text. Files that are already optimized may stay the same size."),
    Tool("organize_pdf", "Organize PDF", "PDF", Icons.Default.Reorder),
    Tool("images_pdf", "Images to PDF", "Import", Icons.Default.PhotoLibrary),
    Tool("word_to_pdf", "Word to PDF", "Convert", Icons.Default.Description, "Reflow text; place DOCX images near paragraphs and retain older DOC images after the text."),
    Tool("pdf_to_word", "PDF to Word", "Convert", Icons.Default.Description, "Keep a visual copy of every page with an editable text transcript when available."),
    Tool("pdf_to_excel", "PDF to Excel", "Convert", Icons.Default.TableChart, "Extracts text into spreadsheet rows. Scanned documents may rely on OCR, so review the result."),
    Tool("pdf_to_ppt", "PDF to PowerPoint", "Convert", Icons.Default.Slideshow, "Each PDF page becomes a full-slide image. The page layout is preserved; slide content is not editable."),
    Tool("excel_to_pdf", "Excel to PDF", "Convert", Icons.Default.TableChart, "Exports .xlsx cell content as a readable PDF. Spreadsheet styling and formulas may not be preserved."),
    Tool("powerpoint_to_pdf", "PowerPoint to PDF", "Convert", Icons.Default.Slideshow, "Supports .pptx. Exports slide text and images; complex layout, animations, and transitions may change."),
    Tool("pdf_to_jpg", "PDF to images", "Convert", Icons.Default.Image),
    Tool("pdf_text", "PDF to text", "Convert", Icons.AutoMirrored.Filled.TextSnippet),
    Tool("sign_pdf", "Sign PDF", "Protect", Icons.Default.Gesture, "Adds your handwritten signature to the selected page."),
    Tool("watermark", "Watermark", "Protect", Icons.Default.WaterDrop),
    Tool("pdf_unlock", "Unlock PDF", "Protect", Icons.Default.LockOpen, "Add password protection to a PDF or remove protection using its current password."),
    Tool("qr_create", "Create QR", "Utilities", Icons.Default.QrCode),
    Tool("ocr_model", "OCR", "Utilities", Icons.Default.TextFields, "Offline text recognition with English and Bengali included. Add another Tesseract language model when needed."),
)

private enum class ToolCategory { CAPTURE, PDF, MORE }

private val pdfToolIds = setOf(
    "images_pdf", "word_to_pdf", "pdf_to_word", "pdf_to_excel", "pdf_to_ppt", "excel_to_pdf", "powerpoint_to_pdf",
    "pdf_to_jpg", "pdf_text", "organize_pdf", "pdf_merge",
    "pdf_split", "split_all", "pdf_compress", "sign_pdf", "watermark", "pdf_unlock"
)
private val singlePdfInputToolIds = setOf(
    "pdf_to_word", "pdf_to_excel", "pdf_to_ppt", "pdf_to_jpg", "pdf_text", "pdf_unlock"
)
private val singleOfficeInputToolIds = setOf("excel_to_pdf", "powerpoint_to_pdf")
private val officeConversionToolIds = setOf("pdf_to_excel", "pdf_to_ppt", "excel_to_pdf", "powerpoint_to_pdf")

private fun Tool.category(): ToolCategory = when {
    mode != null && group != "Utilities" -> ToolCategory.CAPTURE
    id in pdfToolIds -> ToolCategory.PDF
    else -> ToolCategory.MORE
}

@Composable
private fun OfficeFilePickerCard(uri: Uri?, toolId: String, enabled: Boolean, onChoose: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val label = if (toolId == "excel_to_pdf") "Excel workbook" else "PowerPoint presentation"
    val icon = if (toolId == "excel_to_pdf") Icons.Default.TableChart else Icons.Default.Slideshow
    val metadata by produceState("", uri) {
        val selected = uri ?: run { value = ""; return@produceState }
        value = withContext(Dispatchers.IO) {
            context.contentResolver.query(selected, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0).orEmpty().ifBlank { label }
                    val size = if (cursor.isNull(1)) null else cursor.getLong(1)
                    "$name${size?.let { " · ${android.text.format.Formatter.formatShortFileSize(context, it)}" }.orEmpty()}"
                } else label
            } ?: label
        }
    }
    Card(
        onClick = onChoose,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(icon, null, Modifier.padding(12.dp).size(26.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (uri == null) "Select $label" else metadata.ifBlank { "Reading file details…" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (uri == null) "Choose an .${if (toolId == "excel_to_pdf") "xlsx" else "pptx"} file from your device." else "Ready to convert", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (uri == null) {
                OutlinedButton(onClick = onChoose, enabled = enabled, shape = RoundedCornerShape(8.dp)) { Text("Choose") }
            } else IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Default.Close, "Remove file") }
        }
    }
}

@Composable
fun LibraryToolDialog(
    id: String,
    inputs: List<Uri>,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit = {},
    onViewInFiles: () -> Unit = {}
) {
    val tool = tools.firstOrNull { it.id == id }
    if (tool != null) ToolDialog(tool, onDismiss, onOpenDocument, inputs, onLibraryUpdated, onViewInFiles)
}

@Composable
fun ToolsScreen(
    onNavigateToScanner: (String) -> Unit,
    onNavigateToIdScanner: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDocument: (String) -> Unit = {},
    initialTool: String? = null,
    searchQuery: String = "",
    initialSection: String? = null,
    onLibraryUpdated: () -> Unit = {},
    onViewInFiles: () -> Unit = {}
) {
    var active by rememberSaveable { mutableStateOf(initialTool) }
    val listState = rememberLazyListState()
    val columns = if (LocalConfiguration.current.screenWidthDp < 360) 3 else 4
    val matching = tools.filter {
        searchQuery.isBlank() || (it.name + " " + it.group).contains(searchQuery, true)
    }
    val pdfTools = matching.filter { it.category() == ToolCategory.PDF }
    val extraTools = matching.filter { it.category() == ToolCategory.CAPTURE }
    val utilityTools = matching.filter { it.category() == ToolCategory.MORE }
    val pdfSectionSize = if (pdfTools.isEmpty()) 0 else 1 + (pdfTools.size + columns - 1) / columns
    val showPdfInlineAd = searchQuery.isBlank() && pdfTools.isNotEmpty() && extraTools.isNotEmpty()
    val advancedSectionIndex = pdfSectionSize + if (showPdfInlineAd) 1 else 0
    val targetSectionIndex = when (initialSection) {
        "PDF" -> 0
        "CAPTURE" -> advancedSectionIndex
        "MORE" -> advancedSectionIndex + (if (extraTools.isEmpty()) 0 else 1 + (extraTools.size + columns - 1) / columns)
        else -> -1
    }
    LaunchedEffect(initialSection, targetSectionIndex) {
        if (targetSectionIndex >= 0) listState.animateScrollToItem(targetSectionIndex)
    }
    Column(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (pdfTools.isNotEmpty()) {
                item(key = "header_PDF") {
                    Text("PDF tools", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Start)
                }
                pdfTools.chunked(columns).forEachIndexed { rowIndex, rowTools ->
                    item(key = "PDF_$rowIndex") {
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            rowTools.forEach { tool ->
                                ToolTile(tool, Modifier.weight(1f)) {
                                    if (tool.mode != null) onNavigateToScanner(tool.mode) else active = tool.id
                                }
                            }
                            repeat(columns - rowTools.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (showPdfInlineAd) {
                    item(key = "tools_pdf_inline_banner") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AroBannerAd()
                        }
                    }
                }
            }
            if (extraTools.isNotEmpty() || utilityTools.isNotEmpty()) {
                if (extraTools.isNotEmpty()) {
                    item(key = "header_EXTRA") {
                        Text("Capture", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    }
                    extraTools.chunked(columns).forEachIndexed { rowIndex, rowTools ->
                        item(key = "EXTRA_$rowIndex") {
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                rowTools.forEach { tool ->
                                    ToolTile(tool, Modifier.weight(1f)) {
                                        if (tool.mode != null) onNavigateToScanner(tool.mode) else active = tool.id
                                    }
                                }
                                repeat(columns - rowTools.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (utilityTools.isNotEmpty()) {
                    item(key = "header_UTILITIES") {
                        Text("Advanced", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    }
                    utilityTools.chunked(columns).forEachIndexed { rowIndex, rowTools ->
                        item(key = "UTILITIES_$rowIndex") {
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                rowTools.forEach { tool ->
                                    ToolTile(tool, Modifier.weight(1f)) {
                                        if (tool.mode != null) onNavigateToScanner(tool.mode) else active = tool.id
                                    }
                                }
                                repeat(columns - rowTools.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            if (matching.isEmpty()) item {
                Text("No matching tools", modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    val selected = tools.find { it.id == active }
    if (selected != null) {
        if (selected.id == "fax") FaxDialog(onDismiss = { active = null })
        else ToolDialog(
            selected,
            onDismiss = { active = null },
            onOpenDocument = onOpenDocument,
            onLibraryUpdated = onLibraryUpdated,
            onViewInFiles = onViewInFiles
        )
    }
}

@Composable
private fun ToolTile(tool: Tool, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val category = tool.category()
    val iconBackground = when (category) {
        ToolCategory.CAPTURE -> MaterialTheme.colorScheme.primaryContainer
        ToolCategory.PDF -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val iconTint = when (category) {
        ToolCategory.CAPTURE -> MaterialTheme.colorScheme.onPrimaryContainer
        ToolCategory.PDF -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Card(
        onClick = onClick,
        modifier = modifier.aspectRatio(1.12f),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(shape = CircleShape, color = iconBackground) {
                Icon(tool.icon, contentDescription = null, tint = iconTint, modifier = Modifier.padding(7.dp).size(18.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                tool.name,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateQrDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = rememberFileExporter()
    var content by rememberSaveable { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var qrFile by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(qrBitmap) { onDispose { qrBitmap?.recycle() } }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Create QR code") },
                    navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
                )
            }
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).imePadding(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Turn a link or message into a scannable QR", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Your QR is generated on this device and saved as a high-resolution PNG.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    OutlinedTextField(
                        value = content,
                        onValueChange = {
                            content = it
                            error = null
                            qrBitmap = null
                            qrFile = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Text or URL") },
                        placeholder = { Text("https://example.com") },
                        minLines = 2,
                        maxLines = 5,
                        enabled = !busy,
                        supportingText = { Text("Keep the content concise for reliable scanning.") },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(232.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White,
                                tonalElevation = 2.dp
                            ) {
                                if (qrBitmap != null) {
                                    Image(qrBitmap!!.asImageBitmap(), "Generated QR code", contentScale = ContentScale.Fit, modifier = Modifier.padding(12.dp))
                                } else {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Default.QrCode, null, tint = Color(0xFF89919B), modifier = Modifier.size(54.dp))
                                            Text("QR preview", color = Color(0xFF737B84), style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                            Text(
                                if (qrBitmap != null) "Ready to scan" else "Your code preview will appear here",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth()) } }
                item {
                    Button(
                        enabled = !busy && content.isNotBlank(),
                        onClick = {
                            scope.launch {
                                busy = true
                                error = null
                                try {
                                    val generated = withContext(Dispatchers.Default) { LanguageTools.qr(content.trim()) }
                                    val file = try {
                                        withContext(Dispatchers.IO) {
                                            val directory = File(context.cacheDir, "tool_results").apply { check(mkdirs() || isDirectory) }
                                            File(directory, "AroScan_QR_${System.currentTimeMillis()}.png").also { output ->
                                                output.outputStream().use { stream -> check(generated.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "The QR image could not be saved." } }
                                            }
                                        }
                                    } catch (failure: Exception) {
                                        generated.recycle()
                                        throw failure
                                    }
                                    qrBitmap = generated
                                    qrFile = file
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    qrBitmap = null
                                    error = failure.localizedMessage ?: "Could not create this QR code."
                                } finally { busy = false }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text(if (busy) "Creating…" else if (qrBitmap == null) "Create QR code" else "Regenerate QR code") }
                }
                qrFile?.let { file ->
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { exporter(file, file.name, "image/png") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Save PNG")
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "image/png"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Share QR code"))
                                    }.onFailure { error = it.localizedMessage ?: "Could not share the QR code." }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Share")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OcrToolDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = rememberFileExporter()
    var inputUri by rememberSaveable { mutableStateOf<String?>(null) }
    var inputName by rememberSaveable { mutableStateOf("") }
    var inputIsPdf by rememberSaveable { mutableStateOf(false) }
    var language by rememberSaveable { mutableStateOf("eng+ben") }
    var languageMenuExpanded by remember { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var resultFile by remember { mutableStateOf<File?>(null) }
    var modelUri by rememberSaveable { mutableStateOf<String?>(null) }
    var modelName by rememberSaveable { mutableStateOf("") }
    var modelCode by rememberSaveable { mutableStateOf("") }
    var installing by remember { mutableStateOf(false) }
    var showLanguageSetup by rememberSaveable { mutableStateOf(false) }
    var installedLanguages by remember { mutableStateOf(listOf("eng", "ben")) }
    var refreshModels by remember { mutableIntStateOf(0) }
    val languageOptions = remember(installedLanguages) { ocrLanguageOptions(installedLanguages) }
    val selectedLanguageLabel = languageOptions.firstOrNull { it.code == language }?.label ?: "Choose a language"
    val recognizedWordCount = remember(text) { text.trim().split(Regex("\\s+")).count { it.isNotBlank() } }

    LaunchedEffect(refreshModels) {
        installedLanguages = withContext(Dispatchers.IO) {
            val directory = File(context.filesDir, "tesseract/tessdata")
            (listOf("eng", "ben") + directory.listFiles().orEmpty()
                .filter { it.isFile && it.extension.equals("traineddata", true) }
                .map { it.nameWithoutExtension })
                .distinct()
                .sorted()
        }
    }
    val inputPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            inputUri = uri.toString()
            inputName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty().ifBlank { uri.lastPathSegment ?: "Selected file" }
            inputIsPdf = context.contentResolver.getType(uri).equals("application/pdf", true) || inputName.endsWith(".pdf", true)
            text = ""
            resultFile = null
            error = null
        }
    }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            modelUri = uri.toString()
            modelName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty().ifBlank { uri.lastPathSegment ?: "Language model" }
            val inferred = modelName.substringAfterLast('/').takeIf { it.endsWith(".traineddata", true) }
                ?.removeSuffix(".traineddata")?.lowercase().orEmpty()
            modelCode = inferred.takeIf { Regex("[a-z_]{3,16}").matches(it) }.orEmpty()
            if (modelCode.isEmpty()) error = "Choose a Tesseract model named like hin.traineddata."
        }
    }
    BackHandler(busy || installing) {}
    Dialog(
        onDismissRequest = { if (!busy && !installing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy && !installing, dismissOnClickOutside = !busy && !installing)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("OCR") },
                    navigationIcon = { IconButton(enabled = !busy && !installing, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
                )
            }
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).imePadding(),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Extract text from a scan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Recognize text on-device from an image or PDF. English and Bengali work offline.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { inputPicker.launch(arrayOf("image/*", "application/pdf")) },
                        enabled = !busy && !installing,
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                                Icon(
                                    imageVector = if (inputIsPdf) Icons.Default.PictureAsPdf else Icons.Default.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(12.dp).size(22.dp)
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    inputName.ifBlank { "Choose an image or PDF" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (inputUri == null) "Select a page or document to recognize" else "${if (inputIsPdf) "PDF document" else "Image"} · Tap to change",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = "Choose source file", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item {
                    Box {
                        OutlinedTextField(
                            value = selectedLanguageLabel,
                            onValueChange = {},
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !busy && !installing) { languageMenuExpanded = true },
                            label = { Text("Document language") },
                            supportingText = { Text("Choose a language, or English + Bengali for mixed pages.") },
                            enabled = !busy && !installing,
                            readOnly = true,
                            singleLine = true,
                            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
                            shape = RoundedCornerShape(10.dp)
                        )
                        DropdownMenu(expanded = languageMenuExpanded, onDismissRequest = { languageMenuExpanded = false }) {
                            languageOptions.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    onClick = { language = option.code; languageMenuExpanded = false }
                                )
                            }
                        }
                    }
                }
                item {
                    Button(
                        enabled = !busy && !installing && inputUri != null && language.isNotBlank(),
                        onClick = {
                            val uri = Uri.parse(checkNotNull(inputUri))
                            val requestedLanguage = language
                            val isPdf = inputIsPdf
                            scope.launch {
                                busy = true
                                progress = 0f
                                error = null
                                text = ""
                                resultFile = null
                                try {
                                    val extracted = withContext(Dispatchers.IO) {
                                        if (isPdf) {
                                            val output = ToolRunner.run(
                                                context,
                                                "pdf_text",
                                                listOf(uri),
                                                ToolOptions(language = requestedLanguage),
                                                onProgress = { fraction -> progress = fraction }
                                            )
                                            requireNotNull(output.file).readText()
                                        } else {
                                            val bitmap = ScanImageProcessor.load(context, uri)
                                            try { OfflineOcr.extract(context, bitmap, requestedLanguage) }
                                            finally { bitmap.recycle() }
                                        }
                                    }
                                    require(extracted.isNotBlank()) { "No text found. Try another language or a clearer image." }
                                    text = extracted
                                    resultFile = withContext(Dispatchers.IO) {
                                        File(context.cacheDir, "tool_results").apply { check(mkdirs() || isDirectory) }
                                            .resolve("AroScan_OCR_${System.currentTimeMillis()}.txt").also { it.writeText(extracted) }
                                    }
                                    progress = 1f
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.localizedMessage ?: "Text could not be extracted."
                                } finally { busy = false }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.TextFields, null)
                        Spacer(Modifier.width(8.dp)); Text(if (busy) "Extracting text…" else "Extract text")
                    }
                }
                if (busy) item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (inputIsPdf) {
                            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${(progress * 100).toInt()}% · Extracting PDF pages", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("Recognizing text on this device…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                if (text.isNotBlank()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Recognized text", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text("Review and edit before copying or saving", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(
                                        "$recognizedWordCount words · ${text.length} chars",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = text,
                                onValueChange = { text = it },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 360.dp),
                                minLines = 7,
                                label = { Text("Extracted text") },
                                enabled = !busy,
                                shape = MaterialTheme.shapes.large
                            )
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("OCR text", text))
                                Toast.makeText(context, "Text copied", Toast.LENGTH_SHORT).show()
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(5.dp)); Text("Copy")
                            }
                            OutlinedButton(onClick = {
                                runCatching {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share extracted text"))
                                }.onFailure { error = it.localizedMessage ?: "Could not share text." }
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Default.Share, null); Spacer(Modifier.width(5.dp)); Text("Share")
                            }
                            Button(onClick = {
                                val file = resultFile
                                if (file != null) {
                                    val editedText = text
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { file.writeText(editedText) }
                                            exporter(file, file.name, "text/plain")
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            error = failure.localizedMessage ?: "Could not export the text."
                                        }
                                    }
                                }
                            }, enabled = resultFile != null, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Default.Download, null); Spacer(Modifier.width(5.dp)); Text("Save")
                            }
                        }
                    }
                }
                item {
                    HorizontalDivider()
                    TextButton(onClick = { showLanguageSetup = !showLanguageSetup }, enabled = !busy && !installing) {
                        Icon(Icons.Default.Language, null); Spacer(Modifier.width(8.dp)); Text(if (showLanguageSetup) "Hide language setup" else "Add an OCR language")
                    }
                }
                if (showLanguageSetup) {
                    item {
                        Text("Install a Tesseract .traineddata model", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Language models are installed locally and used for offline recognition.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item {
                        Text(
                            text = if (modelUri == null) "Choose a .traineddata file. Its filename, such as hin.traineddata, identifies the language."
                            else if (modelCode.isNotEmpty()) "Detected language: ${ocrLanguageLabel(modelCode)}"
                            else "Rename the model to its Tesseract filename, such as hin.traineddata, then choose it again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (modelUri != null && modelCode.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    item {
                        OutlinedButton(onClick = { modelPicker.launch(arrayOf("*/*")) }, enabled = !busy && !installing, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(8.dp)); Text(if (modelUri == null) "Choose .traineddata file" else modelName)
                        }
                    }
                    item {
                        Button(
                            onClick = {
                                val uri = Uri.parse(checkNotNull(modelUri))
                                val code = modelCode
                                scope.launch {
                                    installing = true
                                    error = null
                                    try {
                                        val output = ToolRunner.run(context, "ocr_model", listOf(uri), ToolOptions(language = code))
                                        Toast.makeText(context, output.message, Toast.LENGTH_LONG).show()
                                        modelUri = null
                                        modelName = ""
                                        modelCode = ""
                                        language = code
                                        refreshModels++
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        error = failure.localizedMessage ?: "This language model could not be installed."
                                    } finally { installing = false }
                                }
                            },
                            enabled = !busy && !installing && modelUri != null && Regex("[a-z_]{3,16}").matches(modelCode),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text(if (installing) "Installing…" else "Install language model") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolDialog(
    tool: Tool,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    initialInputs: List<Uri> = emptyList(),
    onLibraryUpdated: () -> Unit = {},
    onViewInFiles: () -> Unit = {}
) {
    if (tool.id == "qr_create") {
        CreateQrDialog(onDismiss)
        return
    }
    if (tool.id == "ocr_model") {
        OcrToolDialog(onDismiss)
        return
    }
    if (tool.id == "images_pdf") {
        ImagesToPdfDialog(initialInputs, onDismiss, onOpenDocument, onLibraryUpdated)
        return
    }
    if (tool.id == "pdf_to_jpg") {
        PdfToImagesDialog(initialInputs.firstOrNull(), onDismiss, onViewInFiles)
        return
    }
    if (tool.id == "pdf_merge") {
        MergePdfDialog(initialInputs, onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "split_all") {
        SplitPdfDialog(onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "pdf_compress") {
        CompressPdfDialog(initialInputs.firstOrNull(), onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "organize_pdf") {
        OrganizePdfDialog(initialInputs.firstOrNull(), onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "sign_pdf") {
        SignPdfDialog(initialInputs.firstOrNull(), onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "watermark") {
        WatermarkPdfDialog(initialInputs.firstOrNull(), onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "pdf_unlock") {
        UnlockPdfDialog(initialInputs.firstOrNull(), onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "word_to_pdf") {
        WordToPdfDialog(initialInputs.firstOrNull(), onDismiss, onOpenDocument, onLibraryUpdated, onViewInFiles)
        return
    }
    if (tool.id == "pdf_to_word") {
        PdfToWordDialog(initialInputs.firstOrNull(), onDismiss)
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = rememberFileExporter()
    val singlePdfInput = tool.id in singlePdfInputToolIds
    val singleOfficeInput = tool.id in singleOfficeInputToolIds
    var inputs by rememberSaveable(tool.id) { mutableStateOf(ArrayList(initialInputs.take(if (singlePdfInput || singleOfficeInput) 1 else initialInputs.size).map { it.toString() })) }
    var pages by rememberSaveable(tool.id) { mutableStateOf("") }
    var password by rememberSaveable(tool.id) { mutableStateOf("") }
    var value by rememberSaveable(tool.id) { mutableStateOf("") }
    var language by rememberSaveable(tool.id) { mutableStateOf("eng") }
    var busy by remember { mutableStateOf(false) }
    var toolProgress by remember { mutableFloatStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ToolOutput?>(null) }
    var signature by remember { mutableStateOf<Bitmap?>(null) }
    var draw by remember { mutableStateOf(false) }
    val signaturePad = remember { Bitmap.createBitmap(1000, 400, Bitmap.Config.ARGB_8888) }
    DisposableEffect(Unit) { onDispose { signaturePad.recycle(); signature?.recycle() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        inputs = ArrayList(uris.map { it.toString() })
        result = null
    }
    val singlePdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            inputs = ArrayList(listOf(uri.toString()))
            result = null
            error = null
        }
    }
    val singleOfficePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            inputs = arrayListOf(uri.toString())
            result = null
            error = null
        }
    }
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null; toolProgress = 0f
        scope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.localizedMessage ?: "The document could not be processed." }
            finally { busy = false }
        }
    }
    val needsFile = tool.id !in listOf("qr_create", "backup")
    val multi = tool.id in listOf("images_pdf", "pdf_merge")
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(topBar = {
            TopAppBar(title = { Text(tool.name) }, navigationIcon = {
                IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            })
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (tool.note.isNotBlank()) item { Text(tool.note, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (needsFile) item {
                    if (singlePdfInput) {
                        PdfFilePickerCard(
                            uri = inputs.firstOrNull()?.let(Uri::parse),
                            enabled = !busy,
                            onChoose = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                            onRemove = { inputs = ArrayList(); result = null; error = null }
                        )
                    } else if (singleOfficeInput) {
                        OfficeFilePickerCard(
                            uri = inputs.firstOrNull()?.let(Uri::parse),
                            toolId = tool.id,
                            enabled = !busy,
                            onChoose = {
                                val types = if (tool.id == "excel_to_pdf") arrayOf(
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                ) else arrayOf("application/vnd.openxmlformats-officedocument.presentationml.presentation")
                                singleOfficePicker.launch(types)
                            },
                            onRemove = { inputs = ArrayList(); result = null; error = null }
                        )
                    } else {
                        OutlinedButton(enabled = !busy, onClick = {
                            val types = when (tool.id) {
                                "images_pdf" -> arrayOf("image/*")
                                "restore" -> arrayOf("application/zip", "application/octet-stream")
                                "ocr_model" -> arrayOf("*/*")
                                else -> arrayOf("application/pdf")
                            }
                            picker.launch(types)
                        }) { Text(if (multi) "Choose files" else "Choose file") }
                        Text(inputs.size.toString() + " file(s) selected")
                        if (inputs.isNotEmpty()) Text(if (multi) "Files are processed in picker selection order." else "Select one file.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (tool.id in listOf("pdf_split", "sign_pdf")) item {
                    OutlinedTextField(pages, { pages = it }, label = { Text(if (tool.id == "sign_pdf") "Signature page (default 1)" else "Pages in order, e.g. 3,1,4-6") },
                        supportingText = { if (tool.id != "sign_pdf") Text("Leave empty for every page. Omitted pages are excluded from the result.") },
                        enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
                if (tool.id in listOf("pdf_unlock", "pdf_split")) item {
                    OutlinedTextField(password, { password = it }, label = { Text("PDF password (if required)") },
                        visualTransformation = PasswordVisualTransformation(), enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
                if (tool.id in listOf("qr_create", "watermark", "images_pdf")) item {
                    OutlinedTextField(value, { value = it }, label = { Text(when (tool.id) { "qr_create" -> "Text or URL"; "watermark" -> "Watermark text"; else -> "Document name (optional)" }) },
                        enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
                if (tool.id in listOf("pdf_to_word", "pdf_to_excel", "pdf_text", "ocr_model")) item {
                    OutlinedTextField(language, { language = it.trim().lowercase() }, label = { Text("OCR language: eng, ben+eng or installed code") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
                if (tool.id == "sign_pdf") item {
                    OutlinedButton(enabled = !busy, onClick = { draw = true }) { Text(if (signature == null) "Draw signature" else "Redraw signature") }
                    if (signature != null) Text("Signature ready. It will be placed at the bottom right of the selected page.")
                }
                item {
                    Button(enabled = !busy && (!needsFile || inputs.isNotEmpty()), onClick = {
                        perform {
                            require(!needsFile || multi || inputs.size == 1) { "Choose exactly one input file." }
                            val generated = ToolRunner.run(
                                context,
                                tool.id,
                                inputs.map { Uri.parse(it) },
                                ToolOptions(pages = pages, password = password, text = value, language = language),
                                signature,
                                onProgress = { fraction -> toolProgress = fraction.coerceIn(0f, 1f) }
                            )
                            result = if (tool.id in officeConversionToolIds) {
                                var location: String? = null
                                var savedDocumentId: String? = null
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && generated.file != null) {
                                    try {
                                        val folder = when (tool.id) {
                                            "pdf_to_excel" -> "PDF to Excel"
                                            "pdf_to_ppt" -> "PDF to PowerPoint"
                                            "excel_to_pdf" -> "Excel to PDF"
                                            else -> "PowerPoint to PDF"
                                        }
                                        location = withContext(Dispatchers.IO) {
                                            ToolRunner.savePdfToolOutputToDevice(context, generated.file, generated.name, generated.mime, folder) { fraction ->
                                                toolProgress = 0.90f + fraction * 0.06f
                                            }
                                        }
                                    } catch (saveFailure: Exception) {
                                        error = "The conversion is ready, but automatic device save failed: ${saveFailure.localizedMessage ?: "try Save to device below."}"
                                    }
                                }
                                if (generated.mime == "application/pdf" && generated.file != null) {
                                    try {
                                        savedDocumentId = withContext(Dispatchers.IO) {
                                            DocumentStore(context).importPdf(
                                                Uri.fromFile(generated.file),
                                                generated.name.removeSuffix(".pdf"),
                                                category = "Converted PDFs"
                                            ).id
                                        }
                                        onLibraryUpdated()
                                        toolProgress = 1f
                                    } catch (libraryFailure: Exception) {
                                        error = "The PDF is ready${location?.let { " at $it" }.orEmpty()}, but could not be added to AroScan Files: ${libraryFailure.localizedMessage ?: "try again."}"
                                    }
                                }
                                val detail = when {
                                    location != null && savedDocumentId != null -> "Saved to $location\nAlso added to AroScan Files and Home Recent."
                                    location != null -> "Saved to $location"
                                    else -> generated.message.ifBlank { "${generated.name} is ready · ${android.text.format.Formatter.formatShortFileSize(context, generated.file?.length() ?: 0)}" }
                                }
                                generated.copy(documentId = savedDocumentId, message = detail, savedOnDevice = location != null)
                            } else generated
                            password = ""
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (busy) "Processing…" else when (tool.id) {
                            "pdf_to_excel" -> "Convert to Excel"
                            "pdf_to_ppt" -> "Convert to PowerPoint"
                            "excel_to_pdf", "powerpoint_to_pdf" -> "Convert to PDF"
                            else -> "Create result"
                        })
                    }
                }
                if (busy) item {
                    if (tool.id in officeConversionToolIds) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(progress = { toolProgress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${(toolProgress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                result?.let { output ->
                    item {
                        if (tool.id in officeConversionToolIds) {
                            Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                                        Icon(Icons.Default.CheckCircle, null, Modifier.padding(9.dp).size(24.dp), tint = MaterialTheme.colorScheme.secondary)
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("Conversion complete", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(output.name, style = MaterialTheme.typography.bodyMedium)
                                        output.file?.let { Text(android.text.format.Formatter.formatShortFileSize(context, it.length()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        Text(output.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if (output.file != null && !output.savedOnDevice) {
                                Button(onClick = { exporter(output.file, output.name, output.mime) }) { Text("Save to device") }
                            }
                            output.documentId?.let { id ->
                                Button(onClick = { onDismiss(); onOpenDocument(id) }) { Text("Open PDF") }
                                OutlinedButton(onClick = { onDismiss(); onViewInFiles() }) { Text("View in Files") }
                            }
                            if (output.mime == "application/pdf" && output.documentId == null && output.file != null) {
                                OutlinedButton(enabled = !busy, onClick = {
                                    perform {
                                        val saved = withContext(Dispatchers.IO) {
                                            DocumentStore(context).importPdf(Uri.fromFile(output.file), output.name.removeSuffix(".pdf"), category = "Converted PDFs")
                                        }
                                        onLibraryUpdated()
                                        onDismiss(); onOpenDocument(saved.id)
                                    }
                                }) { Text("Add to Files and open") }
                            }
                        } else if (output.file != null) {
                            Text(output.message.ifBlank { output.name + " · " + android.text.format.Formatter.formatShortFileSize(context, output.file.length()) })
                            Button(onClick = { exporter(output.file, output.name, output.mime) }) { Text("Save to device") }
                            if (output.mime == "application/pdf") OutlinedButton(enabled = !busy, onClick = {
                                perform {
                                    val saved = withContext(Dispatchers.IO) { DocumentStore(context).importPdf(Uri.fromFile(output.file), output.name.removeSuffix(".pdf")) }
                                    onDismiss(); onOpenDocument(saved.id)
                                }
                            }) { Text("Add to library and open") }
                        }
                        output.documentId?.let { id ->
                            Button(onClick = { onDismiss(); onOpenDocument(id) }) { Text("Open document") }
                        }
                    }
                }
            }
        }
    }
    if (draw) MarkupDialog(signaturePad, onDismiss = { draw = false }, onApply = { strokes, _ ->
        signature?.recycle()
        signature = drawMarkup(signaturePad, strokes)
        draw = false
    })
}
