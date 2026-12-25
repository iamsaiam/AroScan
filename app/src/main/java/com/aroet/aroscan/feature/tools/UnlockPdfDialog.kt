package com.aroet.aroscan.feature.tools

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.aroet.aroscan.core.designsystem.applyAroEdgeToEdge
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class UnlockPdfResult(val fileBytes: Long, val location: String, val documentId: String?, val pages: Int, val protected: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnlockPdfDialog(
    initialUri: Uri?,
    onDismiss: () -> Unit,
    onOpenDocument: (String) -> Unit,
    onLibraryUpdated: () -> Unit,
    onViewInFiles: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf(initialUri) }
    var fileName by remember { mutableStateOf<String?>(null) }
    var protectMode by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<UnlockPdfResult?>(null) }
    val withLegacyStorageAccess = rememberLegacyStorageAccess { error = "Allow storage access to save PDFs on Android 9 and earlier." }
    val progress = remember { MutableStateFlow(0f) }
    val progressValue by progress.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedUri = uri
            fileName = null
            password = ""
            confirmPassword = ""
            result = null
            error = null
        }
    }
    LaunchedEffect(selectedUri) {
        fileName = selectedUri?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull()?.takeIf(String::isNotBlank) ?: "Selected PDF"
            }
        }
    }
    fun processPasswordAction() {
        val uri = selectedUri ?: return
        if (password.isBlank() || busy || (protectMode && (password.length < 4 || password != confirmPassword))) return
        busy = true
        error = null
        progress.value = 0f
        scope.launch {
            var output: File? = null
            var thumbnail: android.graphics.Bitmap? = null
            try {
                if (protectMode) thumbnail = withContext(Dispatchers.IO) { PdfEngine.render(context, uri, 0, 320) }
                val file = withContext(Dispatchers.IO) {
                    if (protectMode) PdfEngine.protect(context, uri, password) { progress.value = it * 0.78f }
                    else PdfEngine.unlock(context, uri, password) { progress.value = it * 0.78f }
                }
                output = file
                val baseName = (fileName ?: "Document.pdf").substringBeforeLast('.', "Document").ifBlank { "Document" }
                val actionName = if (protectMode) "Protected" else "Unlocked"
                val categoryName = if (protectMode) "Protected PDFs" else "Unlocked PDFs"
                val outName = "$baseName - $actionName.pdf"
                val folderName = if (protectMode) "Protected" else "Unlocked"
                val location = ToolRunner.savePdfToolOutputToDevice(context, file, outName, "application/pdf", folderName) { fraction ->
                    progress.value = 0.78f + fraction * 0.10f
                }
                val saved = withContext(Dispatchers.IO) {
                    val pages = PdfEngine.read(context, Uri.fromFile(file), if (protectMode) password else "") { it.numberOfPages }
                    val documentId = DocumentStore(context).importPdfFile(
                        source = file,
                        title = "$baseName - $actionName",
                        pageCount = pages,
                        category = categoryName,
                        isPasswordProtected = protectMode,
                        thumbnailBitmap = thumbnail
                    ) { fraction -> progress.value = 0.88f + fraction * 0.11f }.id
                    pages to documentId
                }
                progress.value = 1f
                result = UnlockPdfResult(file.length(), location, saved.second, saved.first, protectMode)
                file.delete()
                password = ""
                confirmPassword = ""
                onLibraryUpdated()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage?.takeIf { it.isNotBlank() } ?: if (protectMode) "The PDF could not be password-protected." else "Password incorrect, or this PDF could not be unlocked."
                output?.delete()
            } finally { thumbnail?.recycle(); busy = false }
        }
    }
    val pageColor = MaterialTheme.colorScheme.background
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.applyAroEdgeToEdge(view, pageColor.luminance() > .5f)
    }
    BackHandler(busy) {}
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = !busy)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = pageColor,
            topBar = {
                TopAppBar(
                    title = { Text("Unlock PDF") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor),
                    navigationIcon = { IconButton(enabled = !busy, onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }
                )
            },
            bottomBar = {
                if (result == null && !busy) Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Button(
                        enabled = selectedUri == null || (fileName != null && password.isNotBlank() && (!protectMode || (password.length >= 4 && password == confirmPassword))),
                        onClick = if (selectedUri == null) ({ picker.launch(arrayOf("application/pdf")) }) else ({ withLegacyStorageAccess { processPasswordAction() } }),
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(vertical = 15.dp)
                    ) {
                        Icon(if (selectedUri == null) Icons.Default.FolderOpen else if (protectMode) Icons.Default.Lock else Icons.Default.LockOpen, null)
                        Spacer(Modifier.width(9.dp))
                        Text(if (selectedUri == null) "Select PDF file" else if (protectMode) "Protect PDF" else "Unlock PDF")
                    }
                }
            }
        ) { padding ->
            when {
                busy -> Column(Modifier.fillMaxSize().padding(padding).padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(if (protectMode) Icons.Default.Lock else Icons.Default.LockOpen, null, Modifier.padding(18.dp).size(34.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                    Spacer(Modifier.height(20.dp))
                    Text(if (protectMode) "Protecting your PDF" else "Unlocking your PDF", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(if (protectMode) "Applying password protection and saving a secure copy…" else "Verifying password and preparing an unlocked copy…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    LinearProgressIndicator(progress = { progressValue.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 24.dp))
                    Text("${(progressValue * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp))
                }
                result != null -> Column(Modifier.fillMaxSize().padding(padding).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.CheckCircle, null, Modifier.padding(18.dp).size(38.dp), tint = MaterialTheme.colorScheme.primary) }
                    Text(if (result!!.protected) "PDF protected" else "PDF unlocked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
                    Text("${result!!.pages} ${if (result!!.pages == 1) "page" else "pages"} · ${android.text.format.Formatter.formatShortFileSize(context, result!!.fileBytes)}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    Card(Modifier.fillMaxWidth().padding(top = 24.dp), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Saved on your device", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(result!!.location, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Button(onClick = {
                        result!!.documentId?.let { onDismiss(); onOpenDocument(it) }
                    }, modifier = Modifier.fillMaxWidth().padding(top = 18.dp), shape = RoundedCornerShape(8.dp)) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(8.dp))
                        Text(if (result!!.protected) "Open protected PDF" else "Open unlocked PDF")
                    }
                    OutlinedButton(onClick = { onDismiss(); onViewInFiles() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) { Text("View in Files") }
                    TextButton(onClick = { result = null; selectedUri = null; fileName = null; error = null; password = ""; confirmPassword = "" }) { Text(if (result!!.protected) "Protect another PDF" else "Unlock another PDF") }
                }
                selectedUri == null -> Box(Modifier.fillMaxSize().padding(padding).padding(20.dp), contentAlignment = Alignment.Center) {
                    Column(verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PasswordModeSelector(
                            protectMode = protectMode,
                            onSelect = { protect -> protectMode = protect; password = ""; confirmPassword = ""; error = null }
                        )
                        Card(onClick = { picker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.FolderOpen, null, Modifier.padding(16.dp).size(34.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                                Text("Select a PDF file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(if (protectMode) "Choose the PDF you want to secure with a password." else "Choose a password-protected PDF from your phone storage.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(onClick = { picker.launch(arrayOf("application/pdf")) }, shape = RoundedCornerShape(8.dp)) { Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.width(8.dp)); Text("Choose PDF") }
                            }
                        }
                    }
                }
                else -> Column(Modifier.fillMaxSize().padding(padding).imePadding(), verticalArrangement = Arrangement.Center) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        PasswordModeSelector(
                            protectMode = protectMode,
                            onSelect = { protect -> protectMode = protect; password = ""; confirmPassword = ""; error = null }
                        )
                        Text(if (protectMode) "Set a password" else "Remove password protection", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (protectMode) "Choose a password to secure this PDF. The protected copy will be saved in your device's AroScan PDF Tools folder."
                            else "Enter the current password. Your unlocked copy will be saved to AroScan PDF Tools and your library.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Card(shape = RoundedCornerShape(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) { Icon(Icons.Default.PictureAsPdf, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                                Column(Modifier.weight(1f)) {
                                    Text(fileName ?: "Reading file name…", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (protectMode) "PDF to protect" else "Password-protected PDF", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { picker.launch(arrayOf("application/pdf")); error = null }) { Text("Change") }
                                IconButton(onClick = { selectedUri = null; fileName = null; password = ""; confirmPassword = ""; error = null }) { Icon(Icons.Default.Close, "Remove PDF") }
                            }
                        }
                        OutlinedTextField(
                            value = password, onValueChange = { password = it.take(128); error = null }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text(if (protectMode) "New password (at least 4 characters)" else "Current PDF password") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = { IconButton(onClick = { passwordVisible = !passwordVisible }) { Icon(if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (passwordVisible) "Hide password" else "Show password") } }
                        )
                        if (protectMode) OutlinedTextField(
                            value = confirmPassword, onValueChange = { confirmPassword = it.take(128); error = null }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Confirm password") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation()
                        )
                        Text(
                            if (protectMode) "Your original PDF stays unchanged. Keep this password safe; it is required to open the protected copy."
                            else "Your original PDF stays unchanged. The unlocked copy is saved separately.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (protectMode && confirmPassword.isNotEmpty() && password != confirmPassword) Text("Passwords do not match.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordModeSelector(protectMode: Boolean, onSelect: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
            selected = protectMode,
            onClick = { onSelect(true) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Protect PDF with a password") },
            leadingIcon = { Icon(Icons.Default.Lock, null) }
        )
        FilterChip(
            selected = !protectMode,
            onClick = { onSelect(false) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Remove password from PDF") },
            leadingIcon = { Icon(Icons.Default.LockOpen, null) }
        )
    }
}
