package io.github.meet46.omnibar.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/** The only colors the app uses. */
object OmniColors {
    val bgBase = Color(0xFF000000)
    /** Bar card when cross-window blur is active (94% alpha over the blurred backdrop). */
    val surface = Color(0xFF121214).copy(alpha = 0.94f)
    /** Bar card when blur is unavailable: fully opaque so nothing behind shows through. */
    val surfaceOpaque = Color(0xFF121214)
    val surfaceRaised = Color(0xFF1C1C1E)
    val surfaceHigh = Color(0xFF2C2C2E)
    val hairline = Color(0xFF2C2C2E)
    val hairlineStrong = Color(0xFF3A3A3C)
    val textPrimary = Color(0xFFFFFFFF)
    val textSecondary = Color(0xFF8E8E93)
    val textTertiary = Color(0xFF636366)
    val accent = Color(0xFF0A84FF)
    val success = Color(0xFF30D158)
    val warning = Color(0xFFFF9F0A)
    val danger = Color(0xFFFF453A)
    val whatsapp = Color(0xFF25D366)

    /** 1.dp inner top highlight on the bar card ("glassy edge"). */
    val edgeHighlight = Color(0xFFFFFFFF).copy(alpha = 0.06f)

    /** Edge pill at rest (white @ 30%) and while touched (white @ 90%). */
    /** Edge pill, two-tone so it shows on any background: dark fill (75%, 90% pressed)… */
    val edgePillFill = Color(0xFF1C1C1E)
    const val EDGE_PILL_FILL_ALPHA = 0.75f
    const val EDGE_PILL_FILL_ALPHA_PRESSED = 0.90f
    /** …a white 1.dp border at 85%… */
    val edgePillBorder = Color(0xFFFFFFFF).copy(alpha = 0.85f)
    /** …and a soft black 25% shadow (4.dp). */
    val edgePillShadow = Color(0xFF000000).copy(alpha = 0.25f)

    /** Shimmer placeholder chips: surfaceHigh base with a moving white @ 8% highlight. */
    val shimmerBase = surfaceHigh
    val shimmerHighlight = Color(0xFFFFFFFF).copy(alpha = 0.08f)

    /** Fully transparent (e.g. unfocused text-field border). */
    val clear = Color(0x00000000)

    /** Soft shadow under the floating bar card. */
    val barShadow = Color(0xFF000000).copy(alpha = 0.50f)

    /** Text-selection highlight behind selected input text. */
    val selection = accent.copy(alpha = 0.40f)

    const val TINT_ALPHA = 0.14f

    /** Chip / status-pill background: the token at 14% alpha. */
    fun tint(color: Color): Color = color.copy(alpha = TINT_ALPHA)
}

val OmniColorScheme = darkColorScheme(
    primary = OmniColors.accent,
    onPrimary = OmniColors.bgBase,
    primaryContainer = OmniColors.tint(OmniColors.accent),
    onPrimaryContainer = OmniColors.textPrimary,
    secondary = OmniColors.success,
    onSecondary = OmniColors.bgBase,
    tertiary = OmniColors.warning,
    onTertiary = OmniColors.bgBase,
    error = OmniColors.danger,
    onError = OmniColors.bgBase,
    background = OmniColors.bgBase,
    onBackground = OmniColors.textPrimary,
    surface = OmniColors.surfaceRaised,
    onSurface = OmniColors.textPrimary,
    surfaceVariant = OmniColors.surfaceHigh,
    onSurfaceVariant = OmniColors.textSecondary,
    surfaceContainer = OmniColors.surfaceRaised,
    surfaceContainerHigh = OmniColors.surfaceHigh,
    surfaceContainerHighest = OmniColors.surfaceHigh,
    outline = OmniColors.hairlineStrong,
    outlineVariant = OmniColors.hairline,
)
