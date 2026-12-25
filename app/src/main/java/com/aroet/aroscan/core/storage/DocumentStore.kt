package com.aroet.aroscan.core.storage

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.Formatter
import android.util.AtomicFile
import com.aroet.aroscan.core.model.Document
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.scanning.ScanImageProcessor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class DocumentStore(private val context: Context) {
    private val root = File(context.filesDir, "documents")
    private val trash = File(context.filesDir, "trash")

    fun moveToTrash(id: String) {
        require(validId(id))
        val source = File(root, id)
        checkNotNull(read(source)) { "The document could not be found." }
        check(trash.mkdirs() || trash.isDirectory)
        writeMetadata(source, readMetadata(source).put("deletedAt", System.currentTimeMillis()))
        check(source.renameTo(File(trash, id))) { "Could not move the document to Trash." }
    }

    fun trashed(): List<Document> {
        val cutoff = System.currentTimeMillis() - 30L * 86400 * 1000
        return trash.listFiles().orEmpty().filter { it.isDirectory && validId(it.name) }.mapNotNull { directory ->
            val removed = runCatching { readMetadata(directory).optLong("deletedAt", System.currentTimeMillis()) }.getOrDefault(System.currentTimeMillis())
            if (removed < cutoff) { directory.deleteRecursively(); null } else read(directory)
        }.sortedByDescending { it.updatedAt }
    }

    fun restoreTrashed(id: String) {
        require(validId(id))
        val source = File(trash, id)
        checkNotNull(read(source)) { "The document is no longer in Trash." }
        root.mkdirs()
        check(!File(root, id).exists() && source.renameTo(File(root, id))) { "Could not restore this document." }
    }

    fun deleteTrashed(id: String) {
        require(validId(id))
        check(File(trash, id).deleteRecursively()) { "Could not delete this document." }
    }

    fun folders(): List<String> = (context.getSharedPreferences("library_folders", Context.MODE_PRIVATE)
        .getStringSet("names", emptySet()).orEmpty() + list().map { it.folder }.filter { it.isNotBlank() }).sorted()

    fun createFolder(name: String) {
        require(name.trim().isNotEmpty() && name.length <= 80) { "Enter a folder name of up to 80 characters." }
        val preferences = context.getSharedPreferences("library_folders", Context.MODE_PRIVATE)
        preferences.edit().putStringSet("names", preferences.getStringSet("names", emptySet()).orEmpty() + name.trim()).apply()
    }

    fun list(): List<Document> = root.listFiles().orEmpty()
        .filter { it.isDirectory && validId(it.name) }.mapNotNull { read(it) }.sortedByDescending { it.updatedAt }

    fun find(id: String): Document? = if (validId(id)) read(File(root, id)) else null

    fun save(bitmap: Bitmap, title: String, category: String = "Scans"): Document = publish(title, category) { directory ->
        writeJpeg(bitmap, File(directory, "page_1.jpg"))
        PdfEngine.writeImages(context, listOf(File(directory, "page_1.jpg")), File(directory, "document.pdf"))
        1
    }

    fun savePages(uris: List<Uri>, title: String, category: String = "PDF", onProgress: (Float) -> Unit = {}): Document {
        require(uris.isNotEmpty()) { "Add at least one page." }
        return publish(title, category) { directory ->
            val images = uris.mapIndexed { index, uri ->
                val bitmap = ScanImageProcessor.load(context, uri)
                val image = try { File(directory, "page_" + (index + 1) + ".jpg").also { writeJpeg(bitmap, it) } }
                finally { bitmap.recycle() }
                onProgress((index + 1f) / uris.size * 0.82f)
                image
            }
            PdfEngine.writeImages(context, images, File(directory, "document.pdf"))
            onProgress(0.92f)
            images.size
        }
    }

    fun importPdf(uri: Uri, title: String, password: String = "", category: String = "PDF"): Document = publish(title, category) { directory ->
        PdfEngine.read(context, uri, password) { pdf ->
            require(pdf.numberOfPages > 0) { "This PDF has no pages." }
            if (pdf.isEncrypted) pdf.isAllSecurityToBeRemoved = true
            pdf.save(File(directory, "document.pdf"))
            pdf.numberOfPages
        }
    }

    fun importPdfFile(
        source: File,
        title: String,
        pageCount: Int,
        category: String = "PDF",
        isPasswordProtected: Boolean = false,
        thumbnailBitmap: Bitmap? = null,
        onProgress: (Float) -> Unit = {}
    ): Document {
        require(source.isFile && source.length() > 0L) { "The PDF file could not be found." }
        require(pageCount > 0) { "This PDF has no pages." }
        return publish(title, category, isPasswordProtected, thumbnailBitmap) { directory ->
            val destination = File(directory, "document.pdf")
            source.inputStream().buffered().use { input ->
                destination.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var copied = 0L
                    var lastReportedPercent = -1
                    val totalBytes = source.length()
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        copied += count
                        val fraction = (copied.toFloat() / totalBytes).coerceIn(0f, 1f)
                        val percent = (fraction * 100).toInt()
                        if (percent != lastReportedPercent) {
                            onProgress(fraction)
                            lastReportedPercent = percent
                        }
                    }
                }
            }
            pageCount
        }
    }

    private fun publish(
        title: String,
        category: String,
        isPasswordProtected: Boolean = false,
        thumbnailBitmap: Bitmap? = null,
        writer: (File) -> Int
    ): Document {
        val id = UUID.randomUUID().toString()
        val pending = File(root, "pending_" + id)
        val destination = File(root, id)
        check(pending.mkdirs()) { "Could not create document storage." }
        try {
            val pageCount = writer(pending)
            if (thumbnailBitmap != null) {
                writeJpeg(thumbnailBitmap, File(pending, "thumbnail.jpg"))
            } else {
                val cover = PdfEngine.render(context, Uri.fromFile(File(pending, "document.pdf")), 0, 320)
                try { writeJpeg(cover, File(pending, "thumbnail.jpg")) } finally { cover.recycle() }
            }
            val now = System.currentTimeMillis()
            writeMetadata(pending, JSONObject().apply {
                put("title", title.trim().ifEmpty { "Scanned document" }.take(120))
                put("createdAt", now)
                put("updatedAt", now)
                put("favorite", false)
                put("pageCount", pageCount)
                put("category", category)
                put("passwordProtected", isPasswordProtected)
                put("images", JSONArray(pending.listFiles().orEmpty()
                    .filter { it.name.startsWith("page_") && it.extension == "jpg" }
                    .sortedBy { it.name.substringAfter("page_").substringBefore(".").toIntOrNull() ?: 0 }.map { it.name }))
            })
            check(pending.renameTo(destination)) { "Could not finish saving the document." }
            return checkNotNull(read(destination)) { "The saved document could not be opened." }
        } catch (error: Exception) {
            pending.deleteRecursively()
            throw error
        }
    }

    fun update(id: String, title: String? = null, folder: String? = null, tags: List<String>? = null, text: String? = null) {
        require(validId(id))
        val directory = File(root, id)
        val metadata = readMetadata(directory)
        if (title != null) { require(title.isNotBlank()); metadata.put("title", title.trim().take(120)) }
        if (folder != null) metadata.put("folder", folder.trim().take(80))
        if (tags != null) metadata.put("tags", JSONArray(tags.map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct()))
        if (text != null) metadata.put("text", text)
        metadata.put("updatedAt", System.currentTimeMillis())
        writeMetadata(directory, metadata)
    }

    fun setFavorite(id: String, favorite: Boolean) {
        require(validId(id))
        val directory = File(root, id)
        writeMetadata(directory, readMetadata(directory).put("favorite", favorite))
    }

    fun copy(id: String): Document {
        require(validId(id))
        val original = checkNotNull(find(id)) { "The document could not be found." }
        val newId = UUID.randomUUID().toString()
        val pending = File(root, "pending_" + newId)
        val destination = File(root, newId)
        try {
            File(root, id).copyRecursively(pending, overwrite = false)
            val metadata = readMetadata(pending).put("title", original.title + " copy")
                .put("createdAt", System.currentTimeMillis()).put("updatedAt", System.currentTimeMillis())
            writeMetadata(pending, metadata)
            check(pending.renameTo(destination))
            return checkNotNull(read(destination))
        } finally { pending.deleteRecursively() }
    }

    fun delete(id: String) {
        require(validId(id))
        check(File(root, id).deleteRecursively()) { "Could not delete the document." }
    }

    fun backup(output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            list().forEach { document ->
                File(root, document.id).listFiles().orEmpty().filter { it.isFile && allowedFile(it.name) }.forEach { file ->
                    zip.putNextEntry(ZipEntry(document.id + "/" + file.name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    fun restore(input: InputStream): Int {
        val temporary = File(context.cacheDir, "restore_" + UUID.randomUUID()).apply { check(mkdirs()) }
        var bytes = 0L
        var entries = 0
        try {
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    require(++entries <= 50000) { "This backup contains too many files." }
                    if (!entry.isDirectory) {
                        val parts = entry.name.split("/")
                        require(parts.size == 2 && validId(parts[0]) && allowedFile(parts[1])) { "This is not a valid AroScan backup." }
                        val file = File(File(temporary, parts[0]).apply { mkdirs() }, parts[1])
                        file.outputStream().use { output ->
                            val buffer = ByteArray(32768)
                            var count = zip.read(buffer)
                            while (count >= 0) {
                                bytes += count
                                require(bytes <= 1024L * 1024 * 1024) { "This backup exceeds the 1 GB restore limit." }
                                output.write(buffer, 0, count)
                                count = zip.read(buffer)
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            val documents = temporary.listFiles().orEmpty()
            require(documents.isNotEmpty() && documents.all { read(it) != null }) { "This backup contains incomplete documents." }
            root.mkdirs()
            documents.forEach { directory ->
                val newId = UUID.randomUUID().toString()
                check(directory.renameTo(File(root, newId))) { "Could not restore a document." }
            }
            return documents.size
        } finally { temporary.deleteRecursively() }
    }

    private fun read(directory: File): Document? = runCatching {
        val metadata = readMetadata(directory)
        val pdf = File(directory, "document.pdf")
        require(pdf.isFile && pdf.length() > 0)
        val names = metadata.optJSONArray("images")?.let { array ->
            (0 until array.length()).map { array.getString(it) }
        } ?: listOf("page.jpg")
        require(names.all { allowedFile(it) })
        val tags = metadata.optJSONArray("tags")
        Document(
            id = directory.name, title = metadata.getString("title"),
            pageCount = metadata.optInt("pageCount", 1),
            createdAt = metadata.getLong("createdAt"), updatedAt = metadata.getLong("updatedAt"),
            thumbnailUri = File(directory, "thumbnail.jpg").absolutePath,
            category = metadata.optString("category", "PDF"), isFavorite = metadata.optBoolean("favorite"),
            fileSizeFormatted = Formatter.formatShortFileSize(context, pdf.length()), pdfPath = pdf.absolutePath,
            pageImagePaths = names.map { File(directory, it) }.filter { it.isFile }.map { it.absolutePath },
            searchableText = metadata.optString("text"), folder = metadata.optString("folder"),
            tags = if (tags == null) emptyList() else (0 until tags.length()).map { tags.getString(it) },
            isPasswordProtected = metadata.optBoolean("passwordProtected", false)
        )
    }.getOrNull()

    private fun readMetadata(directory: File): JSONObject =
        JSONObject(AtomicFile(File(directory, "document.json")).openRead().bufferedReader().use { it.readText() })

    private fun writeMetadata(directory: File, metadata: JSONObject) {
        val file = AtomicFile(File(directory, "document.json"))
        val output = file.startWrite()
        try { output.write(metadata.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }

    private fun writeJpeg(bitmap: Bitmap, file: File) {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "Could not save a page image." } }
    }

    private fun allowedFile(name: String): Boolean = name in setOf("document.json", "document.pdf", "thumbnail.jpg", "page.jpg") ||
        Regex("page_[0-9]+[.]jpg").matches(name)

    private fun validId(id: String): Boolean = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
}
