package com.aroet.aroscan.core.scanning

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import com.aroet.aroscan.core.model.ScanFilter
import java.io.IOException
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

object ScanImageProcessor {
    fun load(context: Context, uri: Uri, maxDimension: Int = 2400): Bitmap {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "This image could not be opened." }
        var sampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / sampleSize > maxDimension * 2 ||
            bounds.outWidth.toLong() / sampleSize * (bounds.outHeight / sampleSize) > 8_000_000) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("This image could not be decoded.")
        val longestSide = max(bitmap.width, bitmap.height)
        if (longestSide > maxDimension) {
            val ratio = maxDimension.toFloat() / longestSide
            val resized = Bitmap.createScaledBitmap(bitmap,
                (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
                (bitmap.height * ratio).roundToInt().coerceAtLeast(1), true)
            if (resized !== bitmap) bitmap.recycle()
            bitmap = resized
        }
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull()
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        if (!matrix.isIdentity) {
            val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (oriented !== bitmap) bitmap.recycle()
            bitmap = oriented
        }
        return bitmap
    }

    fun rotate(bitmap: Bitmap, degrees: Int = 90): Bitmap = Bitmap.createBitmap(
        bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true
    )

    fun crop(bitmap: Bitmap, corners: List<Pair<Float, Float>>): Bitmap {
        require(corners.size == 4 && corners.all { it.first.isFinite() && it.second.isFinite() &&
            it.first in 0f..1f && it.second in 0f..1f }) { "Keep the crop corners inside the image." }
        val sourcePoints = FloatArray(8)
        corners.forEachIndexed { index, point ->
            sourcePoints[index * 2] = point.first * bitmap.width
            sourcePoints[index * 2 + 1] = point.second * bitmap.height
        }
        for (index in corners.indices) {
            val current = corners[index]
            val next = corners[(index + 1) % 4]
            val after = corners[(index + 2) % 4]
            val cross = (next.first - current.first) * (after.second - next.second) -
                (next.second - current.second) * (after.first - next.first)
            require(cross > 0.002f) { "Move the corners to form a rectangle without crossing its edges." }
        }
        fun distance(first: Int, second: Int) = hypot(
            sourcePoints[first * 2] - sourcePoints[second * 2],
            sourcePoints[first * 2 + 1] - sourcePoints[second * 2 + 1]
        )
        val width = max(distance(0, 1), distance(3, 2)).roundToInt().coerceAtLeast(1)
        val height = max(distance(0, 3), distance(1, 2)).roundToInt().coerceAtLeast(1)
        require(width >= 32 && height >= 32) { "Select a larger area of the document." }
        val transform = Matrix()
        check(transform.setPolyToPoly(sourcePoints, 0,
            floatArrayOf(0f, 0f, width.toFloat(), 0f, width.toFloat(), height.toFloat(), 0f, height.toFloat()),
            0, 4)) { "The selected area could not be cropped." }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { result ->
            Canvas(result).apply {
                drawColor(Color.WHITE)
                drawBitmap(bitmap, transform, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            }
        }
    }

    fun filter(bitmap: Bitmap, filter: ScanFilter): Bitmap = DocumentFilters.render(bitmap, filter)
}
