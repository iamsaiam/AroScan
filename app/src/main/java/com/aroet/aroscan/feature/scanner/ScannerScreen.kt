package com.aroet.aroscan.feature.scanner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.ImageFormat
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.SystemClock
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aroet.aroscan.core.designsystem.components.AroCameraOverlay
import com.aroet.aroscan.core.designsystem.components.AroShutterButton
import com.aroet.aroscan.core.designsystem.components.CameraXPreviewView
import com.aroet.aroscan.core.designsystem.components.CameraBarcodeResult
import com.aroet.aroscan.core.designsystem.components.DocumentThumbnail
import com.aroet.aroscan.core.designsystem.theme.LocalAroBrandTheme
import com.aroet.aroscan.core.scanning.BookDetection
import com.aroet.aroscan.core.scanning.BookProcessor
import com.aroet.aroscan.core.scanning.DocumentEdges
import com.aroet.aroscan.core.scanning.PageTools
import com.aroet.aroscan.core.scanning.ScanDraft
import com.aroet.aroscan.core.scanning.ScanDraftStore
import com.aroet.aroscan.core.scanning.ScanImageProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    initialModeName: String = "SINGLE",
    onNavigateBack: () -> Unit,
    onCaptureComplete: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onOpenIdCardPicker: () -> Unit = {}
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val scanBrand = LocalAroBrandTheme.current
    val store = remember { ScanDraftStore(context.applicationContext) }
    val preferences = remember { context.getSharedPreferences("scanner_settings", Context.MODE_PRIVATE) }
    val active = remember { AtomicBoolean(true) }
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val availableResolutions = remember(context, granted) { cameraJpegResolutions(context) }
    var selectedResolutionKey by rememberSaveable {
        mutableStateOf(preferences.getString("capture_resolution", "") ?: "")
    }
    val selectedResolution = availableResolutions.firstOrNull { resolutionKey(it) == selectedResolutionKey }
        ?: availableResolutions.minByOrNull { kotlin.math.abs(it.width.toLong() * it.height - 8_000_000L) }
    val capture = remember(selectedResolution) {
        val builder = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        selectedResolution?.let { size ->
            builder.setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                    )
                    .build()
            )
        }
        builder.build()
    }
    val sound = remember { runCatching { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }.getOrNull() }

    val initial = CameraScanMode.entries.firstOrNull {
        it.name.equals(initialModeName, true) || it.title.equals(initialModeName, true)
    } ?: when (initialModeName.lowercase()) {
        "ocr" -> CameraScanMode.EXTRACT_TEXT
        "book" -> CameraScanMode.BOOK
        else -> CameraScanMode.SINGLE
    }
    var mode by rememberSaveable { mutableStateOf(initial) }
    var draftId by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf<ScanDraft?>(null) }
    var scannerInitialized by remember { mutableStateOf(false) }
    val currentDraftId = rememberUpdatedState(draftId)
    val currentMode = rememberUpdatedState(mode)
    val scannerInitializedState = rememberUpdatedState(scannerInitialized)
    var busy by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var flash by rememberSaveable { mutableIntStateOf(0) } // 0: Auto, 1: On, 2: Off
    var auto by rememberSaveable { mutableStateOf(preferences.getBoolean("auto_capture", true)) }
    val idDocumentCategory = remember { preferences.getString("id_document_category", "ID Card") ?: "ID Card" }
    var bothSides by rememberSaveable { mutableStateOf(idDocumentCategory in listOf("ID Card", "Driver License", "Bank Card")) }
    var error by remember { mutableStateOf<String?>(null) }
    var scanCodeResult by remember { mutableStateOf<CameraBarcodeResult?>(null) }
    var scanCodeLocked by remember { mutableStateOf(false) }
    var selectedIdPhotoSize by rememberSaveable {
        mutableStateOf(preferences.getString("id_photo_size", "25x35mm") ?: "25x35mm")
    }
    var showIdPhotoSizes by rememberSaveable { mutableStateOf(false) }
    fun selectIdPhotoSize(name: String) {
        selectedIdPhotoSize = name
        val option = idPhotoSizes.firstOrNull { it.name == name }
        preferences.edit().apply {
            putString("id_photo_size", name)
            option?.let {
                putInt("id_photo_width_mm", it.widthMm)
                putInt("id_photo_height_mm", it.heightMm)
            }
        }.apply()
    }

    // Edge & Book live detection states
    var detected by remember { mutableStateOf(false) }
    var previousCorners by remember { mutableStateOf<List<Pair<Float, Float>>?>(null) }
    var stableFrames by remember { mutableIntStateOf(0) }
    var armed by remember { mutableStateOf(true) }
    var lastCapture by remember { mutableLongStateOf(0L) }
    var slideGoodFrames by remember { mutableIntStateOf(0) }
    var slideMissingFrames by remember { mutableIntStateOf(0) }
    var bookDetection by remember { mutableStateOf<BookDetection?>(null) }
    var previousBookDetection by remember { mutableStateOf<BookDetection?>(null) }

    // vFlat Book Scan Options & Settings
    var bookTwoPages by rememberSaveable { mutableStateOf(true) }
    var bookAutoCrop by rememberSaveable { mutableStateOf(true) }
    var bookFlatten by rememberSaveable { mutableStateOf(true) }
    var bookRemoveFingers by rememberSaveable { mutableStateOf(true) }
    var bookEnhanceColors by rememberSaveable { mutableStateOf(true) }
    var bookOrderLeftToRight by rememberSaveable { mutableStateOf(true) }
    var bookShutterSound by rememberSaveable { mutableStateOf(true) }
    var bookTimerSeconds by rememberSaveable { mutableIntStateOf(0) } // 0, 3, 5, 7
    var countdownRemaining by remember { mutableIntStateOf(0) }
    var timerJob by remember { mutableStateOf<Job?>(null) }
    var showBookSettingsSheet by remember { mutableStateOf(false) }
    var showModeDropdown by remember { mutableStateOf(false) }
    var showOptionsMenu by remember { mutableStateOf(false) }
    var showResolutionPicker by remember { mutableStateOf(false) }
    var showAllResolutionModes by remember { mutableStateOf(false) }
    var showFlashPicker by remember { mutableStateOf(false) }
    var showMoreScanSettings by remember { mutableStateOf(false) }
    var orientation by rememberSaveable { mutableStateOf(preferences.getString("orientation", "Auto") ?: "Auto") }
    var grid by rememberSaveable { mutableStateOf(preferences.getBoolean("grid", false)) }
    var shutterSound by rememberSaveable { mutableStateOf(preferences.getBoolean("shutter_sound", false)) }
    var spiritLevel by rememberSaveable { mutableStateOf(preferences.getBoolean("spirit_level", false)) }
    var autoAdjustBorders by rememberSaveable { mutableStateOf(preferences.getBoolean("auto_crop", true)) }
    var adjustAfterEachScan by rememberSaveable { mutableStateOf(preferences.getBoolean("adjust_after_each_scan", true)) }
    var useSystemCamera by rememberSaveable { mutableStateOf(preferences.getBoolean("use_system_camera", false)) }
    var importFromGallery by rememberSaveable { mutableStateOf(preferences.getBoolean("import_from_gallery", false)) }
    var saveScansToGallery by rememberSaveable { mutableStateOf(preferences.getBoolean("save_scans_to_gallery", false)) }
    var systemCameraUri by remember { mutableStateOf<Uri?>(null) }
    var systemCameraFile by remember { mutableStateOf<File?>(null) }
    var pageAddedFlash by remember { mutableIntStateOf(0) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    fun selectResolution(size: Size) {
        selectedResolutionKey = resolutionKey(size)
        preferences.edit().putString("capture_resolution", selectedResolutionKey).apply()
    }

    fun selectFlashMode(value: Int) {
        flash = value
        showFlashPicker = false
    }

    LaunchedEffect(auto) {
        preferences.edit().putBoolean("auto_capture", auto).apply()
    }

    LaunchedEffect(orientation) {
        (context as? Activity)?.requestedOrientation = when (orientation) {
            "Portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            "Landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler(enabled = busy) { }

    DisposableEffect(owner) {
        active.set(true)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (scannerInitializedState.value) scope.launch {
                    val refreshed = withContext(Dispatchers.IO) { currentDraftId.value?.let(store::read) }
                    val nextDraft = refreshed ?: withContext(Dispatchers.IO) { store.create(currentMode.value.name) }
                    draftId = nextDraft.id
                    draft = nextDraft
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            active.set(false)
            owner.lifecycle.removeObserver(observer)
            sound?.release()
            timerJob?.cancel()
        }
    }

    LaunchedEffect(Unit) {
        draft = withContext(Dispatchers.IO) {
            draftId?.let { store.read(it) }
                ?: if (mode == CameraScanMode.SINGLE) store.create(mode.name)
                else store.latest(mode.name) ?: store.create(mode.name)
        }
        draftId = draft?.id
        scannerInitialized = true
        if (!granted) permission.launch(Manifest.permission.CAMERA)
    }

    fun receive(uris: List<Uri>, fromCamera: Boolean) {
        if (busy || uris.isEmpty()) return
        val id = draftId ?: return
        val capturedBookTwoPages = bookTwoPages
        val capturedBookAutoCrop = bookAutoCrop
        val capturedBookFlatten = bookFlatten
        val capturedBookRemoveFingers = bookRemoveFingers
        val capturedBookEnhanceColors = bookEnhanceColors
        val capturedBookLeftToRight = bookOrderLeftToRight
        busy = true
        error = null
        scope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    var latest = checkNotNull(store.read(id))
                    uris.forEach { uri ->
                        if (mode == CameraScanMode.BOOK) {
                            val originalBitmap = ScanImageProcessor.load(context, uri)
                            try {
                                val pageBitmaps = if (capturedBookTwoPages) {
                                    val (firstPage, secondPage) = BookProcessor.splitTwoPages(originalBitmap, capturedBookLeftToRight)
                                    listOf(firstPage, secondPage)
                                } else listOf(originalBitmap)
                                try {
                                    pageBitmaps.forEachIndexed { pIndex, pageBitmap ->
                                        var processed = pageBitmap
                                        try {
                                            if (capturedBookAutoCrop) {
                                                val corners = runCatching { DocumentEdges.detect(processed) }.getOrNull()
                                                val cropCoverage = corners?.takeIf { it.size == 4 }?.let { edges ->
                                                    kotlin.math.abs(edges.indices.sumOf { index ->
                                                        val current = edges[index]
                                                        val next = edges[(index + 1) % edges.size]
                                                        current.first.toDouble() * next.second - next.first.toDouble() * current.second
                                                    }).toFloat() / 2f
                                                } ?: 0f
                                                if (corners != null && corners.size == 4 && cropCoverage >= 0.28f) {
                                                    val cropped = runCatching {
                                                        ScanImageProcessor.crop(
                                                            processed,
                                                            DocumentEdges.safeCropCorners(corners, 1.006f, 1.006f)
                                                        )
                                                    }.getOrNull()
                                                    if (cropped != null) {
                                                        if (cropped !== processed) processed.recycle()
                                                        processed = cropped
                                                    }
                                                }
                                            }
                                            if (capturedBookFlatten) {
                                                val spineOnLeft = if (capturedBookTwoPages) {
                                                    if (capturedBookLeftToRight) pIndex == 1 else pIndex == 0
                                                } else BookProcessor.isSpineOnLeft(processed)
                                                val flattened = BookProcessor.dewarpAndFlatten(processed, spineOnLeft)
                                                if (flattened !== processed) processed.recycle()
                                                processed = flattened
                                            }
                                            if (capturedBookRemoveFingers) {
                                                val cleaned = BookProcessor.removeFingers(processed)
                                                if (cleaned !== processed) processed.recycle()
                                                processed = cleaned
                                            }
                                            if (capturedBookEnhanceColors) {
                                                val enhanced = BookProcessor.enhanceColors(processed)
                                                if (enhanced !== processed) processed.recycle()
                                                processed = enhanced
                                            }
                                            latest = store.appendBitmap(id, processed)
                                        } finally {
                                            if (!processed.isRecycled && processed !== originalBitmap) processed.recycle()
                                        }
                                    }
                                } finally {
                                    pageBitmaps.forEach { page ->
                                        if (page !== originalBitmap && !page.isRecycled) page.recycle()
                                    }
                                }
                            } finally {
                                if (!originalBitmap.isRecycled) originalBitmap.recycle()
                            }
                        } else {
                            latest = store.append(id, uri)
                            val index = latest.pages.lastIndex
                            if (fromCamera && autoAdjustBorders && mode != CameraScanMode.SINGLE &&
                                !(mode == CameraScanMode.BATCH && adjustAfterEachScan) &&
                                mode !in listOf(CameraScanMode.RESTORE_PHOTO, CameraScanMode.ID_PHOTO)) {
                                val bitmap = ScanImageProcessor.load(context, Uri.parse(latest.pages[index].current))
                                try {
                                    val edges = DocumentEdges.detect(bitmap)
                                    if (edges != null) {
                                        val cropped = ScanImageProcessor.crop(bitmap, edges)
                                        try { latest = store.replace(latest, index, cropped) }
                                        finally { if (cropped !== bitmap) cropped.recycle() }
                                    }
                                } finally { bitmap.recycle() }
                            }
                            if (mode == CameraScanMode.TIMESTAMP) {
                                val bitmap = ScanImageProcessor.load(context, Uri.parse(latest.pages[index].current))
                                val stamped = PageTools.stamp(bitmap)
                                try { latest = store.replace(latest, index, stamped) }
                                finally { stamped.recycle(); bitmap.recycle() }
                            }
                        }
                    }
                    latest
                }
                draft = updated

                if (saveScansToGallery && fromCamera) {
                    updated.pages.lastOrNull()?.current?.let { pageUri ->
                        runCatching {
                            val source = File(checkNotNull(Uri.parse(pageUri).path) { "Missing scan image" })
                            val values = android.content.ContentValues().apply {
                                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "AroScan_${System.currentTimeMillis()}.jpg")
                                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AroScan")
                            }
                            context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)?.let { target ->
                                context.contentResolver.openOutputStream(target)?.use { output -> source.inputStream().use { it.copyTo(output) } }
                            }
                        }
                    }
                }

                if (mode == CameraScanMode.BOOK) {
                    pageAddedFlash = if (capturedBookTwoPages) 2 else 1
                    scope.launch {
                        delay(1600)
                        pageAddedFlash = 0
                    }
                }

                val keepCapturing = fromCamera && (
                    mode == CameraScanMode.BOOK ||
                        (mode == CameraScanMode.BATCH && !adjustAfterEachScan) ||
                        (mode.isIdCard && bothSides && updated.pages.size < 2)
                    )
                if (!keepCapturing && active.get()) onCaptureComplete(id, true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.localizedMessage ?: "The image could not be added." }
            finally {
                if (fromCamera) withContext(Dispatchers.IO) {
                    uris.forEach { uri ->
                        if (uri.scheme == "file") File(uri.path ?: "").delete()
                    }
                    if (uris.contains(systemCameraUri)) {
                        systemCameraFile?.delete()
                        systemCameraFile = null
                        systemCameraUri = null
                    }
                }
                busy = false
            }
        }
    }

    val systemCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = systemCameraUri
        if (success && uri != null) receive(listOf(uri), true)
        else {
            systemCameraFile?.delete()
            systemCameraFile = null
            systemCameraUri = null
        }
    }

    fun takePhotoInternal() {
        if (busy || draft == null) return
        if (!granted) { permission.launch(Manifest.permission.CAMERA); return }
        if (useSystemCamera && mode == CameraScanMode.SINGLE) {
            val directory = File(context.filesDir, "documents").apply { mkdirs() }
            val output = File(directory, "system_scan_${UUID.randomUUID()}.jpg")
            systemCameraFile = output
            systemCameraUri = FileProvider.getUriForFile(context, "${context.packageName}.files", output)
            systemCamera.launch(checkNotNull(systemCameraUri))
            return
        }
        if (!ready) { error = "Camera is not ready. You can import an image instead."; return }

        if ((bookShutterSound && mode == CameraScanMode.BOOK) || shutterSound) {
            sound?.play(MediaActionSound.SHUTTER_CLICK)
        }

        busy = true
        error = null
        if (auto) armed = false
        lastCapture = SystemClock.elapsedRealtime()
        val directory = File(context.cacheDir, "scan_captures").apply { mkdirs() }
        val file = File(directory, UUID.randomUUID().toString() + ".jpg")
        capture.targetRotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    busy = false
                    if (active.get()) receive(listOf(Uri.fromFile(file)), true) else file.delete()
                }
                override fun onError(failure: ImageCaptureException) {
                    busy = false
                    file.delete()
                    if (active.get()) error = "Capture failed. Please try again."
                }
            }
        )
    }

    fun onShutterTrigger() {
        if (busy) return
        if (countdownRemaining > 0) {
            timerJob?.cancel()
            countdownRemaining = 0
            return
        }

        if (mode == CameraScanMode.BOOK && bookTimerSeconds > 0) {
            countdownRemaining = bookTimerSeconds
            timerJob?.cancel()
            timerJob = scope.launch {
                while (countdownRemaining > 0) {
                    delay(1000)
                    countdownRemaining--
                }
                takePhotoInternal()
            }
        } else {
            takePhotoInternal()
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        receive(uris, false)
    }
    val imageFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        receive(uris, false)
    }

    LaunchedEffect(importFromGallery) {
        if (importFromGallery) {
            delay(350)
            gallery.launch("image/*")
        }
    }

    if (showMoreScanSettings) Dialog(onDismissRequest = { showMoreScanSettings = false }) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(.72f).clip(RoundedCornerShape(18.dp))
                .background(scanBrand.subtleContainer).verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showMoreScanSettings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Text("Scan", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider(color = Color.White.copy(.1f))
            SettingsToggle("Auto Adjust Borders", "Auto adjust borders when batch scanning", autoAdjustBorders, {
                autoAdjustBorders = it; preferences.edit().putBoolean("auto_crop", it).apply()
            })
            SettingsToggle("Adjust After Each Scan", "Adjust borders when batch scanning", adjustAfterEachScan, {
                adjustAfterEachScan = it; preferences.edit().putBoolean("adjust_after_each_scan", it).apply()
            })
            SettingsToggle("Use System Camera", "Use the device camera app for single scans", useSystemCamera, {
                useSystemCamera = it; preferences.edit().putBoolean("use_system_camera", it).apply()
            })
            SettingsToggle("Import from Gallery", "Open gallery when Smart Scan starts", importFromGallery, {
                importFromGallery = it; preferences.edit().putBoolean("import_from_gallery", it).apply()
            })
            SettingsToggle("Save Scans to Gallery After Scanning", "Save captured pages in Pictures/AroScan", saveScansToGallery, {
                saveScansToGallery = it; preferences.edit().putBoolean("save_scans_to_gallery", it).apply()
            })
        }
    }

    // vFlat Book Settings Bottom Sheet (Frame 19 in video)
    if (showBookSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBookSettingsSheet = false },
            containerColor = Color(0xFF1E2225),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Book Scanner Settings",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    )
                    IconButton(onClick = { showBookSettingsSheet = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Auto-crop each page after the spread is split.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto crop pages", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Find the page edges after splitting the spread.", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = bookAutoCrop,
                        onCheckedChange = { bookAutoCrop = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = scanBrand.secondaryHighlight)
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                // 1. Shutter Sound Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (bookShutterSound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(16.dp))
                        Text("Shutter sound", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Switch(
                        checked = bookShutterSound,
                        onCheckedChange = { bookShutterSound = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = scanBrand.secondaryHighlight
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                // 2. Enhance Colors Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enhance colors", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Boosts color saturation and contrast for improved image clarity.",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = bookEnhanceColors,
                        onCheckedChange = { bookEnhanceColors = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = scanBrand.secondaryHighlight
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                // 3. Remove Fingers Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remove fingers", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Removes visible fingers from scans.",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = bookRemoveFingers,
                        onCheckedChange = { bookRemoveFingers = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = scanBrand.secondaryHighlight
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                // 4. Straighten / Dewarp Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Straighten", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Adjusts alignment for straighter results.",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = bookFlatten,
                        onCheckedChange = { bookFlatten = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = scanBrand.secondaryHighlight
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                // 5. Reading Order Selector
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Page order", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (bookOrderLeftToRight) "Standard (Left to Right 1 → 2)" else "Manga / Right to Left (2 → 1)",
                            color = scanBrand.secondaryHighlight,
                            fontSize = 12.sp
                        )
                    }
                    Row {
                        FilterChip(
                            selected = bookOrderLeftToRight,
                            onClick = { bookOrderLeftToRight = true },
                            label = { Text("1 → 2", fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = scanBrand.secondaryHighlight,
                                selectedLabelColor = Color.Black
                            )
                        )
                        Spacer(Modifier.width(6.dp))
                        FilterChip(
                            selected = !bookOrderLeftToRight,
                            onClick = { bookOrderLeftToRight = false },
                            label = { Text("2 → 1", fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = scanBrand.secondaryHighlight,
                                selectedLabelColor = Color.Black
                            )
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
            }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = {
                    if (mode == CameraScanMode.BOOK) {
                        // Highly Polished Floating Dropdown Selector Pill
                        Box(contentAlignment = Alignment.Center) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color(0xD9161B20))
                                    .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(22.dp))
                                    .clickable { showModeDropdown = true }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = when {
                                        auto -> Icons.Default.AutoAwesome
                                        bookTwoPages -> Icons.AutoMirrored.Filled.MenuBook
                                        else -> Icons.Default.Description
                                    },
                                    contentDescription = null,
                                    tint = scanBrand.secondaryHighlight,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        auto -> "Auto (1|2)"
                                        bookTwoPages -> "Two Pages (1|2)"
                                        else -> "Single Page (1)"
                                    },
                                    color = Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "Dropdown",
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            DropdownMenu(
                                expanded = showModeDropdown,
                                onDismissRequest = { showModeDropdown = false },
                                modifier = Modifier
                                    .background(Color(0xFF1E2226))
                                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.MenuBook,
                                            null,
                                            tint = if (bookTwoPages && !auto) scanBrand.secondaryHighlight else Color.White
                                        )
                                    },
                                    text = {
                                        Column {
                                            Text("Two Pages (1 | 2)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                            Text("Scan left & right pages simultaneously", color = Color.White.copy(alpha = 0.6f), fontSize = 10.5.sp)
                                        }
                                    },
                                    trailingIcon = {
                                        if (bookTwoPages && !auto) Icon(Icons.Default.Check, null, tint = scanBrand.secondaryHighlight)
                                    },
                                    onClick = {
                                        bookTwoPages = true
                                        auto = false
                                        showModeDropdown = false
                                    }
                                )

                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Description,
                                            null,
                                            tint = if (!bookTwoPages && !auto) scanBrand.secondaryHighlight else Color.White
                                        )
                                    },
                                    text = {
                                        Column {
                                            Text("Single Page (1)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                            Text("Scan one book page at a time", color = Color.White.copy(alpha = 0.6f), fontSize = 10.5.sp)
                                        }
                                    },
                                    trailingIcon = {
                                        if (!bookTwoPages && !auto) Icon(Icons.Default.Check, null, tint = scanBrand.secondaryHighlight)
                                    },
                                    onClick = {
                                        bookTwoPages = false
                                        auto = false
                                        showModeDropdown = false
                                    }
                                )

                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.AutoAwesome,
                                            null,
                                            tint = if (auto) scanBrand.secondaryHighlight else Color.White
                                        )
                                    },
                                    text = {
                                        Column {
                                            Text("Auto Detect & Capture", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                            Text("Snaps automatically when steady", color = Color.White.copy(alpha = 0.6f), fontSize = 10.5.sp)
                                        }
                                    },
                                    trailingIcon = {
                                        if (auto) Icon(Icons.Default.Check, null, tint = scanBrand.secondaryHighlight)
                                    },
                                    onClick = {
                                        auto = true
                                        armed = true
                                        stableFrames = 0
                                        showModeDropdown = false
                                    }
                                )
                            }
                        }
                    } else {
                        Text("", color = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        enabled = !busy,
                        modifier = Modifier.padding(start = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close scanner",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                actions = {
                    if (mode == CameraScanMode.BOOK) {
                        // Flash Circle Button
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0x66101418))
                                .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                                .clickable { showFlashPicker = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (flash) {
                                    1, 3 -> Icons.Default.FlashOn
                                    2 -> Icons.Default.FlashOff
                                    else -> Icons.Default.FlashAuto
                                },
                                contentDescription = "Flash mode",
                                tint = when (flash) {
                                    1, 3 -> Color(0xFFFFB800)
                                    2 -> Color.Gray
                                    else -> Color.White
                                },
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        Spacer(Modifier.width(8.dp))

                        // Timer Circle Button
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0x66101418))
                                .border(
                                    1.dp,
                                    if (bookTimerSeconds > 0) scanBrand.secondaryHighlight else Color.White.copy(alpha = 0.15f),
                                    CircleShape
                                )
                                .clickable {
                                    bookTimerSeconds = when (bookTimerSeconds) {
                                        0 -> 3
                                        3 -> 5
                                        5 -> 7
                                        else -> 0
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = "Timer",
                                tint = if (bookTimerSeconds > 0) scanBrand.secondaryHighlight else Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                            if (bookTimerSeconds > 0) {
                                Text(
                                    text = "$bookTimerSeconds",
                                    color = Color.Black,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(top = 1.dp)
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        // Book Settings Overflow (...)
                        Box(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0x66101418))
                                .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                                .clickable { showBookSettingsSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.MoreVert, "Settings", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    } else {
                        // CamScanner Top Bar Actions: Flash, HD badge, More options (⋮)
                        IconButton(onClick = { showFlashPicker = true }) {
                            Icon(
                                imageVector = when (flash) {
                                    1, 3 -> Icons.Default.FlashOn
                                    2 -> Icons.Default.FlashOff
                                    else -> Icons.Default.FlashAuto
                                },
                                contentDescription = "Flash mode",
                                tint = when (flash) {
                                    1, 3 -> Color(0xFFFFB800)
                                    2 -> Color.Gray
                                    else -> Color.White
                                },
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        // Capture resolution picker
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(3.dp))
                                .clickable { showResolutionPicker = true; showAllResolutionModes = false }
                                .padding(horizontal = 4.dp, vertical = 0.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "HD",
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.25.sp
                            )
                        }

                        if (showResolutionPicker) Dialog(
                            onDismissRequest = { showResolutionPicker = false; showAllResolutionModes = false },
                            properties = DialogProperties(usePlatformDefaultWidth = false)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .padding(top = 56.dp)
                                        .then(if (showAllResolutionModes) Modifier.fillMaxHeight(.86f) else Modifier.wrapContentHeight())
                                        .background(Color.Black.copy(alpha = .96f))
                                ) {
                                    if (showAllResolutionModes) {
                                        Column(Modifier.weight(1f).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                                            if (availableResolutions.isEmpty()) {
                                                Text("Camera resolutions are unavailable", color = Color.White, modifier = Modifier.padding(18.dp))
                                            }
                                            availableResolutions.forEach { size ->
                                                Row(
                                                    Modifier.fillMaxWidth().heightIn(min = 54.dp)
                                                        .clickable { selectResolution(size) }
                                                        .padding(start = 12.dp, end = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        "${resolutionMegapixels(size)}M (${size.width}x${size.height})",
                                                        color = if (resolutionKey(size) == resolutionKey(selectedResolution)) scanBrand.secondaryHighlight else Color.White,
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    RadioButton(
                                                        selected = resolutionKey(size) == resolutionKey(selectedResolution),
                                                        onClick = { selectResolution(size) },
                                                        colors = RadioButtonDefaults.colors(
                                                            selectedColor = scanBrand.secondaryHighlight,
                                                            unselectedColor = Color.White.copy(alpha = .8f)
                                                        )
                                                    )
                                                }
                                                HorizontalDivider(color = Color.White.copy(alpha = .2f), modifier = Modifier.padding(horizontal = 12.dp))
                                            }
                                        }
                                        TextButton(onClick = { showAllResolutionModes = false }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                            Text("Hide  ⌃", color = scanBrand.secondaryHighlight, fontWeight = FontWeight.SemiBold)
                                        }
                                    } else {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            availableResolutions.take(4).forEach { size ->
                                                val selected = resolutionKey(size) == resolutionKey(selectedResolution)
                                                Column(
                                                    Modifier.weight(1f).clip(RoundedCornerShape(5.dp))
                                                        .background(if (selected) scanBrand.subtleContainer else Color.Transparent)
                                                        .clickable { selectResolution(size) }
                                                        .padding(vertical = 10.dp, horizontal = 2.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Text("${resolutionMegapixels(size)}M", color = if (selected) scanBrand.secondaryHighlight else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                                    Text("(${size.width}x${size.height})", color = if (selected) scanBrand.secondaryHighlight else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                                }
                                            }
                                        }
                                    }
                                    if (!showAllResolutionModes) {
                                        TextButton(
                                            onClick = { showAllResolutionModes = true },
                                            modifier = Modifier.align(Alignment.CenterHorizontally)
                                        ) {
                                            Text("List All Modes  ⌄", color = scanBrand.secondaryHighlight, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        if (showFlashPicker) Dialog(
                            onDismissRequest = { showFlashPicker = false },
                            properties = DialogProperties(usePlatformDefaultWidth = false)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 56.dp)
                                        .background(Color.Black.copy(alpha = .96f))
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    listOf("On" to 1, "Off" to 2, "Auto" to 0, "Stay On" to 3).forEach { (label, value) ->
                                        val selected = flash == value
                                        Box(
                                            Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(4.dp))
                                                .background(if (selected) scanBrand.subtleContainer else Color.Transparent)
                                                .clickable { selectFlashMode(value) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                label,
                                                color = if (selected) scanBrand.secondaryHighlight else Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.width(4.dp))

                        // More Options Overflow (⋮)
                        Box {
                            IconButton(onClick = { showOptionsMenu = true }) {
                                Icon(Icons.Default.MoreVert, "More options", tint = Color.White, modifier = Modifier.size(22.dp))
                            }

                            if (showOptionsMenu) Dialog(onDismissRequest = { showOptionsMenu = false }) {
                                Column(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xAA000000)).border(1.dp, scanBrand.secondaryHighlight.copy(alpha = .32f), RoundedCornerShape(14.dp))
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("⚙  Settings", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        IconButton(onClick = { showOptionsMenu = false }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
                                    }
                                    if (mode != CameraScanMode.SINGLE) {
                                        SettingsToggle("Auto Capture", "", auto, { auto = it; armed = it; stableFrames = 0 })
                                    }
                                    Text("Orientation", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        listOf("Auto", "Portrait", "Landscape").forEach { choice ->
                                            TextButton(onClick = {
                                                orientation = choice
                                                preferences.edit().putString("orientation", choice).apply()
                                                (context as? Activity)?.requestedOrientation = when (choice) {
                                                    "Portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                                    "Landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                                }
                                            }) {
                                                Text(if (orientation == choice) "● $choice" else choice, color = if (orientation == choice) scanBrand.secondaryHighlight else Color.White)
                                            }
                                        }
                                    }
                                    SettingsToggle("Grid", "", grid, { grid = it; preferences.edit().putBoolean("grid", it).apply() })
                                    SettingsToggle("Sound", "", shutterSound, { shutterSound = it; preferences.edit().putBoolean("shutter_sound", it).apply() })
                                    SettingsToggle("Spirit Level", "", spiritLevel, { spiritLevel = it; preferences.edit().putBoolean("spirit_level", it).apply() })
                                    HorizontalDivider(color = Color.White.copy(.12f), modifier = Modifier.padding(top = 12.dp))
                                    TextButton(onClick = { showOptionsMenu = false; showMoreScanSettings = true }, modifier = Modifier.fillMaxWidth()) {
                                        Text("More Settings", color = scanBrand.secondaryHighlight, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column(Modifier.background(Color.Black).navigationBarsPadding()) {
                error?.let { Text(it, color = Color(0xFFFFB4AB), modifier = Modifier.padding(12.dp)) }

                if (mode == CameraScanMode.ID_CARDS) {
                    Text(
                        text = idDocumentCategory,
                        color = scanBrand.secondaryHighlight,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 10.dp)
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onNavigateBack, enabled = !busy) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to ID card types", tint = Color.White)
                        }
                        AroShutterButton(onClick = { onShutterTrigger() }, modifier = Modifier.size(76.dp))
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable(enabled = !busy && draft != null) { gallery.launch("image/*") }
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = "Import Images", tint = Color.White, modifier = Modifier.size(23.dp))
                            Text("Import Images", color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                } else if (mode != CameraScanMode.BOOK) {
                    Spacer(Modifier.height(12.dp))

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 18.dp)
                    ) {
                        // Left: Import files
                        Column(
                            Modifier
                                .align(Alignment.CenterStart)
                                .clickable(enabled = !busy && draft != null) {
                                    imageFiles.launch(arrayOf("image/*", "application/pdf"))
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.AutoMirrored.Filled.InsertDriveFile, "Import Files", tint = Color.White, modifier = Modifier.size(22.dp))
                            Text("Import Files", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 3.dp))
                        }

                        // Center: Shutter Button
                        AroShutterButton(
                            onClick = { onShutterTrigger() },
                            modifier = Modifier.align(Alignment.Center)
                        )

                        // Right: Import images and, after capture, a review shortcut
                        Row(
                            modifier = Modifier.align(Alignment.CenterEnd),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                Modifier.clickable(enabled = !busy && draft != null) { gallery.launch("image/*") },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.PhotoLibrary, "Import Images", tint = Color.White, modifier = Modifier.size(22.dp))
                                Text("Import Images", color = Color.White, fontSize = 9.sp, modifier = Modifier.padding(top = 3.dp))
                            }

                            if (draft?.pages?.isNotEmpty() == true) {
                                Column(
                                    Modifier.clickable(enabled = !busy) { draftId?.let { onCaptureComplete(it, false) } },
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(scanBrand.secondaryHighlight),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${draft?.pages?.size}",
                                            color = Color.Black,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text("Review", color = scanBrand.secondaryHighlight, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
                                }
                            }
                        }
                    }
                } else {
                // Highly Polished Bottom Action Dock
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left: Real Scanned Page Thumbnail + Folder Capsule
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(88.dp)
                            .clickable {
                                if (draft?.pages?.isNotEmpty() == true) {
                                    draftId?.let { onCaptureComplete(it, false) }
                                } else if (!busy) {
                                    gallery.launch("image/*")
                                }
                            }
                    ) {
                        val lastPageUri = draft?.pages?.lastOrNull()?.current
                        val pageCount = draft?.pages?.size ?: 0

                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x33FFFFFF))
                                .border(
                                    1.5.dp,
                                    if (pageCount > 0) scanBrand.secondaryHighlight else Color.White.copy(alpha = 0.25f),
                                    RoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (lastPageUri != null) {
                                DocumentThumbnail(path = Uri.parse(lastPageUri).path)
                            } else {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
                            }

                            if (pageCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .offset(x = 4.dp, y = 4.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(scanBrand.secondaryHighlight),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "$pageCount",
                                        color = Color.Black,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(5.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x26FFFFFF))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (pageCount > 0) "Review pages" else "Import images",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 9.5.sp,
                                maxLines = 1
                            )
                            Icon(
                                Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }

                    // Center: Shutter Button
                    AroShutterButton(onClick = { onShutterTrigger() })

                    // Right: Library / Review Button
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(88.dp)
                            .clickable(enabled = !busy && draft?.pages?.isNotEmpty() == true) {
                                draftId?.let { onCaptureComplete(it, false) }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (draft?.pages?.isNotEmpty() == true) scanBrand.secondaryHighlight.copy(alpha = 0.2f) else Color(0x22FFFFFF))
                                .border(
                                    1.dp,
                                    if (draft?.pages?.isNotEmpty() == true) scanBrand.secondaryHighlight.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.15f),
                                    RoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = "Library",
                                tint = if (draft?.pages?.isNotEmpty() == true) scanBrand.secondaryHighlight else Color.Gray,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = if (draft?.pages?.isNotEmpty() == true) "Review (${draft?.pages?.size})" else "Library",
                            color = if (draft?.pages?.isNotEmpty() == true) Color.White else Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                CameraModeSwiper(
                    mode,
                    onModeSelected = { selected ->
                        if (selected == CameraScanMode.ID_CARDS && draft?.pages?.isNotEmpty() != true) onOpenIdCardPicker()
                        else if (selected == CameraScanMode.ID_CARDS) error = "Review this scan before changing modes."
                        else if (draft?.pages?.isNotEmpty() == true) error = "Review this scan before changing modes."
                        else {
                            mode = selected
                            draft = draft?.copy(mode = selected.name)
                            draft?.let { current -> scope.launch { withContext(Dispatchers.IO) { store.write(current) } } }
                        }
                    }
                )
            }
        }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            if (granted) {
                CameraXPreviewView(
                    flashState = flash,
                    isBookMode = (mode == CameraScanMode.BOOK),
                    bookTwoPages = bookTwoPages,
                    isBarcodeMode = mode == CameraScanMode.SCAN_CODE && !scanCodeLocked,
                    enableEdgeDetection = mode !in listOf(CameraScanMode.SINGLE, CameraScanMode.SCAN_CODE),
                    imageCapture = capture,
                    onReady = { ready = it },
                    onError = { error = it },
                    onDocumentEdges = { corners ->
                        if (mode == CameraScanMode.SINGLE || mode == CameraScanMode.SCAN_CODE) {
                            detected = false
                            previousCorners = null
                            stableFrames = 0
                        } else if (mode == CameraScanMode.SLIDES) {
                            val priorCorners = previousCorners
                            if (corners == null) {
                                slideGoodFrames = 0
                                slideMissingFrames++
                                stableFrames = 0
                                armed = true
                                // Briefly preserve the last outline when one camera frame
                                // misses the edge, then clear it so the warning is honest.
                                if (slideMissingFrames >= 3) {
                                    detected = false
                                    previousCorners = null
                                }
                            } else {
                                val hadMiss = slideMissingFrames > 0
                                slideMissingFrames = 0
                                slideGoodFrames++
                                val smoothed = if (priorCorners == null || hadMiss || priorCorners.size != corners.size) {
                                    corners
                                } else {
                                    corners.indices.map { point ->
                                        val old = priorCorners[point]
                                        val next = corners[point]
                                        (old.first * 0.62f + next.first * 0.38f) to
                                            (old.second * 0.62f + next.second * 0.38f)
                                    }
                                }
                                val movement = if (priorCorners == null || hadMiss) 1f else smoothed.indices.maxOf {
                                    abs(smoothed[it].first - priorCorners[it].first) + abs(smoothed[it].second - priorCorners[it].second)
                                }
                                previousCorners = smoothed
                                detected = slideGoodFrames >= 2
                                if (movement > 0.075f) { armed = true; stableFrames = 0 }
                                else if (movement < 0.018f) stableFrames++ else stableFrames = 0
                                if (auto && detected && armed && stableFrames >= 4 && !busy &&
                                    SystemClock.elapsedRealtime() - lastCapture > 2200) {
                                    takePhotoInternal()
                                }
                            }
                        } else {
                            detected = corners != null
                            val old = previousCorners
                            val movement = if (old == null || corners == null) 1f else corners.indices.maxOf {
                                abs(corners[it].first - old[it].first) + abs(corners[it].second - old[it].second)
                            }
                            if (corners == null || movement > 0.10f) { armed = true; stableFrames = 0 }
                            else if (movement < 0.025f) stableFrames++ else stableFrames = 0
                            previousCorners = corners

                            if (auto && armed && stableFrames >= 4 && !busy && SystemClock.elapsedRealtime() - lastCapture > 2200) {
                                takePhotoInternal()
                            }
                        }
                    },
                    onBookDetection = { book ->
                        val previous = previousBookDetection
                        val currentPoints = book.leftCorners.orEmpty() + book.rightCorners.orEmpty() + book.singleCorners.orEmpty()
                        val previousPoints = previous?.let { it.leftCorners.orEmpty() + it.rightCorners.orEmpty() + it.singleCorners.orEmpty() }.orEmpty()
                        val movement = if (previous == null || currentPoints.size != previousPoints.size || currentPoints.isEmpty()) 1f else {
                            maxOf(
                                abs(book.spineX - previous.spineX),
                                currentPoints.indices.maxOf { index ->
                                    abs(currentPoints[index].first - previousPoints[index].first) +
                                        abs(currentPoints[index].second - previousPoints[index].second)
                                }
                            )
                        }
                        bookDetection = book
                        previousBookDetection = book
                        detected = book.isAligned
                        if (!book.isReadyToCapture) {
                            stableFrames = 0
                            armed = true
                        } else if (previous?.isReadyToCapture == true && movement < 0.018f) {
                            stableFrames++
                        } else {
                            stableFrames = 1
                            if (previous?.isReadyToCapture == true) armed = true
                        }

                        if (auto && armed && book.isReadyToCapture && stableFrames >= 4 && !busy && SystemClock.elapsedRealtime() - lastCapture > 2500) {
                            armed = false
                            stableFrames = 0
                            takePhotoInternal()
                        }
                    },
                    onBarcodeDetected = { results ->
                        val firstResult = results.firstOrNull()
                        if (mode == CameraScanMode.SCAN_CODE && firstResult != null && scanCodeResult == null) {
                            scanCodeLocked = true
                            scanCodeResult = firstResult
                        }
                    }
                )
            } else {
                Text(
                    "Allow camera access, or import images from your gallery.",
                    color = Color.White,
                    modifier = Modifier.padding(24.dp)
                )
            }

            if (grid) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val line = Color.White.copy(alpha = .32f)
                for (step in 1..2) {
                    val x = size.width * step / 3f
                    val y = size.height * step / 3f
                    drawLine(line, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), 1.dp.toPx())
                    drawLine(line, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 1.dp.toPx())
                }
            }

            AroCameraOverlay(
                scanMode = mode,
                detectedCorners = if (mode == CameraScanMode.BOOK || mode == CameraScanMode.SINGLE || mode == CameraScanMode.SCAN_CODE ||
                    (mode == CameraScanMode.SLIDES && !detected)) null else previousCorners,
                bookTwoPages = bookTwoPages,
                detectedBook = if (mode == CameraScanMode.BOOK) bookDetection else null,
                countdownSeconds = countdownRemaining,
                pageAddedCount = pageAddedFlash,
                idCardStep = if (draft?.pages?.isEmpty() != false) 1 else 2,
                idDocumentCategory = idDocumentCategory,
                statusText = if (mode == CameraScanMode.BOOK) {
                    bookDetection?.statusText ?: "Looking for something to scan..."
                } else if (mode == CameraScanMode.SINGLE) "Place page in frame · Tap to scan"
                else if (mode == CameraScanMode.SCAN_CODE) "Place a QR code or barcode inside the frame"
                else if (mode == CameraScanMode.SLIDES && detected) "Slide detected · Tap to capture"
                else if (mode == CameraScanMode.SLIDES) "No slides found · Capture manually"
                else if (detected && auto) "Hold steady — capturing automatically"
                else if (detected) "Page detected · Tap to scan"
                else "Point at a page · Tap to focus"
            )

            if (mode == CameraScanMode.ID_PHOTO) {
                IdPhotoQuickSizes(
                    selectedSize = selectedIdPhotoSize,
                    onSelect = { selectIdPhotoSize(it) },
                    onAllSizes = { showIdPhotoSizes = true },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                )
            }

            if (busy) {
                CircularProgressIndicator(color = scanBrand.secondaryHighlight)
            }
        }
    }
    if (showIdPhotoSizes) {
        IdPhotoAllSizesDialog(
            selectedSize = selectedIdPhotoSize,
            onSelect = { selectIdPhotoSize(it); showIdPhotoSizes = false },
            onDismiss = { showIdPhotoSizes = false }
        )
    }

    scanCodeResult?.let { result ->
        val resultUri = Uri.parse(result.value.trim())
        val openable = resultUri.scheme in listOf("http", "https", "tel", "mailto")
        AlertDialog(
            onDismissRequest = { scanCodeResult = null; scanCodeLocked = false },
            title = { Text(result.format + " scanned") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Scan result", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            result.value,
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 7
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Scanned code", result.value))
                        android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("Copy") }
                    if (openable) TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, resultUri)) }
                    }) { Text("Open") }
                    Button(onClick = { scanCodeResult = null; scanCodeLocked = false }) { Text("Scan again") }
                }
            }
        )
    }
}

