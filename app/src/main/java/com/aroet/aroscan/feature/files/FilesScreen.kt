package com.aroet.aroscan.feature.files

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aroet.aroscan.core.designsystem.components.*
import com.aroet.aroscan.core.ads.AroInlineNativeAd
import com.aroet.aroscan.core.model.Document
import com.aroet.aroscan.core.storage.DocumentSharing
import com.aroet.aroscan.feature.home.HomeViewModel
import com.aroet.aroscan.feature.tools.TrashDialog
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(
    viewModel: HomeViewModel,
    onNavigateToScanner: () -> Unit = {},
    onNavigateToEditor: (String) -> Unit,
    modifier: Modifier = Modifier,
    isSearchActive: Boolean = false,
    onSearchActiveChange: (Boolean) -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val filePreferences = remember(context) {
        context.getSharedPreferences("files_preferences", android.content.Context.MODE_PRIVATE)
    }
    var grid by rememberSaveable { mutableStateOf(filePreferences.getBoolean("grid_view", false)) }
    var sortMenu by remember { mutableStateOf(false) }
    var optionsDocument by remember { mutableStateOf<Document?>(null) }
    var renameDocument by remember { mutableStateOf<Document?>(null) }
    var moveDocument by remember { mutableStateOf<Document?>(null) }
    var deleteDocument by remember { mutableStateOf<Document?>(null) }
    var renameValue by rememberSaveable { mutableStateOf("") }
    var folderValue by rememberSaveable { mutableStateOf("") }
    var showTrashDialog by rememberSaveable { mutableStateOf(false) }
    val dateGroups = remember(state.filteredDocuments) { groupDocumentsByDate(state.filteredDocuments) }
    fun toggleGridView() {
        grid = !grid
        filePreferences.edit().putBoolean("grid_view", grid).apply()
    }

    if (state.filteredDocuments.isEmpty()) {
        val hasDocumentsToFilter = state.documents.isNotEmpty()
        Column(modifier.fillMaxSize()) {
            AroFilesTopBar(
                isSearchActive = isSearchActive,
                searchQuery = state.searchQuery,
                onSearchActiveChange = onSearchActiveChange,
                onSearchQueryChange = onSearchQueryChange,
                onTrashClick = { showTrashDialog = true }
            )
            FilesControlRow(
                selectedCategory = state.selectedCategory,
                searchQuery = state.searchQuery,
                documentCount = state.filteredDocuments.size,
                sortOption = state.sortOption,
                grid = grid,
                onToggleGrid = { toggleGridView() },
                sortMenuExpanded = sortMenu,
                onSortMenuExpandedChange = { sortMenu = it },
                onShowAll = { onSearchQueryChange(""); viewModel.onCategorySelected("All") },
                onSortSelected = { viewModel.onSortOptionChanged(it); sortMenu = false }
            )
            AroEmptyStateView(
                searchQuery = state.searchQuery,
                category = state.selectedCategory,
                onScanClick = onNavigateToScanner,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                titleOverride = if (hasDocumentsToFilter) "No matching files" else "No scans yet",
                description = if (hasDocumentsToFilter) "Try another search or clear your filters." else "Your scanned documents will appear here.",
                showAction = hasDocumentsToFilter,
                actionLabel = "Clear filter",
                onActionClick = if (hasDocumentsToFilter) {
                    { onSearchQueryChange(""); viewModel.onCategorySelected("All") }
                } else null
            )
        }
    } else {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "files_toolbar") {
            AroFilesTopBar(
                isSearchActive = isSearchActive,
                searchQuery = state.searchQuery,
                onSearchActiveChange = onSearchActiveChange,
                onSearchQueryChange = onSearchQueryChange,
                onTrashClick = { showTrashDialog = true }
            )
        }
        stickyHeader(key = "files_controls") {
            FilesControlRow(
                selectedCategory = state.selectedCategory,
                searchQuery = state.searchQuery,
                documentCount = state.filteredDocuments.size,
                sortOption = state.sortOption,
                grid = grid,
                onToggleGrid = { toggleGridView() },
                sortMenuExpanded = sortMenu,
                onSortMenuExpandedChange = { sortMenu = it },
                onShowAll = { onSearchQueryChange(""); viewModel.onCategorySelected("All") },
                onSortSelected = { viewModel.onSortOptionChanged(it); sortMenu = false }
            )
        }

        var documentsBeforeNativeAd = 0
        var nativeAdInserted = false
        val shouldInsertNativeAd = state.filteredDocuments.size >= 4 &&
            state.selectedDocIds.isEmpty() && state.searchQuery.isBlank()
        dateGroups.forEach { group ->
                item(key = "date_${group.title}") { DateGroupHeading(group.title) }
                if (grid) {
                    group.documents.chunked(2).forEachIndexed { rowIndex, rowDocuments ->
                        item(key = "${group.title}_grid_$rowIndex") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                rowDocuments.forEach { document ->
                                    Box(Modifier.weight(1f)) {
                                        AroDocumentGridCard(
                                            title = document.title,
                                            thumbnailPath = document.thumbnailUri,
                                            category = document.category,
                                            dateFormatted = document.formattedDate,
                                            pageCount = document.pageCount,
                                            isFavorite = document.isFavorite,
                                            isSelected = document.id in state.selectedDocIds,
                                            onClick = { if (state.selectedDocIds.isEmpty()) onNavigateToEditor(document.id) else viewModel.toggleSelection(document.id) },
                                            onLongClick = { viewModel.toggleSelection(document.id) },
                                            onFavoriteToggle = { viewModel.toggleFavorite(document.id) },
                                            onSelectionToggle = { viewModel.toggleSelection(document.id) },
                                            onOptionsClick = { optionsDocument = document },
                                            showOptionsButton = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        FileDocumentOptionsMenu(
                                            document = document,
                                            expanded = optionsDocument?.id == document.id,
                                            onDismiss = { optionsDocument = null },
                                            onOpen = { optionsDocument = null; onNavigateToEditor(document.id) },
                                            onFavorite = { optionsDocument = null; viewModel.toggleFavorite(document.id) },
                                            onRename = { optionsDocument = null; renameDocument = document; renameValue = document.title },
                                            onMove = { optionsDocument = null; moveDocument = document; folderValue = document.folder },
                                            onShare = {
                                                optionsDocument = null
                                                runCatching { DocumentSharing.share(context, listOf(document)) }
                                                    .onFailure { Toast.makeText(context, it.localizedMessage ?: "Could not share this file.", Toast.LENGTH_LONG).show() }
                                            },
                                            onDelete = { optionsDocument = null; deleteDocument = document }
                                        )
                                    }
                                }
                                if (rowDocuments.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        if (shouldInsertNativeAd && !nativeAdInserted) {
                            documentsBeforeNativeAd += rowDocuments.size
                            if (documentsBeforeNativeAd >= 4) {
                                item(key = "files_inline_native_ad") { AroInlineNativeAd() }
                                nativeAdInserted = true
                            }
                        }
                    }
                } else {
                    group.documents.forEach { document ->
                        item(key = document.id) {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            AroDocumentListItem(
                                title = document.title,
                                thumbnailPath = document.thumbnailUri,
                                category = document.category,
                                dateFormatted = document.formattedDate,
                                pageCount = document.pageCount,
                                isFavorite = document.isFavorite,
                                isSelected = document.id in state.selectedDocIds,
                                onClick = { if (state.selectedDocIds.isEmpty()) onNavigateToEditor(document.id) else viewModel.toggleSelection(document.id) },
                                onLongClick = { viewModel.toggleSelection(document.id) },
                                onFavoriteToggle = { viewModel.toggleFavorite(document.id) },
                                onSelectionToggle = { viewModel.toggleSelection(document.id) },
                                onOptionsClick = { optionsDocument = document }
                            )
                            FileDocumentOptionsMenu(
                                document = document,
                                expanded = optionsDocument?.id == document.id,
                                onDismiss = { optionsDocument = null },
                                onOpen = { optionsDocument = null; onNavigateToEditor(document.id) },
                                onFavorite = { optionsDocument = null; viewModel.toggleFavorite(document.id) },
                                onRename = { optionsDocument = null; renameDocument = document; renameValue = document.title },
                                onMove = { optionsDocument = null; moveDocument = document; folderValue = document.folder },
                                onShare = {
                                    optionsDocument = null
                                    runCatching { DocumentSharing.share(context, listOf(document)) }
                                        .onFailure { Toast.makeText(context, it.localizedMessage ?: "Could not share this file.", Toast.LENGTH_LONG).show() }
                                },
                                onDelete = { optionsDocument = null; deleteDocument = document }
                            )
                            }
                        }
                        if (shouldInsertNativeAd && !nativeAdInserted) {
                            documentsBeforeNativeAd += 1
                            if (documentsBeforeNativeAd >= 4) {
                                item(key = "files_inline_native_ad") { AroInlineNativeAd() }
                                nativeAdInserted = true
                            }
                        }
                    }
                }
        }
    }
    }

    renameDocument?.let { document ->
        AlertDialog(
            onDismissRequest = { renameDocument = null },
            title = { Text("Rename document") },
            text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it.take(120) }, singleLine = true, label = { Text("Document name") }) },
            confirmButton = { TextButton(enabled = renameValue.isNotBlank(), onClick = { viewModel.renameDocument(document.id, renameValue); renameDocument = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameDocument = null }) { Text("Cancel") } }
        )
    }
    moveDocument?.let { document ->
        AlertDialog(
            onDismissRequest = { moveDocument = null },
            title = { Text("Move document") },
            text = { OutlinedTextField(value = folderValue, onValueChange = { folderValue = it.take(80) }, singleLine = true, label = { Text("Folder name (empty for All)") }) },
            confirmButton = { TextButton(onClick = { viewModel.moveDocument(document.id, folderValue); moveDocument = null }) { Text("Move") } },
            dismissButton = { TextButton(onClick = { moveDocument = null }) { Text("Cancel") } }
        )
    }
    deleteDocument?.let { document ->
        AlertDialog(
            onDismissRequest = { deleteDocument = null },
            title = { Text("Move to trash?") },
            text = { Text("${document.title} will be moved to Trash.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteDocument(document.id); deleteDocument = null }) { Text("Move to trash") } },
            dismissButton = { TextButton(onClick = { deleteDocument = null }) { Text("Cancel") } }
        )
    }
    if (showTrashDialog) {
        TrashDialog(
            onDismiss = { showTrashDialog = false },
            onLibraryUpdated = viewModel::refreshDocuments
        )
    }
}

@Composable
private fun FileDocumentOptionsMenu(
    document: Document,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, modifier = Modifier.width(210.dp)) {
        DropdownMenuItem(text = { Text("Open") }, onClick = { onDismiss(); onOpen() })
        DropdownMenuItem(text = { Text(if (document.isFavorite) "Remove favorite" else "Add to favorites") }, onClick = { onDismiss(); onFavorite() })
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        DropdownMenuItem(text = { Text("Rename") }, onClick = { onDismiss(); onRename() })
        DropdownMenuItem(text = { Text("Move to folder") }, onClick = { onDismiss(); onMove() })
        DropdownMenuItem(text = { Text("Share PDF") }, onClick = { onDismiss(); onShare() })
        DropdownMenuItem(text = { Text("Move to trash") }, onClick = { onDismiss(); onDelete() })
    }
}

