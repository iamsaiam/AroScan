package com.aroet.aroscan.core.scanning

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class DraftPage(
    val original: String,
    val current: String,
    val history: List<String> = emptyList(),
    val filterSource: String = current,
    val filterId: Int = 0
)
data class ScanDraft(val id: String, val mode: String, val pages: List<DraftPage>, val title: String)

class ScanDraftStore(private val context: Context) {
    private val root = File(context.filesDir, "scan_drafts")

    fun latest(mode: String): ScanDraft? = root.listFiles().orEmpty().filter { it.isDirectory }
        .sortedByDescending { File(it, "draft.json").lastModified() }.asSequence().mapNotNull { read(it.name) }
        .firstOrNull { it.mode == mode && it.pages.isNotEmpty() }

    fun create(mode: String = "SINGLE", title: String = "Scan"): ScanDraft =
        ScanDraft("draft_" + UUID.randomUUID(), mode, emptyList(), title).also { write(it) }

    fun read(id: String): ScanDraft? {
        if (!validId(id)) return null
        return runCatching {
            val directory = File(root, id)
            val json = JSONObject(AtomicFile(File(directory, "draft.json")).openRead().bufferedReader().use { it.readText() })
            val pages = json.getJSONArray("pages")
            ScanDraft(id, json.getString("mode"), (0 until pages.length()).map { index ->
                val page = pages.getJSONObject(index)
                fun path(name: String): String {
                    val file = File(directory, name)
                    require(file.canonicalFile.parentFile == directory.canonicalFile && file.isFile)
                    return Uri.fromFile(file).toString()
                }
                val history = page.optJSONArray("history") ?: JSONArray()
                val current = path(page.getString("current"))
                DraftPage(path(page.getString("original")), current,
                    (0 until history.length()).map { path(history.getString(it)) },
                    if (page.has("filterSource")) path(page.getString("filterSource")) else current,
                    page.optInt("filterId", 0))
            }, json.getString("title"))
        }.getOrNull()
    }

    fun append(id: String, uri: Uri): ScanDraft {
        val draft = checkNotNull(read(id)) { "This scan session could not be opened." }
        val image = ScanImageProcessor.load(context, uri)
        try {
            val file = writeBitmap(id, image)
            return draft.copy(pages = draft.pages + DraftPage(file, file)).also { write(it) }
        } finally { image.recycle() }
    }

    fun replace(draft: ScanDraft, index: Int, bitmap: Bitmap, quality: Int = 95): ScanDraft {
        val page = draft.pages[index]
        val file = writeBitmap(draft.id, bitmap, quality)
        val updated = page.copy(current = file, filterSource = file, filterId = 0, history = page.history + page.current)
        return draft.copy(pages = draft.pages.toMutableList().apply { set(index, updated) }).also { write(it) }
    }

    /** Stores a pre-rendered filter result without another source decode. */
    fun saveRenderedFilter(draft: ScanDraft, index: Int, filtered: Bitmap,
        filter: com.aroet.aroscan.core.model.ScanFilter): ScanDraft {
        val page = draft.pages[index]
        val outputFile = writeBitmap(draft.id, filtered, 92)
        val updated = page.copy(current = outputFile,
            filterId = filter.id, history = page.history + page.current)
        return draft.copy(pages = draft.pages.toMutableList().apply { set(index, updated) }).also { write(it) }
    }

    fun appendBitmap(id: String, bitmap: Bitmap): ScanDraft {
        val draft = checkNotNull(read(id))
        val path = writeBitmap(id, bitmap)
        return draft.copy(pages = draft.pages + DraftPage(path, path)).also { write(it) }
    }

    fun applyFilter(draft: ScanDraft, index: Int, filter: com.aroet.aroscan.core.model.ScanFilter): ScanDraft {
        val page = draft.pages[index]
        if (page.filterId == filter.id) return draft
        val source = ScanImageProcessor.load(context, Uri.parse(page.filterSource))
        var result: Bitmap? = null
        val file = try {
            if (filter.id == 0) page.filterSource else {
                result = ScanImageProcessor.filter(source, filter)
                writeBitmap(draft.id, result)
            }
        } finally {
            if (result !== source) result?.recycle()
            source.recycle()
        }
        val updated = page.copy(current = file, filterId = filter.id, history = page.history + page.current)
        return draft.copy(pages = draft.pages.toMutableList().apply { set(index, updated) }).also { write(it) }
    }

    fun write(draft: ScanDraft) {
        require(validId(draft.id))
        val directory = File(root, draft.id).apply { check(mkdirs() || isDirectory) }
        val json = JSONObject().put("mode", draft.mode).put("title", draft.title).put("pages", JSONArray().apply {
            draft.pages.forEach { page ->
                fun name(uri: String) = File(checkNotNull(Uri.parse(uri).path)).name
                put(JSONObject().put("original", name(page.original)).put("current", name(page.current))
                    .put("filterSource", name(page.filterSource)).put("filterId", page.filterId)
                    .put("history", JSONArray(page.history.map { name(it) })))
            }
        })
        val file = AtomicFile(File(directory, "draft.json"))
        val output = file.startWrite()
        try { output.write(json.toString().toByteArray()); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
    }

    fun delete(id: String) { require(validId(id)); File(root, id).deleteRecursively() }

    fun readText(id: String): String {
        require(validId(id))
        val file = AtomicFile(File(File(root, id), "text.txt"))
        return runCatching { file.openRead().bufferedReader().use { it.readText() } }.getOrDefault("")
    }

    fun writeText(id: String, text: String) {
        require(validId(id))
        val file = AtomicFile(File(File(root, id), "text.txt"))
        val output = file.startWrite()
        try { output.write(text.toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
        catch (failure: Exception) { file.failWrite(output); throw failure }
    }

    private fun writeBitmap(id: String, bitmap: Bitmap, quality: Int = 95): String {
        val file = File(File(root, id), UUID.randomUUID().toString() + ".jpg")
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(80, 100), it)) }
        return Uri.fromFile(file).toString()
    }

    private fun validId(id: String) = id.startsWith("draft_") && runCatching {
        UUID.fromString(id.removePrefix("draft_")).toString() == id.removePrefix("draft_")
    }.getOrDefault(false)
}
