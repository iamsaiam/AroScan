package com.aroet.aroscan.core.native

import android.graphics.Bitmap
import com.aroet.aroscan.core.scanning.DocumentEdges
import com.aroet.aroscan.core.scanning.PageTools

object NativeScannerEngine {
    private val loaded = runCatching { System.loadLibrary("aroscanner"); true }.getOrDefault(false)
    fun isReady() = loaded
    external fun getEngineVersion(): String
    external fun applyFilter(width: Int, height: Int, pixels: IntArray, filterType: Int): IntArray
    external fun processOcrHighResEnhancement(width: Int, height: Int, pixels: IntArray): IntArray?

    fun detectDocumentCorners(width: Int, height: Int, nv21Data: ByteArray): FloatArray {
        require(width > 0 && height > 0 && nv21Data.size.toLong() >= width.toLong() * height)
        return DocumentEdges.detectLuminance(nv21Data, width, height, width)?.flatMap { listOf(it.first, it.second) }?.toFloatArray() ?: floatArrayOf()
    }
    fun applyIdCardEnhancement(width: Int, height: Int, pixels: IntArray, filterMode: Int): IntArray =
        if (loaded) applyFilter(width, height, pixels, filterMode) else pixels.copyOf()
    fun stitchIdCardSides(frontWidth: Int, frontHeight: Int, frontPixels: IntArray,
        backWidth: Int, backHeight: Int, backPixels: IntArray, layoutType: Int): IntArray {
        require(frontWidth > 0 && frontHeight > 0 && frontWidth.toLong() * frontHeight == frontPixels.size.toLong())
        require(backWidth > 0 && backHeight > 0 && backWidth.toLong() * backHeight == backPixels.size.toLong())
        val front = Bitmap.createBitmap(frontPixels, frontWidth, frontHeight, Bitmap.Config.ARGB_8888)
        val back = Bitmap.createBitmap(backPixels, backWidth, backHeight, Bitmap.Config.ARGB_8888)
        try {
            val result = PageTools.idLayout(front, back, layoutType == 1)
            try { return IntArray(result.width * result.height).also { result.getPixels(it, 0, result.width, 0, 0, result.width, result.height) } }
            finally { result.recycle() }
        } finally { front.recycle(); back.recycle() }
    }
}
