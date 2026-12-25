package com.aroet.aroscan.core.designsystem.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

enum class AroBrandTheme(
    val id: String,
    val title: String,
    val primaryAccent: Color,
    val secondaryHighlight: Color,
    val subtleContainer: Color,
    val description: String
) {
    TITANIUM_MINIMAL(
        id = "titanium_minimal",
        title = "Titanium",
        primaryAccent = Color(0xFFE5E5EA),
        secondaryHighlight = Color(0xFF38BDF8),
        subtleContainer = Color(0xFF1C1C1E),
        description = "Brushed titanium neutrals with precise cyan accents"
    )
}

val LocalAroBrandTheme = compositionLocalOf { AroBrandTheme.TITANIUM_MINIMAL }
