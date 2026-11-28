package io.github.meet46.omnibar.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.meet46.omnibar.R

/** Inter variable font bundled in res/font (SIL OFL, license in assets/licenses). */
val Inter = FontFamily(
    interWeight(FontWeight.Normal),
    interWeight(FontWeight.Medium),
    interWeight(FontWeight.SemiBold),
    interWeight(FontWeight.Bold),
    interWeight(FontWeight.ExtraBold),
)

@OptIn(ExperimentalTextApi::class)
private fun interWeight(weight: FontWeight) = Font(
    resId = R.font.inter_variable,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

/** The app's type scale. */
object OmniType {
    val input = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        letterSpacing = (-0.2).sp,
        color = OmniColors.textPrimary,
    )

    val previewResult = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        fontFeatureSettings = "tnum",
        color = OmniColors.textPrimary,
    )

    val chip = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        color = OmniColors.textPrimary,
    )

    /** Section headers and captions. Callers uppercase the text. */
    val caption = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.6.sp,
        color = OmniColors.textSecondary,
    )

    val largeTitle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        letterSpacing = (-0.6).sp,
        color = OmniColors.textPrimary,
    )

    /** Omni Expressive dashboard title: bigger, heavier, tighter. */
    val displayTitle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        letterSpacing = (-1.2).sp,
        color = OmniColors.textPrimary,
    )

    /** Omni Expressive section label: title case in the wallpaper primary (colour set by the caller). */
    val sectionLabel = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = 0.1.sp,
    )

    val cardTitle = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        color = OmniColors.textPrimary,
    )

    val body = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = OmniColors.textPrimary,
    )

    /** Row titles inside grouped cards. */
    val rowTitle = body.copy(fontWeight = FontWeight.Medium)

    /** One-line captions under row titles (sentence case, not a section header). */
    val rowCaption = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = OmniColors.textSecondary,
    )

    /** Bar toolbar labels. */
    val toolbar = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        color = OmniColors.textSecondary,
    )

    val button = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
    )

    val statusPill = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
    )

    /** Secondary (non-accent) pill buttons on the dashboard. */
    val buttonSecondary = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        color = OmniColors.textPrimary,
    )

    /** Commands to type on the laptop. */
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = OmniColors.textPrimary,
    )
}

val OmniMaterialTypography = Typography(
    displaySmall = OmniType.largeTitle,
    titleLarge = OmniType.cardTitle,
    titleMedium = OmniType.cardTitle,
    bodyLarge = OmniType.input,
    bodyMedium = OmniType.body,
    bodySmall = OmniType.rowCaption,
    labelLarge = OmniType.button,
    labelMedium = OmniType.chip,
    labelSmall = OmniType.caption,
)
