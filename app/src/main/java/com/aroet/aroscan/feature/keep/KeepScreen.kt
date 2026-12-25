package com.aroet.aroscan.feature.keep

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aroet.aroscan.core.ads.AroInlineNativeAd
import com.aroet.aroscan.core.ocr.OfflineOcr
import com.aroet.aroscan.core.scanning.ScanImageProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.io.File
import java.io.FileOutputStream

private data class KeepNote(
    val id: String,
    val title: String,
    val body: String,
    val updatedAt: Long,
    val isPinned: Boolean = false,
    val colorIndex: Int = 0,
    val imagePath: String? = null,
    val isArchived: Boolean = false
)

@Composable
fun KeepScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val notes = remember { mutableStateListOf<KeepNote>().apply { addAll(loadNotes(context)) } }
    var editingNote by remember { mutableStateOf<KeepNote?>(null) }
    var viewingImageNote by remember { mutableStateOf<KeepNote?>(null) }
    val selectedNoteIds = remember { mutableStateListOf<String>() }
    var isViewingArchive by remember { mutableStateOf(false) }
    var creatingNote by remember { mutableStateOf(false) }
    var showCreateOptions by remember { mutableStateOf(false) }
    var showImageSources by remember { mutableStateOf(false) }
    var showDrawing by remember { mutableStateOf(false) }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
    var extractingTextNoteId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val visibleNotes = notes.filter { note ->
        note.isArchived == isViewingArchive &&
            (searchQuery.isBlank() || note.title.contains(searchQuery, ignoreCase = true) || note.body.contains(searchQuery, ignoreCase = true))
    }.sortedWith(compareByDescending<KeepNote> { it.isPinned }.thenByDescending { it.updatedAt })
    val selectedNotes = notes.filter { it.id in selectedNoteIds }

    fun toggleNoteSelection(id: String) {
        if (id in selectedNoteIds) selectedNoteIds.remove(id) else selectedNoteIds.add(id)
    }

    fun addImageNote(imagePath: String, title: String = "", openViewer: Boolean = false) {
        searchQuery = ""
        isSearchActive = false
        isViewingArchive = false
        val note = KeepNote(UUID.randomUUID().toString(), title, "", System.currentTimeMillis(), imagePath = imagePath)
        notes.add(0, note)
        persistNotes(context, notes)
        if (openViewer) viewingImageNote = note
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                addImageNote(importKeepImage(context, uri), openViewer = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Toast.makeText(context, failure.localizedMessage ?: "Could not open this image.", Toast.LENGTH_LONG).show()
            }
        }
    }
    val cameraCapture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val source = pendingCaptureFile
        pendingCaptureFile = null
        if (captured && source != null) scope.launch {
            try {
                addImageNote(importKeepImage(context, Uri.fromFile(source)), openViewer = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Toast.makeText(context, failure.localizedMessage ?: "Could not save the photo.", Toast.LENGTH_LONG).show()
            } finally {
                source.delete()
            }
        } else {
            source?.delete()
        }
    }

    fun openCameraCapture() {
        showImageSources = false
        try {
            val directory = File(context.filesDir, "keep_images").apply { mkdirs() }
            val file = File.createTempFile("capture_", ".jpg", directory)
            pendingCaptureFile = file
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            cameraCapture.launch(uri)
        } catch (failure: Exception) {
            pendingCaptureFile?.delete()
            pendingCaptureFile = null
            Toast.makeText(context, failure.localizedMessage ?: "Camera could not be opened.", Toast.LENGTH_LONG).show()
        }
    }

    fun grabImageText(note: KeepNote) {
        val path = note.imagePath ?: return
        if (extractingTextNoteId != null) return
        extractingTextNoteId = note.id
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val bitmap = ScanImageProcessor.load(context, Uri.fromFile(File(path)), 2200)
                    try { OfflineOcr.extract(context, bitmap, "eng+ben").trim() } finally { bitmap.recycle() }
                }
                if (text.isBlank()) {
                    Toast.makeText(context, "No text was found in this image.", Toast.LENGTH_LONG).show()
                } else {
                    val index = notes.indexOfFirst { it.id == note.id }
                    if (index >= 0) {
                        val current = notes[index]
                        val updatedBody = if (current.body.contains(text)) current.body else if (current.body.isBlank()) text else current.body.trimEnd() + "\n\n" + text
                        val updated = current.copy(body = updatedBody, updatedAt = System.currentTimeMillis())
                        notes[index] = updated
                        persistNotes(context, notes)
                        viewingImageNote = null
                        editingNote = updated
                    }
                    Toast.makeText(context, "Image text added below the photo.", Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Toast.makeText(context, failure.localizedMessage ?: "Could not read text from this image.", Toast.LENGTH_LONG).show()
            } finally {
                extractingTextNoteId = null
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selectedNoteIds.isNotEmpty()) {
                KeepSelectionBar(
                    selectedCount = selectedNoteIds.size,
                    allPinned = selectedNotes.isNotEmpty() && selectedNotes.all { it.isPinned },
                    archiveView = isViewingArchive,
                    onClear = { selectedNoteIds.clear() },
                    onTogglePin = {
                        val shouldPin = !selectedNotes.all { it.isPinned }
                        selectedNotes.forEach { selected ->
                            val index = notes.indexOfFirst { it.id == selected.id }
                            if (index >= 0) notes[index] = notes[index].copy(isPinned = shouldPin, updatedAt = System.currentTimeMillis())
                        }
                        persistNotes(context, notes)
                    },
                    onArchive = {
                        val archived = !isViewingArchive
                        selectedNotes.forEach { selected ->
                            val index = notes.indexOfFirst { it.id == selected.id }
                            if (index >= 0) notes[index] = notes[index].copy(isArchived = archived, updatedAt = System.currentTimeMillis())
                        }
                        persistNotes(context, notes)
                        selectedNoteIds.clear()
                    },
                    onDelete = {
                        val ids = selectedNoteIds.toSet()
                        notes.filter { it.id in ids }.forEach { it.imagePath?.let { path -> File(path).delete() } }
                        notes.removeAll { it.id in ids }
                        persistNotes(context, notes)
                        selectedNoteIds.clear()
                    },
                    onMakeCopy = {
                        val sources = selectedNotes.toList()
                        scope.launch {
                            val copies = mutableListOf<KeepNote>()
                            try {
                                sources.forEach { copies += duplicateKeepNote(it) }
                                notes.addAll(0, copies)
                                persistNotes(context, notes)
                                selectedNoteIds.clear()
                                Toast.makeText(context, "Copy created.", Toast.LENGTH_SHORT).show()
                            } catch (cancelled: CancellationException) {
                                copies.forEach { it.imagePath?.let { path -> File(path).delete() } }
                                throw cancelled
                            } catch (failure: Exception) {
                                copies.forEach { it.imagePath?.let { path -> File(path).delete() } }
                                Toast.makeText(context, failure.localizedMessage ?: "Could not copy this note.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onColorChange = { colorIndex ->
                        selectedNotes.forEach { selected ->
                            val index = notes.indexOfFirst { it.id == selected.id }
                            if (index >= 0) notes[index] = notes[index].copy(colorIndex = colorIndex, updatedAt = System.currentTimeMillis())
                        }
                        persistNotes(context, notes)
                    }
                )
            } else if (isSearchActive) {
                KeepSearchField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onClose = {
                        isSearchActive = false
                        searchQuery = ""
                    }
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isViewingArchive) "Archived" else "Notes",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = {
                        isViewingArchive = !isViewingArchive
                        selectedNoteIds.clear()
                        searchQuery = ""
                        isSearchActive = false
                    }) {
                        Text(if (isViewingArchive) "Notes" else "Archive")
                    }
                    IconButton(onClick = { isSearchActive = true }) {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = "Search notes",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (visibleNotes.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = 72.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                            Icon(
                                Icons.AutoMirrored.Filled.NoteAdd,
                                contentDescription = null,
                                modifier = Modifier.padding(20.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (searchQuery.isNotBlank()) "No notes found" else if (isViewingArchive) "No archived notes" else "Nothing here yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (searchQuery.isNotBlank()) "Try another search term." else if (isViewingArchive) "Archived notes will appear here." else "Tap + to write your first note.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val pinnedCount = visibleNotes.count { it.isPinned }
                val hasPinnedAndOthers = pinnedCount > 0 && pinnedCount < visibleNotes.size
                val inlineAdAfterIndex = if (pinnedCount >= 4) pinnedCount - 1 else 3
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Adaptive(minSize = 156.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalItemSpacing = 10.dp
                ) {
                    visibleNotes.forEachIndexed { index, note ->
                        if (index == 0 && pinnedCount > 0) {
                            item(key = "keep_pinned_section", span = StaggeredGridItemSpan.FullLine) {
                                KeepSectionLabel("Pinned")
                            }
                        }
                        if (index == pinnedCount && hasPinnedAndOthers) {
                            item(key = "keep_others_section", span = StaggeredGridItemSpan.FullLine) {
                                KeepSectionLabel("Others", topGap = 14.dp)
                            }
                        }
                        item(key = "keep_note_${note.id}") {
                            KeepNoteCard(
                                note = note,
                                isSelected = note.id in selectedNoteIds,
                                onClick = {
                                    if (selectedNoteIds.isNotEmpty()) toggleNoteSelection(note.id)
                                    else if (note.imagePath != null) viewingImageNote = note else editingNote = note
                                },
                                onLongClick = {
                                    showCreateOptions = false
                                    if (note.id !in selectedNoteIds) selectedNoteIds.add(note.id)
                                },
                                onPinToggle = {
                                    val noteIndex = notes.indexOfFirst { it.id == note.id }
                                    if (noteIndex >= 0) {
                                        notes[noteIndex] = note.copy(isPinned = !note.isPinned, updatedAt = System.currentTimeMillis())
                                        persistNotes(context, notes)
                                    }
                                },
                                isExtractingText = extractingTextNoteId == note.id
                            )
                        }
                        if (index == inlineAdAfterIndex && searchQuery.isBlank() && !isViewingArchive) {
                            item(key = "keep_inline_native_ad", span = StaggeredGridItemSpan.FullLine) {
                                AroInlineNativeAd(compact = true)
                            }
                        }
                    }
                }
            }
        }
        BackHandler(enabled = selectedNoteIds.isNotEmpty()) { selectedNoteIds.clear() }
        BackHandler(enabled = showCreateOptions) { showCreateOptions = false }
        if (selectedNoteIds.isEmpty()) {
            Box(Modifier.fillMaxSize()) {
                if (showCreateOptions) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.42f))
                            .clickable { showCreateOptions = false }
                    )
                }
                AnimatedVisibility(
                    visible = showCreateOptions,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { it / 4 }),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 4 }),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 88.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        KeepCreateAction("Image", Icons.Filled.Image) {
                            showCreateOptions = false
                            showImageSources = true
                        }
                        KeepCreateAction("Drawing", Icons.Filled.Brush) {
                            showCreateOptions = false
                            showDrawing = true
                        }
                        KeepCreateAction("Text", Icons.Filled.TextFields) {
                            showCreateOptions = false
                            creatingNote = true
                        }
                    }
                }
            }
            FloatingActionButton(
                onClick = { showCreateOptions = !showCreateOptions },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
                containerColor = if (showCreateOptions) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primary,
                contentColor = if (showCreateOptions) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    imageVector = if (showCreateOptions) Icons.Filled.Close else Icons.Filled.Add,
                    contentDescription = if (showCreateOptions) "Close create menu" else "Create note"
                )
            }
        }
    }

    if (creatingNote || editingNote != null) {
        KeepNoteEditor(
            note = editingNote,
            onDismiss = { creatingNote = false; editingNote = null },
            onSave = { title, body, colorIndex ->
                val now = System.currentTimeMillis()
                val note = editingNote
                if (note == null) {
                    searchQuery = ""
                    isSearchActive = false
                    isViewingArchive = false
                    notes.add(0, KeepNote(UUID.randomUUID().toString(), title.trim(), body.trim(), now, colorIndex = colorIndex))
                }
                else {
                    val index = notes.indexOfFirst { it.id == note.id }
                    if (index >= 0) notes[index] = note.copy(title = title.trim(), body = body.trim(), updatedAt = now, colorIndex = colorIndex)
                }
                persistNotes(context, notes)
                creatingNote = false
                editingNote = null
            },
            onDelete = editingNote?.let { note ->
                {
                    notes.removeAll { it.id == note.id }
                    note.imagePath?.let { File(it).delete() }
                    persistNotes(context, notes)
                    creatingNote = false
                    editingNote = null
                }
            }
        )
    }

    if (showImageSources) {
        KeepImageSourceDialog(
            onDismiss = { showImageSources = false },
            onTakePhoto = { openCameraCapture() },
            onChooseImage = {
                showImageSources = false
                galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        )
    }
    if (showDrawing) {
        KeepDrawingDialog(
            onDismiss = { showDrawing = false },
            onSave = { title, bitmap ->
                scope.launch {
                    try {
                        val imagePath = withContext(Dispatchers.IO) { saveKeepBitmap(context, bitmap) }
                        addImageNote(imagePath, title.ifBlank { "Drawing" }, openViewer = true)
                        showDrawing = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Toast.makeText(context, failure.localizedMessage ?: "Could not save this drawing.", Toast.LENGTH_LONG).show()
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        )
    }
    viewingImageNote?.let { imageNote ->
        KeepImageViewer(
            note = imageNote,
            isExtractingText = extractingTextNoteId == imageNote.id,
            onDismiss = { viewingImageNote = null },
            onGrabImageText = { grabImageText(imageNote) },
            onEdit = { viewingImageNote = null; editingNote = imageNote },
            onPinToggle = {
                val index = notes.indexOfFirst { it.id == imageNote.id }
                if (index >= 0) {
                    val updated = notes[index].copy(isPinned = !notes[index].isPinned, updatedAt = System.currentTimeMillis())
                    notes[index] = updated
                    viewingImageNote = updated
                    persistNotes(context, notes)
                }
            },
            onCopy = {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(imageNote.imagePath!!))
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "AroScan image", uri))
                Toast.makeText(context, "Image copied.", Toast.LENGTH_SHORT).show()
            },
            onShare = {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(imageNote.imagePath!!))
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(context.contentResolver, "AroScan image", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share image"))
            },
            onDelete = {
                notes.removeAll { it.id == imageNote.id }
                imageNote.imagePath?.let { File(it).delete() }
                persistNotes(context, notes)
                viewingImageNote = null
            }
        )
    }
}

