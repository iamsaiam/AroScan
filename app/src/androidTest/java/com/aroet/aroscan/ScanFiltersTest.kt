package com.aroet.aroscan

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.aroet.aroscan.core.model.ScanFilter
import com.aroet.aroscan.core.scanning.DocumentFilters
import com.aroet.aroscan.core.scanning.ScanDraftStore
import com.aroet.aroscan.core.scanning.ScanImageProcessor
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ScanFiltersTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun page(): Bitmap {
        val pixels = IntArray(400 * 500) { index ->
            val x = index % 400; val y = index / 400
            val level = 105 + x * 130 / 400
            val ink = y % 32 in 8..10 && x in 45..350
            val value = if (ink) level / 5 else level
            Color.rgb(value, value, value)
        }
        return Bitmap.createBitmap(pixels, 400, 500, Bitmap.Config.ARGB_8888)
    }
    @Test fun shadowCorrectionWhitensPaperAndKeepsThinPrint() {
        val source = page()
        val result = DocumentFilters.render(source, ScanFilter.NO_SHADOW)
        try {
            val left = Color.red(result.getPixel(60, 52))
            val right = Color.red(result.getPixel(340, 52))
            assertTrue("Paper should be light: $left", left > 205)
            assertTrue("Illumination should be even", abs(left-right) < 35)
            assertTrue("Thin print must remain dark", Color.red(result.getPixel(60, 41)) < 90)
            assertEquals(400, result.width); assertEquals(500, result.height)
        } finally { source.recycle(); result.recycle() }
    }
    @Test fun filtersAreDistinctAndBlackWhiteRemovesGrayPaper() {
        val source = page()
        try {
            val hashes = ScanFilter.entries.map { filter ->
                val output = DocumentFilters.render(source, filter)
                try {
                    val pixels = IntArray(output.width * output.height)
                    output.getPixels(pixels, 0, output.width, 0, 0, output.width, output.height)
                    if (filter == ScanFilter.BLACK_WHITE) {
                        assertTrue(pixels.all { it == Color.BLACK || it == Color.WHITE })
                        assertEquals(Color.BLACK, output.getPixel(100, 41))
                        assertEquals(Color.WHITE, output.getPixel(100, 52))
                    }
                    pixels.contentHashCode()
                } finally { output.recycle() }
            }
            // A grayscale input intentionally gives the same Original/Grayscale.
            assertTrue("Filters should not share one contrast operation", hashes.toSet().size >= 6)
        } finally { source.recycle() }
    }
    @Test fun filterSwitchingAndReopeningKeepTheCroppedSource() {
        val store = ScanDraftStore(context)
        val original = page()
        var draft = store.create("SINGLE")
        try {
            draft = store.appendBitmap(draft.id, original)
            val source = draft.pages[0].current
            draft = store.applyFilter(draft, 0, ScanFilter.BLACK_WHITE)
            draft = store.applyFilter(checkNotNull(store.read(draft.id)), 0, ScanFilter.LIGHTEN)
            assertEquals(source, draft.pages[0].filterSource)
            val sourceImage = ScanImageProcessor.load(context, Uri.parse(source))
            val expected = DocumentFilters.render(sourceImage, ScanFilter.LIGHTEN)
            val actual = ScanImageProcessor.load(context, Uri.parse(draft.pages[0].current))
            try {
                assertTrue(abs(Color.red(expected.getPixel(200,52))-Color.red(actual.getPixel(200,52))) < 5)
            } finally { sourceImage.recycle(); expected.recycle(); actual.recycle() }
            draft = store.applyFilter(draft, 0, ScanFilter.ORIGINAL)
            assertEquals(source, draft.pages[0].current)
            assertEquals(0, checkNotNull(store.read(draft.id)).pages[0].filterId)
        } finally { store.delete(draft.id); original.recycle() }
    }
}
