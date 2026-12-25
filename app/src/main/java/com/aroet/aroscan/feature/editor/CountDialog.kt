package com.aroet.aroscan.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.min
import kotlinx.coroutines.launch

fun drawCount(bitmap: Bitmap, points: List<Pair<Float, Float>>): Bitmap {
    val output = bitmap.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = AndroidCanvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val radius = bitmap.width * 0.025f
    points.forEachIndexed { index, point ->
        paint.color = android.graphics.Color.rgb(15, 110, 150)
        canvas.drawCircle(point.first * bitmap.width, point.second * bitmap.height, radius, paint)
        paint.color = android.graphics.Color.WHITE; paint.textSize = radius; paint.textAlign = Paint.Align.CENTER
        canvas.drawText((index + 1).toString(), point.first * bitmap.width, point.second * bitmap.height + radius * 0.35f, paint)
    }
    return output
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CountDialog(bitmap: Bitmap, onDismiss: () -> Unit, onApply: (List<Pair<Float, Float>>) -> Unit) {
    var points by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(points)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(topBar = { TopAppBar(title = { Text("Count: " + points.size) }, navigationIcon = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }, actions = { TextButton(onClick = { onApply(points) }) { Text("Apply") } }) }, bottomBar = {
            Row(Modifier.navigationBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Review the count. Tap objects to add markers; tap markers to remove them.")
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try { points = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.aroet.aroscan.core.scanning.ObjectCounter.detect(bitmap) } }
                            finally { busy = false }
                        }
                    }) { Text(if (busy) "Detecting…" else "Detect on plain background") }
                }
                TextButton(onClick = { points = points.dropLast(1) }) { Text("Undo") }
            }
        }) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
                val ratio = bitmap.width.toFloat() / bitmap.height
                val width = min(maxWidth.value, maxHeight.value * ratio).dp
                Box(Modifier.size(width, (width.value / ratio).dp).align(Alignment.Center).background(Color.White)) {
                    Image(bitmap.asImageBitmap(), "Objects to count", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures { point ->
                            val normalized = point.x / size.width to point.y / size.height
                            val nearby = current.indexOfFirst { (Offset(it.first * size.width, it.second * size.height) - point).getDistance() < 24.dp.toPx() }
                            points = if (nearby >= 0) current.filterIndexed { index, _ -> index != nearby } else current + normalized
                        }
                    }) {
                        points.forEach { drawCircle(Color.Cyan.copy(alpha = 0.8f), 10.dp.toPx(), Offset(it.first * size.width, it.second * size.height)) }
                    }
                }
            }
        }
    }
}
