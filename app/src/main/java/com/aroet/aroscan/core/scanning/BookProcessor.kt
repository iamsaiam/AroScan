package com.aroet.aroscan.core.scanning

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * vFlat-inspired High-Performance Book Scanning Engine.
 *
 * Implements:
 * 1. High-precision spine crease detection & two-page auto-splitting (respecting L-to-R or R-to-L page order).
 * 2. Cylindrical unrolling & spine shadow removal / lighting normalization (Dewarping & Flattening).
 * 3. Human finger/thumb detection and seamless paper in-painting.
 * 4. Document color enhancement (paper background whitening with vivid highlighter/illustration preservation).
 */
object BookProcessor {

    /**
     * Splits an open two-page book image into two distinct single-page bitmaps (Left & Right).
     *
     * @param source The full captured image containing both pages.
     * @param leftToRight If true, Left page is added first, then Right page (standard Western/Bangla reading order).
     *                    If false, Right page is first, then Left (e.g., Arabic/Hebrew/Manga).
     * @return Pair of Bitmaps: first is the first page in reading order, second is the subsequent page.
     */
    fun splitTwoPages(source: Bitmap, leftToRight: Boolean = true): Pair<Bitmap, Bitmap> {
        val width = source.width
        val height = source.height
        require(width >= 64 && height >= 64) { "Choose a larger book image to split the pages." }

        // Find precise book spine position
        val spineX = findBookSpineX(source)

        // Overlap/gutter margin (1.5%) to prevent clipping text in the inner margin seam
        val gutterMargin = (width * 0.015f).toInt()
        val leftPageEnd = min(width, spineX + gutterMargin)
        val rightPageStart = max(0, spineX - gutterMargin)

        val leftPageWidth = leftPageEnd
        val rightPageWidth = width - rightPageStart

        val leftBitmap = Bitmap.createBitmap(source, 0, 0, leftPageWidth, height)
        val rightBitmap = try {
            Bitmap.createBitmap(source, rightPageStart, 0, rightPageWidth, height)
        } catch (failure: Exception) {
            leftBitmap.recycle()
            throw failure
        }

        return if (leftToRight) {
            Pair(leftBitmap, rightBitmap)
        } else {
            Pair(rightBitmap, leftBitmap)
        }
    }

    /**
     * Finds the vertical book spine dividing X coordinate with high precision.
     * Searches between 40% and 60% of image width for the vertical shadow seam/crease.
     */
    fun findBookSpineX(bitmap: Bitmap): Int {
        val width = bitmap.width
        val height = bitmap.height

        val minSearch = (width * 0.40f).toInt()
        val maxSearch = (width * 0.60f).toInt()
        val defaultSpine = width / 2

        if (maxSearch <= minSearch) return defaultSpine

        val comparisonOffset = max(2, width / 35)
        var bestGutterContrast = Int.MIN_VALUE
        var bestX = defaultSpine

        val sampleStepY = max(1, height / 50)
        // Prefer a continuous dark crease relative to both neighboring page areas.
        // This avoids splitting on an isolated dark column of printed text.
        for (x in minSearch..maxSearch step 3) {
            var centerLuminance = 0L
            var neighboringLuminance = 0L
            var sampleCount = 0
            for (y in 0 until height step sampleStepY) {
                val centerPixel = bitmap.getPixel(x, y)
                val leftPixel = bitmap.getPixel((x - comparisonOffset).coerceAtLeast(0), y)
                val rightPixel = bitmap.getPixel((x + comparisonOffset).coerceAtMost(width - 1), y)
                centerLuminance += (Color.red(centerPixel) * 299 + Color.green(centerPixel) * 587 + Color.blue(centerPixel) * 114) / 1000
                neighboringLuminance += (Color.red(leftPixel) * 299 + Color.green(leftPixel) * 587 + Color.blue(leftPixel) * 114) / 1000
                neighboringLuminance += (Color.red(rightPixel) * 299 + Color.green(rightPixel) * 587 + Color.blue(rightPixel) * 114) / 1000
                sampleCount++
            }
            val contrast = if (sampleCount > 0) {
                ((neighboringLuminance / (sampleCount * 2)) - (centerLuminance / sampleCount)).toInt()
            } else Int.MIN_VALUE
            if (contrast > bestGutterContrast) {
                bestGutterContrast = contrast
                bestX = x
            }
        }

        return bestX
    }

