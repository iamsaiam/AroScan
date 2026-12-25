package com.aroet.aroscan.feature.tools

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.aroet.aroscan.core.designsystem.applyAroEdgeToEdge
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentStore
import com.aroet.aroscan.feature.editor.InkStroke
import com.aroet.aroscan.feature.editor.drawMarkup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt
import java.io.File

private data class SignPdfInput(val uri: Uri, val name: String, val pageCount: Int, val size: Long?)
private data class SignedPdfResult(val file: File, val location: String, val documentId: String, val signerNames: List<String>, val signedPages: List<Int>)
private data class PdfSigner(
    val id: Int,
    val name: String,
    val signature: Bitmap? = null,
    val pageIndex: Int = 0,
    val x: Float = 0.58f,
    val y: Float = 0.68f,
    val scale: Float = 1f
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignPdfDialog(
    initialUri: Uri?,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit,
    onViewInFiles: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf(initialUri) }
    var input by remember { mutableStateOf<SignPdfInput?>(null) }
    var signSeveral by remember { mutableStateOf(false) }
    var signers by remember { mutableStateOf(listOf(PdfSigner(1, "Me"))) }
    var activeSignerId by remember { mutableIntStateOf(1) }
    val activeSigner = signers.firstOrNull { it.id == activeSignerId } ?: signers.first()
    val currentSigners by rememberUpdatedState(signers)
    var nextSignerId by remember { mutableIntStateOf(2) }
    var showSignaturePad by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<SignedPdfResult?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save signed PDFs on Android 9 and earlier." }
    val progress = remember { MutableStateFlow(0f) }
    val progressValue by progress.collectAsState()
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    fun updateSigner(id: Int, update: (PdfSigner) -> PdfSigner) {
        signers = signers.map { signer -> if (signer.id == id) update(signer) else signer }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            signers.mapNotNull { it.signature }.distinct().forEach { it.recycle() }
            val resetPositions = listOf(0.58f to 0.68f, 0.12f to 0.68f, 0.58f to 0.40f, 0.12f to 0.40f, 0.36f to 0.16f)
            signers = signers.mapIndexed { index, signer ->
                val (x, y) = resetPositions[index.coerceIn(0, resetPositions.lastIndex)]
                signer.copy(signature = null, pageIndex = 0, x = x, y = y, scale = 1f)
            }
            selectedUri = uri
            input = null
            result = null
            error = null
        }
    }

    LaunchedEffect(selectedUri) {
        input = null
        if (selectedUri != null) {
            runCatching {
                withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(selectedUri!!, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: "Document.pdf"
                    val size = context.contentResolver.query(selectedUri!!, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getLong(0) else null
                    }
                    val count = PdfEngine.read(context, selectedUri!!) { it.numberOfPages }
                    require(count > 0) { "This PDF has no pages." }
                    SignPdfInput(selectedUri!!, name, count, size)
                }
            }.onSuccess { input = it }.onFailure {
                if (it is CancellationException) throw it
                error = it.localizedMessage ?: "This PDF could not be opened."
            }
        }
    }

    LaunchedEffect(input?.uri, activeSigner.pageIndex) {
        preview?.recycle()
        preview = null
        val current = input ?: return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { PdfEngine.render(context, current.uri, activeSigner.pageIndex, 1400) } }
            .onSuccess { preview = it }
            .onFailure {
                if (it is CancellationException) throw it
                error = it.localizedMessage ?: "The page preview could not be loaded."
            }
    }
    DisposableEffect(Unit) {
        onDispose { preview?.recycle(); currentSigners.mapNotNull { it.signature }.distinct().forEach { it.recycle() } }
    }

    fun signPdf() {
        val source = input ?: return
        if (signSeveral && signers.any { it.name.isBlank() }) {
            error = "Add a name for each signer before saving."
            return
        }
        val readySigners = signers.filter { it.signature != null }
        if (readySigners.size != signers.size) return
        if (busy) return
        busy = true
        error = null
        progress.value = 0f
        scope.launch {
            var output: File? = null
            try {
                val baseName = source.name.substringBeforeLast('.', source.name).ifBlank { "Document" }
                val signedFile = withContext(Dispatchers.IO) {
                    PdfEngine.signMultiple(context, source.uri, readySigners.map { signer ->
                        PdfEngine.SignaturePlacement(checkNotNull(signer.signature), signer.pageIndex, signer.scale, signer.x, signer.y)
                    }) { progress.value = it }
                }
                output = signedFile
                val name = "$baseName - Signed.pdf"
                val location = ToolRunner.savePdfToolOutputToDevice(context, signedFile, name, "application/pdf", "Signed") { fraction ->
                    progress.value = 0.82f + fraction * 0.09f
                }
                val documentId = withContext(Dispatchers.IO) {
                    val savedPages = PdfEngine.read(context, Uri.fromFile(signedFile)) { it.numberOfPages }
                    DocumentStore(context).importPdfFile(
                        signedFile, "$baseName - Signed", savedPages, "Signed PDFs"
                    ) { fraction -> progress.value = 0.91f + fraction * 0.08f }
                }.id
                progress.value = 1f
                result = SignedPdfResult(signedFile, location, documentId, readySigners.map { it.name }, readySigners.map { it.pageIndex + 1 }.distinct())
                onLibraryUpdated()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The PDF could not be signed."
                output?.delete()
            } finally { busy = false }
        }
    }

    val pageColor = MaterialTheme.colorScheme.background
    val useDarkSystemIcons = pageColor.luminance() > 0.5f
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.applyAroEdgeToEdge(view, useDarkSystemIcons)
    }
    val canSign = input != null && signers.isNotEmpty() && signers.all { it.signature != null && (!signSeveral || it.name.isNotBlank()) }
    val actionLabel = when {
        selectedUri == null -> "Select PDF file"
        input == null && error == null -> "Reading PDF…"
        input == null -> "Choose another PDF"
        !canSign -> if (signSeveral) "Complete all signatures" else "Create signature"
        signSeveral -> "Sign and save ${signers.size} signatures"
        else -> "Sign and save PDF"
    }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = pageColor,
            topBar = {
                TopAppBar(
                    title = { Text("Sign PDF") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor),
                    navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
                )
            },
            bottomBar = {
                if (result == null && !busy) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Button(
                            enabled = selectedUri == null || canSign || (input == null && error != null),
                            onClick = {
                                if (selectedUri == null || (input == null && error != null)) picker.launch(arrayOf("application/pdf"))
                                else withLegacyStorageAccess { signPdf() }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (canSign) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (canSign) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                disabledContainerColor = if (canSign) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = if (canSign) MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            contentPadding = PaddingValues(vertical = 15.dp)
                        ) { Text(actionLabel) }
                    }
                }
            }
        ) { padding ->
            if (busy) {
                SignPdfProcessing(Modifier.fillMaxSize().padding(padding), signers.size, progressValue)
            } else if (result != null) {
                SignedResultContent(
                    modifier = Modifier.fillMaxSize().padding(padding), result = result!!,
                    onOpen = { onDismiss(); onOpenDocument(result!!.documentId) },
                    onViewInFiles = { onDismiss(); onViewInFiles() },
                    onSignAnother = {
                        result = null; selectedUri = null; input = null
                        signers.mapNotNull { it.signature }.distinct().forEach { it.recycle() }
                        signers = listOf(PdfSigner(nextSignerId, "Me")); activeSignerId = nextSignerId; nextSignerId++
                        signSeveral = false
                    }
                )
            } else if (selectedUri == null) {
                Box(Modifier.fillMaxSize().padding(padding).imePadding().padding(20.dp), contentAlignment = Alignment.Center) {
                    EmptySignPdfPicker(enabled = true, onClick = { picker.launch(arrayOf("application/pdf")) })
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                    contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        SelectedSignPdfCard(
                            input = input,
                            checking = input == null && error == null,
                            enabled = !busy,
                            onChange = { picker.launch(arrayOf("application/pdf")) },
                            onRemove = { selectedUri = null; input = null; error = null }
                        )
                    }
                    item {
                        Text("Who will sign this document?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf("Only me", "Several people").forEachIndexed { index, label ->
                                val selected = signSeveral == (index == 1)
                                SegmentedButton(
                                    selected = selected,
                                    onClick = {
                                        if (index == 1) {
                                            if (signers.size == 1 && signers.first().name == "Me") signers = listOf(signers.first().copy(name = "Signer 1"))
                                            signSeveral = true
                                        } else {
                                            signers.drop(1).mapNotNull { it.signature }.distinct().forEach { it.recycle() }
                                            signers = listOf(signers.first())
                                            activeSignerId = signers.first().id
                                            signSeveral = false
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(index, 2)
                                ) { Text(label) }
                            }
                        }
                        if (signSeveral) Text("Each signer adds a signature on this device. You can place each one on a different page.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    input?.let { current ->
                        if (signSeveral) {
                            items(signers, key = { "signer_${it.id}" }) { signer ->
                                Card(
                                    onClick = { activeSignerId = signer.id },
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                                    colors = CardDefaults.cardColors(containerColor = if (signer.id == activeSignerId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Column(Modifier.weight(1f)) {
                                            Text(signer.name.ifBlank { "Signer" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                            Text(if (signer.signature == null) "Signature not added" else "Signature ready · page ${signer.pageIndex + 1}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (signers.size > 1) IconButton(enabled = !busy, onClick = {
                                            signer.signature?.recycle()
                                            signers = signers.filterNot { it.id == signer.id }
                                            if (activeSignerId == signer.id) activeSignerId = signers.first().id
                                        }) { Icon(Icons.Default.Close, "Remove ${signer.name}") }
                                    }
                                }
                            }
                            item {
                                OutlinedButton(
                                    enabled = !busy && signers.size < 5,
                                    onClick = {
                                        val id = nextSignerId++
                                        val positions = listOf(0.58f to 0.68f, 0.12f to 0.68f, 0.58f to 0.40f, 0.12f to 0.40f, 0.36f to 0.16f)
                                        val (x, y) = positions[signers.size.coerceIn(0, positions.lastIndex)]
                                        signers = signers + PdfSigner(id, "Signer ${signers.size + 1}", x = x, y = y)
                                        activeSignerId = id
                                    },
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)
                                ) { Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text(if (signers.size >= 5) "Maximum 5 signers" else "Add another signer") }
                            }
                        }
                        item {
                            OutlinedTextField(
                                value = activeSigner.name,
                                onValueChange = { name -> updateSigner(activeSigner.id) { it.copy(name = name.take(50)) } },
                                label = { Text(if (signSeveral) "Signer name" else "Your name (optional)") },
                                supportingText = { if (signSeveral) Text("Names are shown with the completed signatures.") },
                                enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                        }
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Page preview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(enabled = !busy && activeSigner.pageIndex > 0, onClick = { updateSigner(activeSigner.id) { it.copy(pageIndex = it.pageIndex - 1) } }) { Text("Previous") }
                                    Text("${activeSigner.pageIndex + 1} / ${current.pageCount}", style = MaterialTheme.typography.labelMedium)
                                    TextButton(enabled = !busy && activeSigner.pageIndex < current.pageCount - 1, onClick = { updateSigner(activeSigner.id) { it.copy(pageIndex = it.pageIndex + 1) } }) { Text("Next") }
                                }
                            }
                        }
                        item {
                            val page = preview
                            if (page == null) Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            else {
                                BoxWithConstraints(
                                    Modifier.fillMaxWidth().aspectRatio(page.width.toFloat() / page.height).background(Color.White, RoundedCornerShape(4.dp)),
                                    contentAlignment = Alignment.TopStart
                                ) {
                                    Image(page.asImageBitmap(), "Page ${activeSigner.pageIndex + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                                    signers.filter { it.pageIndex == activeSigner.pageIndex && it.signature != null }.forEach { signer ->
                                        val latestSigners by rememberUpdatedState(signers)
                                        Surface(
                                            modifier = Modifier.offset(x = maxWidth * signer.x, y = maxHeight * signer.y)
                                                .fillMaxWidth(0.38f * signer.scale)
                                                .pointerInput(signer.id) {
                                                    detectDragGestures(onDragStart = { activeSignerId = signer.id }) { change, drag ->
                                                        change.consume()
                                                        val current = latestSigners.firstOrNull { it.id == signer.id } ?: return@detectDragGestures
                                                        val widthFraction = 0.38f * current.scale
                                                        val image = current.signature ?: return@detectDragGestures
                                                        val heightFraction = widthFraction * image.height.toFloat() / image.width.coerceAtLeast(1)
                                                        signers = latestSigners.map { item -> if (item.id == current.id) item.copy(
                                                            x = (item.x + drag.x / size.width.coerceAtLeast(1)).coerceIn(0f, (1f - widthFraction).coerceAtLeast(0f)),
                                                            y = (item.y + drag.y / size.height.coerceAtLeast(1)).coerceIn(0f, (1f - heightFraction).coerceAtLeast(0f))
                                                        ) else item }
                                                    }
                                                },
                                            shape = RoundedCornerShape(3.dp), color = Color.White.copy(alpha = 0.35f),
                                            border = BorderStroke(if (signer.id == activeSignerId) 2.dp else 1.dp, if (signer.id == activeSignerId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                                        ) {
                                            Image(signer.signature!!.asImageBitmap(), "${signer.name} signature", Modifier.fillMaxWidth().padding(3.dp), contentScale = ContentScale.Fit)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(if (signSeveral) "${activeSigner.name.ifBlank { "Signer" }}’s signature" else "Your signature", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (activeSigner.signature == null) Text("Choose Type or Draw. Then place the signature on the selected page.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                    else Image(activeSigner.signature.asImageBitmap(), "${activeSigner.name} signature", Modifier.fillMaxWidth().height(64.dp), contentScale = ContentScale.Fit)
                                    Button(enabled = !busy, onClick = { showSignaturePad = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                                        Icon(Icons.Default.Gesture, null); Spacer(Modifier.width(8.dp)); Text(if (activeSigner.signature == null) "Create ${if (signSeveral) "this signer’s" else "your"} signature" else "Edit signature")
                                    }
                                    Text("Drag the selected signature on the preview to place it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Size · ${(activeSigner.scale * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                                    Slider(value = activeSigner.scale, onValueChange = { newScale -> updateSigner(activeSigner.id) { it.copy(scale = newScale) } }, valueRange = 0.65f..1.35f, enabled = activeSigner.signature != null && !busy)
                                    Text("Adds a visible signature mark, not a certificate-based digital signature.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
                }
            }
        }
    }
    if (showSignaturePad) SignaturePadDialog(
        initialName = if (signSeveral) activeSigner.name else "",
        onDismiss = { showSignaturePad = false },
        onApply = { bitmap ->
            activeSigner.signature?.recycle()
            updateSigner(activeSigner.id) { it.copy(signature = bitmap) }
            showSignaturePad = false
        }
    )
}

@Composable
private fun EmptySignPdfPicker(enabled: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        enabled = enabled,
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
                Icon(Icons.Default.FolderOpen, null, Modifier.padding(15.dp).size(30.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text("Select a PDF file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Browse your phone storage and choose the document to sign.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(8.dp)) {
                Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.size(8.dp)); Text("Choose PDF")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignPdfProcessing(modifier: Modifier, signerCount: Int, progress: Float) {
    val animated by androidx.compose.animation.core.animateFloatAsState(
        progress.coerceIn(0f, 1f), animationSpec = androidx.compose.animation.core.tween(350), label = "signPdfProgress"
    )
    val percent = (animated * 100).roundToInt()
    Box(modifier.navigationBarsPadding().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxSize(), strokeWidth = 6.dp, color = MaterialTheme.colorScheme.secondary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
                Text("$percent%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Text("Applying ${signerCount.coerceAtLeast(1)} ${if (signerCount == 1) "signature" else "signatures"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Saving the signed PDF to your device and Files.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SelectedSignPdfCard(
    input: SignPdfInput?,
    checking: Boolean,
    enabled: Boolean,
    onChange: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(Icons.Default.PictureAsPdf, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(input?.name ?: if (checking) "Reading PDF details…" else "PDF could not be opened", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    checking -> "Checking pages…"
                    input != null -> "${input.pageCount} ${if (input.pageCount == 1) "page" else "pages"} · ${input.size?.let { android.text.format.Formatter.formatShortFileSize(context, it) } ?: "PDF file"}"
                    else -> "Choose another PDF or remove this file"
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = if (input == null && !checking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(enabled = enabled, onClick = onChange, shape = RoundedCornerShape(8.dp)) { Text("Change") }
            IconButton(enabled = enabled, onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "Remove PDF") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignaturePadDialog(initialName: String, onDismiss: () -> Unit, onApply: (Bitmap) -> Unit) {
    var strokes by remember { mutableStateOf<List<InkStroke>>(emptyList()) }
    var mode by remember { mutableIntStateOf(0) }
    var typedName by remember(initialName) { mutableStateOf(initialName) }
    var inkColor by remember { mutableIntStateOf(android.graphics.Color.BLACK) }
    var typeStyle by remember { mutableIntStateOf(0) }
    val currentStrokes by rememberUpdatedState(strokes)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(18.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Create your signature", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Type your name or write with a finger or stylus.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Type", "Draw").forEachIndexed { index, label ->
                        SegmentedButton(selected = mode == index, onClick = { mode = index }, shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(label) }
                    }
                }
                if (mode == 0) OutlinedTextField(typedName, { typedName = it.take(40) }, label = { Text("Full name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                if (mode == 1) Box(Modifier.fillMaxWidth().height(210.dp).background(Color.White, RoundedCornerShape(8.dp))) {
                    Canvas(Modifier.fillMaxSize().pointerInput(inkColor) {
                        detectDragGestures(onDragStart = { point ->
                            strokes = currentStrokes + InkStroke(listOf(point.x / size.width to point.y / size.height), inkColor, 0.0065f)
                        }, onDrag = { change, _ ->
                            change.consume()
                            val last = currentStrokes.lastOrNull() ?: return@detectDragGestures
                            strokes = currentStrokes.dropLast(1) + last.copy(points = last.points + (change.position.x / size.width to change.position.y / size.height))
                        })
                    }) {
                        drawLine(Color(0xFFE4E8EF), Offset(18.dp.toPx(), size.height * .76f), Offset(size.width - 18.dp.toPx(), size.height * .76f), 1.dp.toPx())
                        strokes.forEach { stroke -> stroke.points.zipWithNext().forEach { (a, b) ->
                            drawLine(Color(stroke.color), Offset(a.first * size.width, a.second * size.height), Offset(b.first * size.width, b.second * size.height), size.width * stroke.width, cap = StrokeCap.Round)
                        }; stroke.points.firstOrNull()?.let { point -> drawCircle(Color(stroke.color), size.width * stroke.width / 2, Offset(point.first * size.width, point.second * size.height)) } }
                    }
                }
                if (mode == 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Script", "Classic", "Clean").forEachIndexed { index, label ->
                        FilterChip(selected = typeStyle == index, onClick = { typeStyle = index }, label = { Text(label) })
                    }
                }
                if (mode == 0) Surface(Modifier.fillMaxWidth().height(94.dp), shape = RoundedCornerShape(8.dp), color = Color.White, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            typedName.ifBlank { "Your signature" },
                            color = Color(inkColor),
                            fontFamily = when (typeStyle) { 1 -> FontFamily.Serif; 2 -> FontFamily.SansSerif; else -> FontFamily.Cursive },
                            fontStyle = FontStyle.Italic,
                            style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ink", style = MaterialTheme.typography.labelLarge)
                    listOf(android.graphics.Color.BLACK, android.graphics.Color.rgb(34, 88, 160), android.graphics.Color.rgb(190, 42, 56), android.graphics.Color.rgb(28, 130, 91)).forEach { color ->
                        Surface(onClick = { inkColor = color }, modifier = Modifier.size(28.dp), shape = CircleShape, color = Color(color), border = BorderStroke(if (inkColor == color) 3.dp else 1.dp, if (inkColor == color) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {}
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row {
                        if (mode == 1) {
                            TextButton(onClick = { strokes = strokes.dropLast(1) }, enabled = strokes.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, null); Text("Undo") }
                            TextButton(onClick = { strokes = emptyList() }, enabled = strokes.isNotEmpty()) { Icon(Icons.Default.Clear, null); Text("Clear") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        Button(enabled = if (mode == 0) typedName.isNotBlank() else strokes.isNotEmpty(), onClick = {
                            val bitmap = if (mode == 1) {
                                val pad = Bitmap.createBitmap(1200, 420, Bitmap.Config.ARGB_8888)
                                drawMarkup(pad, strokes).also { pad.recycle() }
                            } else {
                                Bitmap.createBitmap(1200, 420, Bitmap.Config.ARGB_8888).also { bitmap ->
                                    val canvas = AndroidCanvas(bitmap)
                                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = inkColor
                                        textSize = 112f
                                        textAlign = Paint.Align.CENTER
                                        typeface = when (typeStyle) {
                                            1 -> Typeface.create("serif", Typeface.ITALIC)
                                            2 -> Typeface.create("sans-serif-light", Typeface.ITALIC)
                                            else -> Typeface.create("cursive", Typeface.ITALIC)
                                        }
                                    }
                                    val fitScale = min(1f, (bitmap.width - 80f) / paint.measureText(typedName.trim()).coerceAtLeast(1f))
                                    canvas.save()
                                    canvas.scale(fitScale, 1f, bitmap.width / 2f, 0f)
                                    canvas.drawText(typedName.trim(), bitmap.width / 2f, bitmap.height * .68f, paint)
                                    canvas.restore()
                                }
                            }
                            onApply(bitmap)
                        }) { Text("Use signature") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignedResultContent(modifier: Modifier, result: SignedPdfResult, onOpen: () -> Unit, onViewInFiles: () -> Unit, onSignAnother: () -> Unit) {
    LazyColumn(modifier.navigationBarsPadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) { Icon(Icons.Default.CheckCircle, null, Modifier.padding(14.dp).size(34.dp), tint = MaterialTheme.colorScheme.secondary) }
                    Text("PDF signed successfully", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(result.file.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (result.signerNames.size == 1) "Signature added to page ${result.signedPages.first()}"
                        else "${result.signerNames.size} people signed · pages ${result.signedPages.joinToString()}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (result.signerNames.size > 1) Text(result.signerNames.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text("Saved on your device", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(result.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Also added to Signed PDFs in Files and Home Recent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item { Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text("Open signed PDF") } }
        item { OutlinedButton(onClick = onViewInFiles, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("View in Files") } }
        item { OutlinedButton(onClick = onSignAnother, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Text("Sign another PDF") } }
    }
}
