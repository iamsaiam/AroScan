package com.aroet.aroscan.core.scanning

import android.graphics.Bitmap
import com.aroet.aroscan.core.model.ScanFilter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Document presets tuned for paper scans while retaining the captured source. */
object DocumentFilters {
    fun render(source: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) return source.copy(Bitmap.Config.ARGB_8888, false)

        val width = source.width
        val height = source.height
        val count = width * height
        val pixels = IntArray(count)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        fun luminance(color: Int): Int =
            ((color shr 16 and 255) * 77 + (color shr 8 and 255) * 150 + (color and 255) * 29) shr 8

        val needsPaperMap = filter in setOf(ScanFilter.MAGIC_PRO, ScanFilter.NO_SHADOW,
            ScanFilter.BLACK_WHITE, ScanFilter.ECO)
        val tile = max(24, max(width, height) / 32)
        val columns = (width + tile - 1) / tile
        val rows = (height + tile - 1) / tile
        val paper = FloatArray(columns * rows) { 255f }

        // Estimate the local paper tone from the bright end of each tile histogram.
        // Sampling keeps this affordable on full-resolution camera images.
        if (needsPaperMap) {
            for (gy in 0 until rows) for (gx in 0 until columns) {
                val histogram = IntArray(256)
                var samples = 0
                val yEnd = min(height, (gy + 1) * tile)
                val xEnd = min(width, (gx + 1) * tile)
                for (y in gy * tile until yEnd step 2) for (x in gx * tile until xEnd step 2) {
                    histogram[luminance(pixels[y * width + x])]++
                    samples++
                }
                val target = (samples * .90f).roundToInt().coerceAtLeast(1)
                var total = 0
                var level = 255
                for (value in 0..255) {
                    total += histogram[value]
                    if (total >= target) { level = value; break }
                }
                paper[gy * columns + gx] = level.toFloat().coerceAtLeast(48f)
            }
        }

        // Smooth the tile map before interpolation to avoid visible correction seams.
        val background = if (!needsPaperMap) paper else FloatArray(paper.size).also { smooth ->
            for (gy in 0 until rows) for (gx in 0 until columns) {
                var sum = 0f
                var weightSum = 0f
                for (dy in -1..1) for (dx in -1..1) {
                    val weight = (if (dx == 0) 2f else 1f) * (if (dy == 0) 2f else 1f)
                    val boundedX = (gx + dx).coerceIn(0, columns - 1)
                    val boundedY = (gy + dy).coerceIn(0, rows - 1)
                    sum += paper[boundedY * columns + boundedX] * weight
                    weightSum += weight
                }
                smooth[gy * columns + gx] = sum / weightSum
            }
        }

        val correctionStrength = when (filter) {
            ScanFilter.MAGIC_PRO -> .58f     // stronger contrast and color
            ScanFilter.NO_SHADOW -> .94f     // dedicated uneven-light correction
            else -> 0f
        }
        // The correction depends only on local paper tone and pixel luminance.
        // Precompute it once; calling pow() for every pixel made large scans slow.
        val correctionLut = if (correctionStrength > 0f) FloatArray(256 * 256).also { lut ->
            for (paperTone in 48..255) {
                val baseGain = (250f / paperTone).coerceIn(.82f, 2.35f)
                for (tone in 0..255) {
                    val inkProtection = ((tone.toFloat() / paperTone - .12f) / .60f).coerceIn(0f, 1f)
                    lut[paperTone * 256 + tone] = baseGain.pow(correctionStrength * inkProtection)
                }
            }
        } else null
        val gamma = if (filter == ScanFilter.LIGHTEN) {
            IntArray(256) { ((it / 255.0).pow(.84) * 255).roundToInt().coerceIn(0, 255) }
        } else null
        // Fast global auto-levels for the default Enhance preset. Sampling the
        // histogram once avoids a per-pixel background-map interpolation pass.
        val enhanceTone = if (filter == ScanFilter.ENHANCE) {
            val histogram = IntArray(256)
            val sampleStep = (count / 120_000).coerceAtLeast(1)
            var samples = 0
            for (index in pixels.indices step sampleStep) {
                histogram[luminance(pixels[index])]++
                samples++
            }
            fun percentile(percent: Float): Int {
                val threshold = (samples * percent).roundToInt().coerceAtLeast(1)
                var cumulative = 0
                for (value in histogram.indices) {
                    cumulative += histogram[value]
                    if (cumulative >= threshold) return value
                }
                return 255
            }
            val black = percentile(.025f)
            val white = percentile(.99f).coerceAtLeast(black + 24)
            IntArray(256) { value ->
                val normalized = ((value - black).toFloat() * 255f / (white - black)).coerceIn(0f, 255f)
                // Slightly soften the highlights so paper texture is retained.
                (normalized * (0.96f + 0.04f * normalized / 255f)).roundToInt().coerceIn(0, 255)
            }
        } else null

