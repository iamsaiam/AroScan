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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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

private data class CompressPdfInput(
    val uri: String,
    val name: String,
    val size: Long?,
    val pageCount: Int?,
    val issue: String? = null
)

private data class CompressPdfResult(
    val originalUri: String,
    val output: ToolOutput,
    val originalSize: Long?,
    val location: String,
    val savedDocumentId: String? = null
)

private data class CompressPreviewPair(
    val original: Bitmap? = null,
    val compressed: Bitmap? = null,
    val loading: Boolean = true
)

private data class CompressionPreset(
    val quality: Int,
    val title: String,
    val description: String,
    val badge: String? = null
)

private val compressionPresets = listOf(
    CompressionPreset(40, "Smaller file", "For sharing and uploads when size matters."),
    CompressionPreset(65, "Balanced", "A good balance for everyday documents.", badge = "Recommended"),
    CompressionPreset(85, "Higher quality", "Keeps more photo detail for viewing or printing.")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompressPdfDialog(
    initialUri: Uri? = null,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit,
    onViewInFiles: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progressFlow = remember { MutableStateFlow(0f) }
    val progress by progressFlow.collectAsState()
    var selectedUri by rememberSaveable { mutableStateOf(initialUri?.toString()) }
    var selectedInput by remember { mutableStateOf<CompressPdfInput?>(null) }
    var checking by remember { mutableStateOf(false) }
    var quality by rememberSaveable { mutableIntStateOf(65) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CompressPdfResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save PDFs on Android 9 and earlier." }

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
            selectedInput = withContext(Dispatchers.IO) { readCompressPdfInput(context, selectedUri!!) }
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
            result = null
            error = null
        }
    }

    val input = selectedInput
    val canCompress = !busy && !checking && input != null && input.issue == null

    fun startCompression() {
        if (!canCompress) return
        val currentInput = checkNotNull(input)
        val selectedQuality = quality
        busy = true
        error = null
        progressFlow.value = 0f
        scope.launch {
            try {
                val output = ToolRunner.run(
                    context = context,
                    id = "pdf_compress",
                    uris = listOf(Uri.parse(currentInput.uri)),
                    options = ToolOptions(quality = selectedQuality),
                    onProgress = { fraction -> progressFlow.value = fraction.coerceIn(0f, 1f) * 0.78f }
                )
                val baseName = currentInput.name.substringBeforeLast('.', currentInput.name).ifBlank { "PDF" }
                val namedOutput = output.copy(name = "$baseName - Compressed.pdf")
                val outputFile = namedOutput.file ?: error("The compressed PDF could not be created.")
                val originalSize = currentInput.size
                val location = withContext(Dispatchers.IO) {
                    ToolRunner.savePdfToolOutputToDevice(
                        context = context,
                        source = outputFile,
                        fileName = namedOutput.name,
                        mimeType = namedOutput.mime,
                        toolFolder = "Compressed",
                        onProgress = { fraction -> progressFlow.value = 0.78f + fraction.coerceIn(0f, 1f) * 0.12f }
                    )
                }
                val pageCount = currentInput.pageCount ?: error("The PDF page count could not be read.")
                try {
                    val document = withContext(Dispatchers.IO) {
                        DocumentStore(context).importPdfFile(
                            source = outputFile,
                            title = "$baseName - Compressed",
                            pageCount = pageCount,
                            category = "Compressed PDFs",
                            onProgress = { fraction -> progressFlow.value = 0.90f + fraction.coerceIn(0f, 1f) * 0.09f }
                        )
                    }
                    result = CompressPdfResult(
                        originalUri = currentInput.uri,
                        output = namedOutput.copy(documentId = document.id, message = "Saved to $location"),
                        originalSize = originalSize,
                        location = location,
                        savedDocumentId = document.id
                    )
                    onLibraryUpdated()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    result = CompressPdfResult(
                        originalUri = currentInput.uri,
                        output = namedOutput.copy(message = "Saved to $location"),
                        originalSize = originalSize,
                        location = location
                    )
                    error = "Saved on your device, but could not be added to Files."
                }
                progressFlow.value = 1f
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The PDF could not be compressed."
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
                    title = { Text("Compress PDF") },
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
                        enabled = canCompress,
                        onClick = { withLegacyStorageAccess { startCompression() } },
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
                        Icon(Icons.Default.Compress, contentDescription = null)
                        Spacer(Modifier.size(10.dp))
                        Text("Compress PDF")
                    }
                }
            }
        ) { padding ->
            when {
                busy -> CompressProcessingState(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    pageCount = input?.pageCount ?: 0,
                    progress = progress
                )
                result != null -> CompressResultContent(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    result = result!!,
                    error = error,
                    onOpen = {
                        result?.savedDocumentId?.let { id ->
                            onDismiss()
                            onOpenDocument(id)
                        }
                    },
                    onViewInFiles = {
                        onDismiss()
                        onViewInFiles()
                    },
                    onCompressAnother = {
                        result = null
                        selectedUri = null
                        selectedInput = null
                        error = null
                    }
                )
                selectedUri == null -> Box(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyCompressPicker(onClick = { picker.launch(arrayOf("application/pdf")) })
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Text("Your PDF", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.size(8.dp))
                        SelectedCompressPdfCard(
                            input = input,
                            checking = checking,
                            onChange = { picker.launch(arrayOf("application/pdf")) },
                            onRemove = { selectedUri = null; selectedInput = null }
                        )
                    }
                    input?.issue?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                    item {
                        Text("Choose compression level", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    compressionPresets.forEach { preset ->
                        item {
                            CompressionPresetCard(
                                preset = preset,
                                selected = quality == preset.quality,
                                onClick = { quality = preset.quality }
                            )
                        }
                    }
                    item {
                        Text(
                            "Text and vector content stay clear. Compression mainly reduces embedded photos; an already optimized PDF may not get smaller.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                }
            }
        }
    }
}

@Composable
private fun EmptyCompressPicker(onClick: () -> Unit) {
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
                Icon(Icons.Default.Compress, contentDescription = null, modifier = Modifier.padding(15.dp).size(30.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text("Select a PDF file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Reduce file size while preserving readable text and vector graphics.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onClick, shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Choose PDF")
            }
        }
    }
}

@Composable
private fun SelectedCompressPdfCard(
    input: CompressPdfInput?,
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
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(input?.name ?: "Reading PDF details…", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    checking -> "Checking pages…"
                    input?.issue != null -> "Could not read PDF"
                    input != null -> "${input.pageCount ?: 0} pages · ${input.size?.let { android.text.format.Formatter.formatShortFileSize(LocalContext.current, it) } ?: "PDF file"}"
                    else -> "PDF file"
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = if (input?.issue != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = onChange, shape = RoundedCornerShape(8.dp)) { Text("Change") }
            IconButton(onClick = onRemove) { Text("×", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun CompressionPresetCard(
    preset: CompressionPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.secondary) else null,
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Default.Compress, contentDescription = null, tint = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(preset.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    preset.badge?.let { badge ->
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(
                                badge,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
                Text(preset.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selected) Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.secondary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompressProcessingState(modifier: Modifier, pageCount: Int, progress: Float) {
    val animatedProgress by animateFloatAsState(progress.coerceIn(0f, 1f), animationSpec = tween(350), label = "compressProgress")
    val percent = (animatedProgress * 100).roundToInt()
    Box(modifier.padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { animatedProgress }, modifier = Modifier.fillMaxSize(), strokeWidth = 6.dp,
                    color = MaterialTheme.colorScheme.secondary, trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Text("$percent%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Compressing PDF", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Optimizing $pageCount ${if (pageCount == 1) "page" else "pages"} while preserving text.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = { animatedProgress }, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                color = MaterialTheme.colorScheme.secondary, trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun CompressResultContent(
    modifier: Modifier,
    result: CompressPdfResult,
    error: String?,
    onOpen: () -> Unit,
    onViewInFiles: () -> Unit,
    onCompressAnother: () -> Unit
) {
    val context = LocalContext.current
    val compressedSize = result.output.file?.length() ?: 0L
    val originalSize = result.originalSize
    val bytesSaved = originalSize?.let { (it - compressedSize).coerceAtLeast(0L) } ?: 0L
    val percentSaved = if (originalSize != null && originalSize > 0L) (bytesSaved * 100f / originalSize).roundToInt() else 0
    LazyColumn(modifier = modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(14.dp).size(34.dp))
                    }
                    Text("PDF compressed successfully", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(result.output.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        when {
                            originalSize == null -> "Size comparison unavailable"
                            bytesSaved > 0L -> "$percentSaved% smaller · ${android.text.format.Formatter.formatShortFileSize(context, bytesSaved)} saved"
                            else -> "Already optimized · no size reduction"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SizeSummaryCard("Original", originalSize, Modifier.weight(1f))
                        SizeSummaryCard("Compressed", compressedSize, Modifier.weight(1f))
                    }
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
        item {
            CompressBeforeAfterPreview(
                originalUri = result.originalUri,
                compressedFile = result.output.file
            )
        }
        if (result.savedDocumentId != null) item {
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Open compressed PDF")
            }
            OutlinedButton(onClick = onViewInFiles, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("View in Files")
            }
        }
        item { OutlinedButton(onClick = onCompressAnother, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Text("Compress another PDF") } }
        if (error != null) item { Text(error, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun CompressBeforeAfterPreview(originalUri: String, compressedFile: File?) {
    val context = LocalContext.current
    val preview by produceState(initialValue = CompressPreviewPair(), originalUri, compressedFile?.path) {
        val images = withContext(Dispatchers.IO) {
            suspend fun render(uri: Uri): Bitmap? = try {
                PdfEngine.render(context, uri, 0, 720)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val before = render(Uri.parse(originalUri))
            val after = compressedFile?.let { render(Uri.fromFile(it)) }
            before to after
        }
        value = CompressPreviewPair(original = images.first, compressed = images.second, loading = false)
    }
    DisposableEffect(preview.original, preview.compressed) {
        onDispose {
            preview.original?.recycle()
            preview.compressed?.recycle()
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Page 1 comparison", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CompressPagePreview(
                    label = "Original",
                    bitmap = preview.original,
                    loading = preview.loading,
                    modifier = Modifier.weight(1f)
                )
                CompressPagePreview(
                    label = "Compressed",
                    bitmap = preview.compressed,
                    loading = preview.loading,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CompressPagePreview(label: String, bitmap: Bitmap?, loading: Boolean, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier.fillMaxWidth().height(210.dp).background(MaterialTheme.colorScheme.surfaceVariant).padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                bitmap != null -> Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "$label first page preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
                loading -> CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                else -> Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SizeSummaryCard(title: String, size: Long?, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(size?.let { android.text.format.Formatter.formatShortFileSize(LocalContext.current, it) } ?: "Unavailable", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun readCompressPdfInput(context: Context, value: String): CompressPdfInput {
    val uri = Uri.parse(value)
    val metadata = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) to if (cursor.isNull(1)) null else cursor.getLong(1).takeIf { it >= 0L } else null
        }
    }.getOrNull()
    val name = metadata?.first?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "PDF document"
    val size = metadata?.second?.takeIf { it > 0L } ?: runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it > 0L } }.getOrNull()
    val details = runCatching { PdfEngine.read(context, uri) { pdf -> Triple(pdf.numberOfPages, pdf.isEncrypted, pdf.numberOfPages > 0) } }
    val issue = when {
        details.isFailure -> "This PDF could not be opened. It may be damaged or password protected."
        details.getOrNull()?.third == false -> "This PDF has no pages."
        details.getOrNull()?.second == true -> "This PDF is password protected. Unlock it before compressing."
        else -> null
    }
    return CompressPdfInput(value, name, size, details.getOrNull()?.first, issue)
}
