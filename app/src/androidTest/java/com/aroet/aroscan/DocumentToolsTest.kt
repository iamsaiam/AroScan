package com.aroet.aroscan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aroet.aroscan.core.ocr.LanguageTools
import com.aroet.aroscan.core.ocr.OfflineOcr
import com.aroet.aroscan.core.pdf.OfficePackages
import com.aroet.aroscan.core.pdf.PdfEngine
import com.aroet.aroscan.core.scanning.DocumentEdges
import com.aroet.aroscan.core.scanning.ScanDraftStore
import com.aroet.aroscan.core.storage.DocumentStore
import com.aroet.aroscan.feature.tools.ToolRunner
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class DocumentToolsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun vectorPdf(pages: Int): File {
        PdfEngine.initialize(context)
        return File(context.cacheDir, "test_" + UUID.randomUUID() + ".pdf").also { file ->
            PDDocument().use { pdf ->
                repeat(pages) { index ->
                    val page = PDPage(PDRectangle.A5)
                    pdf.addPage(page)
                    PDPageContentStream(pdf, page).use {
                        it.beginText(); it.setFont(PDType1Font.HELVETICA, 18f); it.newLineAtOffset(30f, 100f)
                        it.showText("Page " + (index + 1)); it.endText()
                    }
                }
                pdf.save(file)
            }
        }
    }

    @Test fun pdfOperationsPreservePagesAndSearchableText() {
        val source = vectorPdf(3)
        val results = mutableListOf<File>()
        try {
            val merged = PdfEngine.merge(context, listOf(Uri.fromFile(source), Uri.fromFile(source))).also { results.add(it) }
            assertEquals(6, PdfEngine.read(context, Uri.fromFile(merged)) { it.numberOfPages })
            assertTrue(PdfEngine.text(context, Uri.fromFile(merged)).contains("Page 3"))
            val organized = PdfEngine.organize(context, Uri.fromFile(source), listOf(2, 0), 90).also { results.add(it) }
            assertEquals(2, PdfEngine.read(context, Uri.fromFile(organized)) { it.numberOfPages })
            assertTrue(PdfEngine.text(context, Uri.fromFile(organized)).indexOf("Page 3") < PdfEngine.text(context, Uri.fromFile(organized)).indexOf("Page 1"))
            assertEquals(90, PdfEngine.read(context, Uri.fromFile(organized)) { it.getPage(0).rotation })
            val compressed = PdfEngine.compress(context, Uri.fromFile(source)).also { results.add(it) }
            assertTrue(PdfEngine.text(context, Uri.fromFile(compressed)).contains("Page 2"))
            val watermarked = PdfEngine.watermark(context, Uri.fromFile(source), "বাংলা watermark").also { results.add(it) }
            assertTrue(PdfEngine.text(context, Uri.fromFile(watermarked)).contains("Page 1"))
        } finally { source.delete(); results.forEach { it.delete() } }
    }

    @Test fun passwordActuallyEncryptsAndRequiresTheCorrectPassword() {
        val source = vectorPdf(2)
        val locked = PdfEngine.protect(context, Uri.fromFile(source), "test-secret")
        try {
            assertTrue(runCatching { PdfEngine.read(context, Uri.fromFile(locked)) { it.numberOfPages } }.isFailure)
            assertTrue(runCatching { PdfEngine.read(context, Uri.fromFile(locked), "wrong") { it.numberOfPages } }.isFailure)
            assertEquals(2, PdfEngine.read(context, Uri.fromFile(locked), "test-secret") { it.numberOfPages })
            val unlocked = PdfEngine.unlock(context, Uri.fromFile(locked), "test-secret")
            try { assertFalse(PdfEngine.read(context, Uri.fromFile(unlocked)) { it.isEncrypted }); assertTrue(PdfEngine.text(context, Uri.fromFile(unlocked)).contains("Page 2")) }
            finally { unlocked.delete() }
        } finally { source.delete(); locked.delete() }
    }

    @Test fun officeExportsAreRealPackagesAndKeepAllSlides() {
        val word = File(context.cacheDir, UUID.randomUUID().toString() + ".docx")
        val excel = File(context.cacheDir, UUID.randomUUID().toString() + ".xlsx")
        val slides = File(context.cacheDir, UUID.randomUUID().toString() + ".pptx")
        val source = vectorPdf(16)
        try {
            OfficePackages.docx(word, "বাংলা & English\nSecond line")
            assertTrue(OfficePackages.documentText(context, Uri.fromFile(word)).contains("বাংলা & English"))
            OfficePackages.xlsx(excel, listOf(listOf("001234", "42", "বাংলা")))
            ZipFile(excel).use { zip ->
                val xml = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().use { it.readText() }
                assertTrue(xml.contains("001234")); assertTrue(xml.contains("inlineStr"))
            }
            OfficePackages.pptx(context, slides, Uri.fromFile(source))
            ZipFile(slides).use { zip ->
                assertNotNull(zip.getEntry("ppt/slides/slide16.xml"))
                assertNotNull(zip.getEntry("ppt/media/page16.jpg"))
                assertNotNull(zip.getEntry("ppt/slideMasters/slideMaster1.xml"))
                assertNotNull(zip.getEntry("ppt/theme/theme1.xml"))
            }
        } finally { listOf(word, excel, slides, source).forEach { it.delete() } }
    }

    @Test fun draftSurvivesReopenAndKeepsPageHistoryAndText() {
        val store = ScanDraftStore(context)
        val bitmap = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val draft = store.create("BATCH")
        try {
            val appended = store.appendBitmap(draft.id, bitmap)
            val updated = store.replace(appended, 0, bitmap)
            store.writeText(draft.id, "Recovered OCR")
            assertEquals(1, checkNotNull(ScanDraftStore(context).read(draft.id)).pages.single().history.size)
            assertEquals("Recovered OCR", ScanDraftStore(context).readText(draft.id))
            assertNotEquals(updated.pages.single().current, updated.pages.single().original)
        } finally { store.delete(draft.id); bitmap.recycle() }
    }

    @Test fun importedPdfDoesNotStopAtTenPagesAndMetadataPersists() {
        val source = vectorPdf(12)
        val store = DocumentStore(context)
        val saved = store.importPdf(Uri.fromFile(source), "Regression test")
        var copied: String? = null
        try {
            assertEquals(12, saved.pageCount)
            store.update(saved.id, title = "Renamed", folder = "Receipts", tags = listOf("tax"), text = "Invoice 2026")
            val reopened = checkNotNull(DocumentStore(context).find(saved.id))
            assertEquals("Receipts", reopened.folder); assertEquals(listOf("tax"), reopened.tags)
            assertEquals("Invoice 2026", reopened.searchableText)
            copied = store.copy(saved.id).id
            store.delete(saved.id)
            assertNotNull(store.find(checkNotNull(copied)))
        } finally { store.find(saved.id)?.let { store.delete(it.id) }; copied?.let { store.delete(it) }; source.delete() }
    }

    @Test fun restoreRejectsZipPathTraversal() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { it.putNextEntry(ZipEntry("../outside.txt")); it.write("unsafe".toByteArray()); it.closeEntry() }
        assertTrue(runCatching { DocumentStore(context).restore(ByteArrayInputStream(output.toByteArray())) }.isFailure)
    }

    @Test fun trashRestoreAndObjectCountUseRealContent() {
        val source = vectorPdf(2)
        val store = DocumentStore(context)
        val saved = store.importPdf(Uri.fromFile(source), "Trash test")
        try {
            store.moveToTrash(saved.id)
            assertNull(store.find(saved.id))
            assertTrue(store.trashed().any { it.id == saved.id })
            store.restoreTrashed(saved.id)
            assertEquals(2, checkNotNull(store.find(saved.id)).pageCount)
        } finally { store.find(saved.id)?.let { store.delete(it.id) }; store.deleteTrashed(saved.id); source.delete() }
        val bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { color = Color.BLACK }
        canvas.drawCircle(100f, 100f, 35f, paint); canvas.drawCircle(290f, 290f, 40f, paint)
        try { assertEquals(2, com.aroet.aroscan.core.scanning.ObjectCounter.detect(bitmap).size) }
        finally { bitmap.recycle() }
    }

    @Test fun blankCameraFrameDoesNotPretendToDetectDocument() {
        val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(30, 30, 30)) }
        try {
            assertNull(DocumentEdges.detect(bitmap))
            Canvas(bitmap).drawRect(60f, 60f, 340f, 540f, Paint().apply { color = Color.WHITE })
            val edges = DocumentEdges.detect(bitmap)
            assertNotNull(edges)
            assertTrue(checkNotNull(edges).first().first < 0.25f)
        } finally { bitmap.recycle() }
    }

    @Test fun qrRoundTripReadsTheActualPayload() = runBlocking {
        val payload = "https://example.com/aroscanner?test=42"
        val bitmap = LanguageTools.qr(payload)
        try { assertTrue(LanguageTools.codes(bitmap).contains(payload)) } finally { bitmap.recycle() }
    }

    @Test fun includedBengaliModelProducesBengaliText() = runBlocking {
        val bitmap = Bitmap.createBitmap(1800, 500, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 100f }
        Canvas(bitmap).drawText("বাংলা ভাষা আমার ভালো লাগে", 50f, 210f, paint)
        try { assertTrue(Regex("[\u0980-\u09FF]").containsMatchIn(OfflineOcr.extract(context, bitmap, "ben+eng"))) }
        finally { bitmap.recycle() }
    }

    @Test fun rangeSelectionSupportsReorderingAndRejectsMissingPages() {
        assertEquals(listOf(2, 0, 3, 4), ToolRunner.pageIndices("3,1,4-5", 5))
        assertTrue(runCatching { ToolRunner.pageIndices("1,7", 5) }.isFailure)
    }
}
