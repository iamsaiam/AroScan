package com.aroet.aroscan.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.cos.COSName
import java.io.ByteArrayOutputStream
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.UUID

object PdfEngine {
    data class WatermarkOptions(
        val opacity: Float = 0.22f,
        val rotationDegrees: Int = -30,
        val position: Int = 4,
        val mosaic: Boolean = false,
        val scale: Float = 0.62f,
        val firstPage: Int = 1,
        val lastPage: Int? = null,
        val belowContent: Boolean = false,
        val fontSize: Float = 70f,
        val color: Int = Color.DKGRAY,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false
    )

    data class SignaturePlacement(
        val bitmap: Bitmap,
        val pageIndex: Int,
        val scale: Float = 1f,
        val positionX: Float = 0.62f,
        val positionY: Float = 0.72f
    )

    fun initialize(context: Context) = PDFBoxResourceLoader.init(context.applicationContext)

    fun <Result> read(context: Context, uri: Uri, password: String = "", block: (PDDocument) -> Result): Result {
        initialize(context)
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            PDDocument.load(stream, password, com.tom_roush.pdfbox.io.MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(context.cacheDir)).use(block)
        } ?: error("The PDF could not be opened.")
    }

    fun output(context: Context, prefix: String): File {
        val directory = File(context.cacheDir, "tool_results").apply { check(mkdirs() || isDirectory) }
        return File(directory, "${prefix}_${UUID.randomUUID()}.pdf")
    }

    fun writeImages(context: Context, images: List<File>, destination: File) {
        require(images.isNotEmpty()) { "Add at least one page." }
        initialize(context)
        PDDocument().use { document ->
            images.forEach { file ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "A page image could not be opened." }
                val rectangle = if (bounds.outWidth > bounds.outHeight) PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width) else PDRectangle.A4
                val page = PDPage(rectangle)
                document.addPage(page)
                val image = file.inputStream().use { JPEGFactory.createFromStream(document, it) }
                val scale = minOf(rectangle.width / image.width, rectangle.height / image.height)
                PDPageContentStream(document, page).use {
                    it.drawImage(image, (rectangle.width - image.width * scale) / 2f,
                        (rectangle.height - image.height * scale) / 2f, image.width * scale, image.height * scale)
                }
            }
            document.save(destination)
        }
    }

    fun render(context: Context, uri: Uri, page: Int, longestSide: Int = 1800, password: String = ""): Bitmap =
        read(context, uri, password) { document ->
            require(page in 0 until document.numberOfPages) { "The page number is outside this document." }
            val box = document.getPage(page).cropBox
            PDFRenderer(document).renderImage(page, longestSide.toFloat() / maxOf(box.width, box.height))
        }

    fun text(context: Context, uri: Uri, password: String = ""): String = read(context, uri, password) {
        PDFTextStripper().apply { sortByPosition = true }.getText(it)
    }

    fun extractPageImages(context: Context, uri: Uri, onProgress: (Float) -> Unit = {}): List<List<EmbeddedDocumentImage>> =
        read(context, uri) { document ->
            var totalBytes = 0L
            val pageCount = document.numberOfPages.coerceAtLeast(1)
            document.pages.mapIndexed { pageIndex, page ->
                val images = mutableListOf<EmbeddedDocumentImage>()
                val visited = java.util.Collections.newSetFromMap(
                    java.util.IdentityHashMap<com.tom_roush.pdfbox.cos.COSDictionary, Boolean>()
                )
                fun collect(resources: PDResources?) {
                    if (resources == null || !visited.add(resources.cosObject)) return
                    resources.xObjectNames.toList().forEach { name ->
                        if (images.size >= 10 || totalBytes >= 32L * 1024 * 1024) return@forEach
                        when (val item = resources.getXObject(name)) {
                            is PDFormXObject -> collect(item.resources)
                            is PDImageXObject -> {
                                // PDFBox decodes XObjects before we can downsample, so cap source pixels
                                // to keep a single page image from consuming excessive device memory.
                                if (item.width <= 0 || item.height <= 0 || item.width.toLong() * item.height > 16_000_000L) return@forEach
                                val original = runCatching { item.image }.getOrNull() ?: return@forEach
                                val bitmap = if (maxOf(original.width, original.height) > 2400) {
                                    val scale = 2400f / maxOf(original.width, original.height)
                                    runCatching {
                                        Bitmap.createScaledBitmap(original, (original.width * scale).toInt().coerceAtLeast(1), (original.height * scale).toInt().coerceAtLeast(1), true)
                                    }.getOrElse { original }
                                } else original
                                try {
                                    val bytes = runCatching {
                                        ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
                                    }.getOrNull() ?: return@forEach
                                    if (bytes.isNotEmpty() && totalBytes + bytes.size <= 32L * 1024 * 1024) {
                                        images += EmbeddedDocumentImage(bytes, bitmap.width, bitmap.height)
                                        totalBytes += bytes.size
                                    }
                                } finally {
                                    if (bitmap !== original && !bitmap.isRecycled) bitmap.recycle()
                                    if (!original.isRecycled) original.recycle()
                                }
                            }
                        }
                    }
                }
                collect(page.resources)
                onProgress((pageIndex + 1f) / pageCount)
                images
            }
        }

    fun merge(
        context: Context,
        uris: List<Uri>,
        pageCounts: List<Int> = emptyList(),
        onProgress: (Float) -> Unit = {}
    ): File {
        require(uris.size >= 2) { "Select at least two PDF files." }
        initialize(context)
        val pageBasedProgress = pageCounts.size == uris.size && pageCounts.all { it > 0 }
        val totalProgressUnits = (if (pageBasedProgress) pageCounts.sum() else uris.size).coerceAtLeast(1)
        val output = output(context, "Merged")
        var completedPages = 0
        onProgress(0f)
        try {
            PDDocument().use { destination ->
                val merger = PDFMergerUtility()
                uris.forEach { uri ->
                    read(context, uri) { source ->
                        merger.appendDocument(destination, source)
                        completedPages += if (pageBasedProgress) source.numberOfPages else 1
                        onProgress((0.70f * completedPages / totalProgressUnits).coerceIn(0f, 0.70f))
                    }
                }
                destination.save(output)
            }
            onProgress(0.76f)
            return output
        } catch (failure: Exception) {
            output.delete()
            throw failure
        }
    }

    fun organize(
        context: Context,
        uri: Uri,
        indices: List<Int>,
        rotation: Int = 0,
        password: String = "",
        onProgress: (Float) -> Unit = {},
        pageRotations: Map<Int, Int> = emptyMap()
    ): File {
        require(indices.isNotEmpty()) { "Select at least one page." }
        val output = output(context, "Organized")
        try {
            read(context, uri, password) { source ->
                require(indices.all { it in 0 until source.numberOfPages }) { "A selected page does not exist." }
                PDDocument().use { destination ->
                    onProgress(0f)
                    indices.forEachIndexed { position, index ->
                        destination.importPage(source.getPage(index)).apply {
                            this.rotation = ((this.rotation + rotation + (pageRotations[index] ?: 0)) % 360 + 360) % 360
                        }
                        onProgress(0.90f * (position + 1f) / indices.size)
                    }
                    destination.save(output)
                }
            }
            onProgress(1f)
            return output
        } catch (failure: Exception) {
            output.delete()
            throw failure
        }
    }

    fun protect(context: Context, uri: Uri, password: String, onProgress: (Float) -> Unit = {}): File {
        require(password.length >= 4) { "Use a password of at least four characters." }
        val output = output(context, "Protected")
        try {
            onProgress(0.08f)
            read(context, uri) { document ->
                require(!document.isEncrypted) { "This PDF is already password-protected. Unlock it before setting a new password." }
                val permission = AccessPermission()
                val policy = StandardProtectionPolicy(UUID.randomUUID().toString(), password, permission).apply {
                    encryptionKeyLength = 256
                    isPreferAES = true
                }
                document.protect(policy)
                onProgress(0.58f)
                document.save(output)
                onProgress(0.88f)
            }
            onProgress(1f)
            return output
        } catch (failure: Exception) {
            output.delete()
            throw failure
        }
    }

    fun unlock(context: Context, uri: Uri, password: String, onProgress: (Float) -> Unit = {}): File {
        val output = output(context, "Unlocked")
        try {
            onProgress(0.08f)
            read(context, uri, password) { document ->
                require(document.isEncrypted) { "This PDF does not have password protection." }
                onProgress(0.48f)
                document.isAllSecurityToBeRemoved = true
                document.save(output)
                onProgress(0.86f)
            }
            return output
        } catch (failure: Exception) {
            output.delete()
            throw failure
        }
    }

    fun watermark(context: Context, uri: Uri, text: String): File = watermark(context, uri, text, WatermarkOptions())

    fun watermark(
        context: Context,
        uri: Uri,
        text: String,
        options: WatermarkOptions,
        onProgress: (Float) -> Unit = {}
    ): File {
        require(text.isNotBlank() && text.length <= 500) { "Enter watermark text of up to 500 characters." }
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = options.color
            textSize = options.fontSize.coerceIn(16f, 120f) * 2
            val typefaceStyle = when {
                options.bold && options.italic -> android.graphics.Typeface.BOLD_ITALIC
                options.bold -> android.graphics.Typeface.BOLD
                options.italic -> android.graphics.Typeface.ITALIC
                else -> android.graphics.Typeface.NORMAL
            }
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, typefaceStyle)
            isUnderlineText = options.underline
        }
        val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, 1400)
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).build()
        val bitmap = Bitmap.createBitmap(1400, layout.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        layout.draw(android.graphics.Canvas(bitmap))
        return applyWatermark(context, uri, bitmap, options, onProgress, recycleBitmap = true)
    }

    fun watermarkImage(context: Context, uri: Uri, bitmap: Bitmap, options: WatermarkOptions, onProgress: (Float) -> Unit = {}): File =
        applyWatermark(context, uri, bitmap, options, onProgress)

    private fun applyWatermark(
        context: Context,
        uri: Uri,
        bitmap: Bitmap,
        options: WatermarkOptions,
        onProgress: (Float) -> Unit = {},
        recycleBitmap: Boolean = false
    ): File {
        val output = output(context, "Watermarked")
        try {
            read(context, uri) { document ->
                val image = LosslessFactory.createFromImage(document, bitmap)
                val first = options.firstPage.coerceAtLeast(1)
                val last = (options.lastPage ?: document.numberOfPages).coerceAtMost(document.numberOfPages)
                require(first <= last && last <= document.numberOfPages) { "Choose a valid page range." }
                val pages = first..last
                pages.forEachIndexed { index, pageNumber ->
                    val page = document.getPage(pageNumber - 1)
                    val box = page.cropBox
                    val width = box.width * options.scale.coerceIn(0.12f, 0.88f) * if (options.mosaic) 0.30f else 1f
                    val height = width * bitmap.height / bitmap.width
                    val mode = if (options.belowContent) PDPageContentStream.AppendMode.PREPEND else PDPageContentStream.AppendMode.APPEND
                    PDPageContentStream(document, page, mode, true, true).use { stream ->
                        val columns = if (options.mosaic) 3 else 1
                        val rows = if (options.mosaic) 3 else 1
                        for (row in 0 until rows) for (column in 0 until columns) {
                            val slot = if (options.mosaic) row * columns + column else options.position.coerceIn(0, 8)
                            val slotRow = slot / 3
                            val slotColumn = slot % 3
                            val usableWidth = (box.width - width - 24f).coerceAtLeast(0f)
                            val usableHeight = (box.height - height - 24f).coerceAtLeast(0f)
                            val centerX = box.lowerLeftX + 12f + usableWidth * (slotColumn / 2f) + width / 2f
                            val centerY = box.lowerLeftY + box.height - 12f - height / 2f - usableHeight * (slotRow / 2f)
                            stream.saveGraphicsState()
                            stream.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = options.opacity.coerceIn(0.05f, 1f) })
                            stream.transform(Matrix.getRotateInstance(Math.toRadians(options.rotationDegrees.toDouble()), centerX, centerY))
                            stream.drawImage(image, centerX - width / 2f, centerY - height / 2f, width, height)
                            stream.restoreGraphicsState()
                        }
                    }
                    onProgress(0.78f * (index + 1f) / pages.count())
                }
                document.save(output)
                onProgress(0.82f)
            }
            return output
        } catch (failure: Exception) {
            output.delete()
            throw failure
        } finally {
            if (recycleBitmap && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun sign(
        context: Context,
        uri: Uri,
        signature: Bitmap,
        pageIndex: Int,
        scale: Float = 1f,
        positionX: Float = 0.62f,
        positionY: Float = 0.72f,
        onProgress: (Float) -> Unit = {}
    ): File = signMultiple(context, uri, listOf(SignaturePlacement(signature, pageIndex, scale, positionX, positionY)), onProgress)

    fun signMultiple(
        context: Context,
        uri: Uri,
        signatures: List<SignaturePlacement>,
        onProgress: (Float) -> Unit = {}
    ): File {
        require(signatures.isNotEmpty()) { "Add at least one signature." }
        val output = output(context, "Signed")
        try {
            read(context, uri) { document ->
                signatures.forEachIndexed { index, placement ->
                    require(placement.pageIndex in 0 until document.numberOfPages) { "A signature page is outside this document." }
                    val page = document.getPage(placement.pageIndex)
                    val image = LosslessFactory.createFromImage(document, placement.bitmap)
                    val width = minOf(180f, page.cropBox.width * 0.4f) * placement.scale.coerceIn(0.55f, 1.5f)
                    val height = width * placement.bitmap.height / placement.bitmap.width
                    val x = 12f + (page.cropBox.width - width - 24f).coerceAtLeast(0f) * placement.positionX.coerceIn(0f, 1f)
                    val y = page.cropBox.height - height - 24f - (page.cropBox.height - height - 48f).coerceAtLeast(0f) * placement.positionY.coerceIn(0f, 1f)
                    PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
                        it.drawImage(image, x, y.coerceAtLeast(12f), width, height)
                    }
                    onProgress(0.65f * (index + 1f) / signatures.size)
                }
                document.save(output)
                onProgress(0.82f)
            }
            return output
        } catch (failure: Exception) {
            output.delete()
            throw failure
        }
    }

    fun compress(
        context: Context,
        uri: Uri,
        quality: Int = 65,
        onProgress: (Float) -> Unit = {}
    ): File {
        require(quality in 20..95)
        val output = output(context, "Compressed")
        val original = output(context, "Original")
        try {
            onProgress(0f)
            read(context, uri) { document ->
                val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<com.tom_roush.pdfbox.cos.COSDictionary, Boolean>())
                fun compressResources(resources: PDResources?) {
                    if (resources == null || !visited.add(resources.cosObject)) return
                    resources.xObjectNames.toList().forEach { name ->
                        when (val item = resources.getXObject(name)) {
                            is PDFormXObject -> compressResources(item.resources)
                            is PDImageXObject -> {
                                // Preserve image masks, alpha and small line art; page text and vectors stay intact.
                                // Decoding an embedded image allocates its full bitmap before scaling.
                                // Skip extremely large images so compression cannot OOM smaller phones.
                                if (item.width < 400 || item.height < 400 ||
                                    item.width.toLong() * item.height.toLong() > 8_000_000L ||
                                    item.cosObject.containsKey(COSName.SMASK) ||
                                    item.cosObject.containsKey(COSName.MASK) || item.isStencil
                                ) return@forEach
                                val originalImage = item.image
                                val scale = minOf(1f, 2200f / maxOf(originalImage.width, originalImage.height))
                                val bitmap = if (scale < 1f) Bitmap.createScaledBitmap(originalImage, (originalImage.width * scale).toInt(), (originalImage.height * scale).toInt(), true) else originalImage
                                try {
                                    val bytes = ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) }.toByteArray()
                                    if (bytes.size < item.cosObject.getInt(COSName.LENGTH, Int.MAX_VALUE)) {
                                        resources.put(name, JPEGFactory.createFromByteArray(document, bytes))
                                    }
                                } finally {
                                    if (bitmap !== originalImage) bitmap.recycle()
                                    originalImage.recycle()
                                }
                            }
                        }
                    }
                }
                val pageCount = document.numberOfPages.coerceAtLeast(1)
                document.pages.forEachIndexed { index, page ->
                    compressResources(page.resources)
                    onProgress(0.65f * (index + 1f) / pageCount)
                }
                onProgress(0.68f)
                document.save(output)
                onProgress(0.72f)
            }

            val sourceSize = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
            context.contentResolver.openInputStream(uri)?.use { source ->
                original.outputStream().buffered().use { destination ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var copied = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        destination.write(buffer, 0, count)
                        copied += count
                        if (sourceSize > 0L) {
                            val fraction = (copied.toFloat() / sourceSize).coerceIn(0f, 1f)
                            onProgress(0.72f + fraction * 0.18f)
                        }
                    }
                }
            } ?: error("The original PDF could not be read.")
            onProgress(0.90f)

            if (original.length() < output.length()) {
                original.inputStream().buffered().use { source ->
                    output.outputStream().buffered().use { destination ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var copied = 0L
                        val total = original.length().coerceAtLeast(1L)
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            destination.write(buffer, 0, count)
                            copied += count
                            onProgress(0.90f + 0.09f * (copied.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            onProgress(1f)
            return output
        } catch (failure: Exception) {
            output.delete()
            throw failure
        } finally {
            original.delete()
        }
    }
}