    /** True when the inner gutter shadow is stronger on the page's left edge. */
    fun isSpineOnLeft(source: Bitmap): Boolean {
        val band = (source.width * 0.06f).toInt().coerceAtLeast(1)
        val startY = (source.height * 0.12f).toInt()
        val endY = (source.height * 0.88f).toInt().coerceAtLeast(startY + 1)
        var left = 0L
        var right = 0L
        var samples = 0
        val yStep = max(1, source.height / 80)
        for (y in startY until endY step yStep) {
            for (offset in 0 until band) {
                val leftPixel = source.getPixel(offset.coerceAtMost(source.width - 1), y)
                val rightPixel = source.getPixel((source.width - 1 - offset).coerceAtLeast(0), y)
                left += (Color.red(leftPixel) * 299 + Color.green(leftPixel) * 587 + Color.blue(leftPixel) * 114) / 1000
                right += (Color.red(rightPixel) * 299 + Color.green(rightPixel) * 587 + Color.blue(rightPixel) * 114) / 1000
                samples++
            }
        }
        return samples > 0 && left / samples < right / samples
    }

    /**
     * Applies a lightweight cylindrical unroll and gutter illumination correction.
     *
     * 1. Cylindrical dewarping: unrolls horizontal compression along the curved inner spine margin.
     * 2. Spine shadow illumination: calculates the gutter shadow falloff and illuminates the inner band.
     * 3. Lighting equalization and paper background whitening.
     *
     * @param source The single-page bitmap.
     * @param isRightPage True if this is the right page (spine on Left), false if left page (spine on Right).
     */
    fun dewarpAndFlatten(source: Bitmap, isRightPage: Boolean = false): Bitmap {
        val width = source.width
        val height = source.height

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        // Process a row at a time to keep memory bounded for full-resolution camera captures.
        val rowPixels = IntArray(width)
        val outputRow = IntArray(width)

        // Curve zone represents the inner ~28% of the page adjacent to the spine
        val curveZoneWidth = (width * 0.28f).toInt().coerceAtLeast(10)

        for (y in 0 until height) {
            source.getPixels(rowPixels, 0, width, 0, y, width, 1)

            for (x in 0 until width) {
                // Distance to the spine margin
                val distFromSpine = if (isRightPage) x else (width - 1 - x)

                // 1. Geometric cylindrical unrolling:
                // Map current x to source x along the unrolled cylinder arc
                val srcX = if (distFromSpine < curveZoneWidth) {
                    val normalized = distFromSpine.toFloat() / curveZoneWidth
                    // Inverse cosine curve mapping: stretches compressed columns near the spine
                    val unrolledNorm = sin(normalized * (Math.PI / 2.0).toFloat()).pow(0.85f)
                    val unrolledDist = (unrolledNorm * curveZoneWidth).toInt()
                    if (isRightPage) unrolledDist.coerceIn(0, width - 1)
                    else (width - 1 - unrolledDist).coerceIn(0, width - 1)
                } else {
                    x
                }

                val pixel = rowPixels[srcX]
                var r = (pixel shr 16) and 0xFF
                var g = (pixel shr 8) and 0xFF
                var b = pixel and 0xFF

                // 2. Spine shadow illumination compensation:
                // Spine crevice casts a shadow gradient. Compensate by adding lighting gain near spine.
                if (distFromSpine < curveZoneWidth) {
                    val shadowNorm = 1.0f - (distFromSpine.toFloat() / curveZoneWidth)
                    val illuminationBoost = (shadowNorm.pow(1.6f) * 65f).toInt()

                    r = min(255, r + illuminationBoost)
                    g = min(255, g + illuminationBoost)
                    b = min(255, b + illuminationBoost)
                }

                // 3. Contrast stretch & paper normalization
                val lum = (r * 299 + g * 587 + b * 114) / 1000
                if (lum > 175) {
                    // Whiten background
                    r = min(255, (r * 1.08f + 14).toInt())
                    g = min(255, (g * 1.08f + 14).toInt())
                    b = min(255, (b * 1.08f + 14).toInt())
                } else if (lum < 90) {
                    // Deepen text ink
                    r = max(0, (r * 0.88f).toInt())
                    g = max(0, (g * 0.88f).toInt())
                    b = max(0, (b * 0.88f).toInt())
                }

                outputRow[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            output.setPixels(outputRow, 0, width, 0, y, width, 1)
        }
        return output
    }

    /**
     * Conservatively removes skin-toned pixels at the outer page margins.
     * It leaves surrounding pixels intact so nearby text and diagrams are preserved.
     */
    fun removeFingers(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val output = source.copy(Bitmap.Config.ARGB_8888, true)

        val marginHorizontal = (width * 0.12f).toInt().coerceAtLeast(1)
        val marginVertical = (height * 0.10f).toInt().coerceAtLeast(1)

        // Sample dominant paper background color from upper-center margin
        val sampleX = (width * 0.35f).toInt().coerceIn(0, width - 1)
        val sampleY = (height * 0.08f).toInt().coerceIn(0, height - 1)
        val paperSample = source.getPixel(sampleX, sampleY)

        var paperR = Color.red(paperSample)
        var paperG = Color.green(paperSample)
        var paperB = Color.blue(paperSample)
        if (paperR < 180 && paperG < 180 && paperB < 180) {
            // Default to bright clean paper if sample landed on dark element
            paperR = 250; paperG = 250; paperB = 250
        }
        val cleanPaperColor = Color.rgb(paperR, paperG, paperB)

        // Robust skin tone detector (RGB + YCbCr)
        fun isSkin(color: Int): Boolean {
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)

            val rgbRule = r > 90 && g > 40 && b > 25 &&
                    r > g && r > b && (r - g) > 12 &&
                    abs(r - g) > 15 && abs(r - b) > 15

            val cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b
            val cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b
            val ycbcrRule = cb in 75.0..130.0 && cr in 130.0..175.0

            return rgbRule && ycbcrRule
        }

        // Replace only detected skin-tone pixels in the page margins. Filling the
        // detector's whole bounding rectangle can erase printed text or diagrams.
        for (y in marginVertical until height - marginVertical) {
            for (x in 0 until marginHorizontal) {
                if (isSkin(source.getPixel(x, y))) output.setPixel(x, y, cleanPaperColor)
            }
            for (x in width - marginHorizontal until width) {
                if (isSkin(source.getPixel(x, y))) output.setPixel(x, y, cleanPaperColor)
            }
        }
        for (y in height - marginVertical until height) {
            for (x in marginHorizontal until width - marginHorizontal) {
                if (isSkin(source.getPixel(x, y))) output.setPixel(x, y, cleanPaperColor)
            }
        }

        return output
    }

    /**
     * vFlat "Enhance colors" feature:
     * Boosts color saturation and contrast for improved text, diagrams, and highlighter clarity.
     * Normalizes yellowish/gray paper background to crisp white while keeping colorful markers vivid.
     */
    fun enhanceColors(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Color matrix combining saturation boost (1.28x) with contrast stretch
        val colorMatrix = ColorMatrix().apply {
            set(floatArrayOf(
                1.22f, -0.08f, -0.04f, 0f, 18f,
                -0.06f, 1.22f, -0.06f, 0f, 18f,
                -0.04f, -0.08f, 1.22f, 0f, 18f,
                0f, 0f, 0f, 1f, 0f
            ))
        }
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(source, 0f, 0f, paint)

        return output
    }
}
