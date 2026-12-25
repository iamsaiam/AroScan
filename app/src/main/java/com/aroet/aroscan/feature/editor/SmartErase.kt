package com.aroet.aroscan.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/** Diffuses surrounding colors into the painted region. Best on plain document backgrounds. */
fun eraseMarkedArea(bitmap: Bitmap, strokes: List<InkStroke>): Bitmap {
    val mask = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(mask)
    val paint = Paint().apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    strokes.forEach { stroke ->
        paint.strokeWidth = stroke.width * bitmap.width
        stroke.points.forEach { point -> canvas.drawCircle(point.first * bitmap.width, point.second * bitmap.height, paint.strokeWidth / 2, paint) }
        stroke.points.zipWithNext().forEach { (a, b) -> canvas.drawLine(a.first * bitmap.width, a.second * bitmap.height, b.first * bitmap.width, b.second * bitmap.height, paint) }
    }
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    val maskPixels = IntArray(pixels.size)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    mask.getPixels(maskPixels, 0, width, 0, 0, width, height); mask.recycle()
    val pending = BooleanArray(pixels.size) { Color.alpha(maskPixels[it]) > 0 }
    val queue = IntArray(pixels.size)
    var head = 0
    var tail = 0
    fun neighbors(index: Int): IntArray {
        val x = index % width
        val y = index / width
        return intArrayOf(if (x > 0) index - 1 else -1, if (x < width - 1) index + 1 else -1,
            if (y > 0) index - width else -1, if (y < height - 1) index + width else -1)
    }
    for (index in pixels.indices) if (pending[index] && neighbors(index).any { it >= 0 && !pending[it] }) {
        queue[tail++] = index
        maskPixels[index] = 0
    }
    require(tail > 0) { "Paint a smaller area with some visible background around it." }
    while (head < tail) {
        val index = queue[head++]
        var red = 0; var green = 0; var blue = 0; var count = 0
        val neighbors = neighbors(index)
        neighbors.filter { it >= 0 && !pending[it] }.forEach {
            red += Color.red(pixels[it]); green += Color.green(pixels[it]); blue += Color.blue(pixels[it]); count++
        }
        if (count > 0) {
            pixels[index] = Color.rgb(red / count, green / count, blue / count)
            pending[index] = false
        }
        neighbors.filter { it >= 0 && pending[it] && maskPixels[it] != 0 }.forEach {
            maskPixels[it] = 0; queue[tail++] = it
        }
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

/** Applies a localized soft blur only where the user paints. */
fun smudgeMarkedArea(bitmap: Bitmap, strokes: List<InkStroke>): Bitmap {
    val width = bitmap.width
    val height = bitmap.height
    val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(mask)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    strokes.forEach { stroke ->
        paint.strokeWidth = (stroke.width * width).coerceAtLeast(1f)
        stroke.points.zipWithNext().forEach { (a, b) ->
            canvas.drawLine(a.first * width, a.second * height, b.first * width, b.second * height, paint)
        }
        stroke.points.firstOrNull()?.let { point ->
            paint.style = Paint.Style.FILL
            canvas.drawCircle(point.first * width, point.second * height, paint.strokeWidth / 2f, paint)
            paint.style = Paint.Style.STROKE
        }
    }
    val pixels = IntArray(width * height)
    val selected = IntArray(pixels.size)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    mask.getPixels(selected, 0, width, 0, 0, width, height)
    mask.recycle()
    require(selected.any { Color.alpha(it) > 0 }) { "Paint over the area you want to smudge." }
    val radius = (minOf(width, height) / 180).coerceIn(3, 12)
    for (y in 0 until height) for (x in 0 until width) {
        val index = y * width + x
        if (Color.alpha(selected[index]) == 0) continue
        var red = 0L; var green = 0L; var blue = 0L; var count = 0
        for (dy in -radius..radius step 2) for (dx in -radius..radius step 2) {
            val sx = (x + dx).coerceIn(0, width - 1)
            val sy = (y + dy).coerceIn(0, height - 1)
            val sample = pixels[sy * width + sx]
            red += Color.red(sample); green += Color.green(sample); blue += Color.blue(sample); count++
        }
        val amount = (Color.alpha(selected[index]) / 255f * .72f)
        val original = pixels[index]
        pixels[index] = Color.rgb(
            (Color.red(original) * (1 - amount) + red.toFloat() / count * amount).toInt(),
            (Color.green(original) * (1 - amount) + green.toFloat() / count * amount).toInt(),
            (Color.blue(original) * (1 - amount) + blue.toFloat() / count * amount).toInt()
        )
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
