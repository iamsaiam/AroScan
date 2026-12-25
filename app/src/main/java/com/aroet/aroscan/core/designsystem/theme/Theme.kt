package com.aroet.aroscan.core.designsystem.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable
fun AroScannerTheme(
    brandTheme: AroBrandTheme = AroBrandTheme.TITANIUM_MINIMAL,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val accent = brandTheme.primaryAccent
    val highlight = brandTheme.secondaryHighlight
    val lightHighlight = Color(0xFF0369A1)
    val darkHighlightContainer = Color(0xFF103144)
    val lightHighlightContainer = Color(0xFFDDF2FC)
    val lightPrimaryContainer = Color(0xFFE3E8EE)
    val lightOnPrimaryContainer = Color(0xFF075985)
    val darkOnPrimary = Color(0xFF000000)
    val darkOnSecondary = Color(0xFF06131A)

    val lightColorScheme = lightColorScheme(
        primary = TitaniumAccentDark,
        onPrimary = Color.White,
        primaryContainer = lightPrimaryContainer,
        onPrimaryContainer = lightOnPrimaryContainer,
        secondary = lightHighlight,
        onSecondary = Color.White,
        secondaryContainer = lightHighlightContainer,
        onSecondaryContainer = Color(0xFF0C4A6E),
        tertiary = Color(0xFF525A63),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE9ECEF),
        onTertiaryContainer = Color(0xFF343A40),
        error = ErrorRed,
        background = SoftWhite,
        onBackground = PrimaryDark,
        surface = SurfaceLight,
        onSurface = PrimaryDark,
        surfaceVariant = SurfaceVariantLight,
        onSurfaceVariant = SecondaryTextLight,
        outline = BorderLight,
        outlineVariant = Color(0xFFD1D5DB),
        surfaceTint = TitaniumAccentDark
    )

    val darkColorScheme = darkColorScheme(
        primary = accent,
        onPrimary = darkOnPrimary,
        primaryContainer = brandTheme.subtleContainer,
        onPrimaryContainer = highlight,
        secondary = highlight,
        onSecondary = darkOnSecondary,
        secondaryContainer = darkHighlightContainer,
        onSecondaryContainer = Color(0xFFD6F2FF),
        tertiary = TitaniumAccent,
        onTertiary = Color(0xFF151515),
        tertiaryContainer = Color(0xFF292A2D),
        onTertiaryContainer = Color(0xFFE5E5EA),
        error = Color(0xFFFF6B6B),
        background = Color(0xFF000000),
        onBackground = Color.White,
        surface = SurfaceDark,
        onSurface = Color.White,
        surfaceVariant = SurfaceVariantDark,
        onSurfaceVariant = SecondaryTextDark,
        outline = BorderDark,
        outlineVariant = Color(0xFF3A3A3D),
        surfaceTint = accent
    )

    val colorScheme = if (darkTheme) darkColorScheme else lightColorScheme
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalAroBrandTheme provides brandTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = Shapes,
            content = content
        )
    }
}