@Composable
private fun KeepImageViewer(
    note: KeepNote,
    isExtractingText: Boolean,
    onDismiss: () -> Unit,
    onGrabImageText: () -> Unit,
    onEdit: () -> Unit,
    onPinToggle: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val imagePath = note.imagePath ?: return
    var menuExpanded by remember(note.id) { mutableStateOf(false) }
    val foreground = Color(0xFFF5E9E2)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF19120F)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = foreground)
                    }
                    Text(
                        "1 of 1",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        color = foreground,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(onClick = onPinToggle) {
                        Icon(
                            if (note.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (note.isPinned) "Unpin image note" else "Pin image note",
                            tint = if (note.isPinned) MaterialTheme.colorScheme.primary else foreground
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Image options", tint = foreground)
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(if (isExtractingText) "Reading image text…" else "Grab image text") },
                                leadingIcon = { Icon(Icons.Filled.TextFields, contentDescription = null) },
                                enabled = !isExtractingText,
                                onClick = { menuExpanded = false; onGrabImageText() }
                            )
                            DropdownMenuItem(
                                text = { Text("Edit note") },
                                onClick = { menuExpanded = false; onEdit() }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy") },
                                leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                onClick = { menuExpanded = false; onCopy() }
                            )
                            DropdownMenuItem(
                                text = { Text("Send") },
                                leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                                onClick = { menuExpanded = false; onShare() }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = { menuExpanded = false; onDelete() }
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    KeepImagePreview(
                        path = imagePath,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        maxDimension = 1800
                    )
                }
            }
        }
    }
}

