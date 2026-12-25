package com.aroet.aroscan.feature.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aroet.aroscan.core.designsystem.components.rememberFileExporter
import com.aroet.aroscan.core.model.ScanFilter
import com.aroet.aroscan.core.ocr.LanguageTools
import com.aroet.aroscan.core.ocr.OfflineOcr
import kotlinx.coroutines.delay
import com.aroet.aroscan.core.pdf.OfficePackages
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.scanning.*
import com.aroet.aroscan.core.storage.DocumentStore
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import com.google.mlkit.nl.translate.TranslateLanguage

private enum class TranslationLanguageField { SOURCE, TARGET }
private data class TranslationLanguageOption(val code: String, val localName: String, val nativeName: String) {
    val label: String get() = if (localName.equals(nativeName, ignoreCase = true)) localName else "$localName · $nativeName"
}

private fun translationLanguageOptions(locale: Locale): List<TranslationLanguageOption> =
    TranslateLanguage.getAllLanguages().map { code ->
        val languageLocale = Locale.forLanguageTag(code)
        TranslationLanguageOption(
            code = code,
            localName = languageLocale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) },
            nativeName = languageLocale.getDisplayLanguage(languageLocale).replaceFirstChar { it.titlecase(languageLocale) }
        )
    }.sortedBy { it.localName.lowercase(locale) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    docId: String,
    onNavigateBack: () -> Unit,
    onSaveComplete: (String) -> Unit,
    modifier: Modifier = Modifier,
    startInCrop: Boolean = false,
    onContinueBatch: () -> Unit = {}
) {
    val context = LocalContext.current
    val translationLanguages = remember { translationLanguageOptions(Locale.getDefault()) }
    val installedOcrLanguages = remember(context) {
        val custom = File(context.filesDir, "tesseract/tessdata").listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("traineddata", ignoreCase = true) }
            .map { it.nameWithoutExtension }
        (listOf("eng+ben", "eng", "ben") + custom).distinct()
    }
    val scope = rememberCoroutineScope()
    val drafts = remember { ScanDraftStore(context.applicationContext) }
    val documents = remember { DocumentStore(context.applicationContext) }
    val exporter = rememberFileExporter()
    var restoredId by rememberSaveable(docId) { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<ScanDraft?>(null) }
    var pageIndex by rememberSaveable { mutableIntStateOf(0) }
    var title by rememberSaveable { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    // This project ships both trained data files, so mixed English/Bengali pages
    // should be recognized as mixed text by default instead of producing glyph noise.
    var ocrLanguage by rememberSaveable { mutableStateOf("eng+ben") }
    var languageDialog by remember { mutableStateOf(false) }
    var customOcrLanguage by rememberSaveable { mutableStateOf("") }
    var erasing by remember { mutableStateOf(false) }
    var counting by remember { mutableStateOf(false) }
    var greeting by remember { mutableStateOf(false) }
    var greetingText by rememberSaveable { mutableStateOf("Best wishes") }
    var busy by remember { mutableStateOf(false) }
    var processingStage by remember { mutableStateOf<String?>(null) }
    var firstEnhancementPending by remember { mutableStateOf(false) }
    var extractingText by remember { mutableStateOf(false) }
    var rotatingPage by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var cropping by rememberSaveable(docId) { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var cropInitialized by rememberSaveable(docId) { mutableStateOf(false) }
    var findingCropEdges by remember { mutableStateOf(false) }
    var fullFrameSelected by rememberSaveable(docId) { mutableStateOf(false) }
    var showDiscardConfirmation by remember { mutableStateOf(false) }
    var showBatchRetakeConfirmation by remember { mutableStateOf(false) }
    var showBatchAddPage by rememberSaveable(docId) { mutableStateOf(false) }
    var autoCropEnabled by rememberSaveable(docId) { mutableStateOf(true) }
    var discarding by remember { mutableStateOf(false) }
    var corners by rememberSaveable(docId) { mutableStateOf(floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)) }
    val rotatePreview = remember(docId) { Animatable(0f) }
    var markup by remember { mutableStateOf(false) }
    var markupMenu by remember { mutableStateOf(false) }
    var smudging by remember { mutableStateOf(false) }
    var addTextDialog by remember { mutableStateOf(false) }
    var markupText by rememberSaveable { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var showText by remember { mutableStateOf(false) }
    var translate by remember { mutableStateOf(false) }
    var sourceLanguage by rememberSaveable { mutableStateOf("en") }
    var targetLanguage by rememberSaveable { mutableStateOf("bn") }
    var translatedText by remember { mutableStateOf("") }
    var translationLanguagePicker by remember { mutableStateOf<TranslationLanguageField?>(null) }
    var translationLanguageSearch by remember { mutableStateOf("") }
    var wifiOnly by rememberSaveable { mutableStateOf(true) }
    var sideBySide by rememberSaveable { mutableStateOf(false) }
    val index = pageIndex.coerceIn(0, ((session?.pages?.size ?: 1) - 1).coerceAtLeast(0))
    val currentUri = session?.pages?.getOrNull(index)?.current
    var previewUri by remember { mutableStateOf<String?>(null) }
    val preview by produceState<Bitmap?>(null, currentUri) {
        if (currentUri != null) try {
            val loaded = withContext(Dispatchers.IO) { ScanImageProcessor.load(context, Uri.parse(currentUri), 1600) }
            value = loaded
            previewUri = currentUri
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.localizedMessage ?: "The page could not be opened." }
    }
    val filterPage = session?.pages?.getOrNull(index)
    val comparison by produceState<Bitmap?>(null, filterPage?.filterSource) {
        value = filterPage?.filterSource?.let { uri ->
            withContext(Dispatchers.IO) { runCatching { ScanImageProcessor.load(context, Uri.parse(uri), 1600) }.getOrNull() }
        }
    }
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.localizedMessage ?: "This action could not be completed." }
            finally { firstEnhancementPending = false; processingStage = null; busy = false }
        }
    }
    fun edit(transform: suspend (Bitmap) -> Bitmap) {
        val draft = session ?: return
        val uri = currentUri ?: return
        perform {
            session = withContext(Dispatchers.IO) {
                val original = ScanImageProcessor.load(context, Uri.parse(uri))
                var result: Bitmap? = null
                try { result = transform(original); drafts.replace(draft, index, result) }
                finally { if (result !== original) result?.recycle(); original.recycle() }
            }
            text = ""
            translatedText = ""
        }
    }
    fun rotatePage(degrees: Int) {
        val draft = session ?: return
        val uri = currentUri ?: return
        perform {
            rotatingPage = true
            try {
                val animation = scope.launch {
                    rotatePreview.animateTo(
                        degrees.toFloat(),
                        animationSpec = tween(380, easing = FastOutSlowInEasing)
                    )
                }
                val rotatedDraft = withContext(Dispatchers.IO) {
                    val original = ScanImageProcessor.load(context, Uri.parse(uri))
                    var rotated: Bitmap? = null
                    try {
                        rotated = ScanImageProcessor.rotate(original, degrees)
                        drafts.replace(draft, index, rotated)
                    } finally {
                        if (rotated !== original) rotated?.recycle()
                        original.recycle()
                    }
                }
                animation.join()
                session = rotatedDraft
                text = ""
                // Keep the old preview visibly turned until its rotated replacement has
                // decoded. Resetting before that made the old orientation flash back.
                val rotatedUri = rotatedDraft.pages.getOrNull(index)?.current
                if (rotatedUri != null) withTimeoutOrNull(2500) {
                    snapshotFlow { previewUri == rotatedUri && preview != null }.first { it }
                }
                rotatePreview.snapTo(0f)
            } finally {
                rotatingPage = false
            }
        }
    }
    fun detectCropEdges() {
        val uri = currentUri ?: return
        scope.launch {
            findingCropEdges = true
            try {
                val detected = withContext(Dispatchers.Default) {
                    val image = ScanImageProcessor.load(context, Uri.parse(uri))
                    try { DocumentEdges.detect(image) } finally { image.recycle() }
                }
                if (detected == null) error = "No clear page edge found. Adjust the crop handles manually."
                else {
                    corners = DocumentEdges.safeCropCorners(detected).flatMap { listOf(it.first, it.second) }.toFloatArray()
                    error = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "The page edges could not be detected."
            } finally { findingCropEdges = false }
        }
    }
    fun continueFromCrop() {
        val draft = session ?: return
        val uri = currentUri ?: return
        val selected = corners.toList().chunked(2).map { it[0] to it[1] }
        perform {
            processingStage = "Cropping image…"
            val cropped = withContext(Dispatchers.IO) {
                val original = ScanImageProcessor.load(context, Uri.parse(uri))
                try { ScanImageProcessor.crop(original, selected) } finally { original.recycle() }
            }
            try {
                coroutineScope {
                    val sourceSave = async(Dispatchers.IO) { drafts.replace(draft, index, cropped, quality = 92) }
                    val enhance = async(Dispatchers.Default) { ScanImageProcessor.filter(cropped, ScanFilter.ENHANCE) }
                    val croppedDraft = sourceSave.await()
                    session = croppedDraft
                    cropping = false
                    fullFrameSelected = false
                    firstEnhancementPending = true
                    processingStage = "Enhancing image…"
                    val enhanced = enhance.await()
                    try {
                        session = withContext(Dispatchers.IO) {
                            drafts.saveRenderedFilter(croppedDraft, index, enhanced, ScanFilter.ENHANCE)
                        }
                    } finally { enhanced.recycle() }
                }
            } finally { cropped.recycle() }
            text = ""
        }
    }
    fun retakeBatchPage() {
        val draft = session ?: return
        if (busy || discarding) return
        discarding = true
        scope.launch {
            try {
                val updated = draft.copy(pages = draft.pages.filterIndexed { page, _ -> page != index })
                withContext(Dispatchers.IO) { drafts.write(updated) }
                session = updated
                onNavigateBack()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "Could not reopen the camera for this page."
            } finally { discarding = false }
        }
    }
    fun updatePages(draft: ScanDraft) {
        perform { withContext(Dispatchers.IO) { drafts.write(draft) }; session = draft }
    }
    fun extract(all: Boolean) {
        val pages = session?.pages ?: return
        perform {
            processingStage = "Scanning page for text…"
            extractingText = true
            try {
                // Let the first scan-beam frame render before OCR starts on a worker.
                delay(120)
                val selected = if (all) pages else listOf(pages[index])
                text = selected.mapIndexed { number, page ->
                    val bitmap = withContext(Dispatchers.IO) { ScanImageProcessor.load(context, Uri.parse(page.current)) }
                    try {
                        val result = OfflineOcr.extract(context, bitmap, ocrLanguage)
                        if (all && selected.size > 1) "Page " + (number + 1) + "\n" + result else result
                    } finally { bitmap.recycle() }
                }.joinToString("\n\n")
                translatedText = ""
                session?.id?.let { id -> withContext(Dispatchers.IO) { drafts.writeText(id, text) } }
                showText = true
                if (session?.mode == "TRANSLATE" && text.isNotBlank()) translate = true
                if (text.isBlank()) error = "No text was detected. Try a sharper crop or a different filter."
            } finally {
                extractingText = false
            }
        }
    }
    fun office(format: String) {
        val draft = session ?: return
        perform {
            val file = withContext(Dispatchers.IO) {
                val output = File(context.cacheDir, UUID.randomUUID().toString() + "." + format)
                when (format) {
                    "docx" -> OfficePackages.docx(output, listOf(text))
                    "xlsx" -> OfficePackages.xlsx(output, text.lines().filter { it.isNotBlank() }.map { it.split(Regex("\\t| {2,}")) })
                    else -> {
                        val pdf = PdfEngine.output(context, "Slides")
                        try {
                            val images = draft.pages.map { File(checkNotNull(Uri.parse(it.current).path)) }
                            PdfEngine.writeImages(context, images, pdf)
                            OfficePackages.pptx(context, output, Uri.fromFile(pdf))
                        } finally { pdf.delete() }
                    }
                }
                output
            }
            val mime = when (format) {
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                else -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            }
            exporter(file, title + "." + format, mime)
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val draft = session
        if (draft != null && uris.isNotEmpty()) perform {
            session = withContext(Dispatchers.IO) {
                var updated = draft
                uris.forEach { updated = drafts.append(draft.id, it) }
                updated
            }
        }
    }
    LaunchedEffect(text, session?.id) {
        val id = session?.id
        if (id != null) {
            delay(400)
            withContext(Dispatchers.IO) { drafts.writeText(id, text) }
        }
    }
    LaunchedEffect(docId) {
        busy = true
        try {
            val opened = withContext(Dispatchers.IO) {
                restoredId?.let { drafts.read(it) } ?: drafts.read(docId) ?: run {
                    val existing = documents.find(docId)
                    var draft = drafts.create(if (existing?.category == "ID Cards") "ID_SHEET" else "BATCH", existing?.title ?: "Scan")
                    if (existing != null) {
                        PdfEngine.read(context, Uri.fromFile(File(checkNotNull(existing.pdfPath)))) { pdf ->
                            val renderer = PDFRenderer(pdf)
                            repeat(pdf.numberOfPages) { number ->
                                val box = pdf.getPage(number).cropBox
                                val bitmap = renderer.renderImage(number, 2200f / maxOf(box.width, box.height))
                                try { draft = drafts.appendBitmap(draft.id, bitmap) } finally { bitmap.recycle() }
                            }
                        }
                    } else draft = drafts.append(draft.id, Uri.parse(docId))
                    draft
                }
            }
            text = withContext(Dispatchers.IO) { drafts.readText(opened.id) }
            if (startInCrop && opened.mode == "BATCH") pageIndex = opened.pages.lastIndex.coerceAtLeast(0)
            // Keep the filter strip hidden from the first frame of a camera capture.
            // The crop-detection effect runs after composition; initialize crop mode
            // before publishing the loaded draft so Original/Lighten cannot flash.
            cropping = startInCrop && opened.mode in listOf("SINGLE", "BATCH")
            session = opened
            restoredId = opened.id
            if (title.isBlank()) title = if (opened.title == "Scan") "Scan " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.getDefault()).format(java.util.Date()) else opened.title
            showText = opened.mode in listOf("EXTRACT_TEXT", "TO_WORD", "TO_EXCEL", "TRANSLATE", "FORMULA", "QUESTION_SET", "SCAN_CODE")
            if (opened.mode == "SMART_ERASE") { erasing = true; markup = true }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.localizedMessage ?: "This scan could not be opened." }
        finally { busy = false }
    }
    LaunchedEffect(currentUri, startInCrop) {
        if (startInCrop && session?.mode in listOf("SINGLE", "BATCH") && currentUri != null && !cropInitialized) {
            cropInitialized = true
            cropping = true
            findingCropEdges = true
            fullFrameSelected = false
            try {
                val detected = withContext(Dispatchers.Default) {
                    runCatching {
                        val image = ScanImageProcessor.load(context, Uri.parse(currentUri))
                        try { DocumentEdges.detect(image) } finally { image.recycle() }
                    }.getOrNull()
                }
                if (detected != null) {
                    corners = DocumentEdges.safeCropCorners(detected).flatMap { listOf(it.first, it.second) }.toFloatArray()
                }
                delay(500)
            } finally {
                findingCropEdges = false
            }
        }
    }
    val confirmDiscardOnBack = cropping && startInCrop && session?.mode == "SINGLE"
    val confirmBatchRetakeOnBack = cropping && startInCrop && session?.mode == "BATCH"
    fun handleBackNavigation() {
        when {
            busy || discarding -> Unit
            confirmDiscardOnBack -> showDiscardConfirmation = true
            confirmBatchRetakeOnBack -> showBatchRetakeConfirmation = true
            cropping -> cropping = false
            else -> onNavigateBack()
        }
    }
    BackHandler(enabled = busy || cropping || showDiscardConfirmation || showBatchRetakeConfirmation) {
        if (!busy && !discarding) {
            if (showDiscardConfirmation) showDiscardConfirmation = false
            else if (showBatchRetakeConfirmation) showBatchRetakeConfirmation = false
            else handleBackNavigation()
        }
    }
    fun saveDocument() {
                        val draft = session ?: return
                        perform {
                            val saved = withContext(Dispatchers.IO) {
                                var draftToSave = draft
                                if (draft.mode == "ID_PHOTO") {
                                    processingStage = "Preparing ID photo…"
                                    val size = selectedIdPhotoDimensions(context)
                                    draft.pages.indices.forEach { pageIndex ->
                                        val source = ScanImageProcessor.load(context, Uri.parse(draftToSave.pages[pageIndex].current))
                                        try {
                                            val sized = PageTools.idPhoto(source, size.first, size.second)
                                            try {
                                                draftToSave = drafts.replace(draftToSave, pageIndex, sized)
                                            } finally {
                                                if (sized !== source) sized.recycle()
                                            }
                                        } finally {
                                            source.recycle()
                                        }
                                    }
                                }
                                val document = if (draftToSave.mode == "ID_CARDS") {
                                    require(draftToSave.pages.size in 1..2) { "An ID layout needs one or two sides. Remove extra pages first." }
                                    val front = ScanImageProcessor.load(context, Uri.parse(draftToSave.pages[0].current))
                                    val back = draftToSave.pages.getOrNull(1)?.let { ScanImageProcessor.load(context, Uri.parse(it.current)) }
                                    val layout = PageTools.idLayout(front, back, sideBySide)
                                    try { documents.save(layout, title, "ID Cards") }
                                    finally { layout.recycle(); front.recycle(); back?.recycle() }
                                } else documents.savePages(draftToSave.pages.map { Uri.parse(it.current) }, title, when (draftToSave.mode) { "BOOK" -> "Books"; "ID_SHEET" -> "ID Cards"; else -> "Scans" })
                                if (text.isNotBlank()) documents.update(document.id, text = text)
                                drafts.delete(draft.id)
                                document
                            }
                            onSaveComplete(saved.id)
                        }
    }
    fun applySmartEraseAndSave(strokes: List<InkStroke>, eraseTool: String) {
        val draft = session ?: return
        val uri = currentUri ?: return
        perform {
            processingStage = "Erasing marked area…"
            val processed = withContext(Dispatchers.Default) {
                val original = ScanImageProcessor.load(context, Uri.parse(uri))
                try {
                    when (eraseTool) {
                        "Handwriting" -> smudgeMarkedArea(original, strokes)
                        "Magic", "Text" -> eraseMarkedArea(original, strokes)
                        else -> eraseMarkedArea(original, strokes)
                    }
                } finally { original.recycle() }
            }
            try {
                val updated = withContext(Dispatchers.IO) { drafts.replace(draft, index, processed) }
                session = updated
                val saved = withContext(Dispatchers.IO) {
                    val document = documents.savePages(updated.pages.map { Uri.parse(it.current) }, title, "Scans")
                    drafts.delete(updated.id)
                    document
                }
                onSaveComplete(saved.id)
            } finally { processed.recycle() }
        }
    }
    Scaffold(modifier = modifier,
        topBar = {
            if (!(cropping && session?.mode == "BATCH")) {
                TopAppBar(title = {
                    Text(if (cropping) "Crop" else title.ifBlank { "New scan" }, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = !cropping && !busy) { renaming = true })
                },
                    navigationIcon = { IconButton(enabled = !busy && !discarding, onClick = { handleBackNavigation() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = {})
            }
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding().imePadding().padding(8.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp)) }
                if (processingStage == "Enhancing image…" && filterPage != null) {
                    ScanFilterStrip(filterPage.filterSource,
                        if (firstEnhancementPending) ScanFilter.ENHANCE.id else filterPage.filterId,
                        enabled = false, onSelect = {}, loadThumbnails = !firstEnhancementPending)
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                    Text("Enhancing image…", modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                } else if (processingStage != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                    Text(processingStage!!, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                } else if (cropping && session?.mode == "BATCH") Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = autoCropEnabled,
                            onClick = {
                                autoCropEnabled = !autoCropEnabled
                                if (autoCropEnabled) detectCropEdges()
                            },
                            enabled = !busy && !findingCropEdges
                        )
                        Text(
                            "Auto Crop",
                            maxLines = 1,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(enabled = !busy && !findingCropEdges) {
                                autoCropEnabled = !autoCropEnabled
                                if (autoCropEnabled) detectCropEdges()
                            }
                        )
                    }
                    TextButton(enabled = !busy && !findingCropEdges && !discarding, onClick = { retakeBatchPage() }) {
                        Text("Retake")
                    }
                    Button(
                        enabled = !busy && !findingCropEdges && currentUri != null,
                        onClick = { continueFromCrop() },
                        modifier = Modifier.height(50.dp)
                    ) {
                        Text("Continue", fontWeight = FontWeight.SemiBold)
                    }
                } else if (cropping) Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(0.8f).clickable(enabled = !busy && !findingCropEdges) {
                        corners = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
                        rotatePage(-90)
                    }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.AutoMirrored.Filled.RotateLeft, "Rotate left")
                        Text("Left", fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                    Column(Modifier.weight(0.8f).clickable(enabled = !busy && !findingCropEdges) {
                        corners = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
                        rotatePage(90)
                    }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, "Rotate right")
                        Text("Right", fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                    Column(Modifier.weight(0.8f).clickable(enabled = !busy && !findingCropEdges) {
                        if (!fullFrameSelected) {
                            corners = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
                            fullFrameSelected = true
                        } else {
                            val uri = currentUri ?: return@clickable
                            scope.launch {
                                findingCropEdges = true
                                try {
                                    val detected = withContext(Dispatchers.Default) {
                                        val image = ScanImageProcessor.load(context, Uri.parse(uri))
                                        try { DocumentEdges.detect(image) } finally { image.recycle() }
                                    }
                                    if (detected == null) error = "No clear page edge found. Adjust the crop handles manually."
                                    else {
                                        corners = DocumentEdges.safeCropCorners(detected)
                                            .flatMap { listOf(it.first, it.second) }.toFloatArray()
                                        fullFrameSelected = false
                                        error = null
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = failure.localizedMessage ?: "The page edges could not be detected."
                                } finally {
                                    findingCropEdges = false
                                }
                            }
                        }
                    }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            if (fullFrameSelected) Icons.Default.AutoAwesome else Icons.Default.CropFree,
                            if (fullFrameSelected) "Auto detect page" else "Use full image"
                        )
                        Text(if (fullFrameSelected) "Auto Detect" else "All", fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        enabled = !busy && !findingCropEdges && currentUri != null,
                        onClick = { continueFromCrop() },
                        modifier = Modifier.weight(1.2f).height(52.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("Next", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    filterPage?.takeIf { session?.mode != "BATCH" || !showBatchAddPage }?.let { page ->
                        ScanFilterStrip(page.filterSource, page.filterId, !busy, onSelect = { filter ->
                            val draft = session ?: return@ScanFilterStrip
                            perform {
                                session = withContext(Dispatchers.Default) { drafts.applyFilter(draft, index, filter) }
                                text = ""
                            }
                        })
                    }
                    if (session?.mode in listOf("BATCH", "SLIDES")) {
                        Row(
                            Modifier.fillMaxWidth().height(58.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            BatchToolButton("Retake", Icons.Default.PhotoCamera, !busy && !showBatchAddPage) { retakeBatchPage() }
                            BatchToolButton("Left", Icons.AutoMirrored.Filled.RotateLeft, !busy && currentUri != null && !showBatchAddPage) { rotatePage(-90) }
                            BatchToolButton("Crop", Icons.Default.Crop, !busy && currentUri != null && !showBatchAddPage) {
                                corners = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
                                fullFrameSelected = true
                                cropping = true
                                detectCropEdges()
                            }
                            FilledIconButton(
                                enabled = !busy && currentUri != null,
                                onClick = { saveDocument() },
                                modifier = Modifier.size(48.dp)
                            ) { Icon(Icons.Default.Check, "Finish batch") }
                        }
                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        val modeAction = when (session?.mode) {
                            "RESTORE_PHOTO" -> "Restore photo"
                            "SMART_ERASE" -> "Erase area"
                            "COUNTCAM" -> "Count objects"
                            "GREETING_CARD" -> "Greeting card"
                            "ID_PHOTO" -> "ID photo"
                            "SCAN_CODE" -> "Read code"
                            "TRANSLATE" -> "Translate scan"
                            "SLIDES" -> "Export PowerPoint"
                            else -> null
                        }
                    val actions = (listOfNotNull(modeAction) + listOf("Rotate", "Draw / sign", "OCR", "Sign", "More")).distinct()
                        items(actions.size) { number ->
                            val action = actions[number]
                            Column(Modifier.width(58.dp).clickable(enabled = !busy && currentUri != null) {
                                when (action) {
                                    "Restore photo" -> edit { PageTools.restorePhoto(it) }
                                    "Erase area" -> { erasing = true; markup = true }
                                    "Count objects" -> counting = true
                                    "Greeting card" -> greeting = true
                                    "ID photo" -> {
                                        val size = selectedIdPhotoDimensions(context)
                                        edit { PageTools.idPhoto(it, size.first, size.second) }
                                    }
                                    "Translate scan" -> extract(false)
                                    "Export PowerPoint" -> office("pptx")
                                    "Read code" -> perform {
                                        val image = withContext(Dispatchers.IO) { ScanImageProcessor.load(context, Uri.parse(checkNotNull(currentUri))) }
                                        try { text = LanguageTools.codes(image).joinToString("\n\n"); showText = true; if (text.isBlank()) error = "No QR or barcode found." }
                                        finally { image.recycle() }
                                    }
                                    "Crop" -> { corners = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f); cropping = true }
                                    "Rotate" -> rotatePage(-90)
                                    "No shadow" -> edit { PageTools.removeShadows(it) }
                                    "Draw / sign" -> markupMenu = true
                                    "Sign" -> markup = true
                                    "OCR" -> extract(false)
                                    "Add pages" -> gallery.launch("image/*")
                                    "More" -> more = true
                                    else -> edit { ScanImageProcessor.filter(it, when (action) {
                                        "Color" -> ScanFilter.MAGIC_PRO
                                        "B&W" -> ScanFilter.BLACK_WHITE
                                        "Grayscale" -> ScanFilter.GRAYSCALE
                                        else -> ScanFilter.LIGHTEN
                                    }) }
                                }
                            }, horizontalAlignment = Alignment.CenterHorizontally) {
                                val icon = when (action) {
                                    "Rotate" -> Icons.AutoMirrored.Filled.RotateLeft
                                    "Draw / sign" -> Icons.Default.Brush
                                    "OCR" -> Icons.Default.TextFields
                                    "Sign" -> Icons.Default.Draw
                                    else -> Icons.Default.MoreHoriz
                                }
                                Icon(icon, contentDescription = action, modifier = Modifier.padding(top = 8.dp).size(22.dp))
                                Text(when (action) { "Draw / sign" -> "Markup"; "OCR" -> "Extract text"; "Rotate" -> "Left"; else -> action },
                                    fontSize = 9.sp, maxLines = 1, modifier = Modifier.padding(vertical = 5.dp))
                            }
                        }
                    }
                    }
                    val draft = session
                    if (draft != null && (draft.pages.size > 1 || draft.mode == "BATCH")) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(enabled = !busy && !showBatchAddPage && index > 0, onClick = { pageIndex = index - 1 }) { Text("Previous") }
                        Text("Page " + (if (draft.pages.isEmpty()) 0 else if (showBatchAddPage) draft.pages.size else index + 1) + " / " + draft.pages.size,
                            Modifier.align(Alignment.CenterVertically))
                        TextButton(
                            enabled = !busy && draft.mode == "BATCH" && !showBatchAddPage || !busy && !showBatchAddPage && index < draft.pages.lastIndex,
                            onClick = {
                                if (draft.mode == "BATCH" && index >= draft.pages.lastIndex) showBatchAddPage = true
                                else if (index < draft.pages.lastIndex) pageIndex = index + 1
                            }
                        ) { Text(if (draft.mode == "BATCH" && index >= draft.pages.lastIndex) "Add page" else "Next") }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (showText) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Recognized text", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${text.trim().split(Regex("\\s+")).count { it.isNotBlank() }} words · ${text.length} characters",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(enabled = !busy, onClick = { extract(false) }) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Scan again")
                        }
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            translatedText = ""
                        },
                        placeholder = { Text("Run OCR to recognize text from this page.") },
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                        enabled = !busy,
                        shape = MaterialTheme.shapes.large,
                        supportingText = { Text("Review and edit the extracted text before copying, sharing, or translating.") }
                    )
                    if (translatedText.isNotBlank()) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Translation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        translationLanguages.firstOrNull { it.code == targetLanguage }?.label ?: targetLanguage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = {
                                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                        .setPrimaryClip(ClipData.newPlainText("Translated text", translatedText))
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy translated text")
                                }
                            }
                            TextButton(
                                modifier = Modifier.align(Alignment.End),
                                onClick = {
                                    val replacement = translatedText
                                    text = replacement
                                    translatedText = ""
                                    session?.id?.let { draftId -> scope.launch(Dispatchers.IO) { drafts.writeText(draftId, replacement) } }
                                }
                            ) { Text("Use as document text") }
                        }
                        OutlinedTextField(
                            value = translatedText,
                            onValueChange = { translatedText = it },
                            label = { Text("Translated text · editable") },
                            modifier = Modifier.fillMaxWidth().height(112.dp),
                            enabled = !busy
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        item { AssistChip(onClick = { languageDialog = true }, enabled = !busy,
                            label = { Text("Language · $ocrLanguage") }, leadingIcon = { Icon(Icons.Default.Language, null) }) }
                        item { AssistChip(onClick = { extract(true) }, enabled = !busy,
                            label = { Text("All pages") }, leadingIcon = { Icon(Icons.Default.AutoAwesome, null) }) }
                        item { AssistChip(onClick = {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Document text", text))
                        }, enabled = text.isNotBlank(), label = { Text("Copy") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) }) }
                        item { AssistChip(onClick = { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share text")) },
                            enabled = text.isNotBlank(), label = { Text("Share") }, leadingIcon = { Icon(Icons.Default.Share, null) }) }
                        item { AssistChip(onClick = { translationLanguagePicker = null; translate = true }, enabled = !busy && text.isNotBlank(),
                            label = { Text("Translate") }, leadingIcon = { Icon(Icons.Default.Translate, null) }) }
                        item { AssistChip(onClick = { office("docx") }, enabled = !busy && text.isNotBlank(), label = { Text("Word") }, leadingIcon = { Icon(Icons.Default.Description, null) }) }
                        item { AssistChip(onClick = { office("xlsx") }, enabled = !busy && text.isNotBlank(), label = { Text("Excel") }, leadingIcon = { Icon(Icons.Default.TableChart, null) }) }
                        item { AssistChip(onClick = { perform { text = text + "\n= " + FormulaCalculator.evaluate(text) } }, enabled = !busy && text.isNotBlank(), label = { Text("Calculate") }, leadingIcon = { Icon(Icons.Default.Calculate, null) }) }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                val image = preview
                if (showBatchAddPage && session?.mode == "BATCH") {
                    BatchAddPagePlaceholder(
                        onClick = {
                            showBatchAddPage = false
                            onContinueBatch()
                        }
                    )
                } else if (image == null) {
                    if (rotatingPage) Spacer(Modifier.fillMaxSize())
                    else if (busy || currentUri != null) CircularProgressIndicator()
                    else Text("Add a page to start editing.", color = Color.White)
                } else if (cropping) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        rotationZ = rotatePreview.value
                        val radians = rotatePreview.value * (Math.PI / 180.0)
                        val cosine = abs(cos(radians)).toFloat()
                        val sine = abs(sin(radians)).toFloat()
                        val rotatedWidth = size.width * cosine + size.height * sine
                        val rotatedHeight = size.height * cosine + size.width * sine
                        val fitScale = minOf(1f, size.width / rotatedWidth, size.height / rotatedHeight)
                        scaleX = fitScale
                        scaleY = fitScale
                        clip = false
                    }) {
                        CropPreview(image, corners, findingCropEdges) { if (!findingCropEdges) corners = it }
                    }
                }
                else Image((if (comparing) comparison ?: image else image).asImageBitmap(), "Current document page",
                    Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 28.dp), contentScale = ContentScale.Fit)
                if (!cropping && !showBatchAddPage && image != null) {
                    Text("Compare", color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                            .background(Color(0xCC303036), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .pointerInput(Unit) {
                                detectTapGestures(onPress = {
                                    comparing = true
                                    try { tryAwaitRelease() } finally { comparing = false }
                                })
                            }.padding(horizontal = 12.dp, vertical = 6.dp))
                }
                val scanningPage = extractingText || processingStage == "Cropping image…" || processingStage == "Enhancing image…"
                if (scanningPage && image != null) {
                    TextScanBeam(image.width, image.height, Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 28.dp))
                } else if (busy && !rotatingPage && !extractingText) CircularProgressIndicator()
            }
            if (cropping && session?.mode == "BATCH") {
                Text(
                    "Drag the handles to adjust the borders. You can also do this later using the Crop tool.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }
    }
    if (renaming) AlertDialog(onDismissRequest = { renaming = false }, title = { Text("Document name") },
        text = { OutlinedTextField(title, { title = it.take(120) }, singleLine = true) },
        confirmButton = { TextButton(onClick = {
            renaming = false
            val draft = session
            if (draft != null) updatePages(draft.copy(title = title))
        }) { Text("Done") } })
    if (markupMenu) ModalBottomSheet(onDismissRequest = { markupMenu = false }) {
        Text("Markup", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
        @Composable fun MarkupAction(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
            Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(28.dp))
                Column(Modifier.padding(start = 18.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        MarkupAction("Add text", "Place a text label on this page", Icons.Default.TextFields) {
            markupMenu = false; markupText = ""; addTextDialog = true
        }
        MarkupAction("Smart Erase", "Paint over marks on a plain paper area", Icons.Default.AutoFixHigh) {
            markupMenu = false; erasing = true; smudging = false; markup = true
        }
        MarkupAction("Smudge", "Soften or blur a small selected area", Icons.Default.Brush) {
            markupMenu = false; erasing = false; smudging = true; markup = true
        }
        Spacer(Modifier.navigationBarsPadding().height(12.dp))
    }
    if (addTextDialog) AlertDialog(
        onDismissRequest = { addTextDialog = false },
        title = { Text("Add text to page") },
        text = { OutlinedTextField(markupText, { markupText = it }, label = { Text("Text") }, minLines = 2) },
        confirmButton = { TextButton(enabled = markupText.isNotBlank(), onClick = {
            addTextDialog = false
            val label = markupText.trim()
            edit { drawTextMarkup(it, label) }
        }) { Text("Add text") } },
        dismissButton = { TextButton(onClick = { addTextDialog = false }) { Text("Cancel") } }
    )
    if (markup && preview != null) MarkupDialog(preview!!, onDismiss = { markup = false; erasing = false; smudging = false }, onApply = { strokes, eraseTool ->
        markup = false
        val erase = erasing
        val smudge = smudging
        erasing = false
        smudging = false
        if (erase && session?.mode == "SMART_ERASE") applySmartEraseAndSave(strokes, eraseTool)
        else edit { if (erase) if (eraseTool == "Handwriting") smudgeMarkedArea(it, strokes) else eraseMarkedArea(it, strokes) else if (smudge) smudgeMarkedArea(it, strokes) else drawMarkup(it, strokes) }
    }, eraseMode = erasing, smudgeMode = smudging)
    if (counting && preview != null) CountDialog(preview!!, onDismiss = { counting = false }, onApply = { points ->
        counting = false
        edit { drawCount(it, points) }
    })
    if (languageDialog) AlertDialog(
        onDismissRequest = { languageDialog = false },
        title = { Text("Recognition language") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Choose languages present in this scan. Add more offline models from Tools → OCR.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(installedOcrLanguages, key = { it }) { code ->
                        val label = when (code) {
                            "eng+ben" -> "English + বাংলা"
                            "eng" -> "English"
                            "ben" -> "বাংলা · Bengali"
                            else -> "$code · installed"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { ocrLanguage = code },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = ocrLanguage == code, onClick = { ocrLanguage = code })
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                                Text(code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = customOcrLanguage,
                    onValueChange = { customOcrLanguage = it.trim().lowercase() },
                    label = { Text("Other installed language code") },
                    supportingText = { Text("Example: hin or eng+hin") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    enabled = customOcrLanguage.matches(Regex("[a-z_]{3,16}(\\+[a-z_]{3,16})*")),
                    onClick = { ocrLanguage = customOcrLanguage; customOcrLanguage = "" }
                ) { Text("Use custom code") }
            }
        },
        confirmButton = { TextButton(onClick = { languageDialog = false }) { Text("Done") } }
    )
    if (greeting) AlertDialog(onDismissRequest = { greeting = false }, title = { Text("Greeting card") },
        text = { OutlinedTextField(greetingText, { greetingText = it }, label = { Text("Your message") }) },
        confirmButton = { TextButton(onClick = { greeting = false; edit { PageTools.greetingCard(it, greetingText) } }) { Text("Create card") } },
        dismissButton = { TextButton(onClick = { greeting = false }) { Text("Cancel") } })

    if (more) ModalBottomSheet(onDismissRequest = { more = false }) {
        val draft = session
        val actions = listOf("Crop page", "Add pages", "Undo page edit", "Reset original", "Move page earlier", "Move page later", "Delete page",
            "Split book spread", "ID layout: " + if (sideBySide) "side by side" else "stacked",
            "Timestamp", "ID photo 35 x 45 mm", "White portrait background", "Restore photo", "Erase marked area", "Count objects", "Greeting card", "Export current image", "Read QR / barcode", "Show text tools", "Export PowerPoint")
        androidx.compose.foundation.lazy.LazyColumn {
        items(actions.size) { actionIndex ->
            val action = actions[actionIndex]
            TextButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && draft != null, onClick = {
                more = false
                if (draft != null) when {
                    action == "Crop page" -> { corners = floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f); cropping = true }
                    action == "Add pages" -> gallery.launch("image/*")
                    action == "Undo page edit" -> {
                        val page = draft.pages[index]
                        val previous = page.history.lastOrNull()
                        if (previous != null) updatePages(draft.copy(pages = draft.pages.toMutableList().apply {
                            set(index, page.copy(current = previous, filterSource = previous, filterId = 0, history = page.history.dropLast(1)))
                        }))
                    }
                    action == "Reset original" -> updatePages(draft.copy(pages = draft.pages.toMutableList().apply { set(index, get(index).copy(current = get(index).original, filterSource = get(index).original, filterId = 0, history = emptyList())) }))
                    action.startsWith("Move page") -> {
                        val target = if (action.endsWith("earlier")) index - 1 else index + 1
                        if (target in draft.pages.indices) {
                            updatePages(draft.copy(pages = draft.pages.toMutableList().apply { add(target, removeAt(index)) }))
                            pageIndex = target
                        }
                    }
                    action == "Delete page" -> updatePages(draft.copy(pages = draft.pages.filterIndexed { position, _ -> position != index }))
                    action == "Split book spread" -> perform {
                        session = withContext(Dispatchers.IO) {
                            val bitmap = ScanImageProcessor.load(context, Uri.parse(draft.pages[index].current))
                            val halves = PageTools.splitBook(bitmap)
                            try {
                                var updated: ScanDraft = draft
                                halves.forEach { updated = drafts.appendBitmap(draft.id, it) }
                                val replacement = updated.pages.take(draft.pages.size).toMutableList().apply {
                                    removeAt(index); addAll(index, updated.pages.drop(draft.pages.size))
                                }
                                updated.copy(pages = replacement).also { drafts.write(it) }
                            } finally { halves.forEach { it.recycle() }; bitmap.recycle() }
                        }
                    }
                    action.startsWith("ID layout:") -> { sideBySide = !sideBySide; error = "ID cards are placed on one A4 sheet when you save." }
                    action == "White portrait background" -> edit { LanguageTools.portraitBackground(it) }
                    action == "Restore photo" -> edit { PageTools.restorePhoto(it) }
                    action == "Erase marked area" -> { erasing = true; markup = true }
                    action == "Count objects" -> counting = true
                    action == "Greeting card" -> greeting = true
                    action == "Export current image" -> {
                        currentUri?.let { uri -> exporter(File(checkNotNull(Uri.parse(uri).path)), title + "_page_" + (index + 1) + ".jpg", "image/jpeg") }
                    }
                    action == "Timestamp" -> edit { PageTools.stamp(it) }
                    action.startsWith("ID photo") -> {
                        val size = selectedIdPhotoDimensions(context)
                        edit { PageTools.idPhoto(it, size.first, size.second) }
                    }
                    action == "Read QR / barcode" -> perform {
                        val bitmap = withContext(Dispatchers.IO) { ScanImageProcessor.load(context, Uri.parse(draft.pages[index].current)) }
                        try { text = LanguageTools.codes(bitmap).joinToString("\n\n"); showText = true; if (text.isEmpty()) error = "No barcode was found." }
                        finally { bitmap.recycle() }
                    }
                    action == "Show text tools" -> showText = true
                    action == "Export PowerPoint" -> office("pptx")
                }
            }) { Text(action) }
        }
        }
    }
    if (showDiscardConfirmation) AlertDialog(
        onDismissRequest = { if (!discarding) showDiscardConfirmation = false },
        title = { Text("Discard this scan?") },
        text = { Text("Your captured image has not been saved. Are you sure you want to discard it?") },
        confirmButton = {
            TextButton(enabled = !discarding, onClick = {
                showDiscardConfirmation = false
                discarding = true
                scope.launch {
                    session?.id?.let { id -> withContext(Dispatchers.IO) { drafts.delete(id) } }
                    onNavigateBack()
                }
            }) { Text("Discard", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(enabled = !discarding, onClick = { showDiscardConfirmation = false }) { Text("Cancel") }
        }
    )
    if (showBatchRetakeConfirmation) AlertDialog(
        onDismissRequest = { if (!discarding) showBatchRetakeConfirmation = false },
        title = { Text("Retake this page?") },
        text = { Text("This page will be removed from the batch and the camera will reopen.") },
        confirmButton = {
            TextButton(enabled = !discarding, onClick = {
                showBatchRetakeConfirmation = false
                val draft = session ?: return@TextButton
                discarding = true
                scope.launch {
                    try {
                        val updated = draft.copy(pages = draft.pages.dropLast(1))
                        withContext(Dispatchers.IO) { drafts.write(updated) }
                        session = updated
                        onNavigateBack()
                    } finally { discarding = false }
                }
            }) { Text("Retake") }
        },
        dismissButton = { TextButton(onClick = { showBatchRetakeConfirmation = false }) { Text("Cancel") } }
    )
    if (translate) {
        val pickerField = translationLanguagePicker
        val selectedCode = when (pickerField) {
            TranslationLanguageField.SOURCE -> sourceLanguage
            TranslationLanguageField.TARGET -> targetLanguage
            null -> ""
        }
        val visibleLanguages = remember(translationLanguageSearch, translationLanguages) {
            val query = translationLanguageSearch.trim()
            if (query.isBlank()) translationLanguages
            else translationLanguages.filter {
                it.label.contains(query, ignoreCase = true) || it.code.contains(query, ignoreCase = true)
            }
        }
        AlertDialog(
            onDismissRequest = {
                if (pickerField != null) {
                    translationLanguagePicker = null
                    translationLanguageSearch = ""
                } else translate = false
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.Translate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(when (pickerField) {
                        TranslationLanguageField.SOURCE -> "Choose source language"
                        TranslationLanguageField.TARGET -> "Choose target language"
                        null -> "Translate text"
                    })
                }
            },
            text = {
                if (pickerField != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = translationLanguageSearch,
                            onValueChange = { translationLanguageSearch = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Search languages") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
                        )
                        if (visibleLanguages.isEmpty()) {
                            Text("No languages match your search.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                items(visibleLanguages, key = { it.code }) { language ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                when (pickerField) {
                                                    TranslationLanguageField.SOURCE -> sourceLanguage = language.code
                                                    TranslationLanguageField.TARGET -> targetLanguage = language.code
                                                }
                                                translatedText = ""
                                                translationLanguagePicker = null
                                                translationLanguageSearch = ""
                                            }
                                            .padding(horizontal = 6.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(language.label, style = MaterialTheme.typography.bodyLarge)
                                            Text(language.code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (language.code == selectedCode) {
                                            Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            "Translate the recognized text on your device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(
                                onClick = { translationLanguagePicker = TranslationLanguageField.SOURCE; translationLanguageSearch = "" },
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(horizontalAlignment = Alignment.Start) {
                                    Text("FROM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        translationLanguages.firstOrNull { it.code == sourceLanguage }?.label ?: sourceLanguage,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    val oldSource = sourceLanguage
                                    sourceLanguage = targetLanguage
                                    targetLanguage = oldSource
                                    translatedText = ""
                                },
                                enabled = sourceLanguage != targetLanguage
                            ) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = "Swap languages")
                            }
                            OutlinedButton(
                                onClick = { translationLanguagePicker = TranslationLanguageField.TARGET; translationLanguageSearch = "" },
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(horizontalAlignment = Alignment.Start) {
                                    Text("TO", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        translationLanguages.firstOrNull { it.code == targetLanguage }?.label ?: targetLanguage,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (sourceLanguage == targetLanguage) {
                            Text("Choose two different languages to translate.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("TEXT PREVIEW", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text.ifBlank { "Run OCR first to recognize text from this scan." }.take(220).let {
                                        if (text.length > 220) "$it…" else it
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Wi-Fi only for downloads", style = MaterialTheme.typography.bodyMedium)
                                Text("Language models download on first use.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
                        }
                    }
                }
            },
            confirmButton = {
                if (pickerField == null) {
                    TextButton(
                        enabled = !busy && text.isNotBlank() && sourceLanguage != targetLanguage,
                        onClick = {
                            val sourceText = text
                            val from = sourceLanguage
                            val to = targetLanguage
                            val requireWifi = wifiOnly
                            translatedText = ""
                            translationLanguagePicker = null
                            translate = false
                            perform {
                                processingStage = "Preparing translation model…"
                                translatedText = LanguageTools.translate(sourceText, from, to, requireWifi) { stage ->
                                    processingStage = stage
                                }
                            }
                        }
                    ) { Text("Translate") }
                } else {
                    TextButton(onClick = { translationLanguagePicker = null; translationLanguageSearch = "" }) { Text("Done") }
                }
            },
            dismissButton = {
                if (pickerField == null) {
                    TextButton(onClick = { translate = false }) { Text("Cancel") }
                } else {
                    TextButton(onClick = { translationLanguagePicker = null; translationLanguageSearch = "" }) { Text("Back") }
                }
            }
        )
    }
}

@Composable
private fun TextScanBeam(imageWidth: Int, imageHeight: Int, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "textScanBeam")
    val progress by transition.animateFloat(
        initialValue = -.04f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1450, easing = LinearEasing), RepeatMode.Restart),
        label = "textScanProgress"
    )
    val accent = MaterialTheme.colorScheme.secondary
    Canvas(modifier) {
        if (imageWidth <= 0 || imageHeight <= 0) return@Canvas
        val ratio = imageWidth.toFloat() / imageHeight
        val pageWidth = min(size.width, size.height * ratio)
        val pageHeight = pageWidth / ratio
        val left = (size.width - pageWidth) / 2f
        val top = (size.height - pageHeight) / 2f
        val scanY = top + pageHeight * progress
        val halfBand = 34.dp.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, accent.copy(alpha = .10f), accent.copy(alpha = .25f), accent.copy(alpha = .10f), Color.Transparent),
                startY = scanY - halfBand,
                endY = scanY + halfBand
            ),
            topLeft = Offset(left, scanY - halfBand),
            size = androidx.compose.ui.geometry.Size(pageWidth, halfBand * 2)
        )
        drawLine(accent.copy(alpha = .48f), Offset(left, scanY + 2.dp.toPx()), Offset(left + pageWidth, scanY + 2.dp.toPx()), 8.dp.toPx())
        drawLine(accent, Offset(left, scanY), Offset(left + pageWidth, scanY), 1.6.dp.toPx())
        val dotRadius = 1.4.dp.toPx()
        for (i in 0..10) {
            val x = left + pageWidth * i / 10f
            drawCircle(accent.copy(alpha = if (i % 2 == 0) .62f else .32f), dotRadius, Offset(x, scanY - 5.dp.toPx()))
        }
    }
}

@Composable
private fun CropPreview(bitmap: Bitmap, corners: FloatArray, isScanning: Boolean, onCornersChange: (FloatArray) -> Unit) {
    val currentCorners by rememberUpdatedState(corners)
    val updateCorners by rememberUpdatedState(onCornersChange)
    val accent = MaterialTheme.colorScheme.secondary
    val transition = rememberInfiniteTransition(label = "cropEdgeScan")
    val scanProgress by transition.animateFloat(
        initialValue = 0.04f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "cropEdgeScanProgress"
    )
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val ratio = bitmap.width.toFloat() / bitmap.height
        val imageWidth = min(maxWidth.value * .92f, maxHeight.value * .82f * ratio).dp
        val imageHeight = (imageWidth.value / ratio).dp
        Box(Modifier.size(imageWidth, imageHeight).align(Alignment.Center)) {
            Image(bitmap.asImageBitmap(), "Document to crop", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.fillMaxSize().pointerInput(bitmap) {
                var handle = -1
                detectDragGestures(
                    onDragStart = { position ->
                        val vertices = (0..3).map { index ->
                            Offset(currentCorners[index * 2] * size.width, currentCorners[index * 2 + 1] * size.height)
                        }
                        val anchors = vertices + listOf(
                            Offset((vertices[0].x + vertices[1].x) / 2f, (vertices[0].y + vertices[1].y) / 2f),
                            Offset((vertices[1].x + vertices[2].x) / 2f, (vertices[1].y + vertices[2].y) / 2f),
                            Offset((vertices[2].x + vertices[3].x) / 2f, (vertices[2].y + vertices[3].y) / 2f),
                            Offset((vertices[3].x + vertices[0].x) / 2f, (vertices[3].y + vertices[0].y) / 2f)
                        )
                        handle = anchors.indices.minByOrNull { index -> (anchors[index] - position).getDistance() } ?: -1
                        if (handle >= 0 && (anchors[handle] - position).getDistance() > 64.dp.toPx()) handle = -1
                    },
                    onDragEnd = { handle = -1 },
                    onDragCancel = { handle = -1 },
                    onDrag = { change, delta ->
                        if (handle >= 0) {
                            change.consume()
                            val updated = currentCorners.copyOf()
                            fun moveCorner(index: Int, dx: Float, dy: Float) {
                                updated[index * 2] = (updated[index * 2] + dx).coerceIn(0f, 1f)
                                updated[index * 2 + 1] = (updated[index * 2 + 1] + dy).coerceIn(0f, 1f)
                            }
                            val dx = delta.x / size.width
                            val dy = delta.y / size.height
                            when (handle) {
                                in 0..3 -> moveCorner(handle, dx, dy)
                                4 -> { moveCorner(0, 0f, dy); moveCorner(1, 0f, dy) }
                                5 -> { moveCorner(1, dx, 0f); moveCorner(2, dx, 0f) }
                                6 -> { moveCorner(2, 0f, dy); moveCorner(3, 0f, dy) }
                                7 -> { moveCorner(3, dx, 0f); moveCorner(0, dx, 0f) }
                            }
                            updateCorners(updated)
                        }
                    })
            }) {
                val points = (0..3).map { Offset(corners[it * 2] * size.width, corners[it * 2 + 1] * size.height) }
                val outline = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                    close()
                }
                val mask = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addPath(outline)
                }
                drawPath(mask, Color.Black.copy(alpha = 0.55f))
                if (isScanning) clipPath(outline) {
                    val scanY = size.height * scanProgress
                    drawLine(accent.copy(alpha = 0.16f), Offset(0f, scanY), Offset(size.width, scanY), 18.dp.toPx())
                    drawLine(accent, Offset(0f, scanY), Offset(size.width, scanY), 1.5.dp.toPx())
                }
                drawPath(outline, accent, style = Stroke(2.dp.toPx()))
                val handleWidth = 26.dp.toPx()
                val handleHeight = 9.dp.toPx()
                (0..3).forEach { index ->
                    val first = points[index]
                    val second = points[(index + 1) % 4]
                    val center = Offset((first.x + second.x) / 2f, (first.y + second.y) / 2f)
                    rotate(if (index % 2 == 0) 0f else 90f, center) {
                        val topLeft = Offset(center.x - handleWidth / 2f, center.y - handleHeight / 2f)
                        val handleSize = androidx.compose.ui.geometry.Size(handleWidth, handleHeight)
                        drawRoundRect(Color.White, topLeft, handleSize, CornerRadius(handleHeight / 2f))
                        drawRoundRect(accent, topLeft, handleSize, CornerRadius(handleHeight / 2f), style = Stroke(1.5.dp.toPx()))
                    }
                }
                points.forEach {
                    drawCircle(accent, 9.dp.toPx(), it)
                    drawCircle(Color.White, 6.dp.toPx(), it)
                }
            }
        }
    }
}

