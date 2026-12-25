package com.aroet.aroscan.feature.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.aroet.aroscan.core.storage.DocumentSharing
import com.aroet.aroscan.core.storage.DocumentStore
import com.aroet.aroscan.core.pdf.PdfEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow

private data class MergePdfEntry(
    val uri: String,
    val name: String,
    val size: Long?,
    val pageCount: Int?,
    val loading: Boolean = false,
    val issue: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MergePdfDialog(
    initialInputs: List<Uri>,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit = {},
    onViewInFiles: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val progressFlow = remember { MutableStateFlow(0f) }
    val progress by progressFlow.collectAsState()
    val hapticFeedback = LocalHapticFeedback.current
    var dropTargetUri by remember { mutableStateOf<String?>(null) }
    var entryMetadata by remember { mutableStateOf<Map<String, MergePdfEntry>>(emptyMap()) }
    var inputs by rememberSaveable { mutableStateOf(initialInputs.map { it.toString() }) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ToolOutput?>(null) }
    val pageColor = MaterialTheme.colorScheme.background
    val useDarkSystemIcons = pageColor.luminance() > 0.5f
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setTransparentSystemBarColors()
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = useDarkSystemIcons
            isAppearanceLightNavigationBars = useDarkSystemIcons
        }
    }

    val entries = remember(inputs, entryMetadata) {
        inputs.map { uri ->
            entryMetadata[uri] ?: MergePdfEntry(
                uri = uri,
                name = Uri.parse(uri).lastPathSegment?.substringAfterLast('/') ?: "Loading PDF…",
                size = null,
                pageCount = null,
                loading = true
            )
        }
    }
    androidx.compose.runtime.LaunchedEffect(inputs) {
        val missing = inputs.filterNot(entryMetadata::containsKey)
        if (missing.isNotEmpty()) {
            val loaded = withContext(Dispatchers.IO) {
                missing.associateWith { readEntry(context, it) }
            }
            entryMetadata = entryMetadata + loaded
        }
    }
    androidx.compose.runtime.LaunchedEffect(result?.documentId) {
        if (result?.documentId != null) onLibraryUpdated()
    }
    val checkingFiles = entries.any { it.loading }
    val hasFileIssues = entries.any { it.issue != null }
    val canMerge = inputs.size >= 2 && entries.size == inputs.size && !checkingFiles && !hasFileIssues
    val totalPageCount = entries.sumOf { it.pageCount ?: 0 }
    val pageSummary = when {
        checkingFiles -> "${entries.size} PDFs · Checking pages…"
        hasFileIssues -> "${entries.size} PDFs · Resolve file issues"
        else -> "${entries.size} PDFs · $totalPageCount ${if (totalPageCount == 1) "page" else "pages"}"
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { selected ->
        selected.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        if (selected.isNotEmpty()) {
            inputs = (inputs + selected.map(Uri::toString)).distinct()
            error = null
            result = null
        }
    }

    fun startMerge() {
        if (busy || inputs.size < 2) return
        busy = true
        error = null
        progressFlow.value = 0f
        scope.launch {
            try {
                result = ToolRunner.run(
                    context = context,
                    id = "pdf_merge",
                    uris = inputs.map { Uri.parse(it) },
                    options = ToolOptions(),
                    onProgress = { fraction -> progressFlow.value = fraction.coerceIn(0f, 1f) },
                    progressPageCounts = entries.map { checkNotNull(it.pageCount) }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The PDFs could not be merged."
            } finally {
                busy = false
            }
        }
    }

    val legacyStoragePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startMerge() else error = "Storage permission is needed to save the merged PDF on this Android version."
    }
    BackHandler(busy) {}
    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !busy,
            dismissOnClickOutside = !busy
        )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = pageColor,
            topBar = {
                TopAppBar(
                    title = { Text("Merge PDF") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor),
                    navigationIcon = {
                        IconButton(enabled = !busy, onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            },
            bottomBar = {
                if (result == null && !busy) {
                    Column(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                        Button(
                            enabled = !busy && canMerge,
                            onClick = {
                                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                                    context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    legacyStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                } else {
                                    startMerge()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (canMerge) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (canMerge) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                disabledContainerColor = if (canMerge) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = if (canMerge) MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            contentPadding = PaddingValues(vertical = 15.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null)
                            Spacer(Modifier.size(10.dp))
                            Text(
                                when {
                                    inputs.size < 2 -> "Select at least 2 PDFs"
                                    checkingFiles -> "Checking PDFs…"
                                    hasFileIssues -> "Fix PDFs to continue"
                                    else -> "Merge PDFs"
                                }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            if (busy) {
                MergeProcessingState(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    pdfCount = entries.size,
                    pageCount = totalPageCount,
                    progress = progress
                )
            } else if (result == null && entries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyPdfPicker(onClick = { picker.launch(arrayOf("application/pdf")) })
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (result != null) {
                        item {
                            MergeSuccessCard(
                                context = context,
                                output = result!!,
                                actionError = error,
                                onOpen = {
                                    val documentId = result?.documentId
                                    if (documentId != null) {
                                        onDismiss()
                                        onOpenDocument(documentId)
                                    } else {
                                        error = "The merged PDF was not added to your library."
                                    }
                                },
                                onViewInFiles = {
                                    onDismiss()
                                    onViewInFiles()
                                },
                                onShare = {
                                    val documentId = result?.documentId
                                    val document = documentId?.let { DocumentStore(context).find(it) }
                                    if (document == null) {
                                        error = "The merged PDF could not be found in your library."
                                    } else {
                                        runCatching { DocumentSharing.share(context, listOf(document)) }
                                            .onFailure { error = it.localizedMessage ?: "Could not share the merged PDF." }
                                    }
                                },
                                onMergeAnother = {
                                    inputs = emptyList()
                                    result = null
                                    error = null
                                }
                            )
                        }
                    } else {
                        item(key = "selected_pdf_count") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(pageSummary, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                                Text("Hold and drag to reorder", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        entries.forEachIndexed { index, entry ->
                            item(key = entry.uri) {
                                MergePdfFileCard(
                                    entry = entry,
                                    index = index,
                                    enabled = !busy,
                                    listState = listState,
                                    entries = entries,
                                    isDropTarget = dropTargetUri == entry.uri,
                                    onDragStart = { dropTargetUri = entry.uri },
                                    onDropTargetChange = { targetUri ->
                                        if (targetUri == null) {
                                            dropTargetUri = null
                                        } else if (targetUri != dropTargetUri) {
                                            dropTargetUri = targetUri
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    },
                                    onDragFinish = { dropTargetUri = null },
                                    onMove = { from, to ->
                                        inputs = inputs.toMutableList().apply { add(to, removeAt(from)) }
                                    },
                                    onRemove = {
                                        dropTargetUri = null
                                        inputs = inputs.filterIndexed { entryIndex, _ -> entryIndex != index }
                                    }
                                )
                            }
                        }
                        item {
                            OutlinedButton(
                                enabled = !busy,
                                onClick = { picker.launch(arrayOf("application/pdf")) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 14.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text("Add more PDFs")
                            }
                        }

                        error?.let { message ->
                            item { Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MergeProcessingState(
    modifier: Modifier,
    pdfCount: Int,
    pageCount: Int,
    progress: Float
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 350),
        label = "mergeProgress"
    )
    val percent = (animatedProgress * 100).roundToInt()
    val stage = when {
        progress < 0.70f -> "Combining PDF pages"
        progress < 0.76f -> "Finalizing merged PDF"
        progress < 0.90f -> "Saving to Downloads"
        progress < 1f -> "Adding to your library"
        else -> "Complete"
    }

    Box(modifier.padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(modifier = Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxSize(),
                    strokeWidth = 6.dp,
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Text("$percent%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Merging your PDFs", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "$pdfCount PDFs · $pageCount ${if (pageCount == 1) "page" else "pages"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stage, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("$percent%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.secondary)
                }
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth().height(5.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "Your merged PDF will appear in Files and Home Recent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyPdfPicker(onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(
                    Icons.Default.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.padding(15.dp).size(30.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text("Select PDF files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Browse your phone storage and choose the PDFs you want to combine.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onClick, shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Choose PDF files")
            }
        }
    }
}

@Composable
private fun MergePdfFileCard(
    entry: MergePdfEntry,
    index: Int,
    enabled: Boolean,
    listState: LazyListState,
    entries: List<MergePdfEntry>,
    isDropTarget: Boolean,
    onDragStart: () -> Unit,
    onDropTargetChange: (String?) -> Unit,
    onDragFinish: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: () -> Unit
) {
    val latestEntries = rememberUpdatedState(entries)
    val latestOnMove = rememberUpdatedState(onMove)
    val context = LocalContext.current
    val sizeLabel = entry.size?.let { android.text.format.Formatter.formatShortFileSize(context, it) }
    val pageLabel = when {
        entry.loading -> "Reading PDF details…"
        entry.pageCount != null -> "${entry.pageCount} ${if (entry.pageCount == 1) "page" else "pages"}"
        else -> "Page count unavailable"
    }
    val detailLabel = listOfNotNull(pageLabel, sizeLabel).joinToString(" · ")

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        border = if (isDropTarget) BorderStroke(1.dp, MaterialTheme.colorScheme.secondary) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isDropTarget) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    (index + 1).toString(),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(detailLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                entry.issue?.let { issue ->
                    Text(issue, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .pointerInput(entry.uri, enabled) {
                        if (enabled) {
                            var dragDistance = 0f
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    dragDistance = 0f
                                    onDragStart()
                                },
                                onDragEnd = {
                                    dragDistance = 0f
                                    onDragFinish()
                                },
                                onDragCancel = {
                                    dragDistance = 0f
                                    onDragFinish()
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragDistance += dragAmount.y
                                    val visibleItems = listState.layoutInfo.visibleItemsInfo
                                    val draggedItem = visibleItems.firstOrNull { it.key == entry.uri }
                                    if (draggedItem != null) {
                                        val currentEntries = latestEntries.value
                                        val draggedCenter = draggedItem.offset + draggedItem.size / 2f + dragDistance
                                        val targetItem = visibleItems.firstOrNull { visible ->
                                            currentEntries.any { it.uri == visible.key } &&
                                                draggedCenter >= visible.offset && draggedCenter <= visible.offset + visible.size
                                        }
                                        onDropTargetChange(targetItem?.key as? String)
                                        val from = currentEntries.indexOfFirst { it.uri == entry.uri }
                                        val to = currentEntries.indexOfFirst { it.uri == targetItem?.key }
                                        if (from >= 0 && to >= 0 && from != to) {
                                            latestOnMove.value(from, to)
                                            dragDistance = 0f
                                        }
                                    } else {
                                        onDropTargetChange(null)
                                    }
                                }
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.DragHandle,
                    contentDescription = "Hold and drag to reorder",
                    tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(enabled = enabled, onClick = onRemove) {
                Icon(Icons.Default.Close, contentDescription = "Remove PDF")
            }
        }
    }
}

@Composable
private fun MergeSuccessCard(
    context: Context,
    output: ToolOutput,
    actionError: String?,
    onOpen: () -> Unit,
    onViewInFiles: () -> Unit,
    onShare: () -> Unit,
    onMergeAnother: () -> Unit
) {
    val file = output.file
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(14.dp).size(34.dp)
                    )
                }
                Text("PDFs merged successfully", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(output.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                file?.let {
                    Text(
                        android.text.format.Formatter.formatShortFileSize(context, it.length()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Saved on your device", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                output.message.removePrefix("Saved to "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text("Also added to Files and Home Recent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("Open merged PDF")
        }
        OutlinedButton(onClick = onViewInFiles, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
            Icon(Icons.Default.FolderOpen, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("View in Files")
        }
        OutlinedButton(onClick = onShare, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
            Icon(Icons.Default.Share, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("Share PDF")
        }
        OutlinedButton(onClick = onMergeAnother, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
            Text("Merge more PDFs")
        }
        actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

private fun readEntry(context: Context, value: String): MergePdfEntry {
    val uri = Uri.parse(value)
    val info = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(0) to if (cursor.isNull(1)) null else cursor.getLong(1).takeIf { it >= 0L }
            } else null
        }
    }.getOrNull()
    val name = info?.first?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "PDF document"
    val pdfRead = runCatching {
        PdfEngine.read(context, uri) { pdf ->
            require(pdf.numberOfPages > 0) { "This PDF has no pages." }
            pdf.numberOfPages to pdf.isEncrypted
        }
    }
    val pageCount = pdfRead.getOrNull()?.first
    val isEncrypted = pdfRead.getOrNull()?.second == true
    val failure = pdfRead.exceptionOrNull()
    val issue = when {
        isEncrypted -> "Password-protected PDF"
        failure?.isPasswordFailure() == true -> "Password required to read this PDF"
        failure != null -> "This PDF could not be read"
        else -> null
    }
    return MergePdfEntry(value, name, info?.second, pageCount, issue = issue)
}

private fun Throwable.isPasswordFailure(): Boolean {
    val seen = HashSet<Throwable>()
    var current: Throwable? = this
    while (current != null && seen.add(current)) {
        if (current.javaClass.simpleName.contains("InvalidPassword", ignoreCase = true) ||
            current.message?.contains("password", ignoreCase = true) == true
        ) return true
        current = current.cause
    }
    return false
}
