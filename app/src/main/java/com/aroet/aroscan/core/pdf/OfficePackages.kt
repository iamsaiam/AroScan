package com.aroet.aroscan.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor

data class EmbeddedDocumentImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val caption: String = "",
    val extension: String = "png"
)
data class WordContentBlock(val text: String = "", val image: EmbeddedDocumentImage? = null)
private data class PresentationPage(val text: String, val images: List<EmbeddedDocumentImage>)

object OfficePackages {
    private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val SHEET = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val DRAWING = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val PRESENTATION = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private fun escape(value: String) = value.filter { it == '\n' || it == '\t' || it.code >= 32 }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun ZipOutputStream.xml(name: String, value: String) {
        putNextEntry(ZipEntry(name))
        write(("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" + value).toByteArray())
        closeEntry()
    }

    private fun ZipFile.readBoundedText(name: String, maximumBytes: Int = 16 * 1024 * 1024): String? {
        val entry = getEntry(name) ?: return null
        require(entry.size < 0L || entry.size <= maximumBytes) { "An Office XML part is too large." }
        return getInputStream(entry).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= maximumBytes) { "An Office XML part is too large." }
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    fun docx(file: File, pages: List<String>, pageImages: List<List<EmbeddedDocumentImage>> = emptyList()) {
        require(pages.any(String::isNotBlank) || pageImages.any { it.isNotEmpty() }) { "Extract text or images before exporting Word." }
        ZipOutputStream(file.outputStream()).use { zip ->
            val allImages = pageImages.flatten()
            zip.xml("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>")
            zip.xml("_rels/.rels", "<Relationships xmlns=\"$PACKAGE\"><Relationship Id=\"rId1\" Type=\"$OFFICE/officeDocument\" Target=\"word/document.xml\"/></Relationships>")
            val imageRels = allImages.mapIndexed { index, image ->
                val id = "rId${index + 2}"
                val extension = image.extension.lowercase().removePrefix(".").takeIf { it in setOf("png", "jpg") } ?: "png"
                zip.putNextEntry(ZipEntry("word/media/image${index + 1}.$extension"))
                zip.write(image.bytes)
                zip.closeEntry()
                "<Relationship Id=\"$id\" Type=\"$OFFICE/image\" Target=\"media/image${index + 1}.$extension\"/>"
            }.joinToString("")
            zip.xml("word/_rels/document.xml.rels", "<Relationships xmlns=\"$PACKAGE\">$imageRels</Relationships>")
            var imageIndex = 0
            fun picture(image: EmbeddedDocumentImage, label: String, maxWidth: Double, maxHeight: Double): String {
                imageIndex++
                val scale = minOf(maxWidth / image.width.coerceAtLeast(1), maxHeight / image.height.coerceAtLeast(1))
                val cx = (image.width * scale).toLong()
                val cy = (image.height * scale).toLong()
                val relId = "rId${imageIndex + 1}"
                val id = imageIndex
                val caption = escape(label)
                return "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:docPr id=\"$id\" name=\"$caption\"/><wp:cNvGraphicFramePr/><a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic><pic:nvPicPr><pic:cNvPr id=\"$id\" name=\"$caption\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"$relId\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
            }
            val hasPagePreviews = pageImages.any { it.isNotEmpty() }
            val visualPages = if (!hasPagePreviews) "" else pages.indices.joinToString("") { pageIndex ->
                val image = pageImages.getOrNull(pageIndex).orEmpty().firstOrNull()
                val content = image?.let { picture(it, "Original page ${pageIndex + 1}", 6_350_000.0, 8_900_000.0) }
                    ?: "<w:p><w:r><w:t>Page ${pageIndex + 1}</w:t></w:r></w:p>"
                val nextPage = if (pageIndex < pages.lastIndex) "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>" else ""
                content + nextPage
            }
            val transcript = pages.mapIndexed { pageIndex, pageText ->
                val pageBreak = if (!hasPagePreviews && pageIndex == 0) "" else if (pageIndex == 0) "" else "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>"
                val heading = if (hasPagePreviews) "<w:p><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"120\"/></w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"26\"/></w:rPr><w:t>Page ${pageIndex + 1} — editable text</w:t></w:r></w:p>" else ""
                val paragraphs = pageText.lines().filter { it.isNotBlank() }.joinToString("") { "<w:p><w:pPr><w:ind w:left=\"720\" w:right=\"720\"/></w:pPr><w:r><w:t xml:space=\"preserve\">${escape(it)}</w:t></w:r></w:p>" }
                pageBreak + heading + paragraphs
            }.joinToString("")
            val transcriptHeading = if (hasPagePreviews) "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p><w:p><w:pPr><w:keepNext/><w:spacing w:after=\"200\"/></w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"32\"/></w:rPr><w:t>Editable text transcript</w:t></w:r></w:p>" else ""
            val body = visualPages + transcriptHeading + transcript
            zip.xml("word/document.xml", "<w:document xmlns:w=\"$WORD\" xmlns:r=\"$OFFICE\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" xmlns:a=\"$DRAWING\" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><w:body>$body<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\"/></w:sectPr></w:body></w:document>")
        }
    }

