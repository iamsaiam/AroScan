package com.aroet.aroscan.feature.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aroet.aroscan.core.storage.DocumentStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.aroet.aroscan.core.designsystem.components.DocSortOption
import com.aroet.aroscan.core.model.Document
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HomeUiState(
    val documents: List<Document> = emptyList(),
    val filteredDocuments: List<Document> = emptyList(),
    val searchQuery: String = "",
    val selectedCategory: String = "All",
    val sortOption: DocSortOption = DocSortOption.DATE_EDITED_NEWEST,
    val isGridView: Boolean = true,
    val selectedDocIds: Set<String> = emptySet(),
    val categories: List<String> = listOf("All", "Favorites", "ID Cards", "Scans", "PDF", "Merged PDFs", "Books", "Receipts", "Documents"),
    val errorMessage: String? = null
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    private val store = DocumentStore(application)
    private val storageMutex = Mutex()

    init {
        refreshDocuments()
    }

    fun refreshDocuments() = updateStorage { }

    fun clearError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    private fun updateStorage(operation: () -> Unit) {
        viewModelScope.launch {
            try {
                storageMutex.withLock {
                    val documents = withContext(Dispatchers.IO) { operation(); store.list() }
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        documents = documents,
                        categories = buildCategoryFilters(documents, store.folders()),
                        filteredDocuments = filterAndSortDocs(documents, current.searchQuery, current.selectedCategory, current.sortOption),
                        selectedDocIds = current.selectedDocIds.intersect(documents.map { it.id }.toSet()),
                        errorMessage = null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.value = _uiState.value.copy(errorMessage = error.localizedMessage ?: "Document storage could not be updated.")
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        val current = _uiState.value
        val filtered = filterAndSortDocs(current.documents, query, current.selectedCategory, current.sortOption)
        _uiState.value = current.copy(
            searchQuery = query,
            filteredDocuments = filtered
        )
    }

    fun onCategorySelected(category: String) {
        val current = _uiState.value
        val filtered = filterAndSortDocs(current.documents, current.searchQuery, category, current.sortOption)
        _uiState.value = current.copy(
            selectedCategory = category,
            filteredDocuments = filtered
        )
    }

    fun onSortOptionChanged(sortOption: DocSortOption) {
        val current = _uiState.value
        val filtered = filterAndSortDocs(current.documents, current.searchQuery, current.selectedCategory, sortOption)
        _uiState.value = current.copy(
            sortOption = sortOption,
            filteredDocuments = filtered
        )
    }

    fun toggleViewMode() {
        val current = _uiState.value
        _uiState.value = current.copy(isGridView = !current.isGridView)
    }

    fun toggleFavorite(docId: String) {
        updateStorage {
            val document = checkNotNull(store.find(docId)) { "This document could not be found." }
            store.setFavorite(docId, !document.isFavorite)
        }
    }

    fun renameSelected(title: String) {
        val ids = _uiState.value.selectedDocIds.toList()
        updateStorage {
            require(ids.size == 1) { "Select one document to rename." }
            store.update(ids.single(), title = title)
        }
    }

    fun renameDocument(id: String, title: String) {
        updateStorage { store.update(id, title = title) }
    }

    fun moveDocument(id: String, folder: String) {
        updateStorage { store.update(id, folder = folder) }
    }

    fun deleteDocument(id: String) {
        updateStorage { store.moveToTrash(id) }
    }

    fun moveOrCopySelected(folder: String, copy: Boolean) {
        val ids = _uiState.value.selectedDocIds.toList()
        updateStorage { ids.forEach { id -> store.update(if (copy) store.copy(id).id else id, folder = folder) } }
    }

    fun tagSelected(tags: String) {
        val ids = _uiState.value.selectedDocIds.toList()
        updateStorage { ids.forEach { store.update(it, tags = tags.split(",").map { tag -> tag.trim() }) } }
    }

    fun createFolder(name: String) { updateStorage { store.createFolder(name) } }

    fun toggleSelection(docId: String) {
        val current = _uiState.value
        val updatedSelection = current.selectedDocIds.toMutableSet()
        if (updatedSelection.contains(docId)) {
            updatedSelection.remove(docId)
        } else {
            updatedSelection.add(docId)
        }
        _uiState.value = current.copy(selectedDocIds = updatedSelection)
    }

    fun toggleSelectAll() {
        val current = _uiState.value
        val allIds = current.filteredDocuments.map { it.id }.toSet()
        val isAllSelected = current.selectedDocIds.containsAll(allIds) && allIds.isNotEmpty()

        _uiState.value = if (isAllSelected) {
            current.copy(selectedDocIds = emptySet())
        } else {
            current.copy(selectedDocIds = allIds)
        }
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedDocIds = emptySet())
    }

    fun deleteSelected() {
        val selectedIds = _uiState.value.selectedDocIds.toSet()
        updateStorage { selectedIds.forEach { store.moveToTrash(it) } }
    }

    private fun buildCategoryFilters(documents: List<Document>, folders: List<String>): List<String> {
        val commonCategories = listOf("ID Cards", "Scans", "PDF", "Merged PDFs", "Compressed PDFs", "Organized PDFs", "Signed PDFs", "Watermarked PDFs", "Unlocked PDFs", "Books", "Receipts", "Documents")
        val discoveredCategories = documents.map { it.category.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        return listOf("All", "Favorites") +
            (commonCategories + discoveredCategories).distinctBy { it.lowercase() } +
            folders.map { "folder:$it" }
    }

    private fun filterAndSortDocs(
        docs: List<Document>,
        query: String,
        category: String,
        sortOption: DocSortOption
    ): List<Document> {
        val filtered = docs.filter { doc ->
            val matchesCategory = when (category) {
                "All" -> true
                "Favorites" -> doc.isFavorite
                "vFlat" -> doc.category.equals("vFlat", ignoreCase = true) || doc.category.equals("Books", ignoreCase = true) || doc.category.equals("Book", ignoreCase = true)
                "PDF" -> doc.category.equals("PDF", ignoreCase = true) || doc.category.equals("Merged PDFs", ignoreCase = true) || doc.category.equals("Compressed PDFs", ignoreCase = true) || doc.category.equals("Organized PDFs", ignoreCase = true) || doc.category.equals("Signed PDFs", ignoreCase = true) || doc.category.equals("Watermarked PDFs", ignoreCase = true) || doc.category.equals("Unlocked PDFs", ignoreCase = true)
                else -> if (category.startsWith("folder:")) doc.folder == category.removePrefix("folder:") else doc.category.equals(category, ignoreCase = true)
            }
            val matchesQuery = query.isBlank() || query.trim().split(Regex("\\s+")).all { term ->
                listOf(doc.title, doc.searchableText, doc.folder, doc.tags.joinToString(" ")).any { it.contains(term, ignoreCase = true) }
            }
            matchesCategory && matchesQuery
        }

        return when (sortOption) {
            DocSortOption.DATE_EDITED_NEWEST -> {
                filtered.sortedByDescending { it.updatedAt }
            }
            DocSortOption.DATE_EDITED_OLDEST -> {
                filtered.sortedBy { it.updatedAt }
            }
            DocSortOption.DATE_CREATED_NEWEST -> {
                filtered.sortedByDescending { it.createdAt }
            }
            DocSortOption.DATE_CREATED_OLDEST -> {
                filtered.sortedBy { it.createdAt }
            }
            DocSortOption.TITLE_A_TO_Z -> {
                filtered.sortedBy { it.title.lowercase() }
            }
            DocSortOption.TITLE_Z_TO_A -> {
                filtered.sortedByDescending { it.title.lowercase() }
            }
        }
    }
}
