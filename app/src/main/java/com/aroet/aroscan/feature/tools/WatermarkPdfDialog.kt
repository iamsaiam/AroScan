package com.aroet.aroscan.feature.tools

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image as ImageIcon
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.aroet.aroscan.core.designsystem.applyAroEdgeToEdge
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.io.File

private data class WatermarkPdfInput(val uri: Uri, val name: String, val bytes: Long?, val pages: Int)
private data class WatermarkPdfResult(val file: File, val location: String, val documentId: String, val pageCount: Int, val firstPage: Int, val lastPage: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatermarkPdfDialog(
    initialUri: Uri?,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit,
    onViewInFiles: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf(initialUri) }
    var input by remember { mutableStateOf<WatermarkPdfInput?>(null) }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var imageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var mode by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("AroScan") }
    var fontSize by remember { mutableFloatStateOf(48f) }
    var watermarkScale by remember { mutableFloatStateOf(0.62f) }
    var opacity by remember { mutableFloatStateOf(0.28f) }
    var rotation by remember { mutableFloatStateOf(-30f) }
    var position by remember { mutableIntStateOf(4) }
    var mosaic by remember { mutableStateOf(false) }
    var bold by remember { mutableStateOf(false) }
    var italic by remember { mutableStateOf(false) }
    var underline by remember { mutableStateOf(false) }
    var color by remember { mutableIntStateOf(android.graphics.Color.rgb(42, 48, 58)) }
    var firstPage by remember { mutableStateOf("1") }
    var lastPage by remember { mutableStateOf("1") }
    var belowContent by remember { mutableStateOf(false) }
    var previewPage by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<WatermarkPdfResult?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save the watermarked PDF on Android 9 and earlier." }
    val progress = remember { MutableStateFlow(0f) }
    val progressValue by progress.collectAsState()
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedUri = uri
            input = null
            previewPage = 0
            firstPage = "1"
            result = null
            error = null
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedImageUri = uri
            imageBitmap?.recycle()
            imageBitmap = null
            error = null
        }
    }

    LaunchedEffect(selectedUri) {
        input = null
        if (selectedUri != null) {
            runCatching {
                withContext(Dispatchers.IO) {
                    val uri = selectedUri!!
                    val cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    val (name, bytes) = cursor?.use {
                        if (it.moveToFirst()) it.getString(0).orEmpty() to if (it.isNull(1)) null else it.getLong(1)
                        else "Document.pdf" to null
                    } ?: ("Document.pdf" to null)
                    val count = PdfEngine.read(context, uri) { it.numberOfPages }
                    require(count > 0) { "This PDF has no pages." }
                    WatermarkPdfInput(uri, name.ifBlank { "Document.pdf" }, bytes, count)
                }
            }.onSuccess {
                input = it
                lastPage = it.pages.toString()
                previewPage = 0
            }.onFailure {
                if (it is CancellationException) throw it
                error = it.localizedMessage ?: "This PDF could not be opened."
            }
        }
    }

    LaunchedEffect(input?.uri, previewPage) {
        preview?.recycle()
        preview = null
        val current = input ?: return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { PdfEngine.render(context, current.uri, previewPage, 1200) } }
            .onSuccess { preview = it }
            .onFailure {
                if (it is CancellationException) throw it
                error = it.localizedMessage ?: "Page preview could not be loaded."
            }
    }

    LaunchedEffect(selectedImageUri) {
        val uri = selectedImageUri ?: return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "This image could not be opened." }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1800) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: error("This image could not be opened.")
            }
        }.onSuccess { imageBitmap = it }.onFailure {
            if (it is CancellationException) throw it
            error = it.localizedMessage ?: "This image could not be opened."
        }
    }
    DisposableEffect(Unit) {
        onDispose { preview?.recycle(); imageBitmap?.recycle() }
    }

    val start = firstPage.toIntOrNull()
    val end = lastPage.toIntOrNull()
    val validPages = input != null && start != null && end != null && start in 1..input!!.pages && end in start..input!!.pages
    val canApply = input != null && validPages && (if (mode == 0) text.isNotBlank() else imageBitmap != null)
    val actionLabel = when {
        selectedUri == null -> "Select PDF file"
        input == null && error == null -> "Reading PDF…"
        input == null -> "Choose another PDF"
        mode == 0 -> "Add watermark"
        imageBitmap == null -> "Choose watermark image"
        else -> "Add image watermark"
    }

    fun applyWatermark() {
        val current = input ?: return
        val first = start ?: return
        val last = end ?: return
        if (!canApply || busy) return
        busy = true
        error = null
        progress.value = 0f
        scope.launch {
            var output: File? = null
            try {
                val options = PdfEngine.WatermarkOptions(
                    opacity = opacity, rotationDegrees = rotation.roundToInt(), position = position,
                    mosaic = mosaic, scale = watermarkScale, firstPage = first, lastPage = last, belowContent = belowContent,
                    fontSize = fontSize, color = color, bold = bold, italic = italic, underline = underline
                )
                val file = withContext(Dispatchers.IO) {
                    if (mode == 0) PdfEngine.watermark(context, current.uri, text.trim(), options) { progress.value = it }
                    else PdfEngine.watermarkImage(context, current.uri, checkNotNull(imageBitmap), options) { progress.value = it }
                }
                output = file
                val baseName = current.name.substringBeforeLast('.', current.name).ifBlank { "Document" }
                val fileName = "$baseName - Watermarked.pdf"
                val location = ToolRunner.savePdfToolOutputToDevice(context, file, fileName, "application/pdf", "Watermarked") { fraction ->
                    progress.value = 0.82f + fraction * 0.09f
                }
                val documentId = withContext(Dispatchers.IO) {
                    val count = PdfEngine.read(context, Uri.fromFile(file)) { it.numberOfPages }
                    DocumentStore(context).importPdfFile(file, "$baseName - Watermarked", count, "Watermarked PDFs") { fraction ->
                        progress.value = 0.91f + fraction * 0.08f
                    }
                }.id
                progress.value = 1f
                result = WatermarkPdfResult(file, location, documentId, current.pages, first, last)
                onLibraryUpdated()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The watermark could not be added."
                output?.delete()
            } finally { busy = false }
        }
    }

    val pageColor = MaterialTheme.colorScheme.background
    val lightSystemIcons = pageColor.luminance() > 0.5f
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.applyAroEdgeToEdge(view, lightSystemIcons)
    }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = pageColor,
            topBar = {
                TopAppBar(
                    title = { Text("Watermark PDF") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor),
                    navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
                )
            },
            bottomBar = {
                if (result == null && !busy) Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Button(
                        enabled = selectedUri == null || (input == null && error != null) || canApply || (mode == 1 && imageBitmap == null && validPages),
                        onClick = when {
                            input == null -> ({ pdfPicker.launch(arrayOf("application/pdf")) })
                            mode == 1 && imageBitmap == null -> ({ imagePicker.launch(arrayOf("image/*")) })
                            else -> ({ withLegacyStorageAccess { applyWatermark() } })
                        },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (canApply) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (canApply) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            disabledContainerColor = if (canApply) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = if (canApply) MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        contentPadding = PaddingValues(vertical = 15.dp)
                    ) { Text(actionLabel) }
                }
            }
        ) { padding ->
            when {
                busy -> WatermarkProcessing(Modifier.fillMaxSize().padding(padding), progressValue)
                result != null -> WatermarkResultContent(
                    Modifier.fillMaxSize().padding(padding), result!!,
                    onOpen = { onDismiss(); onOpenDocument(result!!.documentId) },
                    onViewInFiles = { onDismiss(); onViewInFiles() },
                    onAnother = { result = null; selectedUri = null; input = null; error = null; imageBitmap?.recycle(); imageBitmap = null; selectedImageUri = null }
                )
                input == null -> Box(Modifier.fillMaxSize().padding(padding).padding(20.dp), contentAlignment = Alignment.Center) {
                    PdfFilePickerCard(selectedUri, !busy, { pdfPicker.launch(arrayOf("application/pdf")) }, { selectedUri = null; input = null; error = null }, "Browse your phone storage and choose the PDF to watermark.")
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize().padding(padding).imePadding(),
                    contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        PdfFilePickerCard(selectedUri, !busy, { pdfPicker.launch(arrayOf("application/pdf")) }, { selectedUri = null; input = null; error = null })
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Preview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(enabled = previewPage > 0, onClick = { previewPage-- }) { Text("‹") }
                                Text("${previewPage + 1} / ${input!!.pages}", style = MaterialTheme.typography.labelMedium)
                                TextButton(enabled = previewPage < input!!.pages - 1, onClick = { previewPage++ }) { Text("›") }
                            }
                        }
                    }
                    item {
                        WatermarkPagePreview(
                            page = preview, text = text, image = imageBitmap.takeIf { mode == 1 },
                            color = Color(color).copy(alpha = opacity), fontSize = fontSize, rotation = rotation,
                            position = position, mosaic = mosaic, scale = watermarkScale, bold = bold, italic = italic, underline = underline
                        )
                    }
                    item {
                        Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text("Watermark options", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("Quick presets", style = MaterialTheme.typography.labelLarge)
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AssistChip(onClick = {
                                        mode = 0; text = "DRAFT"; color = android.graphics.Color.rgb(90, 98, 110)
                                        opacity = 0.24f; rotation = -30f; fontSize = 48f; bold = true; italic = false; underline = false; mosaic = false
                                    }, label = { Text("Draft") })
                                    AssistChip(onClick = {
                                        mode = 0; text = "CONFIDENTIAL"; color = android.graphics.Color.rgb(190, 46, 55)
                                        opacity = 0.22f; rotation = -30f; fontSize = 46f; bold = true; italic = false; underline = false; mosaic = false
                                    }, label = { Text("Confidential") })
                                    AssistChip(onClick = {
                                        mode = 0; text = "APPROVED"; color = android.graphics.Color.rgb(29, 126, 85)
                                        opacity = 0.30f; rotation = 0f; fontSize = 50f; bold = true; italic = false; underline = false; mosaic = false
                                    }, label = { Text("Approved") })
                                }
                                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                    listOf("Place text", "Place image").forEachIndexed { index, label ->
                                        SegmentedButton(selected = mode == index, onClick = { mode = index }, shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(label) }
                                    }
                                }
                                if (mode == 0) {
                                    OutlinedTextField(text, { text = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Watermark text") }, singleLine = true)
                                    Text("Text format", style = MaterialTheme.typography.labelLarge)
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        FilterChip(selected = bold, onClick = { bold = !bold }, label = { Text("Bold") })
                                        FilterChip(selected = italic, onClick = { italic = !italic }, label = { Text("Italic") })
                                        FilterChip(selected = underline, onClick = { underline = !underline }, label = { Text("Underline") })
                                        listOf(android.graphics.Color.rgb(42, 48, 58), android.graphics.Color.rgb(205, 46, 54), android.graphics.Color.rgb(36, 107, 173), android.graphics.Color.rgb(30, 135, 96)).forEach { swatch ->
                                            Surface(onClick = { color = swatch }, modifier = Modifier.size(26.dp), shape = CircleShape, color = Color(swatch), border = BorderStroke(if (color == swatch) 3.dp else 1.dp, if (color == swatch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {}
                                        }
                                    }
                                    Text("Text size · ${fontSize.roundToInt()} pt", style = MaterialTheme.typography.labelLarge)
                                    Slider(fontSize, { fontSize = it }, valueRange = 24f..96f)
                                } else {
                                    if (imageBitmap == null) {
                                        OutlinedButton(onClick = { imagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                                            Icon(Icons.Default.ImageIcon, null); Spacer(Modifier.width(8.dp)); Text("Choose watermark image")
                                        }
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Image(imageBitmap!!.asImageBitmap(), "Watermark image", Modifier.size(64.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                                            Text("Image selected", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                            TextButton(onClick = { imagePicker.launch(arrayOf("image/*")) }) { Text("Change") }
                                            IconButton(onClick = { imageBitmap?.recycle(); imageBitmap = null; selectedImageUri = null }) {
                                                Icon(Icons.Default.Close, contentDescription = "Remove watermark image")
                                            }
                                        }
                                    }
                                }
                                Text("Watermark size · ${(watermarkScale * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                                Slider(watermarkScale, { watermarkScale = it }, valueRange = 0.18f..0.82f, enabled = !mosaic)
                                Text("Position", style = MaterialTheme.typography.labelLarge)
                                WatermarkPositionGrid(position, onSelect = { position = it }, enabled = !mosaic)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Mosaic", style = MaterialTheme.typography.labelLarge)
                                        Text("Repeat across the page", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(mosaic, { mosaic = it })
                                }
                                Text("Transparency · ${(opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                                Slider(opacity, { opacity = it }, valueRange = 0.08f..0.75f)
                                Text("Rotation · ${rotation.roundToInt()}°", style = MaterialTheme.typography.labelLarge)
                                Slider(rotation, { rotation = it }, valueRange = -90f..90f)
                                Text("Pages", style = MaterialTheme.typography.labelLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedTextField(firstPage, { firstPage = it.filter(Char::isDigit).take(5) }, modifier = Modifier.weight(1f), label = { Text("From page") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                                    OutlinedTextField(lastPage, { lastPage = it.filter(Char::isDigit).take(5) }, modifier = Modifier.weight(1f), label = { Text("To page") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                                }
                                TextButton(onClick = { firstPage = "1"; lastPage = input!!.pages.toString() }) { Text("Apply to all ${input!!.pages} pages") }
                                if (!validPages) Text("Enter a page range from 1 to ${input!!.pages}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                Text("Layer", style = MaterialTheme.typography.labelLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    LayerChoice("Over PDF content", selected = !belowContent, Modifier.weight(1f)) { belowContent = false }
                                    LayerChoice("Below PDF content", selected = belowContent, Modifier.weight(1f)) { belowContent = true }
                                }
                            }
                        }
                    }
                    error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
                }
            }
        }
    }
}

@Composable
private fun WatermarkPagePreview(page: Bitmap?, text: String, image: Bitmap?, color: Color, fontSize: Float, rotation: Float, position: Int, mosaic: Boolean, scale: Float, bold: Boolean, italic: Boolean, underline: Boolean) {
    if (page == null) {
        Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val alignments = listOf(Alignment.TopStart, Alignment.TopCenter, Alignment.TopEnd, Alignment.CenterStart, Alignment.Center, Alignment.CenterEnd, Alignment.BottomStart, Alignment.BottomCenter, Alignment.BottomEnd)
    Box(Modifier.fillMaxWidth().aspectRatio(page.width.toFloat() / page.height).background(Color.White, RoundedCornerShape(4.dp))) {
        Image(page.asImageBitmap(), "PDF page preview", Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
        val slots = if (mosaic) (0..8).toList() else listOf(position)
        slots.forEach { slot ->
            Box(
                Modifier.align(alignments[slot]).fillMaxWidth(if (mosaic) 0.20f else scale).graphicsLayer { rotationZ = -rotation },
                contentAlignment = Alignment.Center
            ) {
                if (image != null) Image(image.asImageBitmap(), "Image watermark preview", Modifier.fillMaxWidth(), alpha = color.alpha, contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                else Text(
                    text.ifBlank { "AroScan" },
                    color = color,
                    fontSize = (fontSize * (if (mosaic) 0.20f else 0.34f * scale / 0.62f)).sp,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                    textDecoration = if (underline) androidx.compose.ui.text.style.TextDecoration.Underline else androidx.compose.ui.text.style.TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatermarkPositionGrid(selected: Int, onSelect: (Int) -> Unit, enabled: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { column ->
                    val index = row * 3 + column
                    Surface(
                        onClick = { onSelect(index) }, enabled = enabled,
                        modifier = Modifier.size(30.dp), shape = RoundedCornerShape(3.dp),
                        color = if (selected == index) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (selected == index) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (selected == index) Surface(Modifier.size(8.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondary) {}
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LayerChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.WaterDrop, null, tint = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatermarkProcessing(modifier: Modifier, progress: Float) {
    val animated by androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0f, 1f), animationSpec = androidx.compose.animation.core.tween(350), label = "watermarkProgress")
    val percent = (animated * 100).roundToInt()
    Box(modifier.navigationBarsPadding().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxSize(), strokeWidth = 6.dp, color = MaterialTheme.colorScheme.secondary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
                Text("$percent%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text("Adding watermark", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Updating the selected pages and saving your PDF.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WatermarkResultContent(modifier: Modifier, result: WatermarkPdfResult, onOpen: () -> Unit, onViewInFiles: () -> Unit, onAnother: () -> Unit) {
    LazyColumn(modifier.navigationBarsPadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) { Icon(Icons.Default.CheckCircle, null, Modifier.padding(14.dp).size(34.dp), tint = MaterialTheme.colorScheme.secondary) }
                    Text("Watermark added", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(result.file.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${result.pageCount} pages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (result.firstPage == result.lastPage) "Watermark applied to page ${result.firstPage}"
                        else "Watermark applied to pages ${result.firstPage}–${result.lastPage}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f)) {
                                Text("Saved on your device", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(result.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Also added to Watermarked PDFs in Files and Home Recent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item { Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text("Open watermarked PDF") } }
        item { OutlinedButton(onClick = onViewInFiles, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("View in Files") } }
        item { OutlinedButton(onClick = onAnother, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Text("Watermark another PDF") } }
    }
}
