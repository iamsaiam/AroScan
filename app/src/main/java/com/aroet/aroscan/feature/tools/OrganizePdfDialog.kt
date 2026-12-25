package com.aroet.aroscan.feature.tools

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.view.WindowCompat
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.io.File

private data class OrganizePdfInput(
    val uri: String,
    val name: String,
    val size: Long?,
    val pageCount: Int?,
    val issue: String? = null
)

private data class OrganizePage(val sourceIndex: Int, val rotation: Int = 0)
private data class OrganizePdfResult(val output: ToolOutput, val location: String, val pageCount: Int, val savedDocumentId: String?)
private data class OrganizeThumbnail(val bitmap: Bitmap? = null, val loading: Boolean = true)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrganizePdfDialog(
    initialUri: Uri? = null,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit,
    onViewInFiles: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val progressFlow = remember { MutableStateFlow(0f) }
    val progress by progressFlow.collectAsState()
    var selectedUri by rememberSaveable { mutableStateOf(initialUri?.toString()) }
    var input by remember { mutableStateOf<OrganizePdfInput?>(null) }
    var pages by remember { mutableStateOf<List<OrganizePage>>(emptyList()) }
    var checking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<OrganizePdfResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save PDFs on Android 9 and earlier." }
    var draggingSourceIndex by remember { mutableIntStateOf(-1) }
    var dropTargetSourceIndex by remember { mutableIntStateOf(-1) }

    val pageColor = MaterialTheme.colorScheme.background
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setTransparentSystemBarColors()
        val lightIcons = pageColor.luminance() > 0.5f
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightIcons
            isAppearanceLightNavigationBars = lightIcons
        }
    }

    LaunchedEffect(selectedUri) {
        snackbarHostState.currentSnackbarData?.dismiss()
        input = null
        pages = emptyList()
        if (selectedUri == null) {
            checking = false
        } else {
            checking = true
            val loaded = withContext(Dispatchers.IO) { readOrganizePdfInput(context, selectedUri!!) }
            input = loaded
            pages = if (loaded.issue == null) List(loaded.pageCount ?: 0) { OrganizePage(it) } else emptyList()
            checking = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            snackbarHostState.currentSnackbarData?.dismiss()
            selectedUri = uri.toString()
            result = null
            error = null
        }
    }

    val canSave = !busy && !checking && input != null && input?.issue == null && pages.isNotEmpty()
    fun startOrganize() {
        if (!canSave) return
        val currentInput = checkNotNull(input)
        val currentPages = pages.toList()
        val baseName = currentInput.name.substringBeforeLast('.', currentInput.name).ifBlank { "PDF" }
        busy = true
        error = null
        progressFlow.value = 0f
        scope.launch {
            try {
                val outputFile = withContext(Dispatchers.IO) {
                    PdfEngine.organize(
                        context = context,
                        uri = Uri.parse(currentInput.uri),
                        indices = currentPages.map { it.sourceIndex },
                        onProgress = { fraction -> progressFlow.value = fraction.coerceIn(0f, 1f) * 0.65f },
                        pageRotations = currentPages.associate { it.sourceIndex to it.rotation }
                    )
                }
                val outputName = "$baseName - Organized.pdf"
                val location = withContext(Dispatchers.IO) {
                    ToolRunner.savePdfToolOutputToDevice(
                        context = context,
                        source = outputFile,
                        fileName = outputName,
                        mimeType = "application/pdf",
                        toolFolder = "Organized",
                        onProgress = { fraction -> progressFlow.value = 0.65f + fraction.coerceIn(0f, 1f) * 0.20f }
                    )
                }
                try {
                    val document = withContext(Dispatchers.IO) {
                        DocumentStore(context).importPdfFile(
                            source = outputFile,
                            title = "$baseName - Organized",
                            pageCount = currentPages.size,
                            category = "Organized PDFs",
                            onProgress = { fraction -> progressFlow.value = 0.85f + fraction.coerceIn(0f, 1f) * 0.14f }
                        )
                    }
                    result = OrganizePdfResult(
                        output = ToolOutput(outputFile, outputName, "application/pdf", document.id, "Saved to $location"),
                        location = location,
                        pageCount = currentPages.size,
                        savedDocumentId = document.id
                    )
                    onLibraryUpdated()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    result = OrganizePdfResult(
                        output = ToolOutput(outputFile, outputName, "application/pdf", message = "Saved to $location"),
                        location = location,
                        pageCount = currentPages.size,
                        savedDocumentId = null
                    )
                    error = "Saved on your device, but could not be added to Files."
                }
                progressFlow.value = 1f
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The pages could not be organized."
            } finally {
                busy = false
            }
        }
    }

    BackHandler(busy) {}
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = pageColor,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Organize PDF") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor),
                    navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
                )
            },
            bottomBar = {
                if (result == null && !busy) {
                    Button(
                        enabled = canSave,
                        onClick = { withLegacyStorageAccess { startOrganize() } },
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        contentPadding = PaddingValues(vertical = 15.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                        Spacer(Modifier.size(10.dp))
                        Text("Save organized PDF")
                    }
                }
            }
        ) { padding ->
            when {
                busy -> OrganizeProcessingState(Modifier.fillMaxSize().padding(padding), pages.size, progress)
                result != null -> OrganizeResultContent(
                    Modifier.fillMaxSize().padding(padding).imePadding(),
                    result!!,
                    error,
                    onOpen = {
                        result?.savedDocumentId?.let { id -> onDismiss(); onOpenDocument(id) }
                    },
                    onViewInFiles = { onDismiss(); onViewInFiles() },
                    onOrganizeAnother = { result = null; selectedUri = null; input = null; pages = emptyList(); error = null }
                )
                selectedUri == null -> Box(Modifier.fillMaxSize().padding(padding).padding(20.dp), contentAlignment = Alignment.Center) {
                    EmptyOrganizePicker { picker.launch(arrayOf("application/pdf")) }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        OrganizeSelectedPdfCard(
                            input = input,
                            checking = checking,
                            onChange = { picker.launch(arrayOf("application/pdf")) },
                            onRemove = {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                selectedUri = null
                                input = null
                                pages = emptyList()
                            }
                        )
                    }
                    input?.issue?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                    if (pages.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Pages", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text("${pages.size} pages · Hold and drag · edge to auto-scroll", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                OutlinedButton(
                                    enabled = pages.size != (input?.pageCount ?: 0) || pages.any { it.rotation != 0 || it.sourceIndex != pages.indexOf(it) },
                                    onClick = {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        pages = List(input?.pageCount ?: 0) { OrganizePage(it) }
                                        dropTargetSourceIndex = -1
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Restore, contentDescription = null)
                                    Spacer(Modifier.size(4.dp))
                                    Text("Reset")
                                }
                            }
                        }
                        items(pages, key = { "organize_${it.sourceIndex}" }) { page ->
                            val position = pages.indexOfFirst { it.sourceIndex == page.sourceIndex }
                            OrganizePageCard(
                                uri = checkNotNull(selectedUri),
                                page = page,
                                position = position,
                                total = pages.size,
                                enabled = !busy,
                                isDragged = draggingSourceIndex == page.sourceIndex,
                                isDropTarget = dropTargetSourceIndex == page.sourceIndex,
                                listState = listState,
                                pages = pages,
                                onMove = { from, to ->
                                    if (from in pages.indices && to in pages.indices && from != to) {
                                        pages = pages.toMutableList().apply { add(to, removeAt(from)) }
                                    }
                                },
                                onDragStart = { draggingSourceIndex = page.sourceIndex },
                                onDragFinish = { draggingSourceIndex = -1; dropTargetSourceIndex = -1 },
                                onDropTarget = { dropTargetSourceIndex = it },
                                onRotate = { degrees ->
                                    pages = pages.map { item ->
                                        if (item.sourceIndex == page.sourceIndex) item.copy(rotation = (item.rotation + degrees + 360) % 360) else item
                                    }
                                },
                                onRemove = {
                                    val removedPosition = pages.indexOfFirst { it.sourceIndex == page.sourceIndex }
                                    if (removedPosition >= 0 && pages.size > 1) {
                                        val removedPage = pages[removedPosition]
                                        val sourceUri = selectedUri
                                        pages = pages.toMutableList().apply { removeAt(removedPosition) }
                                        scope.launch {
                                            val action = snackbarHostState.showSnackbar(
                                                message = "Page ${removedPosition + 1} removed",
                                                actionLabel = "Undo",
                                                withDismissAction = true
                                            )
                                            if (action == SnackbarResult.ActionPerformed && selectedUri == sourceUri && pages.none { it.sourceIndex == removedPage.sourceIndex }) {
                                                val insertAt = removedPosition.coerceIn(0, pages.size)
                                                pages = pages.toMutableList().apply { add(insertAt, removedPage) }
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                    error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                }
            }
        }
    }
}

@Composable
private fun EmptyOrganizePicker(onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.padding(15.dp).size(30.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text("Select a PDF file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Reorder, rotate or remove pages before saving a new PDF.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onClick, shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Choose PDF")
            }
        }
    }
}

