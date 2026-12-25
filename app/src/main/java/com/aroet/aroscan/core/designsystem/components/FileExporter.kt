package com.aroet.aroscan.core.designsystem.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ExportRequest(val name: String, val mime: String)

class DocumentExportContract : ActivityResultContract<ExportRequest, Uri?>() {
    override fun createIntent(context: Context, input: ExportRequest): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = input.mime
        putExtra(Intent.EXTRA_TITLE, input.name)
    }
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = if (resultCode == Activity.RESULT_OK) intent?.data else null
}

@Composable
fun rememberFileExporter(): (File, String, String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(DocumentExportContract()) { uri ->
        val selectedPath = path
        if (uri != null && selectedPath != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("The destination could not be opened.")
                    output.use { destination -> File(selectedPath).inputStream().use { it.copyTo(destination) } }
                }
                Toast.makeText(context, "File saved.", Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { Toast.makeText(context, error.localizedMessage ?: "Export failed.", Toast.LENGTH_LONG).show() }
        }
    }
    return { file, name, mime ->
        path = file.absolutePath
        launcher.launch(ExportRequest(name.replace('/', '_').replace('\\', '_'), mime))
    }
}
