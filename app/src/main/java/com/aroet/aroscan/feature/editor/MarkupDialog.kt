package com.aroet.aroscan.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.min

data class InkStroke(val points: List<Pair<Float, Float>>, val color: Int, val width: Float)

fun drawMarkup(bitmap: Bitmap, strokes: List<InkStroke>): Bitmap {
    val output = bitmap.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(output)
    strokes.forEach { stroke ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.color
            strokeWidth = output.width * stroke.width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        stroke.points.zipWithNext().forEach { (first, second) ->
            canvas.drawLine(first.first * output.width, first.second * output.height,
                second.first * output.width, second.second * output.height, paint)
        }
        stroke.points.firstOrNull()?.let { canvas.drawCircle(it.first * output.width, it.second * output.height, paint.strokeWidth / 2, paint) }
    }
    return output
}

fun drawTextMarkup(bitmap: Bitmap, text: String): Bitmap {
    val output = bitmap.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        textSize = (output.width * .045f).coerceIn(24f, 96f)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val maxWidth = output.width * .84f
    val lines = mutableListOf<String>()
    text.lines().forEach { paragraph ->
        var line = ""
        paragraph.split(Regex("\\s+")).forEach { word ->
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                lines += line
                line = word
            } else line = candidate
        }
        if (line.isNotBlank()) lines += line
    }
    val lineHeight = paint.textSize * 1.25f
    val firstBaseline = output.height * .5f - (lines.size - 1) * lineHeight / 2f
    lines.forEachIndexed { index, line ->
        val y = firstBaseline + index * lineHeight
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (output.width * .006f).coerceAtLeast(2f)
        paint.color = android.graphics.Color.WHITE
        canvas.drawText(line, output.width / 2f, y, paint)
        paint.style = Paint.Style.FILL
        paint.color = android.graphics.Color.BLACK
        canvas.drawText(line, output.width / 2f, y, paint)
    }
    return output
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarkupDialog(bitmap: Bitmap, onDismiss: () -> Unit, onApply: (List<InkStroke>, String) -> Unit, eraseMode: Boolean = false, smudgeMode: Boolean = false) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("scanner_settings", android.content.Context.MODE_PRIVATE) }
    var strokes by remember { mutableStateOf<List<InkStroke>>(emptyList()) }
    var color by remember { mutableIntStateOf(android.graphics.Color.BLACK) }
    var width by remember { mutableFloatStateOf(if (eraseMode || smudgeMode) 0.035f else 0.008f) }
    var eraseTool by rememberSaveable { mutableStateOf("Magic") }
    var showEraseTutorial by rememberSaveable { mutableStateOf(eraseMode && !preferences.getBoolean("smart_erase_tutorial_seen", false)) }
    val currentStrokes by rememberUpdatedState(strokes)
    val currentColor by rememberUpdatedState(color)
    val currentWidth by rememberUpdatedState(width)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(if (eraseMode) "Smart Erase" else when { smudgeMode -> "Smudge"; else -> "Draw, highlight or redact" }) },
                        navigationIcon = { TextButton(onClick = onDismiss) { Text("Cancel") } },
                        actions = { TextButton(enabled = strokes.isNotEmpty(), onClick = { onApply(strokes, eraseTool) }) { Text(if (eraseMode) "Save" else "Apply") } }
                    )
                },
                bottomBar = {
                    if (eraseMode) {
                        Column(Modifier.fillMaxWidth().navigationBarsPadding().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text("Brush over the unwanted mark", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Stroke", modifier = Modifier.width(62.dp), style = MaterialTheme.typography.labelLarge)
                                Slider(value = width, onValueChange = { width = it }, valueRange = 0.012f..0.075f, modifier = Modifier.weight(1f))
                                TextButton(enabled = strokes.isNotEmpty(), onClick = { strokes = strokes.dropLast(1) }) { Text("Undo") }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                                EraseToolButton("Magic", Icons.Default.AutoFixHigh, eraseTool == "Magic") { eraseTool = "Magic" }
                                EraseToolButton("Handwriting", Icons.Default.Gesture, eraseTool == "Handwriting") { eraseTool = "Handwriting" }
                                EraseToolButton("Text", Icons.Default.TextFields, eraseTool == "Text") { eraseTool = "Text" }
                            }
                        }
                    } else {
                        Column(Modifier.navigationBarsPadding().padding(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!smudgeMode) {
                                    TextButton(onClick = { color = android.graphics.Color.BLACK; width = 0.008f }) { Text("Pen") }
                                    TextButton(onClick = { color = 0x66FFFF00; width = 0.04f }) { Text("Highlight") }
                                    TextButton(onClick = { color = android.graphics.Color.BLACK; width = 0.045f }) { Text("Redact") }
                                }
                                TextButton(enabled = strokes.isNotEmpty(), onClick = { strokes = strokes.dropLast(1) }) { Text("Undo") }
                            }
                            Slider(value = width, onValueChange = { width = it }, valueRange = 0.002f..0.08f)
                        }
                    }
                }
            ) { padding ->
                BoxWithConstraints(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                    val ratio = bitmap.width.toFloat() / bitmap.height
                    val displayWidth = min(maxWidth.value, maxHeight.value * ratio).dp
                    Box(Modifier.size(displayWidth, (displayWidth.value / ratio).dp).align(Alignment.Center).background(Color.White)) {
                        Image(bitmap.asImageBitmap(), "Document", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        ComposeCanvas(Modifier.fillMaxSize().pointerInput(Unit) {
                            detectDragGestures(onDragStart = { point ->
                                strokes = currentStrokes + InkStroke(listOf(point.x / size.width to point.y / size.height), currentColor, currentWidth)
                            }, onDrag = { change, _ ->
                                change.consume()
                                val last = currentStrokes.lastOrNull()
                                if (last != null) strokes = currentStrokes.dropLast(1) + last.copy(points = last.points +
                                    ((change.position.x / size.width).coerceIn(0f, 1f) to (change.position.y / size.height).coerceIn(0f, 1f)))
                            })
                        }) {
                            strokes.forEach { stroke ->
                                stroke.points.zipWithNext().forEach { (first, second) ->
                                    drawLine(Color(0xCC00BFA5), Offset(first.first * size.width, first.second * size.height),
                                        Offset(second.first * size.width, second.second * size.height), size.width * stroke.width,
                                        cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                }
                                stroke.points.firstOrNull()?.let { point -> drawCircle(Color(0xCC00BFA5), size.width * stroke.width / 2, Offset(point.first * size.width, point.second * size.height)) }
                            }
                        }
                    }
                }
            }
            if (showEraseTutorial && eraseMode) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .64f)), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.padding(28.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF292A2D)).padding(horizontal = 28.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("Swipe to erase with your finger", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                        Icon(Icons.Default.Gesture, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(52.dp))
                        Button(onClick = {
                            showEraseTutorial = false
                            preferences.edit().putBoolean("smart_erase_tutorial_seen", true).apply()
                        }) { Text("Got it") }
                    }
                }
            }
        }
    }
}

@Composable
private fun EraseToolButton(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) tint.copy(alpha = .12f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(23.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
