package com.aroet.aroscan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aroet.aroscan.core.scanning.BookProcessor
import com.aroet.aroscan.core.scanning.DocumentEdges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookScanTest {

    @Test
    fun splitTwoPagesProducesLeftAndRightPagesWithCorrectReadingOrder() {
        val width = 400
        val height = 300
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)

        // Draw left page as white with red text area
        canvas.drawRect(0f, 0f, 200f, 300f, Paint().apply { color = Color.WHITE })
        canvas.drawRect(50f, 50f, 150f, 250f, Paint().apply { color = Color.RED })

        // Draw right page as white with blue text area
        canvas.drawRect(200f, 0f, 400f, 300f, Paint().apply { color = Color.WHITE })
        canvas.drawRect(250f, 50f, 350f, 250f, Paint().apply { color = Color.BLUE })

        // Draw dark spine seam at x = 200
        canvas.drawRect(197f, 0f, 203f, 300f, Paint().apply { color = Color.rgb(30, 30, 30) })

        // Standard Western/Bangla reading order (L to R: Page 1 = Left, Page 2 = Right)
        val (firstPage, secondPage) = BookProcessor.splitTwoPages(source, leftToRight = true)
        assertTrue(firstPage.width in 190..210)
        assertTrue(secondPage.width in 190..210)
        assertEquals(height, firstPage.height)
        assertEquals(height, secondPage.height)

        // Verify Page 1 has RED and Page 2 has BLUE
        assertEquals(Color.RED, firstPage.getPixel(100, 150))
        assertEquals(Color.BLUE, secondPage.getPixel(100, 150))

        // Manga/Arabic reading order (R to L: Page 1 = Right, Page 2 = Left)
        val (mangaFirst, mangaSecond) = BookProcessor.splitTwoPages(source, leftToRight = false)
        assertEquals(Color.BLUE, mangaFirst.getPixel(100, 150))
        assertEquals(Color.RED, mangaSecond.getPixel(100, 150))

        firstPage.recycle()
        secondPage.recycle()
        mangaFirst.recycle()
        mangaSecond.recycle()
        source.recycle()
    }

    @Test
    fun dewarpAndFlattenIlluminatesSpineShadowGutter() {
        val width = 200
        val height = 300
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)

        // Fill with white paper
        canvas.drawRect(0f, 0f, 200f, 300f, Paint().apply { color = Color.WHITE })
        // Draw dark spine shadow gradient along right edge (isRightPage = false)
        canvas.drawRect(175f, 0f, 200f, 300f, Paint().apply { color = Color.rgb(100, 100, 100) })

        val flattened = BookProcessor.dewarpAndFlatten(source, isRightPage = false)
        val shadowPixelBefore = source.getPixel(190, 150)
        val shadowPixelAfter = flattened.getPixel(190, 150)

        // Spine gutter brightness must be significantly boosted
        assertTrue(Color.red(shadowPixelAfter) > Color.red(shadowPixelBefore))
        assertTrue(Color.green(shadowPixelAfter) > Color.green(shadowPixelBefore))

        flattened.recycle()
        source.recycle()
    }

    @Test
    fun fingerRemovalDetectsAndInpaintsFingersOnMargin() {
        val width = 300
        val height = 400
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)

        // White paper background
        canvas.drawRect(0f, 0f, 300f, 400f, Paint().apply { color = Color.WHITE })

        // Draw a skin-colored thumb on the outer left margin
        // Typical skin tone: R=210, G=150, B=120
        val skinPaint = Paint().apply { color = Color.rgb(210, 150, 120) }
        canvas.drawRoundRect(0f, 150f, 30f, 250f, 8f, 8f, skinPaint)

        val cleaned = BookProcessor.removeFingers(source)
        val cleanedPixel = cleaned.getPixel(15, 200)

        // The skin color must be removed and replaced by white/paper color
        val r = Color.red(cleanedPixel)
        val g = Color.green(cleanedPixel)
        val b = Color.blue(cleanedPixel)
        assertTrue("Expected paper background but got R=$r, G=$g, B=$b", r > 240 && g > 240 && b > 240)

        cleaned.recycle()
        source.recycle()
    }

    @Test
    fun enhanceColorsWhitensPaperWhilePreservingVibrantContent() {
        val width = 200
        val height = 200
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)

        // Cream/yellowish aged paper
        canvas.drawRect(0f, 0f, 200f, 200f, Paint().apply { color = Color.rgb(235, 230, 215) })
        // Fluorescent yellow highlighter text
        canvas.drawRect(50f, 50f, 150f, 80f, Paint().apply { color = Color.rgb(255, 255, 0) })

        val enhanced = BookProcessor.enhanceColors(source)
        val paperEnhanced = enhanced.getPixel(20, 20)
        val highlighterEnhanced = enhanced.getPixel(100, 65)

        // Paper is brighter
        assertTrue(Color.red(paperEnhanced) >= 235)
        // Highlighter is still bright yellow
        assertTrue(Color.red(highlighterEnhanced) > 230 && Color.green(highlighterEnhanced) > 230)

        enhanced.recycle()
        source.recycle()
    }

    @Test
    fun bookDetectionEvaluatesAlignmentAndDistance() {
        val width = 360
        val height = 480
        val rowStride = width
        val bytes = ByteArray(width * height) { 200.toByte() } // bright surface

        // Draw a centered book (darker rectangle)
        for (y in 80 until 400) {
            for (x in 40 until 320) {
                bytes[y * rowStride + x] = 50.toByte()
            }
        }

        val detection = DocumentEdges.detectBookLuminance(bytes, width, height, rowStride, isTwoPages = true)
        assertNotNull(detection.statusText)
        assertTrue(detection.spineX in 0.40f..0.60f)
    }
}