@Composable
private fun KeepSelectionBar(
    selectedCount: Int,
    allPinned: Boolean,
    archiveView: Boolean,
    onClear: () -> Unit,
    onTogglePin: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onMakeCopy: () -> Unit,
    onColorChange: (Int) -> Unit
) {
    var moreExpanded by remember { mutableStateOf(false) }
    var colorsExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClear) {
            Icon(Icons.Filled.Close, contentDescription = "Clear selection")
        }
        Text(
            "$selectedCount selected",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        IconButton(onClick = onTogglePin) {
            Icon(
                if (allPinned) Icons.Outlined.PushPin else Icons.Filled.PushPin,
                contentDescription = if (allPinned) "Unpin selected notes" else "Pin selected notes"
            )
        }
        Box {
            IconButton(onClick = { colorsExpanded = true }) {
                Icon(Icons.Filled.Palette, contentDescription = "Change note color")
            }
            DropdownMenu(expanded = colorsExpanded, onDismissRequest = { colorsExpanded = false }) {
                listOf("Default", "Primary", "Secondary", "Tertiary", "Gray").forEachIndexed { index, label ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = { colorsExpanded = false; onColorChange(index) }
                    )
                }
            }
        }
        Box {
            IconButton(onClick = { moreExpanded = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More selection actions")
            }
            DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(if (archiveView) "Unarchive" else "Archive") },
                    leadingIcon = { Icon(Icons.Filled.Archive, contentDescription = null) },
                    onClick = { moreExpanded = false; onArchive() }
                )
                DropdownMenuItem(
                    text = { Text("Make a copy") },
                    leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                    onClick = { moreExpanded = false; onMakeCopy() }
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { moreExpanded = false; onDelete() }
                )
            }
        }
    }
}