@Composable
private fun FilesControlRow(
    selectedCategory: String,
    searchQuery: String,
    documentCount: Int,
    sortOption: DocSortOption,
    grid: Boolean,
    onToggleGrid: () -> Unit,
    sortMenuExpanded: Boolean,
    onSortMenuExpandedChange: (Boolean) -> Unit,
    onShowAll: () -> Unit,
    onSortSelected: (DocSortOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val hasActiveFilter = selectedCategory != "All" || searchQuery.isNotBlank()
    Row(
        modifier = modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = documentCount.toString(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .then(if (hasActiveFilter) Modifier.clickable(role = Role.Button, onClick = onShowAll) else Modifier)
                    .semantics { contentDescription = if (hasActiveFilter) "$documentCount documents. Clear filters" else "$documentCount documents" }
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleGrid) {
                Icon(
                    imageVector = if (grid) Icons.AutoMirrored.Filled.List else Icons.Default.GridView,
                    contentDescription = if (grid) "Switch to list view" else "Switch to grid view",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { onSortMenuExpandedChange(true) }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort files", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { onSortMenuExpandedChange(false) },
                    modifier = Modifier.width(240.dp)
                ) {
                    Text(
                        "Sort by",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    DocSortOption.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(sortOptionLabel(option), maxLines = 1) },
                            onClick = { onSortSelected(option) },
                            trailingIcon = if (sortOption == option) ({
                                Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                            }) else null,
                            modifier = Modifier.heightIn(min = 42.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun sortOptionLabel(option: DocSortOption): String = when (option) {
    DocSortOption.DATE_EDITED_NEWEST -> "Edited · newest first"
    DocSortOption.DATE_EDITED_OLDEST -> "Edited · oldest first"
    DocSortOption.DATE_CREATED_NEWEST -> "Created · newest first"
    DocSortOption.DATE_CREATED_OLDEST -> "Created · oldest first"
    DocSortOption.TITLE_A_TO_Z -> "Title · A to Z"
    DocSortOption.TITLE_Z_TO_A -> "Title · Z to A"
}

private data class DocumentDateGroup(val title: String, val documents: List<Document>)

private fun groupDocumentsByDate(documents: List<Document>): List<DocumentDateGroup> {
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun isSameDay(timestamp: Long, reference: Calendar): Boolean {
        val date = Calendar.getInstance().apply { timeInMillis = timestamp }
        return date.get(Calendar.YEAR) == reference.get(Calendar.YEAR) &&
            date.get(Calendar.DAY_OF_YEAR) == reference.get(Calendar.DAY_OF_YEAR)
    }

    val todayDocs = documents.filter { isSameDay(it.updatedAt, today) }
    val yesterdayDocs = documents.filter { isSameDay(it.updatedAt, yesterday) }
    val recentIds = (todayDocs + yesterdayDocs).map { it.id }.toSet()
    return listOf(
        DocumentDateGroup("Today", todayDocs),
        DocumentDateGroup("Yesterday", yesterdayDocs),
        DocumentDateGroup("Earlier", documents.filter { it.id !in recentIds })
    ).filter { it.documents.isNotEmpty() }
}

@Composable
private fun DateGroupHeading(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    )
}
