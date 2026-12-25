package com.aroet.aroscan.core.designsystem.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraControl
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.FocusMeteringAction
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import com.aroet.aroscan.core.scanning.BookDetection
import com.aroet.aroscan.core.scanning.DocumentEdges
import com.aroet.aroscan.core.scanning.PageBoundaryDetector
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.common.InputImage
import kotlin.math.max
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

private data class UprightLuma(val bytes: ByteArray, val width: Int, val height: Int)

private const val CAMERA_ANALYSIS_TAG = "AroCameraAnalysis"

private fun uprightLuma(bytes: ByteArray, width: Int, height: Int, rowStride: Int, rotation: Int): UprightLuma {
    val normalizedRotation = ((rotation % 360) + 360) % 360
    if (normalizedRotation !in listOf(90, 180, 270)) {
        val compact = ByteArray(width * height)
        for (y in 0 until height) System.arraycopy(bytes, y * rowStride, compact, y * width, width)
        return UprightLuma(compact, width, height)
    }
    val outputWidth = if (normalizedRotation == 180) width else height
    val outputHeight = if (normalizedRotation == 180) height else width
    val output = ByteArray(outputWidth * outputHeight)
    for (y in 0 until height) for (x in 0 until width) {
        val (targetX, targetY) = when (normalizedRotation) {
            90 -> height - 1 - y to x
            180 -> width - 1 - x to height - 1 - y
            else -> y to width - 1 - x
        }
        output[targetY * outputWidth + targetX] = bytes[y * rowStride + x]
    }
    return UprightLuma(output, outputWidth, outputHeight)
}

data class CameraBarcodeResult(val value: String, val format: String)

