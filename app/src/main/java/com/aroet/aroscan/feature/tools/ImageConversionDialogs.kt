package com.aroet.aroscan.feature.tools

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.core.view.WindowCompat
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImagesToPdfDialog(
    initialInputs: List<Uri>,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val imageListState = rememberLazyListState()
    val progressFlow = remember { MutableStateFlow(0f) }
    val progress by progressFlow.collectAsState()
    var inputs by remember { mutableStateOf(initialInputs.map(Uri::toString).distinct()) }
    var names by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var title by remember { mutableStateOf("Images") }
    var busy by remember { mutableStateOf(false) }
    var resultId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val pageColor = MaterialTheme.colorScheme.background
    val view = LocalView.current
    LaunchedEffect(inputs) {
        val missing = inputs.filterNot(names::containsKey)
        if (missing.isNotEmpty()) {
            val loaded = withContext(Dispatchers.IO) {
                missing.associateWith { raw ->
                    val uri = Uri.parse(raw)
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Image"
                }
            }
            names = names + loaded
        }
    }
    LaunchedEffect(resultId) { if (resultId != null) onLibraryUpdated() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { selected ->
        selected.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        if (selected.isNotEmpty()) {
            inputs = (inputs + selected.map(Uri::toString)).distinct()
            resultId = null
            error = null
        }
    }
    val useDarkSystemIcons = pageColor.luminance() > 0.5f
    androidx.compose.runtime.SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setTransparentSystemBarColors()
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = useDarkSystemIcons
            isAppearanceLightNavigationBars = useDarkSystemIcons
        }
    }
    fun createPdf() {
        if (busy || inputs.isEmpty()) return
        busy = true
        error = null
        progressFlow.value = 0f
        scope.launch {
            try {
                val result = ToolRunner.run(context, "images_pdf", inputs.map(Uri::parse), ToolOptions(text = title.trim()), onProgress = { progressFlow.value = it.coerceIn(0f, 1f) })
                resultId = checkNotNull(result.documentId) { "The PDF could not be added to your library." }
                progressFlow.value = 1f
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The images could not be converted to PDF."
            } finally {
                busy = false
            }
        }
    }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = pageColor,
            topBar = {
                TopAppBar(
                    title = { Text("Images to PDF") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor),
                    navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
                )
            },
            bottomBar = {
                if (resultId == null) Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    if (busy) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
                    Button(
                        onClick = ::createPdf,
                        enabled = !busy && inputs.isNotEmpty() && title.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        contentPadding = PaddingValues(vertical = 15.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondary)
                        else Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(9.dp))
                        Text(if (busy) "Creating PDF…" else "Create PDF")
                    }
                }
            }
        ) { padding ->
            if (busy) {
                ConversionProcessing(Modifier.fillMaxSize().padding(padding), progress, "Creating your PDF", "Preparing ${inputs.size} ${if (inputs.size == 1) "image" else "images"}")
            } else if (resultId != null) {
                ConversionSuccess(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
                    title = "$title.pdf created",
                    location = "Saved in your AroScan library, Home Recent, and Files.",
                    onOpen = { resultId?.let { onDismiss(); onOpenDocument(it) } },
                    buttonText = "Open PDF"
                )
            } else {
                LazyColumn(
                    state = imageListState,
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item { Text("Turn your photos into one easy-to-share PDF.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (inputs.isEmpty()) item { ImagePickerCard(onChoose = { picker.launch(arrayOf("image/*")) }) }
                    else {
                        item(key = "selected_image_count") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${inputs.size} ${if (inputs.size == 1) "image" else "images"} selected", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("Hold the drag handle to set page order.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        items(inputs, key = { it }) { raw ->
                            val index = inputs.indexOf(raw)
                            ImageEntryCard(
                                uri = raw,
                                name = names[raw] ?: "Loading image…",
                                index = index,
                                count = inputs.size,
                                listState = imageListState,
                                entries = inputs,
                                onMove = { from, to -> inputs = inputs.toMutableList().apply { add(to, removeAt(from)) } },
                                onMoveUp = { if (index > 0) inputs = inputs.toMutableList().apply { add(index - 1, removeAt(index)) } },
                                onMoveDown = { if (index < inputs.lastIndex) inputs = inputs.toMutableList().apply { add(index + 1, removeAt(index)) } },
                                onRemove = { inputs = inputs.filterIndexed { i, _ -> i != index }; resultId = null }
                            )
                        }
                        item(key = "add_images") {
                            OutlinedButton(onClick = { picker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(vertical = 13.dp)) {
                                Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add more images")
                            }
                        }
                    }
                    item { OutlinedTextField(value = title, onValueChange = { title = it.take(80) }, enabled = !busy, label = { Text("PDF name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                    error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PdfToImagesDialog(
    initialInput: Uri?,
    onDismiss: () -> Unit,
    onViewInFiles: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progressFlow = remember { MutableStateFlow(0f) }
    val progress by progressFlow.collectAsState()
    var input by remember { mutableStateOf(initialInput?.toString()) }
    var pages by rememberSaveable { mutableStateOf("") }
    var format by remember { mutableStateOf("jpg") }
    var resolution by remember { mutableFloatStateOf(2200f) }
    var quality by remember { mutableFloatStateOf(90f) }
    var busy by remember { mutableStateOf(false) }
    var resultPath by remember { mutableStateOf<String?>(null) }
    var resultSize by remember { mutableStateOf(0L) }
    var outputName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedName by remember { mutableStateOf("") }
    val pageColor = MaterialTheme.colorScheme.background
    val view = LocalView.current
    val useDarkSystemIcons = pageColor.luminance() > 0.5f
    androidx.compose.runtime.SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setTransparentSystemBarColors()
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = useDarkSystemIcons
            isAppearanceLightNavigationBars = useDarkSystemIcons
        }
    }
    LaunchedEffect(input) {
        val raw = input ?: run { selectedName = ""; return@LaunchedEffect }
        selectedName = withContext(Dispatchers.IO) {
            context.contentResolver.query(Uri.parse(raw), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: "Document.pdf"
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            input = uri.toString(); resultPath = null; error = null
        }
    }
    fun startConvert() {
        val raw = input ?: return
        if (busy) return
        busy = true; error = null; progressFlow.value = 0f
        scope.launch {
            try {
                val output = ToolRunner.run(
                    context = context,
                    id = "pdf_to_jpg",
                    uris = listOf(Uri.parse(raw)),
                    options = ToolOptions(pages = pages, imageFormat = format, imageQuality = quality.toInt(), imageMaxDimension = resolution.toInt()),
                    onProgress = { progressFlow.value = it.coerceIn(0f, 1f) }
                )
                val archive = checkNotNull(output.file)
                resultSize = archive.length()
                outputName = (selectedName.substringBeforeLast('.', selectedName).ifBlank { "PDF" }) + "_images.zip"
                val location = withContext(Dispatchers.IO) {
                    ToolRunner.savePdfToolOutputToDevice(context, archive, outputName, "application/zip", "Images") { fraction -> progressFlow.value = 0.82f + fraction * 0.18f }
                }
                resultPath = location
                progressFlow.value = 1f
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The PDF pages could not be exported."
            } finally { busy = false }
        }
    }
    val legacyStoragePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startConvert() else error = "Storage permission is needed to save this ZIP on this Android version."
    }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(), containerColor = pageColor,
            topBar = { TopAppBar(title = { Text("PDF to images") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor), navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) },
            bottomBar = {
                if (resultPath == null) Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    if (busy) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
                    Button(
                        onClick = { if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) legacyStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else startConvert() },
                        enabled = !busy && input != null,
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary), contentPadding = PaddingValues(vertical = 15.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondary) else Icon(Icons.Default.Image, null)
                        Spacer(Modifier.width(9.dp)); Text(if (busy) "Converting pages…" else "Convert to images")
                    }
                }
            }
        ) { padding ->
            if (busy) ConversionProcessing(Modifier.fillMaxSize().padding(padding), progress, "Exporting your images", "Rendering pages and saving a ZIP")
            else if (resultPath != null) ConversionSuccess(
                modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
                title = "Images are ready",
                location = "$resultPath · ${android.text.format.Formatter.formatShortFileSize(context, resultSize)}",
                onOpen = { onDismiss(); onViewInFiles() }, buttonText = "View in Files"
            ) else LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item { if (input == null) ImagePickerCard("Select a PDF to export its pages as images.", "Choose PDF", onChoose = { picker.launch(arrayOf("application/pdf")) }) else PdfFilePickerCard(Uri.parse(input), !busy, { picker.launch(arrayOf("application/pdf")) }, { input = null; error = null }) }
                if (input != null) {
                    item {
                        OutlinedTextField(
                            value = pages,
                            onValueChange = { pages = it.take(120) },
                            enabled = !busy,
                            label = { Text("Pages to export (optional)") },
                            supportingText = { Text("Examples: 1, 3–5. Leave empty to export every page.") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Image format", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilterChip(selected = format == "jpg", onClick = { format = "jpg" }, label = { Text("JPEG · smaller files") })
                                FilterChip(selected = format == "png", onClick = { format = "png" }, label = { Text("PNG · sharper text") })
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Image size · ${resolution.toInt()} px long edge", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Slider(value = resolution, onValueChange = { resolution = it }, valueRange = 1200f..3200f, steps = 3)
                            Text("Higher resolution creates larger files.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (format == "jpg") item {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("JPEG quality · ${quality.toInt()}%", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Slider(value = quality, onValueChange = { quality = it }, valueRange = 70f..100f, steps = 5)
                        }
                    }
                }
                error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            }
        }
    }
}

@Composable
private fun ImagePickerCard(description: String = "Select one or more images from your device.", buttonLabel: String = "Choose images", onChoose: () -> Unit) {
    Card(onClick = onChoose, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.Image, null, Modifier.padding(15.dp).size(30.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            Text(if (buttonLabel == "Choose images") "Select images" else "Select a PDF file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onChoose, shape = RoundedCornerShape(8.dp)) { Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text(buttonLabel) }
        }
    }
}

@Composable
private fun ImageEntryCard(
    uri: String,
    name: String,
    index: Int,
    count: Int,
    listState: LazyListState,
    entries: List<String>,
    onMove: (Int, Int) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val latestEntries = rememberUpdatedState(entries)
    val latestOnMove = rememberUpdatedState(onMove)
    var currentDropTarget by remember(uri) { mutableStateOf<String?>(null) }
    val thumbnail by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                val source = Uri.parse(uri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                val sample = Integer.highestOneBit((maxOf(bounds.outWidth, bounds.outHeight) / 112).coerceAtLeast(1))
                val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
                context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { null }
        }
    }
    androidx.compose.runtime.DisposableEffect(thumbnail) {
        onDispose { thumbnail?.recycle() }
    }
    val isDropTarget = currentDropTarget == uri
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        border = if (isDropTarget) BorderStroke(1.dp, MaterialTheme.colorScheme.secondary) else null,
        colors = CardDefaults.cardColors(containerColor = if (isDropTarget) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Text("${index + 1}", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelLarge) }
            val image = thumbnail
            if (image != null) {
                Image(image.asImageBitmap(), contentDescription = name, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
            } else {
                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(52.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Image, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text("Page ${index + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(enabled = index > 0, onClick = onMoveUp) { Icon(Icons.Default.ArrowUpward, "Move image up") }
            IconButton(enabled = index < count - 1, onClick = onMoveDown) { Icon(Icons.Default.ArrowDownward, "Move image down") }
            Box(
                modifier = Modifier.size(36.dp).pointerInput(uri, listState) {
                    var accumulatedDrag = 0f
                    detectDragGesturesAfterLongPress(
                        onDragStart = { accumulatedDrag = 0f },
                        onDragEnd = { accumulatedDrag = 0f; currentDropTarget = null },
                        onDragCancel = { accumulatedDrag = 0f; currentDropTarget = null },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            accumulatedDrag += dragAmount.y
                            val visibleItems = listState.layoutInfo.visibleItemsInfo
                            val draggedItem = visibleItems.firstOrNull { it.key == uri }
                            if (draggedItem != null) {
                                val draggedCenter = draggedItem.offset + draggedItem.size / 2f + accumulatedDrag
                                val targetItem = visibleItems.firstOrNull { visible ->
                                    visible.key is String && visible.key in latestEntries.value && draggedCenter in visible.offset.toFloat()..(visible.offset + visible.size).toFloat()
                                }
                                val toKey = targetItem?.key as? String
                                currentDropTarget = toKey
                                val from = latestEntries.value.indexOf(uri)
                                val to = latestEntries.value.indexOf(toKey)
                                if (from >= 0 && to >= 0 && from != to) {
                                    latestOnMove.value(from, to)
                                    accumulatedDrag = 0f
                                }
                            }
                        }
                    )
                },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Default.DragHandle, "Hold and drag to reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = onRemove) { Icon(Icons.Default.Close, "Remove image") }
        }
    }
}

@Composable
private fun ConversionProcessing(modifier: Modifier, progress: Float, heading: String, detail: String) {
    val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
    Box(modifier.padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxSize(), strokeWidth = 6.dp, color = MaterialTheme.colorScheme.secondary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
                Text("$percent%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text(heading, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
private fun ConversionSuccess(modifier: Modifier, title: String, location: String, onOpen: () -> Unit, buttonText: String) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.CheckCircle, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.secondary)
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.FolderOpen, null, tint = MaterialTheme.colorScheme.secondary)
                    Text(location, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)) { Text(buttonText) }
            }
        }
    }
}