    fun documentImages(context: Context, uri: Uri): List<EmbeddedDocumentImage> {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0).orEmpty() else ""
        }.orEmpty()
        val legacy = name.endsWith(".doc", true) || context.contentResolver.getType(uri) == "application/msword"
        val temporary = File(context.cacheDir, UUID.randomUUID().toString() + if (legacy) ".doc" else ".docx")
        try {
            context.contentResolver.openInputStream(uri)?.use { source -> temporary.outputStream().use { destination ->
                val buffer = ByteArray(32 * 1024)
                var copied = 0L
                while (true) {
                    val size = source.read(buffer)
                    if (size < 0) break
                    copied += size
                    require(copied <= 100L * 1024 * 1024) { "The Word document is larger than 100 MB." }
                    destination.write(buffer, 0, size)
                }
            } }
                ?: error("The Word document could not be opened.")
            if (legacy) {
                return HWPFDocument(temporary.inputStream()).use { document ->
                    document.picturesTable.allPictures.take(48).mapIndexedNotNull { index, picture ->
                        decodeImage(picture.content, "Image ${index + 1}")
                    }
                }
            }
            ZipFile(temporary).use { zip ->
                val mediaEntries = zip.entries().asSequence().filter {
                    it.name.startsWith("word/media/") && it.name.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "gif", "bmp") && it.size in 0..(8L * 1024 * 1024)
                }.take(48).toList()
                val media = LinkedHashMap<String, EmbeddedDocumentImage>()
                var totalBytes = 0L
                var decodedBytes = 0L
                mediaEntries.forEach { entry ->
                    if (totalBytes >= 32L * 1024 * 1024) return@forEach
                    val sourceBytes = zip.getInputStream(entry).use { input ->
                        val bytes = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        var read = input.read(buffer)
                        while (read >= 0 && bytes.size() <= 8 * 1024 * 1024) {
                            bytes.write(buffer, 0, read)
                            read = input.read(buffer)
                        }
                        if (bytes.size() > 8 * 1024 * 1024) return@forEach
                        bytes.toByteArray()
                    }
                    totalBytes += sourceBytes.size
                    if (totalBytes <= 32L * 1024 * 1024) decodeImage(sourceBytes, entry.name.substringAfterLast('/'))?.let { image ->
                        if (decodedBytes + image.bytes.size <= 32L * 1024 * 1024) {
                            media[entry.name.substringAfterLast('/')] = image
                            decodedBytes += image.bytes.size
                        }
                    }
                }
                // Follow the image references in the document body so the exported pages keep source order.
                val relationships = mutableMapOf<String, String>()
                zip.readBoundedText("word/_rels/document.xml.rels", 1024 * 1024)?.let { xml ->
                    Regex("<Relationship\\b[^>]*\\bId=\"([^\"]+)\"[^>]*\\bTarget=\"([^\"]+)\"[^>]*/?>").findAll(xml).forEach { match ->
                        relationships[match.groupValues[1]] = match.groupValues[2].removePrefix("media/").substringAfterLast('/')
                    }
                }
                val bodyXml = zip.readBoundedText("word/document.xml").orEmpty()
                val ordered = Regex("r:embed=\"([^\"]+)\"").findAll(bodyXml).mapNotNull { match ->
                    relationships[match.groupValues[1]]?.let(media::get)
                }.toList()
                return ordered.ifEmpty { media.values.toList() }.mapIndexed { index, image -> image.copy(caption = "Image ${index + 1}") }
            }
        } finally { temporary.delete() }
    }

    fun documentContent(context: Context, uri: Uri): List<WordContentBlock> {
        val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0).orEmpty() else ""
        }.orEmpty()
        val isDocx = displayName.endsWith(".docx", true) || context.contentResolver.getType(uri)?.contains("wordprocessingml", true) == true
        val text = documentText(context, uri)
        val images = documentImages(context, uri)
        if (!isDocx) return buildList {
            if (text.isNotBlank()) add(WordContentBlock(text = text))
            if (images.isNotEmpty()) add(WordContentBlock(text = "Images from the original document"))
            images.forEach { add(WordContentBlock(image = it)) }
        }

        val temporary = File(context.cacheDir, UUID.randomUUID().toString() + ".docx")
        try {
            context.contentResolver.openInputStream(uri)?.use { source -> temporary.outputStream().use { destination ->
                val buffer = ByteArray(32 * 1024)
                var copied = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    copied += count
                    require(copied <= 100L * 1024 * 1024) { "The Word document is larger than 100 MB." }
                    destination.write(buffer, 0, count)
                }
            } }
                ?: error("The Word document could not be opened.")
            val xml = ZipFile(temporary).use { zip ->
                zip.readBoundedText("word/document.xml").orEmpty()
            }
            val imageIterator = images.iterator()
            val blocks = mutableListOf<WordContentBlock>()
            val paragraphs = Regex("<w:p(?:\\s[^>]*)?>(.*?)</w:p>", setOf(RegexOption.DOT_MATCHES_ALL))
            paragraphs.findAll(xml).forEach { paragraph ->
                val contents = Regex("<w:t(?:\\s[^>]*)?>(.*?)</w:t>", setOf(RegexOption.DOT_MATCHES_ALL)).findAll(paragraph.groupValues[1])
                    .map { unescapeXml(it.groupValues[1]) }.joinToString("")
                if (contents.isNotBlank()) blocks += WordContentBlock(text = contents)
                Regex("r:embed=\"([^\"]+)\"").findAll(paragraph.groupValues[1]).forEach {
                    if (imageIterator.hasNext()) blocks += WordContentBlock(image = imageIterator.next())
                }
            }
            while (imageIterator.hasNext()) blocks += WordContentBlock(image = imageIterator.next())
            return blocks.ifEmpty { listOf(WordContentBlock(text = text)) }
        } finally { temporary.delete() }
    }

    private fun unescapeXml(value: String): String {
        val numericEntitiesDecoded = Regex("&#(x[0-9a-fA-F]+|[0-9]+);").replace(value) { match ->
            val token = match.groupValues[1]
            val codePoint = if (token.startsWith("x", true)) token.drop(1).toIntOrNull(16) else token.toIntOrNull()
            codePoint?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: match.value
        }
        return numericEntitiesDecoded.replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }

    private fun decodeImage(sourceBytes: ByteArray, caption: String): EmbeddedDocumentImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth.toLong() * bounds.outHeight > 48_000_000L) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: return null
        return try {
            val bytes = ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
            EmbeddedDocumentImage(bytes, bitmap.width, bitmap.height, caption)
        } finally { bitmap.recycle() }
    }

    fun xlsx(file: File, rows: List<List<String>>) {
        require(rows.isNotEmpty()) { "Add some spreadsheet rows first." }
        fun column(index: Int): String {
            var remaining = index + 1
            var result = ""
            while (remaining > 0) { remaining--; result = ('A' + remaining % 26) + result; remaining /= 26 }
            return result
        }
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.xml("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>")
            zip.xml("_rels/.rels", "<Relationships xmlns=\"$PACKAGE\"><Relationship Id=\"rId1\" Type=\"$OFFICE/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            zip.xml("xl/workbook.xml", "<workbook xmlns=\"$SHEET\" xmlns:r=\"$OFFICE\"><sheets><sheet name=\"Extracted data\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>")
            zip.xml("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"$PACKAGE\"><Relationship Id=\"rId1\" Type=\"$OFFICE/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>")
            val data = rows.mapIndexed { rowIndex, cells ->
                "<row r=\"${rowIndex + 1}\">" + cells.mapIndexed { cellIndex, value ->
                    val reference = column(cellIndex) + (rowIndex + 1)
                    if (Regex("-?(0|[1-9][0-9]{0,13})([.][0-9]+)?").matches(value) && value.toDoubleOrNull()?.isFinite() == true) "<c r=\"$reference\"><v>${escape(value)}</v></c>"
                    else "<c r=\"$reference\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${escape(value)}</t></is></c>"
                }.joinToString("") + "</row>"
            }.joinToString("")
            zip.xml("xl/worksheets/sheet1.xml", "<worksheet xmlns=\"$SHEET\"><sheetData>$data</sheetData></worksheet>")
        }
    }

    fun pptx(context: Context, file: File, pdfUri: Uri, onProgress: (Float) -> Unit = {}) {
        val count = PdfEngine.read(context, pdfUri) { it.numberOfPages }
        require(count > 0)
        ZipOutputStream(file.outputStream()).use { zip ->
            val masterTypes = """<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/><Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/><Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>"""
            val overrides = (1..count).joinToString("") { "<Override PartName=\"/ppt/slides/slide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>" }
            zip.xml("[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/><Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>$masterTypes$overrides</Types>")
            zip.xml("_rels/.rels", "<Relationships xmlns=\"$PACKAGE\"><Relationship Id=\"rId1\" Type=\"$OFFICE/officeDocument\" Target=\"ppt/presentation.xml\"/></Relationships>")
            val slides = (1..count).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rId$it\"/>" }
            zip.xml("ppt/presentation.xml", "<p:presentation xmlns:p=\"$PRESENTATION\" xmlns:a=\"$DRAWING\" xmlns:r=\"$OFFICE\"><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rIdMaster\"/></p:sldMasterIdLst><p:sldIdLst>$slides</p:sldIdLst><p:sldSz cx=\"12192000\" cy=\"6858000\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>")
            zip.xml("ppt/_rels/presentation.xml.rels", "<Relationships xmlns=\"$PACKAGE\"><Relationship Id=\"rIdMaster\" Type=\"$OFFICE/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>" +
                (1..count).joinToString("") { "<Relationship Id=\"rId$it\" Type=\"$OFFICE/slide\" Target=\"slides/slide$it.xml\"/>" } + "</Relationships>")
            val group = """<p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr></p:spTree>"""
            zip.xml("ppt/slideMasters/slideMaster1.xml", """<p:sldMaster xmlns:p="$PRESENTATION" xmlns:a="$DRAWING" xmlns:r="$OFFICE"><p:cSld>$group</p:cSld><p:clrMap accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" bg1="lt1" bg2="lt2" folHlink="folHlink" hlink="hlink" tx1="dk1" tx2="dk2"/><p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rIdLayout"/></p:sldLayoutIdLst><p:txStyles><p:titleStyle/><p:bodyStyle/><p:otherStyle/></p:txStyles></p:sldMaster>""")
            zip.xml("ppt/slideMasters/_rels/slideMaster1.xml.rels", """<Relationships xmlns="$PACKAGE"><Relationship Id="rIdLayout" Type="$OFFICE/slideLayout" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rIdTheme" Type="$OFFICE/theme" Target="../theme/theme1.xml"/></Relationships>""")
            zip.xml("ppt/slideLayouts/slideLayout1.xml", """<p:sldLayout xmlns:p="$PRESENTATION" xmlns:a="$DRAWING" type="blank" preserve="1"><p:cSld name="Blank">$group</p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>""")
            zip.xml("ppt/slideLayouts/_rels/slideLayout1.xml.rels", """<Relationships xmlns="$PACKAGE"><Relationship Id="rIdMaster" Type="$OFFICE/slideMaster" Target="../slideMasters/slideMaster1.xml"/></Relationships>""")
            val palette = listOf("dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "1B222D", "lt2" to "EDF0F4", "accent1" to "45D1ED", "accent2" to "8290A3", "accent3" to "5D6775", "accent4" to "C2C9D2", "accent5" to "658CAD", "accent6" to "8DA5BA", "hlink" to "0563C1", "folHlink" to "954F72")
                .joinToString("") { (name, color) -> """<a:$name><a:srgbClr val="$color"/></a:$name>""" }
            val fill = """<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>"""
            val lines = (1..3).joinToString("") { """<a:ln w="12700">$fill<a:prstDash val="solid"/><a:miter lim="800000"/></a:ln>""" }
            val effects = (1..3).joinToString("") { "<a:effectStyle><a:effectLst/></a:effectStyle>" }
            zip.xml("ppt/theme/theme1.xml", """<a:theme xmlns:a="$DRAWING" name="AroScan Titanium"><a:themeElements><a:clrScheme name="Titanium">$palette</a:clrScheme><a:fontScheme name="AroScan"><a:majorFont><a:latin typeface="Arial"/><a:ea typeface=""/><a:cs typeface="Arial"/></a:majorFont><a:minorFont><a:latin typeface="Arial"/><a:ea typeface=""/><a:cs typeface="Arial"/></a:minorFont></a:fontScheme><a:fmtScheme name="AroScan"><a:fillStyleLst>$fill$fill$fill</a:fillStyleLst><a:lnStyleLst>$lines</a:lnStyleLst><a:effectStyleLst>$effects</a:effectStyleLst><a:bgFillStyleLst>$fill$fill$fill</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>""")
            repeat(count) { index ->
                val number = index + 1
                val bitmap = PdfEngine.render(context, pdfUri, index, 1920)
                val scale = minOf(12192000f / bitmap.width, 6858000f / bitmap.height)
                val width = (bitmap.width * scale).toLong()
                val height = (bitmap.height * scale).toLong()
                try {
                    zip.putNextEntry(ZipEntry("ppt/media/page$number.jpg"))
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, zip))
                    zip.closeEntry()
                } finally { bitmap.recycle() }
                zip.xml("ppt/slides/_rels/slide$number.xml.rels", "<Relationships xmlns=\"$PACKAGE\"><Relationship Id=\"rId1\" Type=\"$OFFICE/image\" Target=\"../media/page$number.jpg\"/><Relationship Id=\"rIdLayout\" Type=\"$OFFICE/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/></Relationships>")
                zip.xml("ppt/slides/slide$number.xml", "<p:sld xmlns:p=\"$PRESENTATION\" xmlns:a=\"$DRAWING\" xmlns:r=\"$OFFICE\"><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr><p:pic><p:nvPicPr><p:cNvPr id=\"2\" name=\"PDF page $number\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed=\"rId1\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off x=\"${(12192000 - width) / 2}\" y=\"${(6858000 - height) / 2}\"/><a:ext cx=\"$width\" cy=\"$height\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>")
                onProgress(number.toFloat() / count)
            }
        }
    }

    fun excelToPdf(context: Context, uri: Uri, file: File, onProgress: (Float) -> Unit = {}) {
        val text = documentText(context, uri)
        require(text.isNotBlank()) { "No cell data was found in this spreadsheet." }
        textPdf(file, text.replace("\t", "     "), onProgress)
    }

    fun powerpointToPdf(context: Context, uri: Uri, file: File, onProgress: (Float) -> Unit = {}) {
        val temporary = File(context.cacheDir, UUID.randomUUID().toString() + ".pptx")
        try {
            context.contentResolver.openInputStream(uri)?.use { source -> temporary.outputStream().use { destination ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 100L * 1024 * 1024) { "The PowerPoint file is larger than 100 MB." }
                    destination.write(buffer, 0, count)
                }
            } } ?: error("The PowerPoint file could not be opened.")

            val slides = ZipFile(temporary).use { zip ->
                require(zip.size() <= 50000) { "This presentation contains too many parts." }
                val slideParts = zip.entries().asSequence().filter { Regex("ppt/slides/slide[0-9]+[.]xml").matches(it.name) }
                    .sortedBy { it.name.substringAfter("slide").substringBefore(".xml").toIntOrNull() ?: Int.MAX_VALUE }.toList()
                require(slideParts.isNotEmpty()) { "No slides were found. Choose a PowerPoint .pptx file." }
                require(slideParts.size <= 200) { "This presentation has too many slides to convert at once." }
                var totalImageBytes = 0L
                slideParts.mapIndexed { index, part ->
                    val text = StringBuilder()
                    parse(zip.getInputStream(part)) { event, parser ->
                        if (event == XmlPullParser.START_TAG && parser.name == "t") {
                            val value = parser.nextText().trim()
                            if (value.isNotBlank()) {
                                if (text.isNotEmpty()) text.append(' ')
                                text.append(value)
                            }
                        }
                    }
                    val slideNumber = part.name.substringAfter("slide").substringBefore(".xml")
                    val relsPath = "ppt/slides/_rels/slide$slideNumber.xml.rels"
                    val rels = zip.readBoundedText(relsPath, 2 * 1024 * 1024).orEmpty()
                    val targets = mutableMapOf<String, String>()
                    Regex("<Relationship\\b[^>]*\\bId=\"([^\"]+)\"[^>]*\\bTarget=\"([^\"]+)\"[^>]*/?>").findAll(rels).forEach { match ->
                        val target = match.groupValues[2]
                        if (!target.startsWith("http", true)) {
                            val normalized = java.net.URI("ppt/slides/").resolve(target).normalize().path.removePrefix("/")
                            targets[match.groupValues[1]] = normalized
                        }
                    }
                    val imageIds = mutableListOf<String>()
                    val xml = zip.readBoundedText(part.name).orEmpty()
                    Regex("<a:blip\\b[^>]*\\br:embed=\"([^\"]+)\"").findAll(xml).forEach { imageIds += it.groupValues[1] }
                    val images = imageIds.distinct().take(12).mapNotNull { id ->
                        if (totalImageBytes >= 48L * 1024 * 1024) return@mapNotNull null
                        val target = targets[id] ?: return@mapNotNull null
                        val entry = zip.getEntry(target) ?: return@mapNotNull null
                        if (entry.size > 16L * 1024 * 1024) return@mapNotNull null
                        val bytes = zip.getInputStream(entry).use { input ->
                            val buffer = ByteArrayOutputStream()
                            val chunk = ByteArray(16 * 1024)
                            var count = input.read(chunk)
                            while (count >= 0) {
                                require(buffer.size() + count <= 16 * 1024 * 1024) { "A slide image is too large." }
                                buffer.write(chunk, 0, count)
                                count = input.read(chunk)
                            }
                            buffer.toByteArray()
                        }
                        decodeImage(bytes, "Slide ${index + 1}")?.also { totalImageBytes += it.bytes.size }
                    }
                    PresentationPage(text.toString(), images)
                }
            }
            require(slides.any { it.text.isNotBlank() || it.images.isNotEmpty() }) { "No readable slide text or images were found." }
            val pdf = PdfDocument()
            val pageWidth = 842
            val pageHeight = 595
            val bodyPaint = TextPaint(PaintFlags).apply { color = Color.BLACK; textSize = 20f }
            val titlePaint = TextPaint(PaintFlags).apply { color = Color.rgb(30, 40, 54); textSize = 13f }
            try {
                slides.forEachIndexed { slideIndex, slide ->
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, slideIndex + 1).create())
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawText("Slide ${slideIndex + 1}", 30f, 26f, titlePaint)
                    val textLayout = StaticLayout.Builder.obtain(slide.text, 0, slide.text.length, bodyPaint, pageWidth - 60)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                    val textHeight = if (slide.text.isBlank()) 0 else minOf(textLayout.height, 300)
                    if (textHeight > 0) {
                        page.canvas.save()
                        page.canvas.clipRect(30f, 42f, (pageWidth - 30).toFloat(), (42 + textHeight).toFloat())
                        page.canvas.translate(30f, 42f)
                        textLayout.draw(page.canvas)
                        page.canvas.restore()
                    }
                    if (slide.images.isNotEmpty()) {
                        val top = if (textHeight > 0) (textHeight + 58).coerceAtMost(345).toFloat() else 42f
                        val availableHeight = pageHeight - top - 20f
                        val columns = if (slide.images.size == 1) 1 else 2
                        val cellWidth = (pageWidth - 60f - (columns - 1) * 12f) / columns
                        val rows = (slide.images.size + columns - 1) / columns
                        val cellHeight = (availableHeight - (rows - 1) * 12f) / rows
                        slide.images.forEachIndexed { imageIndex, image ->
                            val bitmap = BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size) ?: return@forEachIndexed
                            try {
                                val column = imageIndex % columns
                                val row = imageIndex / columns
                                val left = 30f + column * (cellWidth + 12f)
                                val imageTop = top + row * (cellHeight + 12f)
                                val scale = minOf(cellWidth / bitmap.width, cellHeight / bitmap.height, 1f)
                                val width = bitmap.width * scale
                                val height = bitmap.height * scale
                                val rect = android.graphics.RectF(left + (cellWidth - width) / 2f, imageTop + (cellHeight - height) / 2f, left + (cellWidth + width) / 2f, imageTop + (cellHeight + height) / 2f)
                                page.canvas.drawBitmap(bitmap, null, rect, null)
                            } finally { bitmap.recycle() }
                        }
                    }
                    pdf.finishPage(page)
                    onProgress((slideIndex + 1f) / slides.size * 0.95f)
                }
                file.outputStream().use { pdf.writeTo(it) }
                onProgress(1f)
            } finally { pdf.close() }
        } finally { temporary.delete() }
    }

    fun documentText(context: Context, uri: Uri): String {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0).orEmpty() else ""
        }.orEmpty()
        val isLegacyWord = name.endsWith(".doc", ignoreCase = true) || context.contentResolver.getType(uri) == "application/msword"
        val temporary = File(context.cacheDir, UUID.randomUUID().toString() + if (isLegacyWord) ".doc" else ".zip")
        try {
            context.contentResolver.openInputStream(uri)?.use { source -> temporary.outputStream().use { destination ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val size = source.read(buffer)
                    if (size < 0) break
                    total += size
                    require(total <= 100L * 1024 * 1024) { "The Word document is larger than 100 MB." }
                    destination.write(buffer, 0, size)
                }
            } }
                ?: error("The document could not be opened.")
            if (isLegacyWord) {
                return WordExtractor(temporary.inputStream()).use { it.text.trim() }
            }
            ZipFile(temporary).use { zip ->
                require(zip.size() <= 50000) { "This Office file contains too many entries." }
                val shared = zip.getEntry("xl/sharedStrings.xml")?.let { entry ->
                    val strings = mutableListOf<String>()
                    var value = StringBuilder()
                    parse(zip.getInputStream(entry)) { event, parser ->
                        if (event == XmlPullParser.START_TAG && parser.name == "si") value = StringBuilder()
                        if (event == XmlPullParser.TEXT) value.append(parser.text)
                        if (event == XmlPullParser.END_TAG && parser.name == "si") strings.add(value.toString())
                    }
                    strings
                }.orEmpty()
                val parts = zip.entries().asSequence().filter { it.name == "word/document.xml" ||
                    Regex("ppt/slides/slide[0-9]+[.]xml").matches(it.name) || Regex("xl/worksheets/sheet[0-9]+[.]xml").matches(it.name) }
                    .sortedBy { it.name.filter { character -> character.isDigit() }.toIntOrNull() ?: 0 }.toList()
                require(parts.isNotEmpty()) { "Select a DOC or DOCX Word document." }
                return parts.joinToString("\n\n") { entry ->
                    val text = StringBuilder()
                    var sharedCell = false
                    var inText = false
                    parse(zip.getInputStream(entry)) { event, parser ->
                        if (event == XmlPullParser.START_TAG) {
                            if (parser.name == "c") sharedCell = parser.getAttributeValue(null, "t") == "s"
                            inText = parser.name in listOf("t", "v")
                        }
                        if (event == XmlPullParser.TEXT && inText) text.append(if (sharedCell) shared.getOrNull(parser.text.toIntOrNull() ?: -1) ?: "" else parser.text)
                        if (event == XmlPullParser.END_TAG) {
                            if (parser.name in listOf("p", "row", "tr")) text.append('\n')
                            if (parser.name in listOf("c", "tc")) text.append('\t')
                            inText = false
                        }
                    }
                    text.toString()
                }
            }
        } finally { temporary.delete() }
    }

    private fun parse(input: InputStream, handler: (Int, XmlPullParser) -> Unit) {
        input.use { stream ->
            val buffer = ByteArrayOutputStream()
            val bytes = ByteArray(8192)
            var count = stream.read(bytes)
            while (count >= 0) {
                require(buffer.size() + count <= 16 * 1024 * 1024) { "An Office XML part is too large." }
                buffer.write(bytes, 0, count)
                count = stream.read(bytes)
            }
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(buffer.toString("UTF-8").reader())
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                require(event != XmlPullParser.DOCDECL) { "Document type declarations are not supported." }
                val normalized = if (event in listOf(XmlPullParser.ENTITY_REF, XmlPullParser.CDSECT, XmlPullParser.IGNORABLE_WHITESPACE)) XmlPullParser.TEXT else event
                handler(normalized, parser)
                event = parser.nextToken()
            }
        }
    }

    fun textPdf(file: File, text: String, onProgress: (Float) -> Unit = {}) = textPdfWithImages(file, text, emptyList(), onProgress)

    fun textPdfFromWord(file: File, blocks: List<WordContentBlock>, onProgress: (Float) -> Unit = {}) {
        require(blocks.any { it.text.isNotBlank() || it.image != null }) { "This document has no readable text or supported images." }
        val pdf = PdfDocument()
        var pageNumber = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
        page.canvas.drawColor(Color.WHITE)
        var y = 48f
        fun nextPage() {
            pdf.finishPage(page)
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
            page.canvas.drawColor(Color.WHITE)
            y = 48f
        }
        try {
            blocks.forEachIndexed { index, block ->
                if (block.text.isNotBlank()) {
                    val paragraph = block.text.trim()
                    val paint = TextPaint(PaintFlags).apply { color = Color.BLACK; textSize = 12f }
                    val layout = StaticLayout.Builder.obtain(paragraph, 0, paragraph.length, paint, 499)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                    var line = 0
                    while (line < layout.lineCount) {
                        val firstLineHeight = (layout.getLineBottom(line) - layout.getLineTop(line)).coerceAtLeast(1)
                        if (y + firstLineHeight > 794f) nextPage()
                        val top = layout.getLineTop(line)
                        val available = (794f - y).toInt().coerceAtLeast(1)
                        val limit = top + available
                        var end = layout.getLineForVertical(limit).coerceAtMost(layout.lineCount - 1)
                        if (layout.getLineTop(end) >= limit && end > line) end--
                        end = end.coerceAtLeast(line)
                        val bottom = layout.getLineBottom(end)
                        val height = (bottom - top).coerceAtLeast(1)
                        page.canvas.save()
                        page.canvas.clipRect(48f, y, 547f, y + height)
                        page.canvas.translate(48f, y - top)
                        layout.draw(page.canvas)
                        page.canvas.restore()
                        y += height + 8f
                        line = end + 1
                        if (line < layout.lineCount) nextPage()
                    }
                }
                block.image?.let { image ->
                    val bitmap = BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size) ?: return@let
                    try {
                        val scale = minOf(499f / bitmap.width, 560f / bitmap.height, 1f)
                        val width = bitmap.width * scale
                        val height = bitmap.height * scale
                        if (y + height + 34f > 794f) nextPage()
                        val rect = android.graphics.RectF((595f - width) / 2f, y, (595f + width) / 2f, y + height)
                        page.canvas.drawBitmap(bitmap, null, rect, null)
                        y += height + 10f
                        val captionPaint = TextPaint(PaintFlags).apply { color = Color.DKGRAY; textSize = 12f }
                        page.canvas.drawText(image.caption.ifBlank { "Embedded image" }, 48f, y, captionPaint)
                        y += 20f
                    } finally { bitmap.recycle() }
                }
                onProgress((index + 1f) / blocks.size.coerceAtLeast(1))
            }
            pdf.finishPage(page)
            file.outputStream().use { pdf.writeTo(it) }
            onProgress(1f)
        } finally { pdf.close() }
    }

    fun textPdfWithImages(file: File, text: String, images: List<EmbeddedDocumentImage>, onProgress: (Float) -> Unit = {}) {
        require(text.isNotBlank() || images.isNotEmpty()) { "This document has no extractable text or images." }
        val paint = TextPaint(PaintFlags).apply { color = Color.BLACK; textSize = 12f }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 499).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val pageHeight = 746
        val pdf = PdfDocument()
        try {
            var line = 0
            var pageNumber = 1
            while (text.isNotBlank() && line < layout.lineCount) {
                val offset = layout.getLineTop(line)
                var endLine = layout.getLineForVertical(offset + pageHeight)
                if (layout.getLineBottom(endLine) > offset + pageHeight) endLine--
                endLine = endLine.coerceAtLeast(line)
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber++).create())
                page.canvas.drawColor(Color.WHITE)
                page.canvas.save()
                page.canvas.clipRect(48, 48, 547, 794)
                page.canvas.translate(48f, 48f - offset)
                layout.draw(page.canvas)
                page.canvas.restore()
                pdf.finishPage(page)
                line = endLine + 1
                onProgress((line.toFloat() / layout.lineCount).coerceIn(0f, 0.68f))
            }
            if (images.isNotEmpty()) {
                val headingPage = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber++).create())
                headingPage.canvas.drawColor(Color.WHITE)
                val headingPaint = TextPaint(PaintFlags).apply { color = Color.rgb(30, 40, 54); textSize = 20f; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
                headingPage.canvas.drawText("Images from the original document", 48f, 78f, headingPaint)
                pdf.finishPage(headingPage)
            }
            images.forEachIndexed { index, image ->
                val bitmap = BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size) ?: return@forEachIndexed
                try {
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber++).create())
                    page.canvas.drawColor(Color.WHITE)
                    val maxWidth = 499f
                    val maxHeight = 746f
                    val scale = minOf(maxWidth / bitmap.width, maxHeight / bitmap.height, 1f)
                    val width = bitmap.width * scale
                    val height = bitmap.height * scale
                    page.canvas.drawBitmap(bitmap, null, android.graphics.RectF((595f - width) / 2f, (842f - height) / 2f, (595f + width) / 2f, (842f + height) / 2f), null)
                    val captionPaint = TextPaint(PaintFlags).apply { color = Color.DKGRAY; textSize = 14f }
                    page.canvas.drawText(image.caption.ifBlank { "Image ${index + 1}" }, 48f, 814f, captionPaint)
                    pdf.finishPage(page)
                } finally { bitmap.recycle() }
                onProgress(0.68f + 0.28f * (index + 1f) / images.size.coerceAtLeast(1))
            }
            file.outputStream().use { pdf.writeTo(it) }
            onProgress(1f)
        } finally { pdf.close() }
    }

    private const val PaintFlags = android.graphics.Paint.ANTI_ALIAS_FLAG
}
