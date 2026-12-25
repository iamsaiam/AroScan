package com.aroet.aroscan.feature.pdfviewer

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material.icons.filled.Print
import com.aroet.aroscan.core.storage.DocumentPrinting
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.aroet.aroscan.core.model.Document
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentSharing
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

private data class OpenPdf(val document: Document, val pages: Int, val encrypted: Boolean = false, val temporaryFile: File? = null)
private data class PdfSearchResult(val pageIndex: Int, val snippet: String, val matchStart: Int, val matchEnd: Int)

private fun requiresPdfPassword(failure: Throwable): Boolean = generateSequence(failure) { it.cause }.any { cause ->
    cause.javaClass.simpleName.contains("InvalidPassword", ignoreCase = true) ||
        cause.message.orEmpty().contains("password", ignoreCase = true) ||
        cause.message.orEmpty().contains("decrypt", ignoreCase = true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    documentId: String?,
    onNavigateBack: () -> Unit,
    onEditPdfClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    externalUri: Uri? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { DocumentStore(context.applicationContext) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var editProgress by remember { mutableFloatStateOf(0f) }
    var passwordInput by remember(documentId, externalUri) { mutableStateOf("") }
    var verifiedPassword by remember(documentId, externalUri) { mutableStateOf<String?>(null) }
    var verifiedPageCount by remember(documentId, externalUri) { mutableIntStateOf(0) }
    var verifyingPassword by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember(documentId, externalUri) { mutableStateOf(false) }
    var searchQuery by remember(documentId, externalUri) { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<PdfSearchResult>>(emptyList()) }
    var activeSearchResult by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val opened by produceState<OpenPdf?>(null, documentId, externalUri) {
        try {
            value = withContext(Dispatchers.IO) {
                if (externalUri != null) {
                    val folder = File(context.cacheDir, "external_pdfs").apply { mkdirs() }
                    val name = runCatching {
                        context.contentResolver.query(externalUri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Document.pdf"
                    val file = File(folder, "${System.currentTimeMillis()}-${name.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
                    try {
                        context.contentResolver.openInputStream(externalUri)?.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
                            ?: error("This PDF could not be opened from storage.")
                        val metadata = try {
                            PdfEngine.read(context, Uri.fromFile(file)) { it.numberOfPages to it.isEncrypted }
                        } catch (failure: Exception) {
                            if (requiresPdfPassword(failure)) 0 to true else throw failure
                        }
                        val pages = metadata.first
                        require(metadata.second || pages > 0) { "This PDF has no pages." }
                        val size = android.text.format.Formatter.formatShortFileSize(context, file.length())
                        val now = System.currentTimeMillis()
                        OpenPdf(Document("external_${file.name}", name.removeSuffix(".pdf"), pages, now, now, category = "PDF", fileSizeFormatted = size, pdfPath = file.absolutePath), pages, metadata.second, file)
                    } catch (failure: Exception) {
                        file.delete()
                        throw failure
                    }
                } else {
                    val document = checkNotNull(store.find(documentId ?: "")) { "This document could not be found." }
                    if (document.isPasswordProtected) OpenPdf(document, document.pageCount, encrypted = true)
                    else {
                        val descriptor = ParcelFileDescriptor.open(File(checkNotNull(document.pdfPath)), ParcelFileDescriptor.MODE_READ_ONLY)
                        val pages = descriptor.use { PdfRenderer(it).use { renderer -> renderer.pageCount } }
                        OpenPdf(document, pages)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            errorMessage = error.localizedMessage ?: "The PDF could not be opened."
        }
    }
    DisposableEffect(opened?.temporaryFile) {
        val file = opened?.temporaryFile
        onDispose { file?.delete() }
    }
    LaunchedEffect(searchQuery, opened?.document?.pdfPath) {
        val query = searchQuery.trim()
        val path = opened?.document?.pdfPath
        if (query.isBlank() || path == null) {
            searchResults = emptyList()
            activeSearchResult = 0
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(250)
        try {
            val matches = withContext(Dispatchers.IO) {
                val found = mutableListOf<PdfSearchResult>()
                val searchContext = currentCoroutineContext()
                PdfEngine.read(context, Uri.fromFile(File(path)), verifiedPassword.orEmpty()) { document ->
                    for (pageIndex in 0 until document.numberOfPages) {
                        searchContext.ensureActive()
                        val pageText = PDFTextStripper().apply {
                            sortByPosition = true
                            startPage = pageIndex + 1
                            endPage = pageIndex + 1
                        }.getText(document).replace('\n', ' ').replace('\r', ' ').trim()
                        var offset = 0
                        while (found.size < 1000) {
                            val matchIndex = pageText.indexOf(query, offset, ignoreCase = true)
                            if (matchIndex < 0) break
                            val snippetStart = (matchIndex - 45).coerceAtLeast(0)
                            val snippetEnd = (matchIndex + query.length + 65).coerceAtMost(pageText.length)
                            val prefix = if (snippetStart > 0) "…" else ""
                            val snippet = prefix + pageText.substring(snippetStart, snippetEnd) + if (snippetEnd < pageText.length) "…" else ""
                            found += PdfSearchResult(pageIndex, snippet, prefix.length + matchIndex - snippetStart, prefix.length + matchIndex - snippetStart + query.length)
                            offset = matchIndex + query.length.coerceAtLeast(1)
                        }
                        if (found.size >= 1000) break
                    }
                }
                found
            }
            searchResults = matches
            activeSearchResult = 0
            matches.firstOrNull()?.let { listState.animateScrollToItem(it.pageIndex) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            searchResults = emptyList()
        } finally {
            searching = false
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            exporting = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val document = checkNotNull(opened?.document) { "This document could not be found." }
                        val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("The destination could not be opened.")
                        output.use { destination -> File(checkNotNull(document.pdfPath)).inputStream().use { it.copyTo(destination) } }
                    }
                    Toast.makeText(context, "PDF exported successfully.", Toast.LENGTH_SHORT).show()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Toast.makeText(context, error.localizedMessage ?: "Export failed. Please try again.", Toast.LENGTH_LONG).show()
                } finally {
                    exporting = false
                }
            }
        }
    }
    fun verifyPassword(pdf: OpenPdf) {
        if (verifyingPassword || passwordInput.isBlank()) return
        verifyingPassword = true
        passwordError = null
        scope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    PdfEngine.read(context, Uri.fromFile(File(checkNotNull(pdf.document.pdfPath))), passwordInput) { it.numberOfPages }
                }
                require(count > 0) { "This PDF has no pages." }
                verifiedPassword = passwordInput
                verifiedPageCount = count
                passwordError = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                passwordError = "That password didn't open this PDF. Check it and try again."
            } finally { verifyingPassword = false }
        }
    }
    val resolvedPageCount = opened?.let { if (it.encrypted) verifiedPageCount else it.pages } ?: 0
    val canReadPdf = opened?.let { !it.encrypted || verifiedPassword != null } == true
    BackHandler(enabled = exporting || editing || verifyingPassword || searchOpen) {
        if (searchOpen) {
            searchOpen = false
            searchQuery = ""
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = {
                if (searchOpen) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(120) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Search in PDF") }
                    )
                } else Text(opened?.document?.title ?: if (externalUri != null) "Opening PDF…" else "Saved PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
                navigationIcon = {
                    IconButton(enabled = !exporting && !editing, onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }, actions = {
                    if (searchOpen) {
                        Text(if (searching) "…" else if (searchResults.isEmpty()) "0/0" else "${activeSearchResult + 1}/${searchResults.size}", style = MaterialTheme.typography.labelMedium)
                        IconButton(enabled = !searching && activeSearchResult > 0, onClick = {
                            activeSearchResult--
                            scope.launch { listState.animateScrollToItem(searchResults[activeSearchResult].pageIndex) }
                        }) { Icon(Icons.Default.KeyboardArrowUp, "Previous match") }
                        IconButton(enabled = !searching && activeSearchResult < searchResults.lastIndex, onClick = {
                            activeSearchResult++
                            scope.launch { listState.animateScrollToItem(searchResults[activeSearchResult].pageIndex) }
                        }) { Icon(Icons.Default.KeyboardArrowDown, "Next match") }
                        IconButton(onClick = { searchOpen = false; searchQuery = "" }) { Icon(Icons.Default.Close, "Close search") }
                    } else {
                    IconButton(enabled = canReadPdf && !exporting && !editing, onClick = { searchOpen = true }) { Icon(Icons.Default.Search, "Search in PDF") }
                    IconButton(enabled = canReadPdf && !exporting && !editing && opened?.encrypted != true, onClick = {
                        opened?.document?.let { DocumentPrinting.print(context, File(checkNotNull(it.pdfPath)), it.title) }
                    }) { Icon(Icons.Default.Print, "Print PDF") }
                    IconButton(enabled = opened != null && !exporting && !editing, onClick = {
                        val title = opened?.document?.title ?: "Scanned document"
                        exportLauncher.launch(title.replace('/', '_').replace('\\', '_') + ".pdf")
                    }) { Icon(Icons.Default.Download, "Save PDF to device") }
                    IconButton(enabled = canReadPdf && !exporting && !editing, onClick = {
                        try {
                            opened?.document?.let { DocumentSharing.share(context, listOf(it)) }
                        } catch (error: Exception) {
                            Toast.makeText(context, error.localizedMessage ?: "Sharing failed.", Toast.LENGTH_LONG).show()
                        }
                    }) { Icon(Icons.Default.Share, "Share PDF") }
                    }
                })
        },
        bottomBar = {
            val pdf = opened
            if (pdf != null && errorMessage == null && canReadPdf) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (editing) {
                        LinearProgressIndicator(
                            progress = { editProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        )
                    }
                    Button(
                        onClick = {
                            if (!editing && !exporting) {
                                editing = true
                                editProgress = 0f
                                scope.launch {
                                    try {
                                        val targetId = withContext(Dispatchers.IO) {
                                            if (pdf.encrypted) {
                                                val unlocked = PdfEngine.unlock(
                                                    context,
                                                    Uri.fromFile(File(checkNotNull(pdf.document.pdfPath))),
                                                    verifiedPassword.orEmpty()
                                                )
                                                try {
                                                    store.importPdfFile(
                                                        source = unlocked,
                                                        title = "${pdf.document.title} - Editable copy",
                                                        pageCount = resolvedPageCount,
                                                        category = "PDF"
                                                    ) { fraction -> editProgress = fraction * 0.95f }.id
                                                } finally { unlocked.delete() }
                                            } else if (pdf.document.id.startsWith("external_")) {
                                                store.importPdfFile(
                                                    source = File(checkNotNull(pdf.document.pdfPath)),
                                                    title = pdf.document.title,
                                                    pageCount = resolvedPageCount,
                                                    category = "PDF"
                                                ) { fraction -> editProgress = fraction * 0.95f }.id
                                            } else pdf.document.id
                                        }
                                        editProgress = 1f
                                        onEditPdfClick(targetId)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        Toast.makeText(context, error.localizedMessage ?: "Could not open the PDF editor.", Toast.LENGTH_LONG).show()
                                        editing = false
                                    }
                                }
                            }
                        },
                        enabled = !editing && !exporting,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                    ) {
                        if (editing) {
                            CircularProgressIndicator(Modifier.width(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondary)
                            Spacer(Modifier.width(10.dp))
                            Text("Preparing editor…")
                        } else {
                            Icon(Icons.Default.Edit, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Edit a copy")
                        }
                    }
                }
            }
        }
    ) { padding ->
        val pdf = opened
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            when {
                errorMessage != null -> Text(errorMessage!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                pdf == null -> CircularProgressIndicator()
                pdf.encrypted && verifiedPassword == null -> Column(
                    Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("This PDF is password-protected", style = MaterialTheme.typography.titleLarge)
                    Text("Enter its password to read it. AroScan won’t save the password.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it.take(128); passwordError = null },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !verifyingPassword,
                        singleLine = true,
                        label = { Text("PDF password") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Button(enabled = !verifyingPassword, onClick = { verifyPassword(pdf) }, modifier = Modifier.fillMaxWidth()) {
                        if (verifyingPassword) CircularProgressIndicator(Modifier.width(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.LockOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (verifyingPassword) "Checking password…" else "Open PDF")
                    }
                    passwordError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
                else -> {
                    val renderWidth = (LocalConfiguration.current.screenWidthDp * LocalDensity.current.density).toInt().coerceIn(320, 1600)
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$resolvedPageCount ${if (resolvedPageCount == 1) "page" else "pages"} · ${pdf.document.fileSizeFormatted}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val currentPage = listState.firstVisibleItemIndex.coerceIn(0, resolvedPageCount - 1)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(enabled = currentPage > 0, onClick = { scope.launch { listState.animateScrollToItem(currentPage) } }) { Icon(Icons.Default.KeyboardArrowUp, "Previous page") }
                                Text("${currentPage + 1} / $resolvedPageCount", style = MaterialTheme.typography.labelMedium)
                                IconButton(enabled = currentPage < resolvedPageCount - 1, onClick = { scope.launch { listState.animateScrollToItem(currentPage + 1) } }) { Icon(Icons.Default.KeyboardArrowDown, "Next page") }
                            }
                        }
                        if (searchOpen && searchQuery.isNotBlank()) {
                            val activeMatch = searchResults.getOrNull(activeSearchResult)
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                when {
                                    searching -> Text("Searching this PDF…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    activeMatch == null -> Text("No text matches. Scanned pages may not contain searchable text.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    else -> {
                                        Column(Modifier.weight(1f)) {
                                            Text("Page ${activeMatch.pageIndex + 1} · match ${activeSearchResult + 1} of ${searchResults.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                            val highlightColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                                            val highlightTextColor = MaterialTheme.colorScheme.onSecondaryContainer
                                            val highlighted = buildAnnotatedString {
                                                append(activeMatch.snippet.substring(0, activeMatch.matchStart))
                                                pushStyle(SpanStyle(background = highlightColor, color = highlightTextColor))
                                                append(activeMatch.snippet.substring(activeMatch.matchStart, activeMatch.matchEnd.coerceAtMost(activeMatch.snippet.length)))
                                                pop()
                                                append(activeMatch.snippet.substring(activeMatch.matchEnd.coerceAtMost(activeMatch.snippet.length)))
                                            }
                                            Text(highlighted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text("${activeMatch.pageIndex + 1}/$resolvedPageCount", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    }
                                }
                            }
                        }
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(resolvedPageCount) { page -> PdfPage(checkNotNull(pdf.document.pdfPath), page, renderWidth, pdf.encrypted, verifiedPassword.orEmpty()) }
                        }
                    }
                }
            }
            if (exporting) CircularProgressIndicator()
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun PdfPage(path: String, pageNumber: Int, width: Int, encrypted: Boolean, password: String) {
    val context = LocalContext.current
    var errorMessage by remember(path, pageNumber) { mutableStateOf<String?>(null) }
    val bitmap by produceState<Bitmap?>(null, path, pageNumber, width, encrypted, password) {
        value = null
        try {
            value = withContext(Dispatchers.IO) {
                if (encrypted) {
                    PdfEngine.render(context, Uri.fromFile(File(path)), pageNumber, width, password)
                } else {
                    ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            renderer.openPage(pageNumber).use { page ->
                                Bitmap.createBitmap(width, (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1),
                                    Bitmap.Config.ARGB_8888).also {
                                    it.eraseColor(AndroidColor.WHITE)
                                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            errorMessage = error.localizedMessage ?: "This page could not be displayed."
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val image = bitmap
        if (image != null) {
            var zoom by remember(path, pageNumber) { mutableFloatStateOf(1f) }
            var offset by remember(path, pageNumber) { mutableStateOf(Offset.Zero) }
            val transformation = rememberTransformableState { factor, pan, _ ->
                zoom = (zoom * factor).coerceIn(1f, 5f)
                offset = if (zoom == 1f) Offset.Zero else offset + pan
            }
            Box(Modifier.fillMaxWidth().clipToBounds().transformable(transformation, canPan = { zoom > 1f })
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom = if (zoom > 1f) 1f else 2f; offset = Offset.Zero }) }) {
                Image(image.asImageBitmap(), "PDF page " + (pageNumber + 1),
                    Modifier.fillMaxWidth().graphicsLayer {
                        scaleX = zoom; scaleY = zoom
                        translationX = offset.x.coerceIn(-size.width * (zoom - 1) / 2, size.width * (zoom - 1) / 2)
                        translationY = offset.y.coerceIn(-size.height * (zoom - 1) / 2, size.height * (zoom - 1) / 2)
                    }.background(Color.White), contentScale = ContentScale.FillWidth)
            }
        }
        else if (errorMessage != null) Text(errorMessage!!, color = MaterialTheme.colorScheme.error)
        else CircularProgressIndicator(Modifier.padding(24.dp))
    }
}
