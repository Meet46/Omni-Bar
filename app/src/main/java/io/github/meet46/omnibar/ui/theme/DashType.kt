package io.github.meet46.omnibar.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

/**
 * The dashboard's text: [OmniType]'s styles in the dashboard's font and text colours. With [DashColors.Classic] (or the dark wallpaper dashboard) every style
 * is exactly [OmniType]'s; bar style Flex switches the font to Google Sans Flex and, in light
 * mode, the text to dark tones. Read it with [DashText] inside dashboard composables.
 */
@Immutable
class DashType(private val colors: DashColors) {

    private fun TextStyle.dash(): TextStyle {
        val recoloured = when (color) {
            OmniColors.textPrimary -> copy(color = colors.textPrimary)
            OmniColors.textSecondary -> copy(color = colors.textSecondary)
            OmniColors.textTertiary -> copy(color = colors.textTertiary)
            else -> this
        }
        val font = colors.font
        return if (font != null && fontFamily != androidx.compose.ui.text.font.FontFamily.Monospace) recoloured.copy(fontFamily = font) else recoloured
    }

    val displayTitle = OmniType.displayTitle.dash()
    val largeTitle = OmniType.largeTitle.dash()
    val cardTitle = OmniType.cardTitle.dash()
    val body = OmniType.body.dash()
    val rowTitle = OmniType.rowTitle.dash()
    val rowCaption = OmniType.rowCaption.dash()
    val caption = OmniType.caption.dash()
    val sectionLabel = OmniType.sectionLabel.dash()
    val button = OmniType.button.dash()
    val buttonSecondary = OmniType.buttonSecondary.dash()
    val statusPill = OmniType.statusPill.dash()
    val input = OmniType.input.dash()
    val chip = OmniType.chip.dash()
    val mono = OmniType.mono.dash()

    val primary: Color get() = colors.textPrimary
    val secondary: Color get() = colors.textSecondary
    val tertiary: Color get() = colors.textTertiary
    val success: Color get() = colors.success
    val warning: Color get() = colors.warning
}

val LocalDashType = staticCompositionLocalOf { DashType(DashColors.Classic) }

/** The dashboard's text styles and colours (see [DashType]). */
val DashText: DashType
    @Composable @ReadOnlyComposable
    get() = LocalDashType.current
