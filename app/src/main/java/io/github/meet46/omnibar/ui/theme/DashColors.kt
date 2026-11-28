package io.github.meet46.omnibar.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

/**
 * Omni Expressive colour roles for the dashboard and its building blocks. The dashboard provides [wallpaper] (Material You, dark); everywhere else
 * (the Ghost pill, the share screen) gets [Classic], which is exactly the original look.
 * Success / warning / danger stay the fixed tokens everywhere: their meaning never changes.
 */
@Immutable
data class DashColors(
    val background: Color,
    /** Grouped-list segments. */
    val card: Color,
    /** Text fields, command blocks, segmented track, unchecked switch track. */
    val field: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val sectionLabel: Color,
    /** Checked switch track. */
    val switchOn: Color,
    val switchOnThumb: Color,
    val switchOffThumb: Color,
    val switchOffBorder: Color,
    /** The header's slow colour glow (transparent in Classic). */
    val glowA: Color,
    val glowB: Color,
    /** Light dashboard (Flex in light mode): dark text, dark status-bar icons. */
    val light: Boolean = false,
    val textPrimary: Color = OmniColors.textPrimary,
    val textSecondary: Color = OmniColors.textSecondary,
    val textTertiary: Color = OmniColors.textTertiary,
    /** Status text ("Ready", notes): deeper shades on a light dashboard so they stay readable. */
    val success: Color = OmniColors.success,
    val warning: Color = OmniColors.warning,
    /** Dashboard font; null = Inter. Flex: Google Sans Flex, like the bar. */
    val font: FontFamily? = null,
) {
    companion object {
        val Classic = DashColors(
            background = OmniColors.bgBase,
            card = OmniColors.surfaceRaised,
            field = OmniColors.surfaceHigh,
            primary = OmniColors.accent,
            onPrimary = OmniColors.textPrimary,
            primaryContainer = OmniColors.tint(OmniColors.accent),
            onPrimaryContainer = OmniColors.accent,
            secondaryContainer = OmniColors.surfaceHigh,
            onSecondaryContainer = OmniColors.textPrimary,
            tertiary = OmniColors.warning,
            tertiaryContainer = OmniColors.tint(OmniColors.warning),
            onTertiaryContainer = OmniColors.warning,
            sectionLabel = OmniColors.textSecondary,
            switchOn = OmniColors.success,
            switchOnThumb = OmniColors.textPrimary,
            switchOffThumb = OmniColors.textPrimary,
            switchOffBorder = OmniColors.surfaceHigh,
            glowA = OmniColors.clear,
            glowB = OmniColors.clear,
        )

        private const val GLOW_A_ALPHA = 0.38f
        private const val GLOW_B_ALPHA = 0.30f

        /**
         * Bar style Flex: the dashboard looks like the Flex bar. It follows light / dark mode, in
         * Google Sans Flex, with tones from the wallpaper (Pixel blue for a grey one).
         */
        fun flex(context: Context, dark: Boolean): DashColors {
            val seed = WallpaperScheme.seed(context) ?: WallpaperScheme.DEFAULT_SEED
            val colors = if (dark) WallpaperScheme.dark(seed) else WallpaperScheme.light(seed)
            return colors.copy(font = FlexFont)
        }

        /**
         * The wallpaper's own colours; for a grey wallpaper, the system palette (API 31+, which
         * may be a monochrome preset); below API 31, the classic colours.
         */
        fun wallpaper(context: Context): DashColors =
            WallpaperScheme.read(context)
                ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) from(dynamicDarkColorScheme(context)) else Classic

        private fun from(s: ColorScheme) = DashColors(
            background = s.surfaceContainerLowest,
            card = s.surfaceContainer,
            field = s.surfaceContainerHighest,
            primary = s.primary,
            onPrimary = s.onPrimary,
            primaryContainer = s.primaryContainer,
            onPrimaryContainer = s.onPrimaryContainer,
            secondaryContainer = s.secondaryContainer,
            onSecondaryContainer = s.onSecondaryContainer,
            tertiary = s.tertiary,
            tertiaryContainer = s.tertiaryContainer,
            onTertiaryContainer = s.onTertiaryContainer,
            sectionLabel = s.primary,
            switchOn = s.primary,
            switchOnThumb = s.onPrimary,
            switchOffThumb = s.outline,
            switchOffBorder = s.outline,
            glowA = s.primary.copy(alpha = GLOW_A_ALPHA),
            glowB = s.tertiary.copy(alpha = GLOW_B_ALPHA),
        )
    }
}

val LocalDashColors = staticCompositionLocalOf { DashColors.Classic }