@Composable
private fun KeepSectionLabel(label: String, topGap: androidx.compose.ui.unit.Dp = 0.dp) {
    Text(
        text = label,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = topGap, bottom = 2.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun KeepSearchField(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 1.dp
    ) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isBlank()) Text("Search your notes", color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            IconButton(
                onClick = { if (query.isBlank()) onClose() else onQueryChange("") },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = if (query.isBlank()) "Close search" else "Clear search",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun KeepCreateAction(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.widthIn(min = 152.dp).heightIn(min = 56.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
        shadowElevation = 5.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun KeepImageSourceDialog(onDismiss: () -> Unit, onTakePhoto: () -> Unit, onChooseImage: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add image", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Take a photo or choose one",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        modifier = Modifier.weight(1f).height(84.dp).clickable(onClick = onTakePhoto),
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = null, tint = scheme.primary)
                            Spacer(Modifier.height(6.dp))
                            Text("Take a photo", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                    Surface(
                        modifier = Modifier.weight(1f).height(84.dp).clickable(onClick = onChooseImage),
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, tint = scheme.primary)
                            Spacer(Modifier.height(6.dp))
                            Text("Choose photo", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
private fun KeepImagePreview(path: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop, maxDimension: Int = 1000) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = path) {
        value = withContext(Dispatchers.IO) { decodeKeepPreview(path, maxDimension) }
    }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val preview = bitmap
        if (preview != null) {
            Image(
                bitmap = preview.asImageBitmap(),
                contentDescription = "Note image",
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Filled.Image, contentDescription = "Image loading", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun decodeKeepPreview(path: String, maxDimension: Int = 1000): Bitmap? {
    return try {
        if (maxDimension <= 0) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    } catch (_: Exception) {
        null
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeepNoteCard(
    note: KeepNote,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPinToggle: () -> Unit,
    isExtractingText: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val backgroundColor = when (note.colorIndex) {
        1 -> scheme.primaryContainer
        2 -> scheme.secondaryContainer
        3 -> scheme.tertiaryContainer
        4 -> scheme.surfaceVariant
        else -> scheme.surfaceContainerLow
    }
    val contentColor = when (note.colorIndex) {
        1 -> scheme.onPrimaryContainer
        2 -> scheme.onSecondaryContainer
        3 -> scheme.onTertiaryContainer
        4 -> scheme.onSurfaceVariant
        else -> scheme.onSurface
    }
    Surface(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(16.dp),
        color = backgroundColor,
        border = if (isSelected) BorderStroke(2.dp, scheme.primary) else null
    ) {
        Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 8.dp, bottom = 12.dp)) {
            note.imagePath?.let { path ->
                Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp))) {
                    KeepImagePreview(path, Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(8.dp))
            }
            if (note.title.isNotBlank() || note.imagePath == null) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(note.title.ifBlank { "Untitled note" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = contentColor, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (note.imagePath == null) {
                        IconButton(onClick = onPinToggle, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = if (note.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                contentDescription = if (note.isPinned) "Unpin note" else "Pin note",
                                tint = if (note.isPinned) scheme.primary else contentColor
                            )
                        }
                    }
                }
            }
            if (isExtractingText) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            if (note.body.isNotBlank()) Text(note.body, style = MaterialTheme.typography.bodyMedium, color = contentColor.copy(alpha = 0.86f), maxLines = 7, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Text(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(note.updatedAt)), style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.72f), modifier = Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun KeepNoteEditor(note: KeepNote?, onDismiss: () -> Unit, onSave: (String, String, Int) -> Unit, onDelete: (() -> Unit)?) {
    var title by remember(note?.id) { mutableStateOf(note?.title.orEmpty()) }
    var body by remember(note?.id) { mutableStateOf(note?.body.orEmpty()) }
    var colorIndex by remember(note?.id) { mutableStateOf(note?.colorIndex ?: 0) }
    if (note?.imagePath != null) {
        KeepImageNoteEditor(
            note = note,
            title = title,
            body = body,
            colorIndex = colorIndex,
            onTitleChange = { title = it },
            onBodyChange = { body = it },
            onColorChange = { colorIndex = it },
            onDismiss = onDismiss,
            onSave = { onSave(title, body, colorIndex) },
            onDelete = onDelete
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (note == null) "New note" else "Edit note") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Title") }, singleLine = true)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = body, onValueChange = { body = it }, modifier = Modifier.fillMaxWidth().height(160.dp), placeholder = { Text("Write a note…") })
                Spacer(Modifier.height(14.dp))
                Text("Note color", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                KeepColorPicker(selectedColor = colorIndex, onColorSelected = { colorIndex = it })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, body, colorIndex) }, enabled = title.isNotBlank() || body.isNotBlank()) { Text("Save") } },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
        shape = RoundedCornerShape(8.dp)
    )
}

@Composable
private fun KeepImageNoteEditor(
    note: KeepNote,
    title: String,
    body: String,
    colorIndex: Int,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onColorChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val imagePath = note.imagePath ?: return
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Text("Image note", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = onSave) { Text("Done") }
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KeepImagePreview(
                        imagePath,
                        Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Fit,
                        maxDimension = 1800
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = onTitleChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Title") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = onBodyChange,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp),
                        placeholder = { Text("Image text or note") },
                        maxLines = 10
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KeepColorPicker(selectedColor = colorIndex, onColorSelected = onColorChange)
                    Spacer(Modifier.weight(1f))
                    onDelete?.let { TextButton(onClick = it) { Text("Delete", color = MaterialTheme.colorScheme.error) } }
                }
            }
        }
    }
}

@Composable
private fun KeepColorPicker(selectedColor: Int, onColorSelected: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val colors = listOf(scheme.surfaceContainerLow, scheme.primaryContainer, scheme.secondaryContainer, scheme.tertiaryContainer, scheme.surfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        colors.forEachIndexed { index, color ->
            Surface(
                modifier = Modifier.size(32.dp).clickable { onColorSelected(index) },
                shape = CircleShape,
                color = color,
                border = if (index == selectedColor) BorderStroke(2.dp, scheme.primary) else BorderStroke(1.dp, scheme.outlineVariant)
            ) {
                if (index == selectedColor) Icon(Icons.Filled.Check, contentDescription = "Selected color", modifier = Modifier.padding(7.dp), tint = scheme.onSurface)
            }
        }
    }
}

private suspend fun importKeepImage(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val bitmap = ScanImageProcessor.load(context, uri, maxDimension = 1800)
    try { saveKeepBitmap(context, bitmap) } finally { bitmap.recycle() }
}

private fun saveKeepBitmap(context: Context, bitmap: Bitmap): String {
    val directory = File(context.filesDir, "keep_images")
    check(directory.isDirectory || directory.mkdirs()) { "Image storage is unavailable." }
    val output = File.createTempFile("note_", ".jpg", directory)
    try {
        FileOutputStream(output).use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)) { "Image could not be saved." }
        }
        return output.absolutePath
    } catch (failure: Exception) {
        output.delete()
        throw failure
    }
}

