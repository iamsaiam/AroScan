package com.aroet.aroscan.core.ocr

import android.graphics.Bitmap
import com.aroet.aroscan.core.native.NativeScannerEngine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrResult(
    val fullText: String,
    val wordCount: Int,
    val characterCount: Int,
    val lines: List<String>,
    val confidence: Float? = null
)

object OcrEngine {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun extractTextFromBitmap(
        bitmap: Bitmap,
        useNativeEnhancement: Boolean = false
    ): OcrResult = withContext(Dispatchers.Default) {
        val processedBitmap = if (useNativeEnhancement && NativeScannerEngine.isReady()) {
            enhanceBitmapWithNativeCPlusPlus(bitmap)
        } else {
            bitmap
        }

        val inputImage = InputImage.fromBitmap(processedBitmap, 0)

        return@withContext suspendCancellableCoroutine { continuation ->
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    if (!continuation.isActive) return@addOnSuccessListener
                    val text = visionText.text
                    val lines = visionText.textBlocks.flatMap { block -> block.lines.map { it.text } }
                    val words = text.split("\\s+".toRegex()).filter { it.isNotBlank() }

                    continuation.resume(
                        OcrResult(
                            fullText = text,
                            wordCount = words.size,
                            characterCount = text.length,
                            lines = lines
                        )
                    )
                }
                .addOnFailureListener { e ->
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
        }
    }

    private fun enhanceBitmapWithNativeCPlusPlus(bitmap: Bitmap): Bitmap {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

            val enhancedPixels = NativeScannerEngine.processOcrHighResEnhancement(width, height, pixels)
                ?: pixels

            Bitmap.createBitmap(enhancedPixels, width, height, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            bitmap
        }
    }
}
