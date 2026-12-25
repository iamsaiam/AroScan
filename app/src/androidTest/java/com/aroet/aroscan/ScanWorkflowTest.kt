package com.aroet.aroscan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aroet.aroscan.core.model.ScanFilter
import com.aroet.aroscan.core.scanning.ScanImageProcessor
import com.aroet.aroscan.core.storage.DocumentStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ScanWorkflowTest {
    @Test
    fun cropUsesSelectedRegionAndRejectsCrossedCorners() {
        val source = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        Canvas(source).drawRect(100f, 0f, 200f, 100f, Paint().apply { color = Color.BLUE })
        val cropped = ScanImageProcessor.crop(source, listOf(0.5f to 0f, 1f to 0f, 1f to 1f, 0.5f to 1f))
        assertEquals(100, cropped.width)
        assertEquals(100, cropped.height)
        assertEquals(Color.BLUE, cropped.getPixel(50, 50))
        val invalid = runCatching {
            ScanImageProcessor.crop(source, listOf(0f to 0f, 1f to 1f, 1f to 0f, 0f to 1f))
        }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)
        cropped.recycle()
        source.recycle()
    }

    @Test
    fun rotationAndBlackWhiteFilterUseActualPixels() {
        val source = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.WHITE)
        Canvas(source).drawRect(0f, 0f, 60f, 80f, Paint().apply { color = Color.BLACK })
        val rotated = ScanImageProcessor.rotate(source)
        assertEquals(80, rotated.width)
        assertEquals(120, rotated.height)
        assertEquals(Color.BLACK, rotated.getPixel(40, 20))
        assertEquals(Color.WHITE, rotated.getPixel(40, 100))
        val filtered = ScanImageProcessor.filter(source, ScanFilter.BLACK_WHITE)
        assertEquals(Color.BLACK, filtered.getPixel(20, 40))
        assertEquals(Color.WHITE, filtered.getPixel(100, 40))
        filtered.recycle()
        rotated.recycle()
        source.recycle()
    }

    @Test
    fun pdfPersistsAcrossStoreInstancesAndCanBeShared() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = DocumentStore(context)
        val bitmap = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        Canvas(bitmap).drawRect(20f, 30f, 180f, 270f, Paint().apply { color = Color.BLUE })
        val saved = store.save(bitmap, "Receipt / বাংলা #1")
        try {
            val reopened = checkNotNull(DocumentStore(context).find(saved.id))
            assertEquals(saved.title, reopened.title)
            assertTrue(DocumentStore(context).list().any { it.id == saved.id })
            assertTrue(File(checkNotNull(reopened.thumbnailUri)).isFile)
            val descriptor = ParcelFileDescriptor.open(File(checkNotNull(reopened.pdfPath)), ParcelFileDescriptor.MODE_READ_ONLY)
            descriptor.use { PdfRenderer(it).use { renderer -> assertEquals(1, renderer.pageCount) } }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(checkNotNull(reopened.pdfPath)))
            assertEquals("content", uri.scheme)
            val header = ByteArray(5)
            context.contentResolver.openInputStream(uri)!!.use { assertEquals(5, it.read(header)) }
            assertEquals("%PDF-", String(header, Charsets.US_ASCII))
            store.setFavorite(saved.id, true)
            assertTrue(checkNotNull(DocumentStore(context).find(saved.id)).isFavorite)
            store.setFavorite(saved.id, false)
            assertFalse(checkNotNull(DocumentStore(context).find(saved.id)).isFavorite)
            assertNull(store.find("../outside"))
        } finally {
            store.delete(saved.id)
            bitmap.recycle()
        }
        assertNull(DocumentStore(context).find(saved.id))
    }
}
