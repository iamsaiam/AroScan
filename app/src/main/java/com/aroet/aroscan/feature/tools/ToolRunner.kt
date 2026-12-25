package com.aroet.aroscan.feature.tools

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.aroet.aroscan.core.ocr.LanguageTools
import com.aroet.aroscan.core.ocr.OfflineOcr
import com.aroet.aroscan.core.pdf.OfficePackages
import com.aroet.aroscan.core.pdf.EmbeddedDocumentImage
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.storage.DocumentStore
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

data class ToolOptions(
    val pages: String = "", val password: String = "", val rotation: Int = 0,
    val quality: Int = 65, val text: String = "", val language: String = "eng",
    val imageFormat: String = "jpg", val imageQuality: Int = 90, val imageMaxDimension: Int = 2200
)
data class ToolOutput(
    val file: File? = null,
    val name: String = "",
    val mime: String = "",
    val documentId: String? = null,
    val message: String = "",
    val savedOnDevice: Boolean = false
)

object ToolRunner {
    fun pageIndices(expression: String, total: Int): List<Int> {
        require(total > 0)
        if (expression.isBlank()) return (0 until total).toList()
        val result = expression.replace('–', '-').replace('—', '-').split(",").flatMap { item ->
            val range = item.trim().split("-")
            require(range.size in 1..2) { "Use page numbers such as 1,3-5,2." }
            val first = requireNotNull(range[0].trim().toIntOrNull()) { "Invalid page number." }
            val last = if (range.size == 2) requireNotNull(range[1].trim().toIntOrNull()) { "Invalid page range." } else first
            require(first in 1..total && last in 1..total) { "Pages must be between 1 and " + total + "." }
            (if (last >= first) first..last else first downTo last).map { it - 1 }
        }
        require(result.isNotEmpty())
        return result
    }

    private fun output(context: Context, extension: String) =
        File(File(context.cacheDir, "tool_results").apply { check(mkdirs() || isDirectory) }, UUID.randomUUID().toString() + "." + extension)

