package io.github.meet46.omnibar.ui.theme

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.meet46.omnibar.R

/** Bar look (dashboard "Bar style"). Flex: the Pixel-style look. */
enum class BarStyle { Glass, Flex, Obsidian }

/** Doto dot-matrix font (SIL OFL, license in assets/licenses). Numbers only, Glass only. */
@OptIn(ExperimentalTextApi::class)
val Doto = FontFamily(
    Font(
        resId = R.font.doto_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(DOTO_WEIGHT),
            FontVariation.Setting("ROND", DOTO_ROUNDNESS),
        ),
    ),
)

private const val DOTO_WEIGHT = 800
private const val DOTO_ROUNDNESS = 100f

/** Math result in the preview pill and counts ("Grab text · 12"), Glass only. */
val DotoNumbers = TextStyle(
    fontFamily = Doto,
    fontWeight = FontWeight.Bold,
    fontSize = 17.sp,
    fontFeatureSettings = "tnum",
)

/**
 * Wallpaper colours (Material You, API 31+): the accent1 / accent3 / neutral1 tonal palettes.
 * Null below API 31; the palette then uses the fixed tokens.
 */
@Immutable
data class DynamicTones(
    val accent1: Map<Int, Color>,
    val accent3: Map<Int, Color>,
    val neutral1: Map<Int, Color>,
) {
    fun a1(tone: Int) = accent1.getValue(tone)
    fun a3(tone: Int) = accent3.getValue(tone)
    fun n1(tone: Int) = neutral1.getValue(tone)

    companion object {
        private val TONES = listOf(50, 100, 200, 300, 600, 700, 800, 900)

        fun read(context: Context): DynamicTones? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) readApi31(context) else null

        @RequiresApi(Build.VERSION_CODES.S)
        private fun readApi31(context: Context): DynamicTones? = try {
            val accent1 = intArrayOf(
                android.R.color.system_accent1_50, android.R.color.system_accent1_100,
                android.R.color.system_accent1_200, android.R.color.system_accent1_300,
                android.R.color.system_accent1_600, android.R.color.system_accent1_700,
                android.R.color.system_accent1_800, android.R.color.system_accent1_900,
            )
            val accent3 = intArrayOf(
                android.R.color.system_accent3_50, android.R.color.system_accent3_100,
                android.R.color.system_accent3_200, android.R.color.system_accent3_300,
                android.R.color.system_accent3_600, android.R.color.system_accent3_700,
                android.R.color.system_accent3_800, android.R.color.system_accent3_900,
            )
            val neutral1 = intArrayOf(
                android.R.color.system_neutral1_50, android.R.color.system_neutral1_100,
                android.R.color.system_neutral1_200, android.R.color.system_neutral1_300,
                android.R.color.system_neutral1_600, android.R.color.system_neutral1_700,
                android.R.color.system_neutral1_800, android.R.color.system_neutral1_900,
            )
            fun map(ids: IntArray) = TONES.zip(ids.map { Color(context.getColor(it)) }).toMap()
            DynamicTones(map(accent1), map(accent3), map(neutral1))
        } catch (_: Exception) {
            null
        }
    }
}

/** Colours for one chip (or other tinted pill). [border] null = no border. */
@Immutable
data class PillColors(val container: Color, val border: Color?, val label: Color, val icon: Color)

/**
 * Every colour the bar uses, for one style + light/dark. Provided with [LocalBarPalette];
 * the default is Obsidian, which is exactly the original dark look.
 */
