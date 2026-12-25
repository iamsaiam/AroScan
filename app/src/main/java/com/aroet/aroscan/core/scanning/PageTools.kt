package com.aroet.aroscan.core.scanning

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PageTools {
    fun restorePhoto(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val input = IntArray(width * height)
        bitmap.getPixels(input, 0, width, 0, 0, width, height)
        val result = input.copyOf()
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val center = input[y * width + x]
            val neighbors = intArrayOf(input[y * width + x - 1], input[y * width + x + 1], input[(y - 1) * width + x], input[(y + 1) * width + x])
            fun channel(get: (Int) -> Int): Int {
                val value = get(center)
                val average = neighbors.sumOf { get(it) } / 4f
                // Gentle unsharp masking; avoids exaggerating heavy JPEG noise.
                return (value + (value - average) * 0.55f).toInt().coerceIn(0, 255)
            }
            result[y * width + x] = Color.rgb(channel(Color::red), channel(Color::green), channel(Color::blue))
        }
        return Bitmap.createBitmap(result, width, height, Bitmap.Config.ARGB_8888)
    }

    fun greetingCard(bitmap: Bitmap, message: String): Bitmap {
        require(message.isNotBlank()) { "Enter a greeting." }
        val output = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(246, 246, 242))
        val area = RectF(90f, 100f, 1150f, 1270f)
        val scale = minOf(area.width() / bitmap.width, area.height() / bitmap.height)
        val imageWidth = bitmap.width * scale
        val imageHeight = bitmap.height * scale
        canvas.drawBitmap(bitmap, null, RectF(area.centerX() - imageWidth / 2, area.centerY() - imageHeight / 2,
            area.centerX() + imageWidth / 2, area.centerY() + imageHeight / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        val paint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 48, 60); textSize = 52f }
        val layout = android.text.StaticLayout.Builder.obtain(message, 0, message.length, paint, 1040)
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).build()
        require(layout.height <= 310) { "Shorten the greeting to fit on the card." }
        canvas.save(); canvas.translate(100f, 1330f); layout.draw(canvas); canvas.restore()
        return output
    }

    fun idLayout(front: Bitmap, back: Bitmap?, sideBySide: Boolean): Bitmap {
        val output = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        Canvas(output).apply {
            drawColor(Color.WHITE)
            val areas = if (sideBySide) listOf(RectF(60f, 550f, 600f, 1000f), RectF(640f, 550f, 1180f, 1000f))
                else listOf(RectF(170f, 300f, 1070f, 870f), RectF(170f, 950f, 1070f, 1520f))
            fun drawFit(bitmap: Bitmap, area: RectF) {
                val scale = minOf(area.width() / bitmap.width, area.height() / bitmap.height)
                val width = bitmap.width * scale
                val height = bitmap.height * scale
                drawBitmap(bitmap, null, RectF(area.centerX() - width / 2, area.centerY() - height / 2,
                    area.centerX() + width / 2, area.centerY() + height / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            drawFit(front, areas[0])
            if (back != null) drawFit(back, areas[1])
        }
        return output
    }

    fun splitBook(bitmap: Bitmap): List<Bitmap> {
        val middle = bitmap.width / 2
        require(middle > 10) { "The book image is too small." }
        return listOf(Bitmap.createBitmap(bitmap, 0, 0, middle, bitmap.height),
            Bitmap.createBitmap(bitmap, middle, 0, bitmap.width - middle, bitmap.height))
    }

    fun idPhoto(bitmap: Bitmap, widthMillimeters: Int = 35, heightMillimeters: Int = 45): Bitmap {
        require(widthMillimeters in 10..300 && heightMillimeters in 10..300)
        val ratio = widthMillimeters.toFloat() / heightMillimeters
        val width = minOf(bitmap.width, (bitmap.height * ratio).toInt())
        val height = minOf(bitmap.height, (width / ratio).toInt())
        val crop = Bitmap.createBitmap(bitmap, (bitmap.width - width) / 2, (bitmap.height - height) / 2, width, height)
        val output = Bitmap.createScaledBitmap(crop, widthMillimeters * 12, heightMillimeters * 12, true)
        if (crop !== bitmap && crop !== output) crop.recycle()
        return output
    }

    fun stamp(bitmap: Bitmap, text: String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())): Bitmap {
        val output = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = bitmap.width / 35f }
        canvas.drawRect(0f, bitmap.height - paint.textSize * 2f, bitmap.width.toFloat(), bitmap.height.toFloat(),
            Paint().apply { color = Color.WHITE; alpha = 220 })
        canvas.drawText(text.take(120), paint.textSize / 2, bitmap.height - paint.textSize / 2, paint)
        return output
    }

    fun removeShadows(bitmap: Bitmap): Bitmap {
        val smallWidth = (bitmap.width / 12).coerceAtLeast(1)
        val smallHeight = (bitmap.height / 12).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(bitmap, smallWidth, smallHeight, true)
        val background = IntArray(smallWidth * smallHeight)
        small.getPixels(background, 0, smallWidth, 0, 0, smallWidth, smallHeight)
        val integral = LongArray((smallWidth + 1) * (smallHeight + 1))
        for (vertical in 1..smallHeight) {
            var sum = 0L
            for (horizontal in 1..smallWidth) {
                val color = background[(vertical - 1) * smallWidth + horizontal - 1]
                sum += (Color.red(color) * 77 + Color.green(color) * 150 + Color.blue(color) * 29) shr 8
                integral[vertical * (smallWidth + 1) + horizontal] = integral[(vertical - 1) * (smallWidth + 1) + horizontal] + sum
            }
        }
        for (vertical in 0 until smallHeight) for (horizontal in 0 until smallWidth) {
            val left = (horizontal - 10).coerceAtLeast(0)
            val right = (horizontal + 11).coerceAtMost(smallWidth)
            val top = (vertical - 10).coerceAtLeast(0)
            val bottom = (vertical + 11).coerceAtMost(smallHeight)
            val stride = smallWidth + 1
            val mean = ((integral[bottom * stride + right] - integral[top * stride + right] -
                integral[bottom * stride + left] + integral[top * stride + left]) / ((right - left) * (bottom - top))).toInt()
            background[vertical * smallWidth + horizontal] = Color.rgb(mean, mean, mean)
        }
        val light = Bitmap.createBitmap(background, smallWidth, smallHeight, Bitmap.Config.ARGB_8888)
        val enlarged = Bitmap.createScaledBitmap(light, bitmap.width, bitmap.height, true)
        val illumination = IntArray(bitmap.width * bitmap.height)
        val pixels = IntArray(illumination.size)
        enlarged.getPixels(illumination, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (index in pixels.indices) {
            val scale = 245f / Color.red(illumination[index]).coerceAtLeast(32)
            val color = pixels[index]
            pixels[index] = Color.rgb((Color.red(color) * scale).toInt().coerceIn(0, 255),
                (Color.green(color) * scale).toInt().coerceIn(0, 255), (Color.blue(color) * scale).toInt().coerceIn(0, 255))
        }
        if (small !== bitmap) small.recycle()
        if (light !== enlarged) light.recycle()
        enlarged.recycle()
        return Bitmap.createBitmap(pixels, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    }
}
