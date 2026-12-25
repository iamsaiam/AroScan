package com.aroet.aroscan.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aroet.aroscan.core.designsystem.theme.ThemeViewModel
import com.aroet.aroscan.core.ads.AroAdsConsent
import com.aroet.aroscan.core.ads.AroInterstitialAds
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val appearanceModes = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
private val cameraOrientations = listOf("Auto", "Portrait", "Landscape")
private data class LibrarySummary(val documentCount: Int, val bytesUsed: Long)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeViewModel: ThemeViewModel,
    onNavigateBack: () -> Unit,
    onLibraryUpdated: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("scanner_settings", Context.MODE_PRIVATE)
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val appearance by themeViewModel.appearance.collectAsState()
    val privacyOptionsRequired by AroAdsConsent.privacyOptionsRequired.collectAsState()
    val activity = remember(context) { AroAdsConsent.activityFrom(context) }

    var autoCapture by remember { mutableStateOf(preferences.getBoolean("auto_capture", true)) }
    var autoCrop by remember { mutableStateOf(preferences.getBoolean("auto_crop", true)) }
    var adjustAfterEachScan by remember { mutableStateOf(preferences.getBoolean("adjust_after_each_scan", true)) }
    var useSystemCamera by remember { mutableStateOf(preferences.getBoolean("use_system_camera", false)) }
    var importFromGallery by remember { mutableStateOf(preferences.getBoolean("import_from_gallery", false)) }
    var saveScansToGallery by remember { mutableStateOf(preferences.getBoolean("save_scans_to_gallery", false)) }
    var grid by remember { mutableStateOf(preferences.getBoolean("grid", false)) }
    var spiritLevel by remember { mutableStateOf(preferences.getBoolean("spirit_level", false)) }
    var shutterSound by remember { mutableStateOf(preferences.getBoolean("shutter_sound", false)) }
    var orientation by remember { mutableStateOf(preferences.getString("orientation", "Auto") ?: "Auto") }
    var orientationMenuExpanded by remember { mutableStateOf(false) }
    var libraryActionInProgress by remember { mutableStateOf(false) }
    var librarySummary by remember { mutableStateOf<LibrarySummary?>(null) }
    var isLoadingLibrarySummary by remember { mutableStateOf(true) }

    fun refreshLibrarySummary() {
        scope.launch {
            isLoadingLibrarySummary = true
            librarySummary = runCatching {
                withContext(Dispatchers.IO) {
                    val documentCount = DocumentStore(context).list().size
                    val bytesUsed = File(context.filesDir, "documents")
                        .walkTopDown()
                        .filter { it.isFile }
                        .sumOf { it.length() }
                    LibrarySummary(documentCount, bytesUsed)
                }
            }.getOrNull()
            isLoadingLibrarySummary = false
        }
    }

    LaunchedEffect(Unit) { refreshLibrarySummary() }

    fun runLibraryAction(action: suspend () -> String, onSuccess: () -> Unit = {}) {
        if (libraryActionInProgress) return
        scope.launch {
            libraryActionInProgress = true
            var feedback = "The library action failed."
            try {
                feedback = withContext(Dispatchers.IO) { action() }
                onSuccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                feedback = failure.localizedMessage ?: feedback
            } finally {
                libraryActionInProgress = false
            }
            snackbarHostState.showSnackbar(feedback)
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) runLibraryAction(action = {
            val output = context.contentResolver.openOutputStream(uri)
                ?: error("Could not open the selected backup location.")
            DocumentStore(context).backup(output)
            "AroScan backup created successfully."
        })
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) runLibraryAction(action = {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Could not open the selected backup file.")
            val restoredCount = DocumentStore(context).restore(input)
            "Restored $restoredCount documents. Existing files were kept."
        }, onSuccess = {
            onLibraryUpdated()
            refreshLibrarySummary()
        })
    }

    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            SettingsSection(title = "APPEARANCE", icon = Icons.Default.Palette) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        appearanceModes.forEach { (mode, label) ->
                            SegmentedButton(
                                selected = appearance == mode,
                                onClick = { themeViewModel.setAppearance(mode) },
                                shape = RectangleShape
                            ) {
                                Text(label)
                            }
                        }
                    }
                }
            }

            SettingsSection(title = "SCANNING & CAPTURE", icon = Icons.Default.CameraAlt) {
                SettingsSwitchRow(
                    "Automatic capture",
                    "Capture when the page is held steady.",
                    autoCapture
                ) {
                    autoCapture = it
                    preferences.edit().putBoolean("auto_capture", it).apply()
                }
                SettingsDivider()
                SettingsSwitchRow(
                    "Auto-adjust borders",
                    "Detect page edges automatically while scanning.",
                    autoCrop
                ) {
                    autoCrop = it
                    preferences.edit().putBoolean("auto_crop", it).apply()
                }
                SettingsDivider()
                SettingsSwitchRow(
                    "Review each scan",
                    "Open the crop and adjustment screen after capture.",
                    adjustAfterEachScan
                ) {
                    adjustAfterEachScan = it
                    preferences.edit().putBoolean("adjust_after_each_scan", it).apply()
                }
                SettingsDivider()
                SettingsSwitchRow(
                    "Use device camera app",
                    "Use the Android camera app for single-page scans.",
                    useSystemCamera
                ) {
                    useSystemCamera = it
                    preferences.edit().putBoolean("use_system_camera", it).apply()
                }
                SettingsDivider()
                SettingsSwitchRow(
                    "Open gallery when scanning",
                    "Choose existing images when Smart Scan opens.",
                    importFromGallery
                ) {
                    importFromGallery = it
                    preferences.edit().putBoolean("import_from_gallery", it).apply()
                }
                SettingsDivider()
                SettingsSwitchRow(
                    "Save scans to Photos",
                    "Also save captured page images to your gallery.",
                    saveScansToGallery
                ) {
                    saveScansToGallery = it
                    preferences.edit().putBoolean("save_scans_to_gallery", it).apply()
                }
            }

            SettingsSection(title = "VIEWFINDER", icon = Icons.Default.Settings) {
                SettingsSwitchRow("Grid lines", "Show alignment guides in the camera view.", grid) {
                    grid = it
                    preferences.edit().putBoolean("grid", it).apply()
                }
                SettingsDivider()
                SettingsSwitchRow("Level guide", "Show a guide to help keep the camera level.", spiritLevel) {
                    spiritLevel = it
                    preferences.edit().putBoolean("spirit_level", it).apply()
                }
                SettingsDivider()
                SettingsSwitchRow("Shutter sound", "Play a sound when a page is captured.", shutterSound) {
                    shutterSound = it
                    preferences.edit().putBoolean("shutter_sound", it).apply()
                }
                SettingsDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { orientationMenuExpanded = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Camera orientation", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Choose how the camera preview is oriented.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.foundation.layout.Box {
                        TextButton(onClick = { orientationMenuExpanded = true }) { Text(orientation) }
                        DropdownMenu(
                            expanded = orientationMenuExpanded,
                            onDismissRequest = { orientationMenuExpanded = false }
                        ) {
                            cameraOrientations.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    leadingIcon = {
                                        RadioButton(
                                            selected = orientation == option,
                                            onClick = null
                                        )
                                    },
                                    onClick = {
                                        orientation = option
                                        preferences.edit().putString("orientation", option).apply()
                                        orientationMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            SettingsSection(title = "LIBRARY & BACKUP", icon = Icons.Default.FileUpload) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            librarySummary?.documentCount?.toString() ?: "—",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text("Saved documents", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            when {
                                isLoadingLibrarySummary -> "Loading…"
                                librarySummary != null -> Formatter.formatShortFileSize(context, librarySummary!!.bytesUsed)
                                else -> "Unavailable"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text("Storage used", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                SettingsDivider()
                if (libraryActionInProgress) {
                    androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                SettingsActionRow(
                    icon = Icons.Default.FileUpload,
                    title = "Back up your library",
                    description = "Create a ZIP backup of saved scans and document details.",
                    actionLabel = if (libraryActionInProgress) "Working…" else "Back up",
                    enabled = !libraryActionInProgress
                ) {
                    backupLauncher.launch("AroScan-backup.zip")
                }
                SettingsDivider()
                SettingsActionRow(
                    icon = Icons.Default.FileDownload,
                    title = "Restore a backup",
                    description = "Add documents from an AroScan ZIP backup. Existing files stay unchanged.",
                    actionLabel = if (libraryActionInProgress) "Working…" else "Restore",
                    enabled = !libraryActionInProgress
                ) {
                    restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                }
            }

            SettingsSection(title = "PRIVACY & ABOUT", icon = Icons.Default.Security) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Your documents stay on this device",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "Scans and OCR text stay in AroScan's private storage and are excluded from cloud backups. Android can transfer app data directly when moving to another device. Manual backups are written only to the location you choose. Fax sends the document you select to the configured fax service.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (privacyOptionsRequired && activity != null) {
                        TextButton(
                            onClick = {
                                AroAdsConsent.showPrivacyOptions(activity) {
                                    AroInterstitialAds.preload(activity)
                                }
                            },
                            modifier = Modifier.align(Alignment.Start)
                        ) {
                            Text("Privacy choices")
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("AroScan", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Version ${versionName.ifBlank { "1.0" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = {
                            val intent = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            context.startActivity(intent)
                        },
                        modifier = Modifier.align(Alignment.Start)
                    ) {
                        Text("Open app permissions")
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Column(content = content)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 24.dp, end = 24.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

@Composable
private fun SettingsActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    actionLabel: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(enabled = enabled, onClick = onClick) { Text(actionLabel) }
    }
}