    private fun saveMergedPdfToDevice(context: Context, source: File, onProgress: (Float) -> Unit): String {
        val fileName = "Merged_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".pdf"
        val relativeFolder = "AroScan/PDF Tools/Merged"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + relativeFolder + "/"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create the AroScan PDF folder in Downloads.")
            try {
                context.contentResolver.openOutputStream(uri, "w")?.use { destination ->
                    copyWithProgress(source, destination) { fraction -> onProgress(0.76f + fraction * 0.14f) }
                } ?: error("Could not write the merged PDF to Downloads.")
                val published = context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
                check(published > 0) { "Could not finish saving the merged PDF." }
            } catch (failure: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw failure
            }
            return "Downloads/$relativeFolder/$fileName"
        }

        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val folder = File(downloads, relativeFolder).apply { check(mkdirs() || isDirectory) }
        val destination = File(folder, fileName)
        source.inputStream().use { input ->
            destination.outputStream().use { output ->
                copyWithProgress(input, output, source.length()) { fraction -> onProgress(0.76f + fraction * 0.14f) }
            }
        }
        return "Downloads/$relativeFolder/$fileName"
    }

    fun savePdfToolOutputToDevice(
        context: Context,
        source: File,
        fileName: String,
        mimeType: String,
        toolFolder: String,
        onProgress: (Float) -> Unit = {}
    ): String {
        require(source.isFile && source.length() > 0L) { "The PDF tool output could not be found." }
        require(toolFolder.isNotBlank() && '/' !in toolFolder && '\\' !in toolFolder)
        val relativeFolder = "AroScan/PDF Tools/$toolFolder"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + relativeFolder + "/"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create the AroScan PDF Tools folder in Downloads.")
            try {
                context.contentResolver.openOutputStream(uri, "w")?.use { destination ->
                    copyWithProgress(source, destination) { onProgress(it) }
                } ?: error("Could not write the output to Downloads.")
                val published = context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
                check(published > 0) { "Could not finish saving the output." }
            } catch (failure: Exception) {
                context.contentResolver.delete(uri, null, null)
                throw failure
            }
            return "Downloads/$relativeFolder/$fileName"
        }

        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val folder = File(downloads, relativeFolder).apply { check(mkdirs() || isDirectory) }
        val destination = File(folder, fileName)
        source.inputStream().use { input ->
            destination.outputStream().use { output ->
                copyWithProgress(input, output, source.length(), onProgress)
            }
        }
        return "Downloads/$relativeFolder/$fileName"
    }

    private fun copyWithProgress(source: File, destination: java.io.OutputStream, onProgress: (Float) -> Unit) {
        source.inputStream().use { input -> copyWithProgress(input, destination, source.length(), onProgress) }
    }

    private fun copyWithProgress(input: java.io.InputStream, destination: java.io.OutputStream, totalBytes: Long, onProgress: (Float) -> Unit) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L
        var lastReportedPercent = -1
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            destination.write(buffer, 0, count)
            copied += count
            val fraction = if (totalBytes > 0L) (copied.toFloat() / totalBytes).coerceIn(0f, 1f) else 1f
            val percent = (fraction * 100).toInt()
            if (percent != lastReportedPercent) {
                onProgress(fraction)
                lastReportedPercent = percent
            }
        }
        destination.flush()
    }

    private suspend fun pdfPages(context: Context, uri: Uri, language: String, onProgress: (Float) -> Unit = {}): List<String> {
        // Preserve existing PDF text. Use OCR only on pages without a text layer.
        val count = PdfEngine.read(context, uri) { it.numberOfPages }
        val result = ArrayList<String>()
        for (index in 0 until count) {
            coroutineContext.ensureActive()
            val embedded = PdfEngine.read(context, uri) { pdf ->
                PDFTextStripper().apply { startPage = index + 1; endPage = index + 1; sortByPosition = true }.getText(pdf)
            }
            result.add(if (embedded.isNotBlank()) embedded else {
                val bitmap = PdfEngine.render(context, uri, index, 2200)
                try { OfflineOcr.extract(context, bitmap, language) } finally { bitmap.recycle() }
            })
            onProgress((index + 1f) / count.coerceAtLeast(1))
        }
        return result
    }

    private suspend fun pdfText(context: Context, uri: Uri, language: String, onProgress: (Float) -> Unit = {}): String =
        pdfPages(context, uri, language, onProgress).joinToString("\n\n")

    suspend fun run(
        context: Context,
        id: String,
        uris: List<Uri>,
        options: ToolOptions,
        signature: Bitmap? = null,
        onProgress: (Float) -> Unit = {},
        progressPageCounts: List<Int> = emptyList()
    ): ToolOutput = withContext(Dispatchers.IO) {
        val executionContext = coroutineContext
        fun uri(): Uri = uris.firstOrNull() ?: error("Choose a file first.")
        fun pdf(file: File, name: String) = ToolOutput(file, name + ".pdf", "application/pdf")
        when (id) {
            "images_pdf" -> {
                val saved = DocumentStore(context).savePages(uris, options.text.ifBlank { "Images" }, onProgress = { fraction -> onProgress(fraction * 0.96f) })
                onProgress(1f)
                ToolOutput(documentId = saved.id, message = "Added " + saved.pageCount + " pages to your library.")
            }
            "pdf_merge" -> {
                val merged = PdfEngine.merge(context, uris, progressPageCounts) { fraction -> onProgress(fraction) }
                try {
                    onProgress(0.76f)
                    val location = saveMergedPdfToDevice(context, merged, onProgress)
                    onProgress(0.90f)
                    val mergedPageCount = PdfEngine.read(context, Uri.fromFile(merged)) { it.numberOfPages }
                    val savedDocument = DocumentStore(context).importPdfFile(
                        source = merged,
                        title = "Merged PDF",
                        pageCount = mergedPageCount,
                        category = "Merged PDFs",
                        onProgress = { fraction -> onProgress(0.90f + fraction * 0.09f) }
                    )
                    onProgress(0.99f)
                    onProgress(1f)
                    pdf(merged, "Merged").copy(
                        documentId = savedDocument.id,
                        message = "Saved to $location"
                    )
                } catch (failure: Exception) {
                    merged.delete()
                    throw failure
                }
            }
            "organize_pdf", "pdf_split" -> {
                val count = PdfEngine.read(context, uri(), options.password) { it.numberOfPages }
                pdf(
                    PdfEngine.organize(
                        context,
                        uri(),
                        pageIndices(options.pages, count),
                        options.rotation,
                        options.password,
                        onProgress
                    ),
                    "Selected pages"
                )
            }
            "split_all" -> {
                val count = PdfEngine.read(context, uri()) { it.numberOfPages }
                val result = output(context, "zip")
                ZipOutputStream(result.outputStream()).use { zip ->
                    repeat(count) { index ->
                        coroutineContext.ensureActive()
                        val page = PdfEngine.organize(context, uri(), listOf(index))
                        try {
                            zip.putNextEntry(ZipEntry("page_" + (index + 1) + ".pdf"))
                            page.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                        } finally { page.delete() }
                        onProgress((index + 1f) / count)
                    }
                }
                val baseName = options.text.trim().ifBlank { "PDF pages" }
                ToolOutput(result, "$baseName - Split pages.zip", "application/zip")
            }
            "pdf_compress" -> pdf(PdfEngine.compress(context, uri(), options.quality) { fraction -> onProgress(fraction) }, "Compressed")
            "pdf_unlock" -> pdf(PdfEngine.unlock(context, uri(), options.password), "Unlocked")
            "watermark" -> pdf(PdfEngine.watermark(context, uri(), options.text), "Watermarked")
            "sign_pdf" -> {
                val count = PdfEngine.read(context, uri()) { it.numberOfPages }
                val page = options.pages.ifBlank { "1" }.toIntOrNull() ?: error("Enter one page number.")
                require(page in 1..count) { "The signature page does not exist." }
                pdf(PdfEngine.sign(context, uri(), checkNotNull(signature) { "Draw your signature first." }, page - 1), "Signed")
            }
            "word_to_pdf" -> {
                val blocks = OfficePackages.documentContent(context, uri())
                require(blocks.any { it.text.isNotBlank() || it.image != null }) { "No readable text or supported images were found in this Word document." }
                val result = output(context, "pdf")
                onProgress(0.08f)
                OfficePackages.textPdfFromWord(result, blocks) { fraction -> onProgress(0.12f + fraction * 0.78f) }
                pdf(result, "Word document")
            }
            "excel_to_pdf" -> {
                val result = output(context, "pdf")
                OfficePackages.excelToPdf(context, uri(), result) { fraction -> onProgress(fraction * 0.96f) }
                onProgress(1f)
                ToolOutput(result, "Spreadsheet.pdf", "application/pdf")
            }
            "powerpoint_to_pdf" -> {
                val result = output(context, "pdf")
                OfficePackages.powerpointToPdf(context, uri(), result) { fraction -> onProgress(fraction * 0.96f) }
                onProgress(1f)
                ToolOutput(result, "Presentation.pdf", "application/pdf")
            }
            "pdf_to_word" -> {
                val pages = pdfPages(context, uri(), options.language) { fraction -> onProgress(fraction * 0.70f) }
                require(pages.isNotEmpty()) { "This PDF has no pages to convert." }
                val pageImages = ArrayList<List<EmbeddedDocumentImage>>(pages.size)
                var imageBytes = 0L
                pages.indices.forEach { index ->
                    coroutineContext.ensureActive()
                    val bitmap = PdfEngine.render(context, uri(), index, 1600)
                    try {
                        val bytes = ByteArrayOutputStream().also { stream ->
                            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 84, stream)) { "A page preview could not be prepared." }
                        }.toByteArray()
                        imageBytes += bytes.size
                        require(imageBytes <= 96L * 1024 * 1024) { "The visual Word copy would exceed 96 MB. Split the PDF into smaller files and try again." }
                        pageImages += listOf(EmbeddedDocumentImage(bytes, bitmap.width, bitmap.height, "Original page ${index + 1}", "jpg"))
                    } finally { bitmap.recycle() }
                    onProgress(0.70f + 0.18f * (index + 1f) / pages.size.coerceAtLeast(1))
                }
                val result = output(context, "docx")
                OfficePackages.docx(result, pages, pageImages)
                onProgress(0.92f)
                ToolOutput(result, "Document.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
            }
            "pdf_to_excel", "pdf_text" -> {
                val text = pdfText(context, uri(), options.language) { fraction -> onProgress(fraction * 0.82f) }
                require(text.isNotBlank()) { "No text found. Check the OCR language or scan quality." }
                onProgress(0.86f)
                when (id) {
                    "pdf_to_excel" -> ToolOutput(output(context, "xlsx").also { OfficePackages.xlsx(it, text.lines().filter { line -> line.isNotBlank() }.map { line -> line.split(Regex("\\t| {2,}")) }) }, "Extracted data.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    else -> ToolOutput(output(context, "txt").also { it.writeText(text) }, "Document text.txt", "text/plain")
                }
            }
            "pdf_to_ppt" -> {
                val result = output(context, "pptx")
                OfficePackages.pptx(context, result, uri()) { fraction -> onProgress(fraction * 0.96f) }
                onProgress(1f)
                ToolOutput(result, "Presentation.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation")
            }
            "long_image" -> ToolOutput(com.aroet.aroscan.core.pdf.LongImageExporter.export(context, uri()), "Long image.jpg", "image/jpeg")
            "pdf_to_jpg" -> {
                val result = output(context, "zip")
                val format = options.imageFormat.lowercase().also { require(it == "jpg" || it == "png") { "Choose JPEG or PNG output." } }
                val imageFormat = if (format == "png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                val quality = options.imageQuality.coerceIn(70, 100)
                val maxDimension = options.imageMaxDimension.coerceIn(1200, 3200)
                PdfEngine.read(context, uri()) { document ->
                    val renderer = PDFRenderer(document)
                    val selectedPages = pageIndices(options.pages, document.numberOfPages)
                    ZipOutputStream(result.outputStream()).use { zip ->
                        selectedPages.forEachIndexed { outputIndex, index ->
                            executionContext.ensureActive()
                            val box = document.getPage(index).cropBox
                            val bitmap = renderer.renderImage(index, maxDimension.toFloat() / maxOf(box.width, box.height))
                            try {
                                zip.putNextEntry(ZipEntry("page_" + (index + 1) + "." + format))
                                check(bitmap.compress(imageFormat, quality, zip)); zip.closeEntry()
                            } finally { bitmap.recycle() }
                            onProgress((outputIndex + 1f) / selectedPages.size * 0.82f)
                        }
                    }
                }
                onProgress(0.82f)
                ToolOutput(result, "Page images.zip", "application/zip")
            }
            "qr_create" -> {
                val bitmap = LanguageTools.qr(options.text)
                try { ToolOutput(output(context, "png").also { file -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }, "QR code.png", "image/png") }
                finally { bitmap.recycle() }
            }
            "backup" -> ToolOutput(output(context, "zip").also { DocumentStore(context).backup(it.outputStream()) }, "AroScan backup.zip", "application/zip")
            "restore" -> {
                val count = context.contentResolver.openInputStream(uri())?.use { DocumentStore(context).restore(it) } ?: error("Could not read the backup.")
                ToolOutput(message = "Restored " + count + " documents. Open Files to view them.")
            }
            "ocr_model" -> {
                val language = options.language.trim()
                require(Regex("[a-z_]{3,16}").matches(language)) { "Enter one language code, for example hin." }
                val directory = File(context.filesDir, "tesseract/tessdata").apply { check(mkdirs() || isDirectory) }
                val pending = File(directory, language + ".pending")
                try {
                    context.contentResolver.openInputStream(uri())?.use { source ->
                        pending.outputStream().use { destination ->
                            val buffer = ByteArray(32768)
                            var total = 0L
                            var size = source.read(buffer)
                            while (size >= 0) {
                                total += size
                                require(total <= 64L * 1024 * 1024) { "The language model exceeds 64 MB." }
                                destination.write(buffer, 0, size); size = source.read(buffer)
                            }
                        }
                    } ?: error("The language model could not be read.")
                    val engine = com.googlecode.tesseract.android.TessBaseAPI()
                    val checkDirectory = File(context.cacheDir, "model_" + UUID.randomUUID()).apply { mkdirs() }
                    try {
                        val testData = File(checkDirectory, "tessdata").apply { mkdirs() }
                        pending.copyTo(File(testData, language + ".traineddata"))
                        check(engine.init(checkDirectory.path, language)) { "This is not a supported Tesseract model." }
                    } finally { engine.recycle(); checkDirectory.deleteRecursively() }
                    check(pending.renameTo(File(directory, language + ".traineddata"))) { "Could not install the model." }
                } finally { pending.delete() }
                ToolOutput(message = "Installed offline OCR language: " + language)
            }
            else -> error("Unknown document tool.")
        }
    }
}