@Immutable
data class BarPalette(
    val glass: Boolean,
    val dark: Boolean,
    val cardShape: Shape,
    /** Obsidian: card fill (translucent / opaque). Glass: tint colour over the backdrop. */
    val cardColor: Color,
    val cardColorOpaque: Color,
    val cardAlpha: Float,
    val cardFallbackAlpha: Float,
    val inner: Color,
    val innerBorder: Color?,
    val innerFocusBorder: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    /** Cursor, focus, links, highlights, progress. */
    val accent: Color,
    val action: PillColors,
    val quick: PillColors,
    val neutral: PillColors,
    val successContainer: Color,
    val successContent: Color,
    val warningContainer: Color,
    val warningContent: Color,
    val dangerContainer: Color,
    val dangerContent: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
    /** Doto for numbers (Glass) or null (Inter, Obsidian). */
    val numbers: TextStyle?,
    /** Launch button on the dashboard. */
    val launchContainer: Color,
    val launchContent: Color,
    /** The bar's text font; null = each style's own (Inter). Flex: Google Sans Flex. */
    val font: FontFamily? = null,
    /** Chips filled with the action / quick / neutral tones, no border (Glass, Flex); Obsidian tints + hairline. */
    val tonalChips: Boolean = glass,
    /** Hairline + top highlight around the solid card (Obsidian); Flex has none. */
    val cardBorder: Boolean = !glass,
    /** Flex: a springier open and chips that pop in. */
    val expressive: Boolean = false,
) {
    /** [style] in this bar's font. */
    fun type(style: TextStyle): TextStyle = if (font == null) style else style.copy(fontFamily = font)

    val selectionColors = TextSelectionColors(handleColor = accent, backgroundColor = accent.copy(alpha = SELECTION_ALPHA))

    /** Chip colours from a [ChipUi] tint: action (accent/success/WhatsApp), quick (warning), neutral. */
    fun chip(tint: Color, iconTint: Color): PillColors = when {
        !tonalChips -> PillColors(OmniColors.tint(tint), OmniColors.hairline, OmniColors.textPrimary, iconTint)
        tint == OmniColors.warning -> quick
        tint == OmniColors.textSecondary -> neutral
        else -> action
    }

    val chipSuccess: PillColors
        get() = PillColors(successContainer, if (tonalChips) null else OmniColors.hairline, successContent, successContent)

    companion object {
        private const val SELECTION_ALPHA = 0.40f
        private const val GLASS_STATUS_ALPHA = 0.22f

        val Obsidian = BarPalette(
            glass = false,
            dark = true,
            cardShape = OmniShapes.barCard,
            cardColor = OmniColors.surface,
            cardColorOpaque = OmniColors.surfaceOpaque,
            cardAlpha = 1f,
            cardFallbackAlpha = 1f,
            inner = OmniColors.surfaceRaised,
            innerBorder = OmniColors.hairline,
            innerFocusBorder = OmniColors.hairlineStrong,
            divider = OmniColors.hairline,
            textPrimary = OmniColors.textPrimary,
            textSecondary = OmniColors.textSecondary,
            textTertiary = OmniColors.textTertiary,
            accent = OmniColors.accent,
            action = PillColors(OmniColors.tint(OmniColors.accent), OmniColors.hairline, OmniColors.textPrimary, OmniColors.accent),
            quick = PillColors(OmniColors.tint(OmniColors.warning), OmniColors.hairline, OmniColors.textPrimary, OmniColors.warning),
            neutral = PillColors(OmniColors.tint(OmniColors.textSecondary), OmniColors.hairline, OmniColors.textPrimary, OmniColors.textSecondary),
            successContainer = OmniColors.tint(OmniColors.success),
            successContent = OmniColors.success,
            warningContainer = OmniColors.tint(OmniColors.warning),
            warningContent = OmniColors.warning,
            dangerContainer = OmniColors.tint(OmniColors.danger),
            dangerContent = OmniColors.danger,
            shimmerBase = OmniColors.shimmerBase,
            shimmerHighlight = OmniColors.shimmerHighlight,
            numbers = null,
            launchContainer = OmniColors.accent,
            launchContent = OmniColors.textPrimary,
        )

        /** [seed]: the wallpaper's colours for Flex (null: Pixel blue). */
        fun of(style: BarStyle, dark: Boolean, tones: DynamicTones?, seed: WallpaperScheme.Seed? = null): BarPalette =
            when (style) {
                BarStyle.Obsidian -> Obsidian
                BarStyle.Flex -> FlexPalette.of(dark, seed)
                BarStyle.Glass -> glass(dark, tones)
            }

        private fun glass(dark: Boolean, tones: DynamicTones?): BarPalette {
            val textPrimary = Color(if (dark) GlassTokens.TEXT_PRIMARY_DARK else GlassTokens.TEXT_PRIMARY_LIGHT)
            val textSecondary = Color(if (dark) GlassTokens.TEXT_SECONDARY_DARK else GlassTokens.TEXT_SECONDARY_LIGHT)
            val inner = Color(if (dark) GlassTokens.INNER_DARK else GlassTokens.INNER_LIGHT)
            // Success / warning / error keep their fixed hues; the light theme uses deeper
            // shades of the same hue so the text reaches 4.5:1 on light glass.
            val success = if (dark) OmniColors.success else GlassFixed.successLight
            val warning = if (dark) OmniColors.warning else GlassFixed.warningLight
            val danger = if (dark) OmniColors.danger else GlassFixed.dangerLight

            val accent: Color
            val action: PillColors
            val quick: PillColors
            if (tones != null) {
                accent = if (dark) tones.a1(300) else tones.a1(600)
                val actionBg = if (dark) tones.a1(700) else tones.a1(200)
                val actionFg = if (dark) tones.a1(50) else tones.a1(900)
                val quickBg = if (dark) tones.a3(700) else tones.a3(200)
                val quickFg = if (dark) tones.a3(50) else tones.a3(900)
                action = PillColors(actionBg, null, actionFg, actionFg)
                quick = PillColors(quickBg, null, quickFg, quickFg)
            } else {
                // Below API 31: the fixed accent / warning tokens.
                accent = if (dark) OmniColors.accent else GlassFixed.accentLight
                action = PillColors(OmniColors.accent.copy(alpha = GLASS_STATUS_ALPHA), null, textPrimary, accent)
                quick = PillColors(OmniColors.warning.copy(alpha = GLASS_STATUS_ALPHA), null, textPrimary, warning)
            }
            return BarPalette(
                glass = true,
                dark = dark,
                cardShape = OmniShapes.barCardGlass,
                cardColor = Color(if (dark) GlassTokens.CARD_TINT_DARK else GlassTokens.CARD_TINT_LIGHT),
                cardColorOpaque = Color(if (dark) GlassTokens.CARD_TINT_DARK else GlassTokens.CARD_TINT_LIGHT),
                cardAlpha = if (dark) GlassTokens.CARD_ALPHA_DARK else GlassTokens.CARD_ALPHA_LIGHT,
                cardFallbackAlpha = if (dark) GlassTokens.FALLBACK_ALPHA_DARK else GlassTokens.FALLBACK_ALPHA_LIGHT,
                inner = inner,
                innerBorder = null,
                innerFocusBorder = accent,
                divider = textPrimary.copy(alpha = GlassFixed.DIVIDER_ALPHA),
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                textTertiary = textSecondary.copy(alpha = GlassFixed.TERTIARY_ALPHA),
                accent = accent,
                action = action,
                quick = quick,
                neutral = PillColors(inner, null, textPrimary, textSecondary),
                successContainer = success.copy(alpha = GLASS_STATUS_ALPHA),
                successContent = success,
                warningContainer = warning.copy(alpha = GLASS_STATUS_ALPHA),
                warningContent = warning,
                dangerContainer = danger.copy(alpha = GLASS_STATUS_ALPHA),
                dangerContent = danger,
                shimmerBase = inner,
                shimmerHighlight = Color.White.copy(alpha = if (dark) GlassFixed.SHIMMER_DARK else GlassFixed.SHIMMER_LIGHT),
                numbers = DotoNumbers.copy(color = textPrimary),
                launchContainer = action.container,
                launchContent = action.label,
            )
        }
    }
}

/** Fixed Glass shades. */
object GlassFixed {
    val successLight = Color(0xFF1A7F37)
    val warningLight = Color(0xFF9A5300)
    val dangerLight = Color(0xFFC62828)
    val accentLight = Color(0xFF0058B0)
    const val DIVIDER_ALPHA = 0.12f
    const val TERTIARY_ALPHA = 0.6f
    const val SHIMMER_DARK = 0.10f
    const val SHIMMER_LIGHT = 0.35f
    val shadow = Color(0xFF000000).copy(alpha = GlassTokens.SHADOW_ALPHA)
    val shadowBlur = 28.dp
}

val LocalBarPalette = staticCompositionLocalOf { BarPalette.Obsidian }
