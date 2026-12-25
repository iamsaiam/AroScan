package com.aroet.aroscan.core.scanning

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.roundToInt

object ObjectCounter {
    /** Finds separate foreground components on a plain background; callers must offer manual correction. */
    fun detect(bitmap: Bitmap): List<Pair<Float, Float>> {
        val scale = minOf(1f, 640f / maxOf(bitmap.width, bitmap.height))
        val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1), true)
        val width = small.width
        val height = small.height
        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        if (small !== bitmap) small.recycle()
        var red = 0L; var green = 0L; var blue = 0L; var samples = 0
        for (y in 0 until height) for (x in 0 until width) {
            if (x < 3 || y < 3 || x >= width - 3 || y >= height - 3) {
                val color = pixels[y * width + x]
                red += Color.red(color); green += Color.green(color); blue += Color.blue(color); samples++
            }
        }
        val r = (red / samples.coerceAtLeast(1)).toInt()
        val g = (green / samples.coerceAtLeast(1)).toInt()
        val b = (blue / samples.coerceAtLeast(1)).toInt()
        val raw = BooleanArray(pixels.size) { index ->
            val color = pixels[index]
            val dr = Color.red(color) - r; val dg = Color.green(color) - g; val db = Color.blue(color) - b
            dr * dr + dg * dg + db * db > 70 * 70
        }
        val mask = BooleanArray(raw.size)
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            var count = 0
            for (dy in -1..1) for (dx in -1..1) if (raw[(y + dy) * width + x + dx]) count++
            mask[y * width + x] = count >= 5
        }
        val queue = IntArray(mask.size)
        val centers = mutableListOf<Pair<Float, Float>>()
        for (start in mask.indices) if (mask[start]) {
            var head = 0; var tail = 1
            var sumX = 0L; var sumY = 0L
            var edge = false
            queue[0] = start; mask[start] = false
            while (head < tail) {
                val index = queue[head++]
                val x = index % width; val y = index / width
                sumX += x; sumY += y
                if (x < 2 || y < 2 || x >= width - 2 || y >= height - 2) edge = true
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx; val ny = y + dy
                    if (nx in 0 until width && ny in 0 until height) {
                        val next = ny * width + nx
                        if (mask[next]) { mask[next] = false; queue[tail++] = next }
                    }
                }
            }
            if (!edge && tail >= maxOf(16, pixels.size / 6000) && tail < pixels.size * 0.65) {
                centers.add(sumX.toFloat() / tail / width to sumY.toFloat() / tail / height)
            }
        }
        return centers.sortedWith(compareBy<Pair<Float, Float>> { (it.second * 20).toInt() }.thenBy { it.first })
    }
}
