package com.aroet.aroscan.core.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Document(
    val id: String,
    val title: String,
    val pageCount: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val thumbnailUri: String? = null,
    val category: String = "Documents",
    val isFavorite: Boolean = false,
    val fileSizeFormatted: String = "1.2 MB",
    val pdfPath: String? = null,
    val pageImagePaths: List<String> = emptyList(),
    val searchableText: String = "",
    val folder: String = "",
    val tags: List<String> = emptyList(),
    val isPasswordProtected: Boolean = false
) {
    val formattedDate: String
        get() {
            val sdf = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
            return sdf.format(Date(updatedAt))
        }

    companion object {
        fun sampleDocuments(): List<Document> {
            val now = System.currentTimeMillis()
            val dayMillis = 86400000L
            return listOf(
                Document(
                    id = "doc_1",
                    title = "Tax Declaration 2025",
                    pageCount = 4,
                    createdAt = now - dayMillis,
                    updatedAt = now - dayMillis,
                    category = "Documents",
                    isFavorite = true,
                    fileSizeFormatted = "2.4 MB"
                ),
                Document(
                    id = "doc_2",
                    title = "National Passport & Visa",
                    pageCount = 2,
                    createdAt = now - (dayMillis * 2),
                    updatedAt = now - (dayMillis * 2),
                    category = "ID Cards",
                    isFavorite = true,
                    fileSizeFormatted = "1.8 MB"
                ),
                Document(
                    id = "doc_3",
                    title = "Office Equipment Invoice",
                    pageCount = 1,
                    createdAt = now - (dayMillis * 4),
                    updatedAt = now - (dayMillis * 4),
                    category = "Receipts",
                    isFavorite = false,
                    fileSizeFormatted = "850 KB"
                ),
                Document(
                    id = "doc_4",
                    title = "Project Specs & Architecture Notes",
                    pageCount = 7,
                    createdAt = now - (dayMillis * 6),
                    updatedAt = now - (dayMillis * 6),
                    category = "Books",
                    isFavorite = false,
                    fileSizeFormatted = "4.1 MB"
                )
            )
        }
    }
}