private data class IdPhotoSizeOption(
    val name: String,
    val widthMm: Int,
    val heightMm: Int,
    val category: String,
    val displayName: String = name,
    val specificationType: String = "Reference",
    val sourceLabel: String? = null,
    val sourceUrl: String? = null
) {
    val dimensions: String get() = "${widthMm}x${heightMm}mm"
}

private fun countryPhotoSize(
    name: String,
    size: String,
    specificationType: String = "Reference",
    sourceLabel: String? = null,
    sourceUrl: String? = null
) = size.split('x').let { parts ->
    val category = when {
        name.contains("visa", ignoreCase = true) -> "Visa"
        name.contains("passport", ignoreCase = true) -> "Passport"
        else -> "Other"
    }
    IdPhotoSizeOption(
        name = name,
        widthMm = parts[0].toInt(),
        heightMm = parts[1].toInt(),
        category = category,
        specificationType = specificationType,
        sourceLabel = sourceLabel,
        sourceUrl = sourceUrl
    )
}

private val idPhotoSizes = listOf(
    IdPhotoSizeOption("22x32mm", 22, 32, "Common Sizes"),
    IdPhotoSizeOption("25x35mm", 25, 35, "Common Sizes", "1.0 × 1.4 Inches"),
    IdPhotoSizeOption("30x40mm", 30, 40, "Common Sizes", "1.2 × 1.6 Inches"),
    IdPhotoSizeOption("33x48mm", 33, 48, "Common Sizes", "1.3 × 1.9 Inches"),
    IdPhotoSizeOption("35x35mm", 35, 35, "Common Sizes", "1.4 × 1.4 Inches"),
    IdPhotoSizeOption("35x45mm", 35, 45, "Common Sizes", "1.4 × 1.8 Inches"),
    IdPhotoSizeOption("35x49mm", 35, 49, "Common Sizes", "1.4 × 2.0 Inches"),
    IdPhotoSizeOption("35x53mm", 35, 53, "Common Sizes"),
    IdPhotoSizeOption("38x38mm", 38, 38, "Common Sizes", "1.5 × 1.5 Inches"),
    IdPhotoSizeOption("40x50mm", 40, 50, "Common Sizes", "1.6 × 2.0 Inches"),
    IdPhotoSizeOption("40x55mm", 40, 55, "Common Sizes", "1.6 × 2.2 Inches"),
    IdPhotoSizeOption("50x70mm", 50, 70, "Common Sizes", "2.0 × 2.8 Inches"),
    IdPhotoSizeOption("51x51mm", 51, 51, "Common Sizes", "2.0 × 2.0 Inches"),
    IdPhotoSizeOption("55x84mm", 55, 84, "Common Sizes"),
    IdPhotoSizeOption("89x127mm", 89, 127, "Common Sizes"),
    IdPhotoSizeOption("ID · 15x19mm", 15, 19, "ID", "15x19mm"),
    IdPhotoSizeOption("ID · 22x32mm", 22, 32, "ID", "22x32mm"),
    IdPhotoSizeOption("ID · 25x35mm", 25, 35, "ID", "25x35mm"),
    IdPhotoSizeOption("ID · 26x32mm", 26, 32, "ID", "26x32mm"),
    IdPhotoSizeOption("ID · 30x35mm", 30, 35, "ID", "30x35mm"),
    IdPhotoSizeOption("ID · 30x37mm", 30, 37, "ID", "30x37mm"),
    IdPhotoSizeOption("ID · 30x40mm", 30, 40, "ID", "30x40mm"),
    IdPhotoSizeOption("ID · 33x48mm", 33, 48, "ID", "33x48mm"),
    IdPhotoSizeOption("ID · 35x45mm", 35, 45, "ID", "35x45mm"),
    IdPhotoSizeOption("ID · 35x48mm", 35, 48, "ID", "35x48mm"),
    IdPhotoSizeOption("ID · 35x49mm", 35, 49, "ID", "35x49mm"),
    IdPhotoSizeOption("ID · 35x53mm", 35, 53, "ID", "35x53mm"),
    IdPhotoSizeOption("ID · 36x48mm", 36, 48, "ID", "36x48mm")
) + listOf(
    countryPhotoSize("Afghanistan Passport", "40x45"),
    countryPhotoSize("Afghanistan Visa", "35x45"),
    countryPhotoSize("Albania Passport", "35x45"),
    countryPhotoSize("Albania Visa", "36x47"),
    countryPhotoSize("Algeria Passport", "35x45"),
    countryPhotoSize("Algeria Visa", "35x45"),
    countryPhotoSize("Angola Passport", "35x45"),
    countryPhotoSize("Angola Visa", "35x45"),
    countryPhotoSize("Argentina Passport", "40x40"),
    countryPhotoSize("Argentina Visa", "40x40"),
    countryPhotoSize("Armenia Passport", "35x45"),
    countryPhotoSize("Armenia Passport Visa", "35x45"),
    countryPhotoSize("Australia Passport", "35x45"),
    countryPhotoSize("Australia Visa", "35x45"),
    countryPhotoSize("Austria Passport", "35x45"),
    countryPhotoSize("Austria Visa", "35x45"),
    countryPhotoSize("Bahrain Passport", "40x60"),
    countryPhotoSize("Bahrain Visa", "40x60"),
    countryPhotoSize("Bangladesh Passport", "35x45"),
    countryPhotoSize("Bangladesh Visa", "35x45"),
    countryPhotoSize("Barbados Passport", "50x50"),
    countryPhotoSize("Barbados Visa", "50x50"),
    countryPhotoSize("Belarus Passport", "40x50"),
    countryPhotoSize("Belarus Visa", "35x45"),
    countryPhotoSize("Belgium Passport", "35x45"),
    countryPhotoSize("Belgium Visa", "35x45"),
    countryPhotoSize("Benin Passport", "35x45"),
    countryPhotoSize("Benin Visa", "35x45"),
    countryPhotoSize("Bhutan Passport", "35x45"),
    countryPhotoSize("Bhutan Visa", "35x45"),
    countryPhotoSize("Botswana Passport", "30x40"),
    countryPhotoSize("Botswana Visa", "30x40"),
    countryPhotoSize("Brazil Passport", "35x45"),
    countryPhotoSize("Brazil Visa", "35x45"),
    countryPhotoSize("Brunei Passport", "35x45"),
    countryPhotoSize("Brunei Visa", "40x52"),
    countryPhotoSize("Bulgaria Passport", "35x45"),
    countryPhotoSize("Bulgaria Visa", "35x45"),
    countryPhotoSize("Burkina Faso Passport", "35x45"),
    countryPhotoSize("Burkina Faso Visa", "35x45"),
    countryPhotoSize("Burma Visa", "35x45"),
    countryPhotoSize("Myanmar eVisa", "38x46"),
    countryPhotoSize("Myanmar Passport", "35x45"),
    countryPhotoSize("Cameroon Passport", "40x50"),
    countryPhotoSize("Cameroon Visa", "40x40"),
    countryPhotoSize("Cambodia Passport", "40x60"),
    countryPhotoSize("Cambodia Visa", "40x60"),
    countryPhotoSize(
        "Canada Passport",
        "50x70",
        specificationType = "Official",
        sourceLabel = "Government of Canada",
        sourceUrl = "https://www.canada.ca/en/immigration-refugees-citizenship/services/canadian-passports/photos.html"
    ),
    countryPhotoSize(
        "Canada Visa",
        "35x45",
        specificationType = "Official",
        sourceLabel = "Government of Canada",
        sourceUrl = "https://www.canada.ca/en/immigration-refugees-citizenship/services/application/application-forms-guides/temporary-resident-visa-application-photograph-specifications.html"
    ),
    countryPhotoSize("Chile Passport", "45x45"),
    countryPhotoSize("Chile Visa", "50x50"),
    countryPhotoSize("China Passport", "33x48"),
    countryPhotoSize("China Visa", "33x48"),
    countryPhotoSize("China Hong Kong Online Passport", "51x69"),
    countryPhotoSize("China Hong Kong Online Visa", "51x69"),
    countryPhotoSize("Colombian Passport", "35x45"),
    countryPhotoSize("Comoros Passport", "51x51"),
    countryPhotoSize("Comoros Visa", "51x51"),
    countryPhotoSize("Congo Passport", "35x45"),
    countryPhotoSize("Congo Visa", "35x45"),
    countryPhotoSize("Costa Rica Passport", "51x51"),
    countryPhotoSize("Costa Rica Visa", "50x50"),
    countryPhotoSize("Croatia Passport", "35x45"),
    countryPhotoSize("Croatia Visa", "35x45"),
    countryPhotoSize("Cuba Visa", "45x45"),
    countryPhotoSize("Cyprus Passport", "40x50"),
    countryPhotoSize("Cyprus Visa", "35x45"),
    countryPhotoSize("Czech Republic Passport", "35x45"),
    countryPhotoSize("Czech Republic Visa", "35x45"),
    countryPhotoSize("Czech Visa", "35x45"),
    countryPhotoSize("Denmark Passport", "35x45"),
    countryPhotoSize("Denmark Visa", "35x45"),
    countryPhotoSize("Djibouti Passport", "35x35"),
    countryPhotoSize("Djibouti Visa", "50x50"),
    countryPhotoSize("Dominica Passport", "51x51"),
    countryPhotoSize("Dominica Visa", "40x50"),
    countryPhotoSize("Egypt Passport", "40x60"),
    countryPhotoSize("Egypt Visa", "40x60"),
    countryPhotoSize("European Union (EU) Passport", "35x45"),
    countryPhotoSize("European Union (EU) Visa", "35x45"),
    countryPhotoSize("Equatorial Guinea Passport", "35x45"),
    countryPhotoSize("Equatorial Guinea Visa", "35x45"),
    countryPhotoSize("Estonia Passport", "40x50"),
    countryPhotoSize("Estonia Visa", "35x45"),
    countryPhotoSize("Ethiopia Passport", "30x40"),
    countryPhotoSize("Ethiopia Visa", "30x40"),
    countryPhotoSize("Fiji Passport", "35x45"),
    countryPhotoSize("Fiji Visa", "35x45"),
    countryPhotoSize("Finland Passport", "36x47"),
    countryPhotoSize("Finland Visa", "35x45"),
    countryPhotoSize("France Passport", "35x45"),
    countryPhotoSize("France Visa", "35x45"),
    countryPhotoSize("Gabon Passport", "35x45"),
    countryPhotoSize("Gabon Visa", "35x45"),
    countryPhotoSize("Gambia Visa", "50x50"),
    countryPhotoSize("Georgia Passport", "35x45"),
    countryPhotoSize("Georgia Visa", "35x45"),
    countryPhotoSize("Germany Passport", "35x45"),
    countryPhotoSize("Germany Visa", "35x45"),
    countryPhotoSize("Ghana Passport", "35x45"),
    countryPhotoSize("Ghana Visa", "35x45"),
    countryPhotoSize("Greece Passport", "40x60"),
    countryPhotoSize("Greece Visa", "35x45"),
    countryPhotoSize("Hong Kong Passport", "40x50"),
    countryPhotoSize("Hong Kong Visa", "40x50"),
    countryPhotoSize("Hungary Passport", "35x45"),
    countryPhotoSize("Hungary Visa", "35x45"),
    countryPhotoSize("Iceland Visa", "35x45"),
    countryPhotoSize(
        "India Passport — domestic paper application",
        "35x45",
        specificationType = "Official",
        sourceLabel = "Passport Seva, India",
        sourceUrl = "https://passportindia.gov.in/pdf/ApplicationformInstructionBooklet-V3.0.pdf"
    ),
    countryPhotoSize(
        "India Passport — BLS Canada application",
        "51x51",
        specificationType = "Application-specific",
        sourceLabel = "BLS Canada instructions",
        sourceUrl = "https://www.blsindia-canada.com/ottawa-jurisdiction/faqs.php/oci-services.php"
    ),
    countryPhotoSize(
        "India OCI card",
        "51x51",
        specificationType = "Official",
        sourceLabel = "Ministry of External Affairs, India",
        sourceUrl = "https://www.mea.gov.in/faqs-on-oci-scheme.htm"
    ),
    countryPhotoSize("India Visa", "51x51"),
    countryPhotoSize("Indonesia Passport", "35x45"),
    countryPhotoSize("Indonesia Visa", "35x45"),
    countryPhotoSize("Iran Passport", "30x40"),
    countryPhotoSize("Iran Visa", "34x51"),
    countryPhotoSize("Ireland Passport", "35x45"),
    countryPhotoSize("Ireland Visa", "35x45"),
    countryPhotoSize("Israel Passport", "51x51"),
    countryPhotoSize("Israel Visa", "35x45"),
    countryPhotoSize("Italy Passport", "35x45"),
    countryPhotoSize("Italy Visa", "35x40"),
    countryPhotoSize("Jamaica Passport", "35x45"),
    countryPhotoSize("Jamaica Visa", "35x45"),
    countryPhotoSize("Japan Passport", "35x45"),
    countryPhotoSize("Japan Visa", "35x45"),
    countryPhotoSize("Jordan Passport", "35x45"),
    countryPhotoSize("Jordan Visa", "35x45"),
    countryPhotoSize("Kazakhstan Passport", "35x45"),
    countryPhotoSize("Kazakhstan Visa", "35x45"),
    countryPhotoSize("Kenya Passport", "35x45"),
    countryPhotoSize("Kenya Visa", "51x51"),
    countryPhotoSize("Kyrgyzstan Passport", "40x60"),
    countryPhotoSize("Kyrgyzstan Visa", "35x45"),
    countryPhotoSize("Laos Passport", "40x60"),
    countryPhotoSize("Laos Visa", "51x51"),
    countryPhotoSize("Lebanon Passport", "35x45"),
    countryPhotoSize("Lebanon Visa", "35x45"),
    countryPhotoSize("Lesotho Visa", "35x45"),
    countryPhotoSize("Liberia Passport", "40x60"),
    countryPhotoSize("Liberia Visa", "35x45"),
    countryPhotoSize("Lithuania Passport", "35x45"),
    countryPhotoSize("Lithuania Visa", "35x45"),
    countryPhotoSize("Macao Passport", "35x45"),
    countryPhotoSize("Macao Visa", "33x48"),
    countryPhotoSize("Madagascar Passport", "40x40"),
    countryPhotoSize("Malawi Passport", "35x45"),
    countryPhotoSize("Malawi Visa", "35x45"),
    countryPhotoSize("Malaysia Passport", "35x50"),
    countryPhotoSize("Malaysia Visa", "35x50"),
    countryPhotoSize("Malaysia APEC Business Travel Card", "35x50"),
    countryPhotoSize("Maldives Passport", "35x45"),
    countryPhotoSize("Maldives Visa", "35x45"),
    countryPhotoSize("Malta Passport", "30x40"),
    countryPhotoSize("Malta Visa", "35x45"),
    countryPhotoSize("Mauritania Passport", "35x45"),
    countryPhotoSize("Mauritania Visa", "35x45"),
    countryPhotoSize("Mauritius Passport", "35x45"),
    countryPhotoSize("Mauritius Visa", "35x45"),
    countryPhotoSize("Mexico Passport", "35x45"),
    countryPhotoSize("Mexico Visa", "35x45"),
    countryPhotoSize("Moldova Passport", "35x45"),
    countryPhotoSize("Moldova Visa", "35x45"),
    countryPhotoSize("Mongolia Passport", "35x45"),
    countryPhotoSize("Mongolia Visa", "30x40"),
    countryPhotoSize("Morocco Passport", "35x45"),
    countryPhotoSize("Morocco Visa", "35x45"),
    countryPhotoSize("Mozambique Passport", "35x45"),
    countryPhotoSize("Mozambique Visa", "35x45"),
    countryPhotoSize("Namibia Passport", "37x52"),
    countryPhotoSize("Namibia Visa", "37x50"),
    countryPhotoSize("Nepal Passport", "35x45"),
    countryPhotoSize("Nepal Visa", "35x45"),
    countryPhotoSize("Netherlands Passport", "35x45"),
    countryPhotoSize("Netherlands Visa", "35x45"),
    countryPhotoSize("New Zealand Passport (online applications)", "51x68"),
    countryPhotoSize("New Zealand Passport (paper applications)", "35x45"),
    countryPhotoSize("New Zealand Visa (online applications)", "51x68"),
    countryPhotoSize("New Zealand Visa (paper applications)", "38x51"),
    countryPhotoSize("Niger Passport", "35x45"),
    countryPhotoSize("Niger Visa", "50x50"),
    countryPhotoSize("Nigeria Passport", "35x45"),
    countryPhotoSize("Nigeria Visa", "35x45"),
    countryPhotoSize("Norway Passport", "35x45"),
    countryPhotoSize("Norway Visa", "40x50"),
    countryPhotoSize("Oman Passport", "40x60"),
    countryPhotoSize("Oman Visa", "40x60"),
    countryPhotoSize("Pakistan Passport", "35x45"),
    countryPhotoSize("Pakistan Visa", "35x45"),
    countryPhotoSize("Palestinian Territory Passport", "35x45"),
    countryPhotoSize("Palestinian Territory Visa", "30x40"),
    countryPhotoSize("Panama Passport", "35x45"),
    countryPhotoSize("Panama Visa", "50x50"),
    countryPhotoSize("Papua New Guinea Passport", "35x45"),
    countryPhotoSize("Papua New Guinea Visa", "35x45"),
    countryPhotoSize("Peru Passport", "51x51"),
    countryPhotoSize("Peru Visa", "51x51"),
    countryPhotoSize("Philippines Passport", "35x45"),
    countryPhotoSize("Philippines Visa", "35x45"),
    countryPhotoSize("Poland Passport", "35x45"),
    countryPhotoSize("Poland Visa", "35x45"),
    countryPhotoSize("Portugal Passport", "35x45"),
    countryPhotoSize("Portugal Visa", "35x45"),
    countryPhotoSize("Qatar Passport", "38x48"),
    countryPhotoSize("Qatar Visa", "38x48"),
    countryPhotoSize("Romania Passport", "35x45"),
    countryPhotoSize("Romania Visa", "30x40"),
    countryPhotoSize("Russia Passport", "35x45"),
    countryPhotoSize("Russia Visa", "35x45"),
    countryPhotoSize("Rwanda Passport", "51x51"),
    countryPhotoSize("Saint Kitts and Nevis Visa", "35x45"),
    countryPhotoSize("Samoa Passport", "35x45"),
    countryPhotoSize("Samoa Visa", "35x45"),
    countryPhotoSize("Saudi Arabia Passport", "40x60"),
    countryPhotoSize("Saudi Arabia Visa", "51x51"),
    countryPhotoSize("Serbia Passport", "50x50"),
    countryPhotoSize("Serbia Visa", "35x45"),
    countryPhotoSize("Seychelles Passport", "35x45"),
    countryPhotoSize("Seychelles Visa", "35x45"),
    countryPhotoSize("Sierra Leone Passport", "35x45"),
    countryPhotoSize("Sierra Leone Visa", "35x45"),
    countryPhotoSize("Singapore ID Card", "35x45"),
    countryPhotoSize("Singapore Passport", "35x45"),
    countryPhotoSize("Singapore Visa", "35x45"),
    countryPhotoSize("Slovakia Passport", "35x45"),
    countryPhotoSize("Slovakia Visa", "35x45"),
    countryPhotoSize("Somalia Passport", "35x45"),
    countryPhotoSize("South Africa Passport", "35x45"),
    countryPhotoSize("South Africa Visa", "35x45"),
    countryPhotoSize("South Korea Passport", "35x45"),
    countryPhotoSize("South Korea Visa", "35x45"),
    countryPhotoSize("Spain Passport", "26x32"),
    countryPhotoSize("Spain Visa", "35x45"),
    countryPhotoSize("Sri Lanka Passport", "35x45"),
    countryPhotoSize("Sri Lanka Visa", "35x45"),
    countryPhotoSize("Sudan Passport", "40x50"),
    countryPhotoSize("Sudan Visa", "40x50"),
    countryPhotoSize("Suriname Passport", "35x45"),
    countryPhotoSize("Suriname Visa", "35x45"),
    countryPhotoSize("Sweden Passport", "35x45"),
    countryPhotoSize("Sweden Visa", "35x45"),
    countryPhotoSize("Switzerland Passport", "35x45"),
    countryPhotoSize("Switzerland Visa", "35x45"),
    countryPhotoSize("Syria Passport", "51x51"),
    countryPhotoSize("Syria Visa", "40x60"),
    countryPhotoSize("Taiwan Passport", "35x45"),
    countryPhotoSize("Taiwan Visa", "35x45"),
    countryPhotoSize("Tajikistan Passport", "35x45"),
    countryPhotoSize("Tajikistan Visa", "50x60"),
    countryPhotoSize("Tanzania Passport", "40x45"),
    countryPhotoSize("Thailand Passport", "35x45"),
    countryPhotoSize("Thailand Visa", "35x45"),
    countryPhotoSize("Thailand Visa on Arrival", "40x60"),
    countryPhotoSize("Togo Passport", "35x45"),
    countryPhotoSize("Togo Visa", "35x45"),
    countryPhotoSize("Trinidad and Tobago Passport", "31x41"),
    countryPhotoSize("Trinidad and Tobago Visa", "35x45"),
    countryPhotoSize("Tunisia Passport", "35x45"),
    countryPhotoSize("Tunisia Visa", "35x45"),
    countryPhotoSize("Turkey Passport", "50x60"),
    countryPhotoSize("Turkey Visa", "50x60"),
    countryPhotoSize("Turkmenistan Passport", "30x40"),
    countryPhotoSize("Turkmenistan Visa", "50x60"),
    countryPhotoSize("Uganda Passport", "51x51"),
    countryPhotoSize("Uganda Visa", "51x51"),
    countryPhotoSize("Ukraine Passport", "35x45"),
    countryPhotoSize("Ukraine Visa", "38x51"),
    countryPhotoSize("United Arab Emirates Passport", "40x60"),
    countryPhotoSize("United Arab Emirates Visa", "43x55"),
    countryPhotoSize(
        "United Kingdom Passport",
        "35x45",
        specificationType = "Official",
        sourceLabel = "HM Passport Office",
        sourceUrl = "https://www.gov.uk/photos-for-passports/photo-requirements"
    ),
    countryPhotoSize("United Kingdom Visa", "35x45"),
    countryPhotoSize(
        "US Passport",
        "51x51",
        specificationType = "Official",
        sourceLabel = "U.S. Department of State",
        sourceUrl = "https://travel.state.gov/content/travel/en/passports/apply/help/photos.html"
    ),
    countryPhotoSize(
        "US Visa",
        "51x51",
        specificationType = "Official",
        sourceLabel = "U.S. Department of State",
        sourceUrl = "https://travel.state.gov/content/travel/en/us-visas/visa-information-resources/photos.html"
    ),
    countryPhotoSize("Uzbekistan Passport", "35x45"),
    countryPhotoSize("Uzbekistan Visa", "35x45"),
    countryPhotoSize("Venezuela Passport", "51x51"),
    countryPhotoSize("Venezuela Visa", "30x40"),
    countryPhotoSize("Vietnam Passport", "40x60"),
    countryPhotoSize("Vietnam Visa", "40x60"),
    countryPhotoSize("Yemen Passport", "40x60"),
    countryPhotoSize("Yemen Visa", "40x60"),
    countryPhotoSize("Zambia Passport", "38x51"),
    countryPhotoSize("Zambia Visa", "35x45"),
    countryPhotoSize("Zimbabwe Passport", "35x45"),
    countryPhotoSize("Zimbabwe Visa", "35x45"),
    countryPhotoSize("Schengen Visa", "35x45")
)

