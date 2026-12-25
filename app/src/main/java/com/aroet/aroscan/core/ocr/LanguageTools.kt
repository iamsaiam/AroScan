package com.aroet.aroscan.core.ocr

import android.graphics.Bitmap
import android.graphics.Color
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <Result> Task<Result>.awaitResult(): Result = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
    addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}

object LanguageTools {
    suspend fun portraitBackground(bitmap: Bitmap, backgroundColor: Int = Color.WHITE): Bitmap {
        val segmenter = Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
        try {
            val mask = segmenter.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val confidence = FloatArray(mask.width * mask.height)
            val buffer = mask.buffer
            for (index in confidence.indices) confidence[index] = buffer.float
            for (vertical in 0 until bitmap.height) for (horizontal in 0 until bitmap.width) {
                val index = vertical * bitmap.width + horizontal
                val alpha = confidence[(vertical * mask.height / bitmap.height) * mask.width + horizontal * mask.width / bitmap.width].coerceIn(0f, 1f)
                val color = pixels[index]
                pixels[index] = Color.rgb((Color.red(color) * alpha + Color.red(backgroundColor) * (1 - alpha)).toInt(),
                    (Color.green(color) * alpha + Color.green(backgroundColor) * (1 - alpha)).toInt(),
                    (Color.blue(color) * alpha + Color.blue(backgroundColor) * (1 - alpha)).toInt())
            }
            return Bitmap.createBitmap(pixels, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        } finally { segmenter.close() }
    }

    suspend fun codes(bitmap: Bitmap): List<String> {
        val scanner = BarcodeScanning.getClient()
        try { return scanner.process(InputImage.fromBitmap(bitmap, 0)).awaitResult().mapNotNull { it.rawValue }.distinct() }
        finally { scanner.close() }
    }

    fun qr(text: String): Bitmap {
        require(text.isNotBlank()) { "Enter text or a URL to create a QR code." }
        val matrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, 800, 800)
        val pixels = IntArray(800 * 800) { index -> if (matrix[index % 800, index / 800]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, 800, 800, Bitmap.Config.ARGB_8888)
    }

    suspend fun translate(
        text: String,
        source: String,
        target: String,
        wifiOnly: Boolean,
        onStage: (String) -> Unit = {}
    ): String {
        require(text.isNotBlank()) { "Extract or enter text first." }
        val supportedLanguages = TranslateLanguage.getAllLanguages().toSet()
        require(source in supportedLanguages) { "Choose a supported source language." }
        require(target in supportedLanguages) { "Choose a supported target language." }
        require(source != target) { "Choose two different languages." }
        val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        try {
            val conditions = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
            onStage("Preparing the offline language model…")
            try {
                translator.downloadModelIfNeeded(conditions).awaitResult()
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                val guidance = if (wifiOnly) {
                    "Could not prepare the language model. Connect to Wi-Fi, or turn off Wi-Fi-only and try again."
                } else {
                    "Could not prepare the language model. Check your internet connection and try again."
                }
                throw IllegalStateException(guidance, failure)
            }
            onStage("Translating on this device…")
            return try {
                translator.translate(text).awaitResult()
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                throw IllegalStateException("Translation could not be completed. Check the text and try again.", failure)
            }
        } finally { translator.close() }
    }
}
