package com.aroet.aroscan.core.scanning

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class BookDetection(
    val leftCorners: List<Pair<Float, Float>>? = null,
    val rightCorners: List<Pair<Float, Float>>? = null,
    val singleCorners: List<Pair<Float, Float>>? = null,
    val spineX: Float = 0.5f,
    val statusText: String = "Looking for something to scan...",
    val isAligned: Boolean = false,
    val isReadyToCapture: Boolean = false
)

object DocumentEdges {
    fun detect(bitmap: Bitmap): List<Pair<Float, Float>>? {
        // Keep enough captured-image detail to refine the four page edges after
        // the coarse proposal. Camera preview uses its separate, cheaper path.
        // Refine on a larger still-image sample than the live camera path. The
        // extra edge detail reduces inward corner drift on fine paper borders.
        val scale = minOf(1f, 1080f / max(bitmap.width, bitmap.height))
        val reduced = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        try {
            val pixels = IntArray(reduced.width * reduced.height)
            reduced.getPixels(pixels, 0, reduced.width, 0, 0, reduced.width, reduced.height)
            val luminance = ByteArray(pixels.size) { index ->
                val color = pixels[index]
                (((color shr 16 and 255) * 77 + (color shr 8 and 255) * 150 + (color and 255) * 29) shr 8).toByte()
            }
            return PageBoundaryDetector.detect(luminance, reduced.width, reduced.height, reduced.width, refineEdges = true)
        } finally { if (reduced !== bitmap) reduced.recycle() }
    }

    /** Leaves a narrow safety margin so slightly conservative edge fits cannot clip paper. */
    fun safeCropCorners(corners: List<Pair<Float, Float>>, horizontalExpansion: Float = 1.012f,
        verticalExpansion: Float = 1.012f): List<Pair<Float, Float>> {
        if (corners.size != 4) return corners
        val centerX = corners.sumOf { it.first.toDouble() }.toFloat() / 4f
        val centerY = corners.sumOf { it.second.toDouble() }.toFloat() / 4f
        return corners.map { (x, y) ->
            val expandedY = centerY + (y - centerY) * verticalExpansion
            val lowerEdgeMargin = if (y > centerY) .006f else 0f
            ((centerX + (x - centerX) * horizontalExpansion).coerceIn(0f, 1f)) to
                ((expandedY + lowerEdgeMargin).coerceIn(0f, 1f))
        }
    }