private suspend fun duplicateKeepNote(note: KeepNote): KeepNote {
    val copiedImagePath = note.imagePath?.let { path ->
        withContext(Dispatchers.IO) {
            val source = File(path)
            check(source.isFile) { "The image file is no longer available." }
            val directory = source.parentFile ?: error("The image folder is unavailable.")
            val copy = File.createTempFile("note_copy_", ".jpg", directory)
            try {
                source.copyTo(copy, overwrite = true)
                copy.absolutePath
            } catch (failure: Exception) {
                copy.delete()
                throw failure
            }
        }
    }
    return note.copy(
        id = UUID.randomUUID().toString(),
        updatedAt = System.currentTimeMillis(),
        isPinned = false,
        isArchived = note.isArchived,
        imagePath = copiedImagePath
    )
}

private fun loadNotes(context: Context): List<KeepNote> = runCatching {
    val json = context.getSharedPreferences("aro_keep_notes", Context.MODE_PRIVATE).getString("notes", "[]") ?: "[]"
    val array = JSONArray(json)
    List(array.length()) { index ->
        val item = array.getJSONObject(index)
        KeepNote(
            id = item.getString("id"),
            title = item.optString("title"),
            body = item.optString("body"),
            updatedAt = item.optLong("updatedAt"),
            isPinned = item.optBoolean("isPinned", false),
            colorIndex = item.optInt("colorIndex", 0).coerceIn(0, 4),
            imagePath = item.optString("imagePath").takeUnless { it.isBlank() || it == "null" },
            isArchived = item.optBoolean("isArchived", false)
        )
    }.sortedByDescending { it.updatedAt }
}.getOrDefault(emptyList())

private fun persistNotes(context: Context, notes: List<KeepNote>) {
    val array = JSONArray()
    notes.forEach { note ->
        array.put(JSONObject().apply {
            put("id", note.id)
            put("title", note.title)
            put("body", note.body)
            put("updatedAt", note.updatedAt)
            put("isPinned", note.isPinned)
            put("colorIndex", note.colorIndex)
            put("imagePath", note.imagePath ?: JSONObject.NULL)
            put("isArchived", note.isArchived)
        })
    }
    context.getSharedPreferences("aro_keep_notes", Context.MODE_PRIVATE).edit().putString("notes", array.toString()).apply()
}
