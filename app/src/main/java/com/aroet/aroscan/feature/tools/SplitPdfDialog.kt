package com.aroet.aroscan.feature.tools

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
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
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.io.File

private data class PageThumbnailPreview(val bitmap: Bitmap? = null, val loading: Boolean = true)

private data class SplitPdfInput(
    val uri: String,
    val name: String,
    val size: Long?,
    val pageCount: Int?,
    val isEncrypted: Boolean,
    val issue: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SplitPdfDialog(
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit,
    onViewInFiles: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progressFlow = remember { MutableStateFlow(0f) }
    val progress by progressFlow.collectAsState()
    var selectedUri by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedInput by remember { mutableStateOf<SplitPdfInput?>(null) }
    var checking by remember { mutableStateOf(false) }
    var splitMode by rememberSaveable { mutableStateOf("pages") }
    var pageRanges by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ToolOutput?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save split files on Android 9 and earlier." }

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
        selectedInput = null
        if (selectedUri != null) {
            checking = true
            selectedInput = withContext(Dispatchers.IO) { readSplitPdfInput(context, selectedUri!!) }
            checking = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            selectedUri = uri.toString()
            pageRanges = ""
            result = null
            error = null
        }
    }

    val input = selectedInput
    val rangeSelection = remember(input?.pageCount, pageRanges) {
        if (pageRanges.isBlank() || input?.pageCount == null) null
        else runCatching { ToolRunner.pageIndices(pageRanges, input.pageCount) }.getOrNull()
    }
    val canSplit = when {
        busy || checking || input == null || input.issue != null || input.isEncrypted -> false
        splitMode == "pages" -> (input.pageCount ?: 0) >= 2
        else -> pageRanges.isNotBlank() && !rangeSelection.isNullOrEmpty()
    }

    fun startSplit() {
        if (!canSplit) return
        val currentInput = checkNotNull(input)
        busy = true
        error = null
        progressFlow.value = 0f
        scope.launch {
            try {
                val splitEveryPage = splitMode == "pages"
                val baseName = currentInput.name.substringBeforeLast('.', currentInput.name).ifBlank { "PDF" }
                val output = ToolRunner.run(
                    context = context,
                    id = if (splitEveryPage) "split_all" else "pdf_split",
                    uris = listOf(Uri.parse(currentInput.uri)),
                    options = ToolOptions(
                        pages = if (splitEveryPage) "" else pageRanges,
                        text = baseName
                    ),
                    onProgress = { fraction ->
                        val progressRange = if (splitEveryPage) 0.74f else 0.58f
                        progressFlow.value = fraction.coerceIn(0f, 1f) * progressRange
                    }
                )
                val namedOutput = if (splitEveryPage) output else output.copy(name = "$baseName - Extracted pages.pdf")
                val outputFile = namedOutput.file ?: error("The split output could not be created.")
                val deviceProgressStart = if (splitEveryPage) 0.74f else 0.58f
                val deviceProgressRange = if (splitEveryPage) 0.25f else 0.17f
                val location = withContext(Dispatchers.IO) {
                    ToolRunner.savePdfToolOutputToDevice(
                        context = context,
                        source = outputFile,
                        fileName = namedOutput.name,
                        mimeType = namedOutput.mime,
                        toolFolder = "Split",
                        onProgress = { fraction ->
                            progressFlow.value = deviceProgressStart + fraction.coerceIn(0f, 1f) * deviceProgressRange
                        }
                    )
                }
                if (!splitEveryPage) {
                    try {
                        val pageCount = rangeSelection?.size ?: error("Select pages to extract.")
                        val savedDocument = withContext(Dispatchers.IO) {
                            DocumentStore(context).importPdfFile(
                                source = outputFile,
                                title = "$baseName - Extracted pages",
                                pageCount = pageCount,
                                category = "PDF",
                                onProgress = { fraction ->
                                    progressFlow.value = 0.75f + fraction.coerceIn(0f, 1f) * 0.24f
                                }
                            )
                        }
                        result = namedOutput.copy(documentId = savedDocument.id, message = "Saved to $location")
                        onLibraryUpdated()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (saveFailure: Exception) {
                        result = namedOutput.copy(message = "Saved to $location")
                        error = "Saved on your device, but could not be added to Files."
                    }
                } else {
                    result = namedOutput.copy(message = "Saved to $location")
                }
                progressFlow.value = 1f
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The PDF could not be split."
            } finally {
                busy = false
            }
        }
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
                    title = { Text("Split PDF") },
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
                    Button(
                        enabled = canSplit,
                        onClick = { withLegacyStorageAccess { startSplit() } },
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
                        Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null)
                        Spacer(Modifier.size(10.dp))
                        Text(if (splitMode == "pages") "Create separate PDFs" else "Extract selected pages")
                    }
                }
            }
        ) { padding ->
            when {
                busy -> SplitProcessingState(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    pageCount = input?.pageCount ?: 0,
                    progress = progress,
                    splitEveryPage = splitMode == "pages"
                )
                result != null -> SplitResultContent(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    context = context,
                    output = result!!,
                    error = error,
                    onOpenSplitPdf = {
                        result?.documentId?.let { documentId ->
                            onDismiss()
                            onOpenDocument(documentId)
                        }
                    },
                    onViewInFiles = {
                        onDismiss()
                        onViewInFiles()
                    },
                    onSplitAnother = {
                        result = null
                        selectedUri = null
                        selectedInput = null
                        pageRanges = ""
                        error = null
                    }
                )
                selectedUri == null -> Box(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptySplitPicker(onClick = { picker.launch(arrayOf("application/pdf")) })
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Text("Your PDF", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.size(8.dp))
                        SelectedSplitPdfCard(
                            input = input,
                            checking = checking,
                            onChange = { picker.launch(arrayOf("application/pdf")) },
                            onRemove = { selectedUri = null; selectedInput = null; pageRanges = "" }
                        )
                    }
                    val inputIssue = input?.issue ?: if (input?.isEncrypted == true) {
                        "This PDF is password protected. Unlock it before splitting."
                    } else {
                        null
                    }
                    if (inputIssue != null) {
                        item { Text(inputIssue, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    }
                    item {
                        Text("Choose how to split it", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    item {
                        SplitModeCard(
                            selected = splitMode == "pages",
                            title = "Separate every page",
                            description = "Create one PDF per page, bundled in a ZIP file.",
                            icon = Icons.Default.ContentCut,
                            onClick = { splitMode = "pages" }
                        )
                    }
                    item {
                        SplitModeCard(
                            selected = splitMode == "extract",
                            title = "Extract selected pages",
                            description = "Choose pages to combine into one new PDF.",
                            icon = Icons.AutoMirrored.Filled.CallSplit,
                            onClick = { splitMode = "extract" }
                        )
                    }
                    if (splitMode == "extract") {
                        item {
                            OutlinedTextField(
                                value = pageRanges,
                                onValueChange = { pageRanges = it.take(120); error = null },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy,
                                singleLine = true,
                                label = { Text("Pages to extract") },
                                placeholder = { Text("1-3, 5, 8-10") },
                                supportingText = {
                                    Text(
                                        when {
                                            pageRanges.isBlank() -> "Select pages below or enter page numbers and ranges."
                                            rangeSelection == null -> "Check the page numbers. Use ranges such as 1-3, 5."
                                            else -> "${rangeSelection.size} pages selected"
                                        }
                                    )
                                }
                            )
                        }
                        val pageCount = input?.pageCount ?: 0
                        if (pageCount > 0) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Select pages",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text("${rangeSelection?.size ?: 0} selected", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = { pageRanges = formatPageRanges((0 until pageCount).toSet()) }, enabled = !busy) {
                                        Text("Select all")
                                    }
                                    TextButton(onClick = { pageRanges = "" }, enabled = !busy && pageRanges.isNotBlank()) {
                                        Text("Clear")
                                    }
                                }
                            }
                            items((pageCount + 2) / 3, key = { "page_row_$it" }) { rowIndex ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    repeat(3) { columnIndex ->
                                        val pageIndex = rowIndex * 3 + columnIndex
                                        if (pageIndex < pageCount) {
                                            SplitPageThumbnail(
                                                modifier = Modifier.weight(1f),
                                                uri = checkNotNull(selectedUri),
                                                pageIndex = pageIndex,
                                                selected = pageIndex in rangeSelection.orEmpty(),
                                                enabled = !busy,
                                                onClick = {
                                                    val selectedPages = rangeSelection.orEmpty().toMutableSet()
                                                    if (!selectedPages.add(pageIndex)) selectedPages.remove(pageIndex)
                                                    pageRanges = formatPageRanges(selectedPages)
                                                    error = null
                                                }
                                            )
                                        } else {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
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
private fun SplitPageThumbnail(
    modifier: Modifier,
    uri: String,
    pageIndex: Int,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val preview by produceState(initialValue = PageThumbnailPreview(), uri, pageIndex) {
        val bitmap = withContext(Dispatchers.IO) {
            try {
                PdfEngine.render(context, Uri.parse(uri), pageIndex, 360)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        value = PageThumbnailPreview(bitmap = bitmap, loading = false)
    }
    DisposableEffect(preview.bitmap) {
        onDispose { preview.bitmap?.recycle() }
    }
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.secondary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val previewBitmap = preview.bitmap
            Box(
                modifier = Modifier.fillMaxWidth().height(132.dp).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = "Page ${pageIndex + 1} preview",
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                        contentScale = ContentScale.Fit
                    )
                } else if (preview.loading) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (selected) {
                    Surface(
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondary
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier.padding(3.dp).size(18.dp)
                        )
                    }
                }
            }
            Text(
                "Page ${pageIndex + 1}",
                modifier = Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatPageRanges(indices: Set<Int>): String {
    if (indices.isEmpty()) return ""
    val pages = indices.asSequence().filter { it >= 0 }.map { it + 1 }.distinct().sorted().toList()
    if (pages.isEmpty()) return ""
    val ranges = mutableListOf<String>()
    var start = pages.first()
    var end = start
    for (page in pages.drop(1)) {
        if (page == end + 1) {
            end = page
        } else {
            ranges += if (start == end) "$start" else "$start-$end"
            start = page
            end = page
        }
    }
    ranges += if (start == end) "$start" else "$start-$end"
    return ranges.joinToString(", ")
}

@Composable
private fun EmptySplitPicker(onClick: () -> Unit) {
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
            Text("Select a PDF file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Split every page into separate PDFs or extract a page range.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onClick, shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Choose PDF")
            }
        }
    }
}

@Composable
private fun SelectedSplitPdfCard(
    input: SplitPdfInput?,
    checking: Boolean,
    onChange: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(
                    Icons.Default.PictureAsPdf,
                    contentDescription = null,
                    modifier = Modifier.padding(10.dp).size(24.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    input?.name ?: "Reading PDF details…",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val detail = when {
                    checking -> "Checking pages…"
                    input?.issue != null -> input.issue
                    input?.isEncrypted == true -> "Password protected"
                    input != null -> "${input.pageCount ?: 0} pages · ${input.size?.let { android.text.format.Formatter.formatShortFileSize(LocalContext.current, it) } ?: "PDF file"}"
                    else -> "PDF file"
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = if (input?.issue != null || input?.isEncrypted == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = onChange, shape = RoundedCornerShape(8.dp)) { Text("Change") }
            IconButton(onClick = onRemove) { Text("×", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun SplitModeCard(
    selected: Boolean,
    title: String,
    description: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.secondary) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selected) Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.secondary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SplitProcessingState(
    modifier: Modifier,
    pageCount: Int,
    progress: Float,
    splitEveryPage: Boolean
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(350),
        label = "splitProgress"
    )
    val percent = (animatedProgress * 100).roundToInt()
    Box(modifier.padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(modifier = Modifier.size(104.dp), contentAlignment = Alignment.Center) {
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
                Text(if (splitEveryPage) "Splitting every page" else "Extracting selected pages", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Working with $pageCount ${if (pageCount == 1) "page" else "pages"}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                color = MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun SplitResultContent(
    modifier: Modifier,
    context: Context,
    output: ToolOutput,
    error: String?,
    onOpenSplitPdf: () -> Unit,
    onViewInFiles: () -> Unit,
    onSplitAnother: () -> Unit
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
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
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(14.dp).size(34.dp))
                    }
                    Text("PDF split successfully", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(output.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    output.file?.let { Text(android.text.format.Formatter.formatShortFileSize(context, it.length()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
                                Text(output.message.removePrefix("Saved to "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (output.documentId != null) {
                                    Text("Also added to Files and Home Recent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Text(
                        if (output.mime == "application/zip") "Each page is a separate PDF inside this ZIP file." else "Your selected pages are together in one PDF.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (output.documentId != null) item {
            Button(onClick = onOpenSplitPdf, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Open split PDF")
            }
        }
        if (output.documentId != null) item {
            OutlinedButton(onClick = onViewInFiles, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("View in Files")
            }
        }
        item {
            OutlinedButton(onClick = onSplitAnother, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                Text("Split another PDF")
            }
        }
        if (error != null) item { Text(error, color = MaterialTheme.colorScheme.error) }
    }
}

private fun readSplitPdfInput(context: Context, value: String): SplitPdfInput {
    val uri = Uri.parse(value)
    val metadata = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) to if (cursor.isNull(1)) null else cursor.getLong(1).takeIf { it >= 0L } else null
        }
    }.getOrNull()
    val name = metadata?.first?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "PDF document"
    val result = runCatching {
        PdfEngine.read(context, uri) { pdf -> Triple(pdf.numberOfPages, pdf.isEncrypted, pdf.numberOfPages > 0) }
    }
    val details = result.getOrNull()
    val issue = when {
        result.isFailure -> "This PDF could not be opened. It may be damaged or password protected."
        details?.third == false -> "This PDF has no pages."
        else -> null
    }
    return SplitPdfInput(value, name, metadata?.second, details?.first, details?.second == true, issue)
}
