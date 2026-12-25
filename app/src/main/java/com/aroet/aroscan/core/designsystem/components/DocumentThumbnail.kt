package com.aroet.aroscan.core.designsystem.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DocumentThumbnail(path: String?) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { path?.let { BitmapFactory.decodeFile(it) } }
    }
    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), "Scanned document thumbnail", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    } else {
        Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