private val idPhotoQuickSizeNames = listOf("25x35mm", "US Passport", "Indonesia Visa", "35x49mm", "33x48mm")

@Composable
private fun IdPhotoQuickSizes(
    selectedSize: String,
    onSelect: (String) -> Unit,
    onAllSizes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = LocalAroBrandTheme.current.secondaryHighlight
    val visibleSizeNames = buildList {
        if (selectedSize !in idPhotoQuickSizeNames) add(selectedSize)
        addAll(idPhotoQuickSizeNames)
    }
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        visibleSizeNames.mapNotNull { name -> idPhotoSizes.firstOrNull { it.name == name } }.forEach { option ->
            val selected = selectedSize == option.name
            Surface(
                onClick = { onSelect(option.name) },
                color = if (selected) Color.White.copy(alpha = .90f) else Color.Black.copy(alpha = .42f),
                shape = RoundedCornerShape(6.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (selected) accent.copy(alpha = .92f) else Color.White.copy(alpha = .30f)
                ),
                modifier = Modifier.height(42.dp)
            ) {
                Column(
                    Modifier.padding(horizontal = 10.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        option.displayName,
                        color = if (selected) Color(0xFF191B1C) else Color.White,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    if (option.displayName != option.dimensions) {
                        Text(option.dimensions, color = if (selected) Color(0xFF191B1C).copy(alpha = .72f) else Color.White.copy(alpha = .62f), fontSize = 8.sp, lineHeight = 9.sp, maxLines = 1)
                    }
                }
            }
        }
        Surface(
            onClick = onAllSizes,
            color = Color.Black.copy(alpha = .42f),
            shape = RoundedCornerShape(6.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = .7f)),
            modifier = Modifier.height(42.dp)
        ) {
            Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text("All sizes", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun IdPhotoAllSizesDialog(
    selectedSize: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf("Visa") }
    val accent = LocalAroBrandTheme.current.secondaryHighlight
    val uriHandler = LocalUriHandler.current
    val categories = listOf("Visa", "Passport", "Common Sizes", "ID", "Other")
    val filtered = idPhotoSizes.filter { option ->
        option.category == category && (query.isBlank() || option.name.contains(query, true) || option.displayName.contains(query, true) || option.dimensions.contains(query, true))
    }.sortedBy { it.name.lowercase() }

    BackHandler(enabled = searchExpanded) {
        searchExpanded = false
        query = ""
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF252628)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    AnimatedVisibility(
                        visible = !searchExpanded,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Text("All Sizes", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    if (searchExpanded) {
                        AnimatedVisibility(
                            visible = true,
                            modifier = Modifier.weight(1f),
                            enter = expandHorizontally(expandFrom = Alignment.End) + fadeIn(),
                            exit = shrinkHorizontally(shrinkTowards = Alignment.End) + fadeOut()
                        ) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                placeholder = { Text("Search sizes or countries", maxLines = 1) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color.White.copy(alpha = .55f)) },
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = accent,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = Color(0xFF333537),
                                    unfocusedContainerColor = Color(0xFF333537),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    cursorColor = accent
                                )
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    IconButton(onClick = {
                        if (searchExpanded) query = ""
                        searchExpanded = !searchExpanded
                    }) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = if (searchExpanded) "Close search" else "Search sizes",
                            tint = Color.White
                        )
                    }
                }
                ScrollableTabRow(
                    selectedTabIndex = categories.indexOf(category),
                    containerColor = Color(0xFF2D2F31),
                    contentColor = accent,
                    edgePadding = 20.dp,
                    divider = { HorizontalDivider(color = Color.White.copy(alpha = .06f)) }
                ) {
                    categories.forEach { tab ->
                        Tab(selected = category == tab, onClick = { category = tab }, text = {
                            Text(tab, color = if (category == tab) accent else Color.White.copy(alpha = .72f), fontWeight = FontWeight.SemiBold)
                        })
                    }
                }
                LazyColumn(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                    if (filtered.isEmpty()) item {
                        Text("No matching sizes", modifier = Modifier.padding(top = 28.dp), color = Color.White.copy(alpha = .65f))
                    }
                    items(filtered, key = { it.name }) { option ->
                        val selected = selectedSize == option.name
                        Row(
                            Modifier.fillMaxWidth().clickable { onSelect(option.name) }.padding(vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(option.displayName, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                if (option.displayName != option.dimensions) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(option.dimensions, color = Color.White.copy(alpha = .68f), fontSize = 13.sp)
                                }
                                option.sourceLabel?.let { source ->
                                    Text(
                                        text = if (option.specificationType == "Official") {
                                            "$source · Official source"
                                        } else {
                                            "$source · Application-specific"
                                        },
                                        modifier = Modifier
                                            .padding(top = 5.dp)
                                            .clickable {
                                                option.sourceUrl?.let { url ->
                                                    runCatching { uriHandler.openUri(url) }
                                                }
                                            },
                                        color = accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                            Text(
                                text = option.specificationType,
                                modifier = Modifier
                                    .padding(end = 10.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        when (option.specificationType) {
                                            "Official" -> accent.copy(alpha = .14f)
                                            "Application-specific" -> Color(0xFFFFB547).copy(alpha = .14f)
                                            else -> Color.White.copy(alpha = .07f)
                                        }
                                    )
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                color = when (option.specificationType) {
                                    "Official" -> accent
                                    "Application-specific" -> Color(0xFFFFC46B)
                                    else -> Color.White.copy(alpha = .62f)
                                },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            if (selected) Icon(Icons.Default.Check, "Selected", tint = accent)
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = .08f))
                    }
                    if (category == "Visa") item {
                        Text(
                            "Photo requirements can vary by visa type and embassy. Confirm the current specification before printing.",
                            modifier = Modifier.padding(vertical = 18.dp),
                            color = Color.White.copy(alpha = .52f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggle(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Column {
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = if (description.isBlank()) 48.dp else 62.dp)
                .clickable { onCheckedChange(!checked) }.padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (description.isNotBlank()) Text(description, color = Color.White.copy(.68f), fontSize = 12.sp, lineHeight = 15.sp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = Color(0xFFECEDEF),
                    uncheckedTrackColor = Color(0xFF42474A)
                )
            )
        }
        HorizontalDivider(color = Color.White.copy(alpha = .08f))
    }
}

private fun cameraJpegResolutions(context: Context): List<Size> = runCatching {
    val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
        cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    } ?: cameraManager.cameraIdList.firstOrNull() ?: return@runCatching emptyList()
    cameraManager.getCameraCharacteristics(cameraId)
        .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        ?.getOutputSizes(ImageFormat.JPEG)
        .orEmpty()
        .distinctBy { resolutionKey(it) }
        .sortedByDescending { it.width.toLong() * it.height }
}.getOrDefault(emptyList())

private fun resolutionKey(size: Size?): String = size?.let { "${it.width}x${it.height}" }.orEmpty()

private fun resolutionMegapixels(size: Size): String {
    val pixels = size.width.toLong() * size.height
    return if (pixels < 1_000_000L) "${pixels / 1000L}K"
    else (pixels / 1_000_000f).roundToInt().toString()
}
