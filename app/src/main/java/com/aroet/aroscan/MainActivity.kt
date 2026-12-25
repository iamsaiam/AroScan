package com.aroet.aroscan

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import com.aroet.aroscan.core.designsystem.theme.AroScannerTheme
import com.aroet.aroscan.core.designsystem.theme.ThemeViewModel
import com.aroet.aroscan.navigation.AroNavHost

class MainActivity : ComponentActivity() {
    private var externalPdfUri by mutableStateOf<Uri?>(null)
    private var externalPdfRequestId by mutableIntStateOf(0)

    private fun capturePdfIntent(intent: Intent?) {
        intent ?: return
        val uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> sharedStreamUri(intent)
            else -> null
        } ?: return
        val mime = intent.type ?: contentResolver.getType(uri)
        if (mime == "application/pdf" || mime == "application/x-pdf" || uri.toString().endsWith(".pdf", true)) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            externalPdfUri = uri
            externalPdfRequestId++
        }
    }


    @Suppress("DEPRECATION")
    private fun sharedStreamUri(intent: Intent): Uri? {
        val extraUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        }
        return extraUri ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        capturePdfIntent(intent)
        enableEdgeToEdge()

        setContent {
            val themeViewModel: ThemeViewModel = viewModel()
            val activeBrandTheme by themeViewModel.activeBrandTheme.collectAsState()
            val appearance by themeViewModel.appearance.collectAsState()

            AroScannerTheme(brandTheme = activeBrandTheme, darkTheme = when (appearance) {
                "dark" -> true
                "light" -> false
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }) {
                val navController = rememberNavController()
                AroNavHost(
                    navController = navController,
                    themeViewModel = themeViewModel,
                    externalPdfUri = externalPdfUri,
                    externalPdfRequestId = externalPdfRequestId
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        capturePdfIntent(intent)
    }
}
