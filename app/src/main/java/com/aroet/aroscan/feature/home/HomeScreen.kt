package com.aroet.aroscan.feature.home

import android.app.Activity
import android.widget.Toast
import com.aroet.aroscan.core.storage.DocumentSharing
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aroet.aroscan.core.designsystem.components.AroBottomBar
import com.aroet.aroscan.core.designsystem.components.AroDocumentGridCard
import com.aroet.aroscan.core.designsystem.components.AroDocumentListItem
import com.aroet.aroscan.core.designsystem.components.AroEmptyStateView
import com.aroet.aroscan.core.designsystem.components.AroFilterChipRow
import com.aroet.aroscan.core.designsystem.components.AroSelectionTopBar
import com.aroet.aroscan.core.designsystem.components.AroTab
import com.aroet.aroscan.core.designsystem.components.AroToolsTopBar
import com.aroet.aroscan.core.designsystem.components.SelectionBottomBar
import com.aroet.aroscan.core.designsystem.components.SelectionMoreBottomSheet
import com.aroet.aroscan.core.ads.AroBannerAd
import com.aroet.aroscan.feature.files.FilesScreen
import com.aroet.aroscan.feature.keep.KeepScreen
import com.aroet.aroscan.feature.tools.ToolsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import com.aroet.aroscan.core.designsystem.components.rememberFileExporter
import com.aroet.aroscan.core.storage.DocumentPrinting
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.feature.tools.LibraryToolDialog
import android.net.Uri
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToScanner: (String) -> Unit,
    onNavigateToIdScanner: () -> Unit = {},
    onNavigateToEditor: (String) -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = rememberFileExporter()
    var selectionDialog by remember { mutableStateOf<String?>(null) }
    var selectionValue by remember { mutableStateOf("") }
    var libraryTool by remember { mutableStateOf<String?>(null) }
    var selectedTab by remember { mutableStateOf(AroTab.HOME) }
    var isSearchActive by remember { mutableStateOf(false) }
    var isFilesSearchActive by remember { mutableStateOf(false) }
    var isToolsSearchActive by remember { mutableStateOf(false) }
    var toolsSearchQuery by remember { mutableStateOf("") }
    var showMoreSelectionSheet by remember { mutableStateOf(false) }
    var showExitBanner by remember { mutableStateOf(false) }
    var lastBackPressedTime by remember { mutableLongStateOf(0L) }

    val uiState by viewModel.uiState.collectAsState()
    val isSelectionMode = uiState.selectedDocIds.isNotEmpty()
    val selectedDocuments = uiState.documents.filter { it.id in uiState.selectedDocIds }
    LaunchedEffect(selectedTab) { viewModel.refreshDocuments() }
    fun editSelection(kind: String) {
        selectionValue = when (kind) {
            "rename" -> selectedDocuments.singleOrNull()?.title.orEmpty()
            "tags" -> selectedDocuments.firstOrNull()?.tags?.joinToString(", ").orEmpty()
            else -> selectedDocuments.firstOrNull()?.folder.orEmpty()
        }
        selectionDialog = kind
    }
    fun selectedPdf(action: (File) -> Unit) {
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    require(selectedDocuments.isNotEmpty())
                    val files = selectedDocuments.map { File(checkNotNull(it.pdfPath)) }
                    if (files.size == 1) files.single() else PdfEngine.merge(context, files.map { Uri.fromFile(it) })
                }
                action(file)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) { Toast.makeText(context, failure.localizedMessage, Toast.LENGTH_LONG).show() }
        }
    }


    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearError()
        }
    }

    // Handle Double Back To Exit
    BackHandler {
        if (isSelectionMode) {
            viewModel.clearSelection()
        } else if (selectedTab == AroTab.TOOLS && isToolsSearchActive) {
            isToolsSearchActive = false
            toolsSearchQuery = ""
        } else if ((selectedTab == AroTab.FILES || selectedTab == AroTab.KEEP) && isFilesSearchActive) {
            isFilesSearchActive = false
            viewModel.onSearchQueryChanged("")
        } else if (isSearchActive) {
            isSearchActive = false
            viewModel.onSearchQueryChanged("")
        } else {
            val currentTime = System.currentTimeMillis()
            if (currentTime - lastBackPressedTime < 2000) {
                (context as? Activity)?.finish()
            } else {
                lastBackPressedTime = currentTime
                showExitBanner = true
            }
        }
    }

    // Auto-hide Exit Banner after 2 seconds
    LaunchedEffect(showExitBanner) {
        if (showExitBanner) {
            delay(2000)
            showExitBanner = false
        }
    }

    val totalItemCount = if (selectedTab == AroTab.FILES) uiState.documents.size else uiState.filteredDocuments.size

    Scaffold(
        topBar = {
            if (isSelectionMode) {
                AroSelectionTopBar(
                    selectedCount = uiState.selectedDocIds.size,
                    totalCount = totalItemCount,
                    onClearSelection = { viewModel.clearSelection() },
                    onToggleSelectAll = { viewModel.toggleSelectAll() }
                )
            } else {
                when (selectedTab) {
                    AroTab.HOME -> if (!isSearchActive) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .background(MaterialTheme.colorScheme.background)
                        ) {
                            AroBannerAd(compact = true)
                        }
                    } else {
                        Spacer(modifier = Modifier.statusBarsPadding())
                    }
                    AroTab.FILES -> Unit
                    AroTab.TOOLS -> AroToolsTopBar(
                        isSearchActive = isToolsSearchActive,
                        searchQuery = toolsSearchQuery,
                        onSearchActiveChange = { isToolsSearchActive = it },
                        onSearchQueryChange = { toolsSearchQuery = it }
                    )
                    AroTab.KEEP -> Unit
                    AroTab.SETTINGS -> Unit
                }
            }
        },
        bottomBar = {
            if (isSelectionMode) {
                SelectionBottomBar(
                    selectedCount = uiState.selectedDocIds.size,
                    onShareClick = {
                        try {
                            DocumentSharing.share(context, uiState.documents.filter { it.id in uiState.selectedDocIds })
                        } catch (error: Exception) {
                            Toast.makeText(context, error.localizedMessage ?: "Sharing failed.", Toast.LENGTH_LONG).show()
                        }
                    },
                    onMoveCopyClick = { editSelection("folder") },
                    onRenameClick = { editSelection("rename") },
                    onDeleteClick = { viewModel.deleteSelected() },
                    onMoreClick = { showMoreSelectionSheet = true }
                )
            } else {
                AroBottomBar(
                    selectedTab = selectedTab,
                    onTabSelected = { tab ->
                        if (tab == AroTab.SETTINGS) onNavigateToSettings()
                        else {
                            if (tab == AroTab.FILES) viewModel.onSearchQueryChanged("")
                            isFilesSearchActive = false
                            selectedTab = tab
                        }
                    }
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            key(selectedTab) {
                when (selectedTab) {
                    AroTab.HOME -> HomeMainContent(
                        viewModel = viewModel,
                        isSelectionMode = isSelectionMode,
                        selectedDocIds = uiState.selectedDocIds,
                        onNavigateToScanner = onNavigateToScanner,
                        isSearchActive = isSearchActive,
                        onSearchActiveChange = { isSearchActive = it },
                        onSearchQueryChange = { viewModel.onSearchQueryChanged(it) },
                        onViewAllClick = {
                            viewModel.onSearchQueryChanged("")
                            viewModel.onCategorySelected("All")
                            selectedTab = AroTab.FILES
                        },
                        onNavigateToEditor = onNavigateToEditor
                    )
                    AroTab.FILES -> FilesScreen(
                        viewModel = viewModel,
                        onNavigateToScanner = { onNavigateToScanner("SINGLE") },
                        onNavigateToEditor = onNavigateToEditor,
                        isSearchActive = isFilesSearchActive,
                        onSearchActiveChange = { isFilesSearchActive = it },
                        onSearchQueryChange = { viewModel.onSearchQueryChanged(it) }
                    )
                    AroTab.KEEP -> KeepScreen()
                    AroTab.TOOLS -> ToolsScreen(
                        onNavigateToScanner = onNavigateToScanner,
                        onNavigateToIdScanner = onNavigateToIdScanner,
                        onOpenDocument = onNavigateToEditor,
                        searchQuery = toolsSearchQuery,
                        initialSection = null,
                        onLibraryUpdated = viewModel::refreshDocuments,
                        onViewInFiles = {
                            viewModel.onSearchQueryChanged("")
                            viewModel.onCategorySelected("All")
                            viewModel.onSortOptionChanged(com.aroet.aroscan.core.designsystem.components.DocSortOption.DATE_EDITED_NEWEST)
                            selectedTab = AroTab.FILES
                        }
                    )
                    AroTab.SETTINGS -> Unit
                }
            }

            // Animated Double Back To Exit Toast Banner
            AnimatedVisibility(
                visible = showExitBanner,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 10.dp,
                    shadowElevation = 12.dp,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // App Logo Badge
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A",
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Text(
                            text = "Press back again to exit",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // More Options Selection Bottom Sheet
            if (showMoreSelectionSheet) {
                SelectionMoreBottomSheet(
                    onDismiss = { showMoreSelectionSheet = false },
                    onOptionSelected = { optionId ->
                        showMoreSelectionSheet = false
                        when (optionId) {
                            "save_pdf" -> selectedPdf { exporter(it, (selectedDocuments.singleOrNull()?.title ?: "Documents") + ".pdf", "application/pdf") }
                            "save_gallery" -> libraryTool = "pdf_to_jpg"
                            "tags" -> editSelection("tags")
                            "print" -> selectedPdf { DocumentPrinting.print(context, it, selectedDocuments.singleOrNull()?.title ?: "Documents") }
                            "send_pc" -> runCatching { DocumentSharing.share(context, selectedDocuments) }
                                .onFailure { Toast.makeText(context, it.localizedMessage, Toast.LENGTH_LONG).show() }
                        }
                    }
                )
            }
        }
    }
    val dialogKind = selectionDialog
    if (dialogKind != null) AlertDialog(onDismissRequest = { selectionDialog = null },
        title = { Text(when (dialogKind) { "rename" -> "Rename document"; "tags" -> "Document tags"; else -> "Move or copy documents" }) },
        text = { Column {
            if (dialogKind == "rename" && selectedDocuments.size != 1) Text("Select exactly one document to rename.")
            OutlinedTextField(selectionValue, { selectionValue = it }, label = {
                Text(when (dialogKind) { "rename" -> "Document name"; "tags" -> "Tags separated by commas"; else -> "Folder name (empty for root)" })
            })
        } }, confirmButton = { TextButton(enabled = dialogKind != "rename" || selectedDocuments.size == 1, onClick = {
            when (dialogKind) {
                "rename" -> viewModel.renameSelected(selectionValue)
                "tags" -> viewModel.tagSelected(selectionValue)
                else -> viewModel.moveOrCopySelected(selectionValue, false)
            }
            selectionDialog = null
        }) { Text(if (dialogKind == "folder") "Move" else "Save") } },
        dismissButton = {
            if (dialogKind == "folder") TextButton(onClick = { viewModel.moveOrCopySelected(selectionValue, true); selectionDialog = null }) { Text("Copy") }
            else TextButton(onClick = { selectionDialog = null }) { Text("Cancel") }
        })
    libraryTool?.let { id -> LibraryToolDialog(id, selectedDocuments.map { Uri.fromFile(File(checkNotNull(it.pdfPath))) },
        onDismiss = { libraryTool = null }, onOpenDocument = onNavigateToEditor,
        onLibraryUpdated = viewModel::refreshDocuments,
        onViewInFiles = {
            libraryTool = null
            viewModel.onSearchQueryChanged("")
            viewModel.onCategorySelected("All")
            viewModel.onSortOptionChanged(com.aroet.aroscan.core.designsystem.components.DocSortOption.DATE_EDITED_NEWEST)
            selectedTab = AroTab.FILES
        }) }

}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun HomeMainContent(
    viewModel: HomeViewModel,
    isSelectionMode: Boolean,
    selectedDocIds: Set<String>,
    onNavigateToScanner: (String) -> Unit,
    isSearchActive: Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onViewAllClick: () -> Unit,
    onNavigateToEditor: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val homeDocuments = remember(uiState.documents, uiState.filteredDocuments, uiState.searchQuery) {
        if (uiState.searchQuery.isBlank()) {
            uiState.documents.sortedByDescending { it.updatedAt }.take(6)
        } else {
            uiState.filteredDocuments
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!isSelectionMode) {
            stickyHeader(key = "home_recent_header") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    HomeRecentHeader(
                        documentCount = homeDocuments.size,
                        searchQuery = uiState.searchQuery,
                        isSearchActive = isSearchActive,
                        onSearchActiveChange = onSearchActiveChange,
                        onSearchQueryChange = onSearchQueryChange,
                        onScanClick = { onNavigateToScanner("SINGLE") },
                        onViewAllClick = onViewAllClick
                    )
                }
            }
        }

        if (homeDocuments.isEmpty()) {
            item(key = "home_empty_state") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillParentMaxHeight(0.84f),
                    contentAlignment = Alignment.Center
                ) {
                    AroEmptyStateView(
                        searchQuery = uiState.searchQuery,
                        category = uiState.selectedCategory,
                        onScanClick = { onNavigateToScanner("SINGLE") },
                        titleOverride = if (uiState.documents.isEmpty() && uiState.searchQuery.isBlank()) {
                            "No recent documents"
                        } else null,
                        description = if (uiState.documents.isEmpty() && uiState.searchQuery.isBlank()) {
                            "Your scanned documents will appear here."
                        } else null,
                        actionLabel = "Scan new document"
                    )
                }
            }
        } else if (uiState.isGridView) {
            items(homeDocuments.chunked(2), key = { row -> row.first().id }) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { doc ->
                        val isSelected = selectedDocIds.contains(doc.id)
                        AroDocumentGridCard(
                            title = doc.title,
                            thumbnailPath = doc.thumbnailUri,
                            category = doc.category,
                            dateFormatted = doc.formattedDate,
                            pageCount = doc.pageCount,
                            isFavorite = doc.isFavorite,
                            isSelected = isSelected,
                            onClick = {
                                if (isSelectionMode) viewModel.toggleSelection(doc.id) else onNavigateToEditor(doc.id)
                            },
                            onLongClick = { viewModel.toggleSelection(doc.id) },
                            onFavoriteToggle = { viewModel.toggleFavorite(doc.id) },
                            onSelectionToggle = { viewModel.toggleSelection(doc.id) },
                            onOptionsClick = { viewModel.toggleSelection(doc.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        } else {
            homeDocuments.forEach { doc ->
                item(key = "home_document_${doc.id}") {
                val isSelected = selectedDocIds.contains(doc.id)
                AroDocumentListItem(
                    title = doc.title,
                    thumbnailPath = doc.thumbnailUri,
                    category = doc.category,
                    dateFormatted = doc.formattedDate,
                    pageCount = doc.pageCount,
                    isFavorite = doc.isFavorite,
                    isSelected = isSelected,
                    onClick = {
                        if (isSelectionMode) viewModel.toggleSelection(doc.id) else onNavigateToEditor(doc.id)
                    },
                    onLongClick = { viewModel.toggleSelection(doc.id) },
                    onFavoriteToggle = { viewModel.toggleFavorite(doc.id) },
                    onSelectionToggle = { viewModel.toggleSelection(doc.id) },
                    onOptionsClick = { viewModel.toggleSelection(doc.id) },
                    showSelectionControl = isSelectionMode,
                    showOptionsButton = isSelectionMode,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                }
            }
        }
    }
}

@Composable
private fun HomeRecentHeader(
    documentCount: Int,
    searchQuery: String,
    isSearchActive: Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onScanClick: () -> Unit,
    onViewAllClick: () -> Unit
) {
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isSearchActive) {
        if (isSearchActive) searchFocusRequester.requestFocus()
    }

    if (isSearchActive) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
                .height(50.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                onSearchActiveChange(false)
                onSearchQueryChange("")
            }) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close search",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search documents...", fontSize = 14.sp) },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchFocusRequester)
            )
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onSearchQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Recent",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp
                ),
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.width(9.dp))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondary)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = documentCount.toString(),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            if (documentCount > 0) {
                Text(
                    text = "Scan",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(onClick = onScanClick)
                        .padding(horizontal = 4.dp, vertical = 10.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "View all",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onViewAllClick).padding(horizontal = 4.dp, vertical = 10.dp)
                )
            }
            IconButton(
                onClick = { onSearchActiveChange(true) },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search recent documents",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