    fun detectLuminance(bytes: ByteArray, width: Int, height: Int, rowStride: Int): List<Pair<Float, Float>>? {
        if (width < 32 || height < 32 || rowStride < width || bytes.size < (height - 1) * rowStride + width) return null
        val step = max(1, max(width, height) / 360)
        val columns = width / step
        val rows = height / step
        val gray = IntArray(columns * rows) { index -> bytes[(index / columns * step) * rowStride + index % columns * step].toInt() and 255 }
        val edges = BooleanArray(gray.size)
        var gradientSum = 0L
        val gradients = IntArray(gray.size)
        for (vertical in 1 until rows - 1) for (horizontal in 1 until columns - 1) {
            val index = vertical * columns + horizontal
            val gradient = abs(gray[index + 1] - gray[index - 1]) + abs(gray[index + columns] - gray[index - columns])
            gradients[index] = gradient
            gradientSum += gradient
        }
        val threshold = max(28, (gradientSum / gray.size * 3).toInt())
        for (vertical in 2 until rows - 2) for (horizontal in 2 until columns - 2) {
            val index = vertical * columns + horizontal
            if (gradients[index] > threshold) {
                for (deltaY in -1..1) for (deltaX in -1..1) edges[index + deltaY * columns + deltaX] = true
            }
        }
        val queue = IntArray(gray.size)
        var bestScore = 0f
        var best: List<Pair<Float, Float>>? = null

        fun isInside(pointX: Float, pointY: Float, points: List<Pair<Float, Float>>): Boolean {
            var positive = false
            var negative = false
            for (index in points.indices) {
                val current = points[index]
                val next = points[(index + 1) % points.size]
                val cross = (next.first - current.first) * (pointY - current.second) -
                    (next.second - current.second) * (pointX - current.first)
                positive = positive || cross > 0f
                negative = negative || cross < 0f
                if (positive && negative) return false
            }
            return true
        }

        fun pageBrightness(points: List<Pair<Float, Float>>): Float {
            val minX = (points.minOf { it.first } * columns).toInt().coerceIn(0, columns - 1)
            val maxX = (points.maxOf { it.first } * columns).toInt().coerceIn(minX, columns - 1)
            val minY = (points.minOf { it.second } * rows).toInt().coerceIn(0, rows - 1)
            val maxY = (points.maxOf { it.second } * rows).toInt().coerceIn(minY, rows - 1)
            val stride = max(1, max(columns, rows) / 48)
            var total = 0L
            var count = 0
            for (y in minY..maxY step stride) for (x in minX..maxX step stride) {
                if (isInside(x.toFloat() / columns, y.toFloat() / rows, points)) {
                    total += gray[y * columns + x]
                    count++
                }
            }
            return if (count == 0) 0f else total.toFloat() / count / 255f
        }

        for (start in edges.indices) {
            if (!edges[start]) continue
            var head = 0
            var tail = 0
            edges[start] = false
            queue[tail++] = start
            val extrema = IntArray(4) { start }
            while (head < tail) {
                val index = queue[head++]
                val horizontal = index % columns
                val vertical = index / columns
                if (horizontal + vertical < extrema[0] % columns + extrema[0] / columns) extrema[0] = index
                if (horizontal - vertical > extrema[1] % columns - extrema[1] / columns) extrema[1] = index
                if (horizontal + vertical > extrema[2] % columns + extrema[2] / columns) extrema[2] = index
                if (horizontal - vertical < extrema[3] % columns - extrema[3] / columns) extrema[3] = index
                for (delta in intArrayOf(-1, 1, -columns, columns)) {
                    val next = index + delta
                    if (next in edges.indices && edges[next] && abs(next % columns - horizontal) <= 1) {
                        edges[next] = false
                        queue[tail++] = next
                    }
                }
            }
            if (tail < 60 || extrema.toSet().size != 4) continue
            val points = extrema.map { (it % columns).toFloat() / columns to (it / columns).toFloat() / rows }
            var area = 0f
            var convex = true
            for (index in 0..3) {
                val current = points[index]
                val next = points[(index + 1) % 4]
                val after = points[(index + 2) % 4]
                area += current.first * next.second - next.first * current.second
                if ((next.first - current.first) * (after.second - next.second) -
                    (next.second - current.second) * (after.first - next.first) <= 0.004f) convex = false
            }
            area = abs(area)
            if (convex && area in 0.15f..0.95f) {
                // A page is normally brighter and better framed than a large
                // connected contour around an open book or the background.
                val brightness = pageBrightness(points)
                val margin = points.minOf { minOf(it.first, 1f - it.first, it.second, 1f - it.second) }
                    .coerceIn(0f, 0.18f) / 0.18f
                val score = area * (0.18f + 0.82f * brightness * brightness) * (0.75f + 0.25f * margin)
                if (score > bestScore) { bestScore = score; best = points }
            }
        }
        return best
    }

