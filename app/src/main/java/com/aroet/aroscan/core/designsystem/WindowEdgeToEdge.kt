package com.aroet.aroscan.core.designsystem

import android.os.Build
import android.view.View
import android.view.Window
import androidx.core.view.WindowCompat

/** Configures transparent dialog system bars while avoiding deprecated setters on Android 15+. */
fun Window.applyAroEdgeToEdge(view: View, lightSystemBarIcons: Boolean) {
    WindowCompat.setDecorFitsSystemWindows(this, false)
    setBackgroundDrawableResource(android.R.color.transparent)
    if (Build.VERSION.SDK_INT < 35) setLegacyTransparentSystemBarColors()
    WindowCompat.getInsetsController(this, view).apply {
        isAppearanceLightStatusBars = lightSystemBarIcons
        isAppearanceLightNavigationBars = lightSystemBarIcons
    }
}

@Suppress("DEPRECATION")
private fun Window.setLegacyTransparentSystemBarColors() {
    statusBarColor = android.graphics.Color.TRANSPARENT
    navigationBarColor = android.graphics.Color.TRANSPARENT
}
