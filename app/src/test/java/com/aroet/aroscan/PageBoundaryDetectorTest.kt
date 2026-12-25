package com.aroet.aroscan

import com.aroet.aroscan.core.scanning.PageBoundaryDetector
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class PageBoundaryDetectorTest {
    private fun inside(x: Double, y: Double, polygon: List<Pair<Double, Double>>) = polygon.indices.all { i ->
        val p = polygon[i]; val q = polygon[(i + 1) % polygon.size]
        (q.first - p.first) * (y - p.second) - (q.second - p.second) * (x - p.first) >= 0
    }

    private fun image(
        corners: List<Pair<Double, Double>>, width: Int = 240, height: Int = 320, stride: Int = width,
        paper: (Double, Double) -> Int = { _, _ -> 220 },
        background: (Double, Double) -> Int = { _, _ -> 30 }
    ) = ByteArray(stride * height) { index ->
        val x = (index % stride + .5) / width; val y = (index / stride + .5) / height
        (if (inside(x, y, corners)) paper(x, y) else background(x, y)).coerceIn(0, 255).toByte()
    }

    private fun assertPage(expected: List<Pair<Double, Double>>, actual: List<Pair<Float, Float>>?, tolerance: Double = .035) {
        assertNotNull("No page found", actual)
        expected.zip(actual!!).forEach { (p, q) ->
            assertTrue("Wrong page boundary: $actual; expected $expected", hypot(p.first - q.first, p.second - q.second) < tolerance)
        }
    }

    @Test fun ignoresBlankFramesAndInvalidBuffers() {
        assertNull(PageBoundaryDetector.detect(ByteArray(240 * 320) { 180.toByte() }, 240, 320))
        assertNull(PageBoundaryDetector.detect(ByteArray(10), 240, 320))
    }

    @Test fun pageWinsOverConnectedBackgroundClutter() {
        val w = 240; val h = 320
        val corners = listOf(.24 to .17, .81 to .13, .84 to .79, .27 to .80)
        val data = ByteArray(w * h) { index ->
            val x = index % w; val y = index / w
            val px = x.toDouble() / w; val py = y.toDouble() / h
            val inside = corners.indices.all { i ->
                val p = corners[i]; val q = corners[(i + 1) % 4]
                (q.first - p.first) * (py - p.second) - (q.second - p.second) * (px - p.first) >= 0
            }
            when {
                inside && y % 16 in 0..1 && x in 90..170 && y in 80..235 -> 65
                inside -> 220
                // A bright neighbouring surface touches the page on its left;
                // thin desk lines extend outside the document in every direction.
                x < 52 && y in 35..280 -> 150
                x % 23 == 0 || y % 29 == 0 -> 80
                else -> 25
            }.toByte()
        }
        val result = checkNotNull(PageBoundaryDetector.detect(data, w, h))
        corners.zip(result).forEach { (expected, actual) ->
            assertTrue("Wrong page boundary: $result", abs(expected.first - actual.first) < .045)
            assertTrue("Wrong page boundary: $result", abs(expected.second - actual.second) < .045)
        }
    }

    @Test fun keepsPerspectiveInsteadOfChoosingRectangularDeskEdges() {
        val page = listOf(.34 to .12, .69 to .17, .91 to .86, .08 to .79)
        val pixels = image(page, background = { x, y ->
            if (abs(x - .04) < .008 || abs(x - .96) < .008 || abs(y - .04) < .008 || abs(y - .96) < .008) 110 else 30
        })
        assertPage(page, PageBoundaryDetector.detect(pixels, 240, 320))
    }

    @Test fun detectsAnUnderexposedPageWithoutFixedWhiteThreshold() {
        val page = listOf(.19 to .16, .83 to .20, .76 to .86, .22 to .82)
        val pixels = image(page, paper = { x, y ->
            if ((y * 320).toInt() % 17 < 2 && x in .3.. .65 && y in .3.. .7) 45 else 112
        }, background = { _, _ -> 22 })
        assertPage(page, PageBoundaryDetector.detect(pixels, 240, 320))
    }

    @Test fun detectsRotatedPages() {
        val page = listOf(.42 to .06, .86 to .33, .58 to .94, .14 to .67)
        assertPage(page, PageBoundaryDetector.detect(image(page), 240, 320))
    }

    @Test fun detectsPagesThatAlmostFillThePhoto() {
        val page = listOf(.015 to .015, .985 to .015, .985 to .985, .015 to .985)
        assertPage(page, PageBoundaryDetector.detect(image(page), 240, 320))
    }

    @Test fun choosesTheCenteredPageInsteadOfTheAdjacentBookPage() {
        val page = listOf(.22 to .18, .64 to .16, .82 to .88, .08 to .90)
        val adjacent = listOf(.65 to .16, .94 to .10, .99 to .86, .83 to .88)
        val pixels = image(page, background = { x, y -> if (inside(x, y, adjacent)) 190 else 30 })
        assertPage(page, PageBoundaryDetector.detect(pixels, 240, 320))
    }

    @Test fun doesNotCutOffTheShadowedBottomOfThePage() {
        val page = listOf(.20 to .12, .83 to .16, .88 to .87, .12 to .84)
        val pixels = image(page, paper = { _, y -> (220 - ((y - .55) * 350).coerceIn(0.0, 110.0)).toInt() })
        assertPage(page, PageBoundaryDetector.detect(pixels, 240, 320))
    }

    @Test fun refinesStillPhotoCornersAndHonorsPaddedRowStride() {
        val page = listOf(.202 to .143, .804 to .207, .884 to .837, .112 to .756)
        val pixels = image(page, width = 540, height = 720, stride = 576)
        assertPage(page, PageBoundaryDetector.detect(pixels, 540, 720, 576, refineEdges = true), .008)
    }
}
