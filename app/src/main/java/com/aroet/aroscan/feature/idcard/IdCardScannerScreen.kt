package com.aroet.aroscan.feature.idcard
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.aroet.aroscan.feature.scanner.ScannerScreen
@Composable
fun IdCardScannerScreen(onNavigateBack: () -> Unit, onCompleteIdScan: (String) -> Unit, modifier: Modifier = Modifier) {
    ScannerScreen("ID_CARDS", onNavigateBack, { id, _ -> onCompleteIdScan(id) }, modifier)
}