        for (y in 0 until height) for (x in 0 until width) {
            val index = y * width + x
            val color = pixels[index]
            var red = (color shr 16 and 255).toFloat()
            var green = (color shr 8 and 255).toFloat()
            var blue = (color and 255).toFloat()
            val originalLuma = if (needsPaperMap) luminance(color).toFloat() else 0f

            if (filter == ScanFilter.ENHANCE) {
                val tone = luminance(color)
                val shift = enhanceTone!![tone] - tone
                red = (red + shift).coerceIn(0f, 255f)
                green = (green + shift).coerceIn(0f, 255f)
                blue = (blue + shift).coerceIn(0f, 255f)
            }

            if (correctionStrength > 0f || filter == ScanFilter.BLACK_WHITE || filter == ScanFilter.ECO) {
                val fx = (x.toFloat() / tile - .5f).coerceIn(0f, (columns - 1).toFloat())
                val fy = (y.toFloat() / tile - .5f).coerceIn(0f, (rows - 1).toFloat())
                val left = fx.toInt()
                val top = fy.toInt()
                val right = min(left + 1, columns - 1)
                val bottom = min(top + 1, rows - 1)
                val u = fx - left
                val v = fy - top
                val localPaper = ((1f - v) * ((1f - u) * background[top * columns + left] + u * background[top * columns + right]) +
                    v * ((1f - u) * background[bottom * columns + left] + u * background[bottom * columns + right])).coerceAtLeast(48f)

                if (correctionStrength > 0f) {
                    // Apply the strongest gain to paper and midtones; reduce it on ink
                    // so faint print is not lifted into gray during shadow removal.
                    val paperTone = localPaper.roundToInt().coerceIn(48, 255)
                    val gain = correctionLut!![paperTone * 256 + originalLuma.roundToInt().coerceIn(0, 255)]
                    red *= gain
                    green *= gain
                    blue *= gain
                }

                if (filter == ScanFilter.BLACK_WHITE || filter == ScanFilter.ECO) {
                    val threshold = (localPaper - 24f).coerceIn(68f, 238f)
                    val gray = ((red * 77f + green * 150f + blue * 29f) / 256f)
                    val out = if (filter == ScanFilter.BLACK_WHITE) {
                        if (gray < threshold) 0 else 255
                    } else {
                        ((gray - threshold + 24f) * (255f / 48f)).roundToInt().coerceIn(0, 255)
                    }
                    pixels[index] = (255 shl 24) or (out shl 16) or (out shl 8) or out
                    continue
                }
            }

            when (filter) {
                ScanFilter.LIGHTEN -> {
                    red = gamma!![red.roundToInt().coerceIn(0, 255)].toFloat()
                    green = gamma[green.roundToInt().coerceIn(0, 255)].toFloat()
                    blue = gamma[blue.roundToInt().coerceIn(0, 255)].toFloat()
                }
                ScanFilter.ENHANCE -> Unit
                ScanFilter.MAGIC_PRO -> {
                    red = (red - 25f) * 1.16f + 25f
                    green = (green - 25f) * 1.16f + 25f
                    blue = (blue - 25f) * 1.16f + 25f
                    val gray = (red * 77f + green * 150f + blue * 29f) / 256f
                    red = gray + (red - gray) * 1.10f
                    green = gray + (green - gray) * 1.10f
                    blue = gray + (blue - gray) * 1.10f
                }
                ScanFilter.GRAYSCALE -> {
                    val gray = (red * 77f + green * 150f + blue * 29f) / 256f
                    red = gray; green = gray; blue = gray
                }
                else -> Unit
            }
            val r = red.roundToInt().coerceIn(0, 255)
            val g = green.roundToInt().coerceIn(0, 255)
            val b = blue.roundToInt().coerceIn(0, 255)
            pixels[index] = (255 shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