    /**
     * Specialized vFlat Real-time Book Detection.
     * Evaluates book placement, spine crease position, and user alignment guidance.
     */
    fun detectBookLuminance(bytes: ByteArray, width: Int, height: Int, rowStride: Int, isTwoPages: Boolean): BookDetection {
        val outerCorners = detectLuminance(bytes, width, height, rowStride)
        if (outerCorners == null || outerCorners.size < 4) {
            return BookDetection(
                statusText = "Looking for something to scan...",
                isAligned = false,
                isReadyToCapture = false
            )
        }

        // Calculate approximate document coverage area
        var area = 0f
        for (i in 0 until 4) {
            val curr = outerCorners[i]
            val next = outerCorners[(i + 1) % 4]
            area += curr.first * next.second - next.first * curr.second
        }
        area = abs(area) / 2f

        // Check 1: Document distance check
        if (area > 0.86f) {
            return BookDetection(
                singleCorners = outerCorners,
                statusText = "Too close to the document",
                isAligned = false,
                isReadyToCapture = false
            )
        }

        // Check 2: Edges inside screen check
        val touchesEdge = outerCorners.any { (x, y) ->
            x < 0.02f || x > 0.98f || y < 0.02f || y > 0.98f
        }
        if (touchesEdge) {
            return BookDetection(
                singleCorners = outerCorners,
                statusText = "Keep all corners inside the frame",
                isAligned = false,
                isReadyToCapture = false
            )
        }

        if (!isTwoPages) {
            // Single-page book mode
            return BookDetection(
                singleCorners = outerCorners,
                statusText = "Hold steady",
                isAligned = true,
                isReadyToCapture = true
            )
        }

        // Two-page book mode: Check spine crease position & alignment
        // Sort corners into [top-left, top-right, bottom-right, bottom-left]
        val sorted = outerCorners.sortedWith(compareBy({ it.second }, { it.first }))
        val topTwo = sorted.take(2).sortedBy { it.first }
        val bottomTwo = sorted.takeLast(2).sortedBy { it.first }

        val tl = topTwo[0]
        val tr = topTwo[1]
        val br = bottomTwo[1]
        val bl = bottomTwo[0]

        // Find spine X in center band of image (40%..60%)
        val step = max(1, width / 180)
        val minX = (width * 0.40f).toInt()
        val maxX = (width * 0.60f).toInt()
        val comparisonOffset = max(step * 4, width / 35)
        var bestGutterContrast = Int.MIN_VALUE
        var bestSpineCol = width / 2

        for (x in minX..maxX step step * 2) {
            var centerSum = 0L
            var sideSum = 0L
            var count = 0
            val leftX = (x - comparisonOffset).coerceAtLeast(0)
            val rightX = (x + comparisonOffset).coerceAtMost(width - 1)
            for (y in (height * 0.30f).toInt() until (height * 0.70f).toInt() step step * 3) {
                centerSum += bytes[y * rowStride + x].toInt() and 255
                sideSum += (bytes[y * rowStride + leftX].toInt() and 255) +
                    (bytes[y * rowStride + rightX].toInt() and 255)
                count++
            }
            val contrast = if (count > 0) ((sideSum / (count * 2)) - (centerSum / count)).toInt() else Int.MIN_VALUE
            if (contrast > bestGutterContrast) {
                bestGutterContrast = contrast
                bestSpineCol = x
            }
        }

        if (bestGutterContrast < 7) {
            return BookDetection(
                singleCorners = outerCorners,
                statusText = "Show the center fold and keep both pages open",
                isAligned = false,
                isReadyToCapture = false
            )
        }

        val normSpineX = (bestSpineCol.toFloat() / width).coerceIn(0.42f, 0.58f)

        // Check 3: Alignment check (is spine aligned with center vertical line?)
        val spineOffset = abs(normSpineX - 0.5f)
        val spineTilt = abs((tr.second - tl.second) - (br.second - bl.second))
        if (spineOffset > 0.12f || spineTilt > 0.16f) {
            return BookDetection(
                spineX = normSpineX,
                statusText = "Please align the center of the book with the vertical line on the screen",
                isAligned = false,
                isReadyToCapture = false
            )
        }

        // Build Left Page quad and Right Page quad
        val topSpine = Pair(normSpineX, (tl.second + tr.second) / 2f)
        val bottomSpine = Pair(normSpineX, (bl.second + br.second) / 2f)

        val leftPage = listOf(tl, topSpine, bottomSpine, bl)
        val rightPage = listOf(topSpine, tr, br, bottomSpine)

        return BookDetection(
            leftCorners = leftPage,
            rightCorners = rightPage,
            spineX = normSpineX,
            statusText = "Hold steady",
            isAligned = true,
            isReadyToCapture = true
        )
    }
}