@Composable
@androidx.annotation.OptIn(markerClass = [ExperimentalGetImage::class])
fun CameraXPreviewView(
    flashState: Int = 0,
    isBookMode: Boolean = false,
    bookTwoPages: Boolean = true,
    isBarcodeMode: Boolean = false,
    enableEdgeDetection: Boolean = true,
    modifier: Modifier = Modifier,
    imageCapture: ImageCapture? = null,
    onReady: (Boolean) -> Unit = {},
    onError: (String) -> Unit = {},
    onDocumentEdges: (List<Pair<Float, Float>>?) -> Unit = {},
    onBookDetection: (BookDetection) -> Unit = {},
    onBarcodeDetected: (List<CameraBarcodeResult>) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val fallbackCapture = remember { ImageCapture.Builder().build() }
    val capture = imageCapture ?: fallbackCapture
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var cameraControl by remember { mutableStateOf<CameraControl?>(null) }
    val readyCallback = rememberUpdatedState(onReady)
    val errorCallback = rememberUpdatedState(onError)
    val edgesCallback = rememberUpdatedState(onDocumentEdges)
    val bookCallback = rememberUpdatedState(onBookDetection)
    val barcodeCallback = rememberUpdatedState(onBarcodeDetected)
    val bookModeState = rememberUpdatedState(isBookMode)
    val barcodeModeState = rememberUpdatedState(isBarcodeMode)
    val twoPagesState = rememberUpdatedState(bookTwoPages)
    val edgeDetectionState = rememberUpdatedState(enableEdgeDetection)

    LaunchedEffect(flashState, capture, cameraControl) {
        capture.flashMode = when (flashState) {
            1 -> ImageCapture.FLASH_MODE_ON
            2 -> ImageCapture.FLASH_MODE_OFF
            3 -> ImageCapture.FLASH_MODE_OFF
            else -> ImageCapture.FLASH_MODE_AUTO
        }
        cameraControl?.enableTorch(flashState == 3)
    }
    DisposableEffect(lifecycleOwner, capture) {
        val disposed = java.util.concurrent.atomic.AtomicBoolean(false)
        var provider: ProcessCameraProvider? = null
        val executor = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        var lastAnalysis = 0L
        val barcodeInFlight = AtomicBoolean(false)
        val barcodeScanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).build()
        )
        analysis.setAnalyzer(executor) { image ->
            if (barcodeModeState.value) {
                val now = SystemClock.elapsedRealtime()
                if (disposed.get() || now - lastAnalysis < 450 || !barcodeInFlight.compareAndSet(false, true)) {
                    image.close()
                    return@setAnalyzer
                }
                lastAnalysis = now
                val mediaImage = image.image
                if (mediaImage == null) {
                    barcodeInFlight.set(false)
                    image.close()
                    return@setAnalyzer
                }
                try {
                    barcodeScanner.process(InputImage.fromMediaImage(mediaImage, image.imageInfo.rotationDegrees))
                        .addOnSuccessListener { barcodes ->
                            val values = barcodes.mapNotNull { barcode ->
                                barcode.rawValue?.takeIf(String::isNotBlank)?.let { value ->
                                    val format = when (barcode.format) {
                                        Barcode.FORMAT_QR_CODE -> "QR Code"
                                        Barcode.FORMAT_AZTEC -> "Aztec"
                                        Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
                                        Barcode.FORMAT_PDF417 -> "PDF417"
                                        Barcode.FORMAT_CODABAR -> "Codabar"
                                        Barcode.FORMAT_CODE_128 -> "Code 128"
                                        Barcode.FORMAT_CODE_39 -> "Code 39"
                                        Barcode.FORMAT_CODE_93 -> "Code 93"
                                        Barcode.FORMAT_EAN_8 -> "EAN-8"
                                        Barcode.FORMAT_EAN_13 -> "EAN-13"
                                        Barcode.FORMAT_ITF -> "ITF"
                                        Barcode.FORMAT_UPC_A -> "UPC-A"
                                        Barcode.FORMAT_UPC_E -> "UPC-E"
                                        else -> "Barcode"
                                    }
                                    CameraBarcodeResult(value, format)
                                }
                            }.distinctBy { it.value }
                            if (values.isNotEmpty()) ContextCompat.getMainExecutor(context).execute {
                                if (!disposed.get()) barcodeCallback.value(values)
                            }
                        }
                        .addOnCompleteListener {
                            barcodeInFlight.set(false)
                            image.close()
                        }
                } catch (_: Exception) {
                    barcodeInFlight.set(false)
                    image.close()
                }
                return@setAnalyzer
            }
            try {
                val now = SystemClock.elapsedRealtime()
                if (!disposed.get() && now - lastAnalysis >= 650) {
                    lastAnalysis = now
                    val width = image.width
                    val height = image.height
                    val rowStride = image.planes[0].rowStride

                    if (bookModeState.value) {
                        val buffer = image.planes[0].buffer
                        val data = ByteArray(buffer.remaining())
                        buffer.get(data)
                        val upright = uprightLuma(data, width, height, rowStride, image.imageInfo.rotationDegrees)
                        val detectedBook = DocumentEdges.detectBookLuminance(upright.bytes, upright.width, upright.height, upright.width, twoPagesState.value)
                        ContextCompat.getMainExecutor(context).execute {
                            if (!disposed.get()) {
                                val viewWidth = previewView.width.coerceAtLeast(1).toFloat()
                                val viewHeight = previewView.height.coerceAtLeast(1).toFloat()
                                val scale = max(viewWidth / upright.width, viewHeight / upright.height)
                                fun mapPoint(point: Pair<Float, Float>): Pair<Float, Float> =
                                    ((point.first * upright.width * scale - (upright.width * scale - viewWidth) / 2f) / viewWidth) to
                                        ((point.second * upright.height * scale - (upright.height * scale - viewHeight) / 2f) / viewHeight)
                                val mapped = detectedBook.copy(
                                    leftCorners = detectedBook.leftCorners?.map(::mapPoint),
                                    rightCorners = detectedBook.rightCorners?.map(::mapPoint),
                                    singleCorners = detectedBook.singleCorners?.map(::mapPoint),
                                    spineX = mapPoint(detectedBook.spineX to 0.5f).first
                                )
                                bookCallback.value(mapped)
                            }
                        }
                    } else if (edgeDetectionState.value) {
                        val buffer = image.planes[0].buffer
                        val data = ByteArray(buffer.remaining())
                        buffer.get(data)
                        val raw = PageBoundaryDetector.detect(data, width, height, rowStride)
                        val rotation = image.imageInfo.rotationDegrees
                        val rotatedWidth = if (rotation % 180 == 0) width else height
                        val rotatedHeight = if (rotation % 180 == 0) height else width
                        ContextCompat.getMainExecutor(context).execute {
                            if (!disposed.get()) {
                                val viewWidth = previewView.width.coerceAtLeast(1).toFloat()
                                val viewHeight = previewView.height.coerceAtLeast(1).toFloat()
                                val scale = max(viewWidth / rotatedWidth, viewHeight / rotatedHeight)
                                val points = raw?.map { (x, y) ->
                                    val rotated = when (rotation) {
                                        90 -> 1f - y to x
                                        180 -> 1f - x to 1f - y
                                        270 -> y to 1f - x
                                        else -> x to y
                                    }
                                    ((rotated.first * rotatedWidth * scale - (rotatedWidth * scale - viewWidth) / 2) / viewWidth) to
                                        ((rotated.second * rotatedHeight * scale - (rotatedHeight * scale - viewHeight) / 2) / viewHeight)
                                }?.takeIf { points -> points.all { it.first in 0f..1f && it.second in 0f..1f } }
                                val first = points?.indices?.minByOrNull { points[it].first + points[it].second } ?: 0
                                edgesCallback.value(points?.let { list -> list.indices.map { list[(it + first) % list.size] } })
                            }
                        }
                    }
                }
            } catch (failure: Exception) {
                if (!disposed.get()) Log.w(CAMERA_ANALYSIS_TAG, "Could not analyze camera frame.", failure)
            } finally { image.close() }
        }
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!disposed.get()) {
                try {
                    provider = future.get()
                    capture.targetRotation = previewView.display?.rotation ?: android.view.Surface.ROTATION_0
                    val camera = provider?.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
                    cameraControl = camera?.cameraControl
                    previewView.setOnTouchListener { _, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                            camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
                            previewView.performClick()
                        }
                        true
                    }
                    readyCallback.value(true)
                } catch (error: Exception) {
                    readyCallback.value(false)
                    errorCallback.value(error.localizedMessage ?: "The camera could not be opened.")
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed.set(true)
            cameraControl = null
            analysis.clearAnalyzer()
            barcodeScanner.close()
            provider?.unbind(preview, capture, analysis)
            executor.shutdown()
            readyCallback.value(false)
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier.fillMaxSize())
}
