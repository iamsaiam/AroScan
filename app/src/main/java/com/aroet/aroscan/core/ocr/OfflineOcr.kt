package com.aroet.aroscan.core.ocr

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object OfflineOcr {
    suspend fun extract(context: Context, bitmap: Bitmap, languages: String): String = withContext(Dispatchers.IO) {
        if (languages == "eng") return@withContext OcrEngine.extractTextFromBitmap(bitmap).fullText
        val root = File(context.filesDir, "tesseract")
        val directory = File(root, "tessdata").apply { check(mkdirs() || isDirectory) }
        val names = languages.split("+")
        require(names.isNotEmpty() && names.all { Regex("[a-z_]{3,16}").matches(it) }) { "Use Tesseract language codes, for example eng or ben+eng." }
        names.forEach { name ->
            val file = File(directory, "$name.traineddata")
            if (!file.isFile) {
                try {
                    val pending = File(directory, "$name.pending")
                    context.assets.open("tessdata/$name.traineddata").use { source -> pending.outputStream().use { source.copyTo(it) } }
                    check(pending.renameTo(file))
                } catch (failure: Exception) {
                    throw IllegalStateException("Install the $name OCR language model from Tools first.", failure)
                }
            }
        }
        val engine = TessBaseAPI()
        try {
            check(engine.init(root.absolutePath, languages)) { "The OCR language model could not be loaded." }
            engine.setImage(bitmap)
            engine.getUTF8Text().orEmpty()
        } finally { engine.recycle() }
    }
}
