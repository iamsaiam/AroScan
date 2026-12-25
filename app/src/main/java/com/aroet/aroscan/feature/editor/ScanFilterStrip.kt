package com.aroet.aroscan.feature.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aroet.aroscan.core.designsystem.theme.LocalAroBrandTheme
import com.aroet.aroscan.core.model.ScanFilter
import com.aroet.aroscan.core.scanning.ScanImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

@Composable
fun ScanFilterStrip(sourceUri: String, selectedId: Int, enabled: Boolean, onSelect: (ScanFilter) -> Unit,
    loadThumbnails: Boolean = true) {
    val context = LocalContext.current
    val accent = LocalAroBrandTheme.current.secondaryHighlight
    val filters = remember { listOf(ScanFilter.ORIGINAL, ScanFilter.LIGHTEN, ScanFilter.ENHANCE,
        ScanFilter.MAGIC_PRO, ScanFilter.NO_SHADOW, ScanFilter.BLACK_WHITE, ScanFilter.ECO, ScanFilter.GRAYSCALE) }
    val thumbnails = remember(sourceUri) { mutableStateMapOf<Int, Bitmap>() }
    LaunchedEffect(sourceUri, loadThumbnails) {
        if (!loadThumbnails) return@LaunchedEffect
        val images = try { withContext(Dispatchers.Default) {
            val source = ScanImageProcessor.load(context, Uri.parse(sourceUri), 180)
            try { filters.associate { it.id to ScanImageProcessor.filter(source, it) } }
            finally { source.recycle() }
        } } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyMap() }
        thumbnails.putAll(images)
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(filters, key = { it.id }) { filter ->
            val selected = filter.id == selectedId
            Column(Modifier.width(72.dp).clip(RoundedCornerShape(5.dp))
                .border(if (selected) 2.dp else 1.dp, if (selected) accent else Color(0xFF45454A), RoundedCornerShape(5.dp))
                .background(if (selected) accent.copy(alpha = .2f) else Color(0xFF232327))
                .semantics { this.selected = selected }
                .clickable(enabled = enabled) { onSelect(filter) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) {
                    thumbnails[filter.id]?.let { image ->
                        Image(image.asImageBitmap(), "${filter.title} preview", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                Text(filter.title, color = if (selected) accent else Color.White, fontSize = 10.sp, maxLines = 1,
                    modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
}
