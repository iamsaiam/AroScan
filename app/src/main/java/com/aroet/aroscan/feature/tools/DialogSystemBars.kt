package com.aroet.aroscan.feature.tools

import android.graphics.Color
import android.os.Build
import android.view.Window

/** Keep legacy dialogs edge-to-edge before Android 15, where the system handles transparent bars. */
@Suppress("DEPRECATION")
internal fun Window.setTransparentSystemBarColors() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
    }
}