@Composable
private fun OrganizeSelectedPdfCard(input: OrganizePdfInput?, checking: Boolean, onChange: () -> Unit, onRemove: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(input?.name ?: if (checking) "Reading PDF details…" else "PDF document", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    checking -> "Checking pages…"
                    input?.issue != null -> "Could not read PDF"
                    input != null -> "${input.pageCount ?: 0} pages · ${input.size?.let { android.text.format.Formatter.formatShortFileSize(LocalContext.current, it) } ?: "PDF file"}"
                    else -> "Select a PDF to begin"
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = if (input?.issue != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = onChange, shape = RoundedCornerShape(8.dp)) { Text(if (input == null) "Choose" else "Change") }
            IconButton(onClick = onRemove, enabled = input != null) { Icon(Icons.Default.Close, contentDescription = "Remove PDF") }
        }
    }
}

@Composable
private fun OrganizePageCard(
    uri: String,
    page: OrganizePage,
    position: Int,
    total: Int,
    enabled: Boolean,
    isDragged: Boolean,
    isDropTarget: Boolean,
    listState: LazyListState,
    pages: List<OrganizePage>,
    onMove: (Int, Int) -> Unit,
    onDragStart: () -> Unit,
    onDragFinish: () -> Unit,
    onDropTarget: (Int) -> Unit,
    onRotate: (Int) -> Unit,
    onRemove: () -> Unit
) {
    val latestPages by rememberUpdatedState(pages)
    val latestOnMove by rememberUpdatedState(onMove)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragFinish by rememberUpdatedState(onDragFinish)
    val latestOnDropTarget by rememberUpdatedState(onDropTarget)
    val edgeThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    val dragModifier = Modifier.pointerInput(page.sourceIndex, enabled, edgeThresholdPx) {
        if (enabled) coroutineScope {
            val key = "organize_${page.sourceIndex}"
            var pointerY = 0f
            var autoScrollDirection = 0
            var autoScrollJob: Job? = null

            fun moveDraggedPageAtPointer() {
                val visible = listState.layoutInfo.visibleItemsInfo
                val target = visible.firstOrNull { item ->
                    item.key != key && pointerY >= item.offset && pointerY < item.offset + item.size
                }
                val targetSource = target?.key?.toString()?.removePrefix("organize_")?.toIntOrNull()
                latestOnDropTarget(targetSource ?: -1)
                val from = latestPages.indexOfFirst { it.sourceIndex == page.sourceIndex }
                val to = latestPages.indexOfFirst { it.sourceIndex == targetSource }
                if (from >= 0 && to >= 0 && from != to) latestOnMove(from, to)
            }

            fun scrollDirectionAtPointer(): Int {
                val layout = listState.layoutInfo
                return when {
                    pointerY < layout.viewportStartOffset + edgeThresholdPx -> -1
                    pointerY > layout.viewportEndOffset - edgeThresholdPx -> 1
                    else -> 0
                }
            }

            fun updateAutoScroll() {
                val direction = scrollDirectionAtPointer()
                if (direction == autoScrollDirection) return
                autoScrollJob?.cancel()
                autoScrollJob = null
                autoScrollDirection = direction
                if (direction != 0) {
                    autoScrollJob = launch {
                        while (isActive && autoScrollDirection == direction) {
                            val consumed = listState.scrollBy(direction * 16f)
                            if (kotlin.math.abs(consumed) < 0.1f) {
                                autoScrollDirection = 0
                                break
                            }
                            moveDraggedPageAtPointer()
                            if (scrollDirectionAtPointer() != direction) {
                                autoScrollDirection = 0
                                break
                            }
                            delay(16)
                        }
                    }
                }
            }

            detectDragGesturesAfterLongPress(
                onDragStart = {
                    pointerY = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key == key }
                        ?.let { it.offset + it.size / 2f } ?: 0f
                    latestOnDragStart()
                },
                onDragEnd = {
                    autoScrollJob?.cancel()
                    autoScrollDirection = 0
                    latestOnDragFinish()
                },
                onDragCancel = {
                    autoScrollJob?.cancel()
                    autoScrollDirection = 0
                    latestOnDragFinish()
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    pointerY += dragAmount.y
                    moveDraggedPageAtPointer()
                    updateAutoScroll()
                }
            )
            autoScrollJob?.cancel()
        }
    }
    val context = LocalContext.current
    val thumbnail by produceState(initialValue = OrganizeThumbnail(), uri, page.sourceIndex) {
        val bitmap = withContext(Dispatchers.IO) {
            try {
                PdfEngine.render(context, Uri.parse(uri), page.sourceIndex, 420)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        value = OrganizeThumbnail(bitmap, false)
    }
    DisposableEffect(thumbnail.bitmap) { onDispose { thumbnail.bitmap?.recycle() } }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        border = when {
            isDropTarget -> BorderStroke(2.dp, MaterialTheme.colorScheme.secondary)
            isDragged -> BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
            else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val previewBitmap = thumbnail.bitmap
            val previewScale = if (page.rotation % 180 != 0 && previewBitmap?.width?.let { it < (previewBitmap.height) } == true) 0.67f else 1f
            Box(modifier = Modifier.size(width = 78.dp, height = 112.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Page ${page.sourceIndex + 1} preview",
                        modifier = Modifier.fillMaxSize().padding(4.dp).graphicsLayer {
                            rotationZ = page.rotation.toFloat()
                            scaleX = previewScale
                            scaleY = previewScale
                        },
                        contentScale = ContentScale.Fit
                    )
                } else if (thumbnail.loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Page ${position + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("Original page ${page.sourceIndex + 1}${if (page.rotation == 0) "" else " · Rotated ${page.rotation}°"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = enabled, onClick = { onRotate(-90) }) { Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = "Rotate left") }
                    IconButton(enabled = enabled, onClick = { onRotate(90) }) { Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate right") }
                    IconButton(enabled = enabled && total > 1, onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "Remove page") }
                }
            }
            Box(modifier = dragModifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.DragHandle, contentDescription = "Hold and drag to reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OrganizeProcessingState(modifier: Modifier, pageCount: Int, progress: Float) {
    val animated by androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0f, 1f), animationSpec = androidx.compose.animation.core.tween(350), label = "organizeProgress")
    val percent = (animated * 100).roundToInt()
    Box(modifier.padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxSize(), strokeWidth = 6.dp, color = MaterialTheme.colorScheme.secondary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
                Text("$percent%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text("Organizing $pageCount ${if (pageCount == 1) "page" else "pages"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OrganizeResultContent(
    modifier: Modifier,
    result: OrganizePdfResult,
    error: String?,
    onOpen: () -> Unit,
    onViewInFiles: () -> Unit,
    onOrganizeAnother: () -> Unit
) {
    LazyColumn(modifier = modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(14.dp).size(34.dp))
                    }
                    Text("PDF organized successfully", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(result.output.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${result.pageCount} pages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Saved on your device", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(result.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (result.savedDocumentId != null) Text("Also added to Files and Home Recent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        if (result.savedDocumentId != null) item {
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Open organized PDF")
            }
            OutlinedButton(onClick = onViewInFiles, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("View in Files")
            }
        }
        item { OutlinedButton(onClick = onOrganizeAnother, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Text("Organize another PDF") } }
        if (error != null) item { Text(error, color = MaterialTheme.colorScheme.error) }
    }
}

private fun readOrganizePdfInput(context: Context, value: String): OrganizePdfInput {
    val uri = Uri.parse(value)
    val metadata = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) to if (cursor.isNull(1)) null else cursor.getLong(1).takeIf { it >= 0L } else null
        }
    }.getOrNull()
    val name = metadata?.first?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "PDF document"
    val size = metadata?.second
    val details = runCatching { PdfEngine.read(context, uri) { pdf -> Triple(pdf.numberOfPages, pdf.isEncrypted, pdf.numberOfPages > 0) } }
    val issue = when {
        details.isFailure -> "This PDF could not be opened. It may be damaged or password protected."
        details.getOrNull()?.third == false -> "This PDF has no pages."
        details.getOrNull()?.second == true -> "This PDF is password protected. Unlock it before organizing."
        else -> null
    }
    return OrganizePdfInput(value, name, size, details.getOrNull()?.first, issue)
}
