package com.aroet.aroscan.feature.idcard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.aroet.aroscan.feature.editor.EditorScreen
@Composable
fun IdCardPreviewScreen(docId: String, onNavigateBack: () -> Unit, onSaveComplete: (String, String, Int) -> Unit, modifier: Modifier = Modifier) {
    EditorScreen(docId, onNavigateBack, { onSaveComplete(it, "ID Cards", 1) }, modifier)
}