@Composable
private fun RowScope.BatchToolButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
    Column(
        Modifier.weight(1f).fillMaxHeight().clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(23.dp))
        Text(label, color = tint, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun BatchAddPagePlaceholder(onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .72f)
    val accent = MaterialTheme.colorScheme.secondary
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth(.82f).fillMaxHeight(.86f)) {
            val inset = 1.dp.toPx()
            drawRect(
                color = outline,
                topLeft = Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2),
                style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())))
            )
            val corner = 18.dp.toPx()
            val stroke = 2.5.dp.toPx()
            listOf(
                Offset(inset, inset) to Offset(inset + corner, inset),
                Offset(inset, inset) to Offset(inset, inset + corner),
                Offset(size.width - inset, inset) to Offset(size.width - inset - corner, inset),
                Offset(size.width - inset, inset) to Offset(size.width - inset, inset + corner),
                Offset(inset, size.height - inset) to Offset(inset + corner, size.height - inset),
                Offset(inset, size.height - inset) to Offset(inset, size.height - inset - corner),
                Offset(size.width - inset, size.height - inset) to Offset(size.width - inset - corner, size.height - inset),
                Offset(size.width - inset, size.height - inset) to Offset(size.width - inset, size.height - inset - corner)
            ).forEach { (start, end) -> drawLine(outline, start, end, stroke) }
        }
        Column(
            Modifier.clickable(onClick = onClick).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Default.AddAPhoto, contentDescription = null, tint = accent, modifier = Modifier.size(58.dp))
            Text("Add Page", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun selectedIdPhotoDimensions(context: Context): Pair<Int, Int> {
    val preferences = context.getSharedPreferences("scanner_settings", Context.MODE_PRIVATE)
    val savedWidth = preferences.getInt("id_photo_width_mm", -1)
    val savedHeight = preferences.getInt("id_photo_height_mm", -1)
    if (savedWidth in 10..300 && savedHeight in 10..300) return savedWidth to savedHeight
    val selected = preferences
        .getString("id_photo_size", "25x35mm")
        .orEmpty()
    val numericSize = Regex("(\\d+)x(\\d+)").find(selected)
    if (numericSize != null) {
        return numericSize.groupValues[1].toInt() to numericSize.groupValues[2].toInt()
    }
    return when (selected) {
        "US Visa", "US Passport", "India Visa" -> 51 to 51
        "India Passport" -> 35 to 45
        "Malaysia Visa" -> 35 to 50
        else -> 35 to 45
    }
}
