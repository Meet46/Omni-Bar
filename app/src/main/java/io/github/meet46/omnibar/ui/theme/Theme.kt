package io.github.meet46.omnibar.ui.theme

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

private val OmniSelectionColors = TextSelectionColors(
    handleColor = OmniColors.accent,
    backgroundColor = OmniColors.selection,
)

/**
 * The bar palette for [style], following the system light/dark theme and (Glass, API 31+)
 * the wallpaper colours. Re-read when the configuration changes (theme or wallpaper).
 */
@Composable
fun rememberBarPalette(style: BarStyle): BarPalette {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(style, dark, configuration) {
        BarPalette.of(
            style,
            dark,
            if (style == BarStyle.Glass) DynamicTones.read(context) else null,
            if (style == BarStyle.Flex) WallpaperScheme.seed(context) else null,
        )
    }
}

/** Provides [palette] to the bar components (and its cursor / selection handle colours). */
@Composable
fun ProvideBarPalette(palette: BarPalette, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalBarPalette provides palette,
        LocalTextSelectionColors provides palette.selectionColors,
        content = content,
    )
}

/**
 * Dark-only Omni-Bar theme: no dynamic color, no ripples (presses use a spring scale),
 * accent selection handles, and reduced-motion detection.
 */
@Composable
fun OmniBarTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { OmniMotion.isReducedMotion(context) }
    MaterialTheme(
        colorScheme = OmniColorScheme,
        typography = OmniMaterialTypography,
    ) {
        CompositionLocalProvider(
            LocalRippleConfiguration provides null,
            LocalTextSelectionColors provides OmniSelectionColors,
            LocalReducedMotion provides reducedMotion,
            content = content,
        )
    }
}
