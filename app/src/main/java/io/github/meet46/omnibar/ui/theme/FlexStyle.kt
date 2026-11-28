package io.github.meet46.omnibar.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.meet46.omnibar.R

/**
 * Bar style "Flex": the bar in the Pixel / Material 3 Expressive
 * mood. Google Sans Flex (SIL OFL 1.1, license in assets/licenses), tonal wallpaper colours,
 * borderless chips and card, a springier open. Glass and Obsidian are untouched by it.
 */
@OptIn(ExperimentalTextApi::class)
private fun flexWeight(weight: FontWeight, round: Float = 0f) = Font(
    resId = R.font.google_sans_flex,
    weight = weight,
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight.weight),
        FontVariation.Setting("ROND", round),
    ),
)

val FlexFont = FontFamily(
    flexWeight(FontWeight.Normal),
    flexWeight(FontWeight.Medium),
    flexWeight(FontWeight.SemiBold),
    flexWeight(FontWeight.Bold),
    flexWeight(FontWeight.ExtraBold),
)

/** Math results and counts on Flex: rounded and a little heavier, like Pixel's numbers. */
private val FlexNumbersFont = FontFamily(flexWeight(FontWeight.SemiBold, round = 100f))

/** The bar's text in its style's font (Flex: Google Sans Flex); Glass and Obsidian get the style back unchanged. */
val TextStyle.inBar: TextStyle
    @Composable @ReadOnlyComposable
    get() = LocalBarPalette.current.type(this)

internal object FlexPalette {

    private const val PRIMARY_CHROMA = 40f
    private const val NEUTRAL_CHROMA = 6f
    private const val NEUTRAL_VARIANT_CHROMA = 12f
    private const val SECONDARY_CHROMA = 18f
    private const val TERTIARY_CHROMA = 34f
    /** No colourful wallpaper: Pixel's default blue. */
    private const val DEFAULT_HUE = 285f
    private const val DEFAULT_CHROMA = 40f
    private const val CARD_ALPHA = 0.94f
    private const val DIVIDER_ALPHA = 0.10f
    private const val STATUS_ALPHA_DARK = 0.22f
    private const val STATUS_ALPHA_LIGHT = 0.16f
    private const val SHIMMER_DARK = 0.08f
    private const val SHIMMER_LIGHT = 0.40f

    val cardShape = RoundedCornerShape(28.dp)

    fun of(dark: Boolean, seed: WallpaperScheme.Seed?): BarPalette {
        val hue = seed?.hue ?: DEFAULT_HUE
        val accentHue = seed?.accentHue ?: (DEFAULT_HUE + 60f)
        val chroma = minOf(seed?.chroma ?: DEFAULT_CHROMA, PRIMARY_CHROMA)
        fun p(t: Float) = WallpaperScheme.tone(t, chroma, hue)
        fun s(t: Float) = WallpaperScheme.tone(t, SECONDARY_CHROMA, hue)
        fun ter(t: Float) = WallpaperScheme.tone(t, TERTIARY_CHROMA, accentHue)
        fun n(t: Float) = WallpaperScheme.tone(t, NEUTRAL_CHROMA, hue)
        fun nv(t: Float) = WallpaperScheme.tone(t, NEUTRAL_VARIANT_CHROMA, hue)

        val card = if (dark) n(12f) else n(96f)
        val inner = if (dark) n(22f) else n(90f)
        val textPrimary = if (dark) n(92f) else n(10f)
        val textSecondary = if (dark) nv(78f) else nv(30f)
        val accent = if (dark) p(80f) else p(40f)
        val action = if (dark) PillColors(p(30f), null, p(90f), p(90f)) else PillColors(p(90f), null, p(10f), p(30f))
        val quick = if (dark) PillColors(ter(30f), null, ter(90f), ter(90f)) else PillColors(ter(90f), null, ter(10f), ter(30f))
        val neutral = if (dark) PillColors(s(30f), null, s(90f), s(80f)) else PillColors(s(90f), null, s(10f), s(30f))
        val success = if (dark) OmniColors.success else GlassFixed.successLight
        val warning = if (dark) OmniColors.warning else GlassFixed.warningLight
        val danger = if (dark) OmniColors.danger else GlassFixed.dangerLight
        val statusAlpha = if (dark) STATUS_ALPHA_DARK else STATUS_ALPHA_LIGHT
        return BarPalette(
            glass = false,
            dark = dark,
            cardShape = cardShape,
            cardColor = card.copy(alpha = CARD_ALPHA),
            cardColorOpaque = card,
            cardAlpha = 1f,
            cardFallbackAlpha = 1f,
            inner = inner,
            innerBorder = null,
            innerFocusBorder = accent,
            divider = textPrimary.copy(alpha = DIVIDER_ALPHA),
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            textTertiary = textSecondary.copy(alpha = GlassFixed.TERTIARY_ALPHA),
            accent = accent,
            action = action,
            quick = quick,
            neutral = neutral,
            successContainer = success.copy(alpha = statusAlpha),
            successContent = success,
            warningContainer = warning.copy(alpha = statusAlpha),
            warningContent = warning,
            dangerContainer = danger.copy(alpha = statusAlpha),
            dangerContent = danger,
            shimmerBase = inner,
            shimmerHighlight = Color.White.copy(alpha = if (dark) SHIMMER_DARK else SHIMMER_LIGHT),
            numbers = TextStyle(
                fontFamily = FlexNumbersFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                fontFeatureSettings = "tnum",
                color = textPrimary,
            ),
            launchContainer = action.container,
            launchContent = action.label,
            font = FlexFont,
            tonalChips = true,
            cardBorder = false,
            expressive = true,
        )
    }
}
