package io.github.meet46.omnibar.ui.theme

import android.app.WallpaperManager
import android.content.Context
import android.util.Log
import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Omni Expressive colours straight from the wallpaper. Android's
 * own palette can be a monochrome preset (Nothing OS ships one), which would leave the app
 * grey; the wallpaper's colours (WallpaperManager, no permission) keep it colourful.
 * Tones are CIE L* (as Material's tones are), hue and chroma from the wallpaper. Pure math
 * below [read]; unit-tested.
 */
object WallpaperScheme {

    private const val TAG = "OmniTheme"

    /** Below this chroma the wallpaper is effectively grey: use the system palette instead. */
    const val MIN_SEED_CHROMA = 12f

    private const val PRIMARY_CHROMA = 48f
    private const val SECONDARY_CHROMA = 16f
    private const val TERTIARY_CHROMA = 40f
    private const val NEUTRAL_CHROMA = 5f
    private const val OUTLINE_CHROMA = 8f
    /** Tertiary hue when the wallpaper has no second colour: this far round the wheel. */
    private const val TERTIARY_TURN = 60f
    private const val GLOW_A_ALPHA = 0.40f
    private const val GLOW_B_ALPHA = 0.32f

    /** The wallpaper's colours as hue and chroma: [accentHue] is its next colourful colour. */
    data class Seed(val hue: Float, val chroma: Float, val accentHue: Float)

    /** The wallpaper's colours as dashboard roles, or null (no colours, or a grey wallpaper). */
    fun read(context: Context): DashColors? = seed(context)?.let { build(it) }

    /** The wallpaper's seed, or null (no colours, or a grey wallpaper). */
    fun seed(context: Context): Seed? = try {
        val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        if (colors == null) {
            null
        } else {
            seedOf(
                seed = Color(colors.primaryColor.toArgb()),
                second = colors.secondaryColor?.let { Color(it.toArgb()) },
                third = colors.tertiaryColor?.let { Color(it.toArgb()) },
            )
        }
    } catch (e: Exception) {
        Log.w(TAG, "Wallpaper colours unavailable: ${e.message}")
        null
    }

    /** The seed from the wallpaper's main colour (and optional second / third); null when it's grey. */
    fun seedOf(seed: Color, second: Color?, third: Color?): Seed? {
        val main = Lab.of(seed)
        if (main.chroma < MIN_SEED_CHROMA) return null
        val hue = main.hue
        // Tertiary: the wallpaper's next colourful colour, else a turn round the wheel.
        val accentHue = listOfNotNull(second, third).map { Lab.of(it) }
            .firstOrNull { it.chroma >= MIN_SEED_CHROMA && hueDistance(it.hue, hue) > MIN_HUE_GAP }?.hue
            ?: (hue + TERTIARY_TURN)
        return Seed(hue, main.chroma, accentHue)
    }

    /** Dashboard roles from the wallpaper's [seed] (and optional second / third colours). */
    fun build(seed: Color, second: Color?, third: Color?): DashColors? = seedOf(seed, second, third)?.let { build(it) }

    /** No colourful wallpaper: Pixel's default blue. */
    val DEFAULT_SEED = Seed(hue = 285f, chroma = 40f, accentHue = 345f)

    /** Dark dashboard roles from [seed]. */
    fun dark(seed: Seed): DashColors = build(seed)

    /** Light dashboard roles from [seed] (Flex in light mode): Material light tones, dark text. */
    fun light(seed: Seed): DashColors {
        val hue = seed.hue
        val chroma = minOf(seed.chroma, PRIMARY_CHROMA)
        fun p(tone: Float) = tone(tone, chroma, hue)
        fun s(tone: Float) = tone(tone, SECONDARY_CHROMA, hue)
        fun t(tone: Float) = tone(tone, TERTIARY_CHROMA, seed.accentHue)
        fun n(tone: Float) = tone(tone, NEUTRAL_CHROMA, hue)
        fun nv(tone: Float) = tone(tone, OUTLINE_CHROMA, hue)
        val primary = p(40f)
        return DashColors(
            background = n(94f),
            card = n(99f),
            field = n(90f),
            primary = primary,
            onPrimary = p(100f),
            primaryContainer = p(90f),
            onPrimaryContainer = p(10f),
            secondaryContainer = s(90f),
            onSecondaryContainer = s(10f),
            tertiary = t(40f),
            tertiaryContainer = t(90f),
            onTertiaryContainer = t(10f),
            sectionLabel = primary,
            switchOn = primary,
            switchOnThumb = p(100f),
            switchOffThumb = nv(50f),
            switchOffBorder = nv(50f),
            glowA = p(80f).copy(alpha = LIGHT_GLOW_A_ALPHA),
            glowB = t(80f).copy(alpha = LIGHT_GLOW_B_ALPHA),
            light = true,
            textPrimary = n(10f),
            textSecondary = nv(30f),
            textTertiary = nv(50f),
            success = GlassFixed.successLight,
            warning = GlassFixed.warningLight,
        )
    }

    private const val LIGHT_GLOW_A_ALPHA = 0.45f
    private const val LIGHT_GLOW_B_ALPHA = 0.35f

    private fun build(seed: Seed): DashColors {
        val hue = seed.hue
        val accentHue = seed.accentHue
        val primaryChroma = minOf(seed.chroma, PRIMARY_CHROMA)

        fun p(tone: Float) = tone(tone, primaryChroma, hue)
        fun s(tone: Float) = tone(tone, SECONDARY_CHROMA, hue)
        fun t(tone: Float) = tone(tone, TERTIARY_CHROMA, accentHue)
        fun n(tone: Float) = tone(tone, NEUTRAL_CHROMA, hue)

        val primary = p(80f)
        val tertiary = t(80f)
        return DashColors(
            background = n(4f),
            card = n(12f),
            field = n(22f),
            primary = primary,
            onPrimary = p(20f),
            primaryContainer = p(30f),
            onPrimaryContainer = p(90f),
            secondaryContainer = s(30f),
            onSecondaryContainer = s(90f),
            tertiary = tertiary,
            tertiaryContainer = t(30f),
            onTertiaryContainer = t(90f),
            sectionLabel = primary,
            switchOn = primary,
            switchOnThumb = p(20f),
            switchOffThumb = tone(60f, OUTLINE_CHROMA, hue),
            switchOffBorder = tone(60f, OUTLINE_CHROMA, hue),
            glowA = primary.copy(alpha = GLOW_A_ALPHA),
            glowB = tertiary.copy(alpha = GLOW_B_ALPHA),
        )
    }

    private const val MIN_HUE_GAP = 30f

    private fun hueDistance(a: Float, b: Float): Float {
        val d = ((a - b) % 360f + 360f) % 360f
        return minOf(d, 360f - d)
    }

    /**
     * The colour at CIE L* [tone] with [hue] (degrees) and as much of [chroma] as sRGB can show
     * at that tone (the chroma is lowered until it fits).
     */
    fun tone(tone: Float, chroma: Float, hue: Float): Color {
        val radians = Math.toRadians(hue.toDouble())
        var low = 0f
        var high = chroma
        var best = Lab(tone, 0f, 0f).toSrgbOrNull() ?: Color.Black
        Lab(tone, (chroma * cos(radians)).toFloat(), (chroma * sin(radians)).toFloat()).toSrgbOrNull()?.let { return it }
        repeat(GAMUT_STEPS) {
            val mid = (low + high) / 2f
            val fits = Lab(tone, (mid * cos(radians)).toFloat(), (mid * sin(radians)).toFloat()).toSrgbOrNull()
            if (fits != null) {
                best = fits
                low = mid
            } else {
                high = mid
            }
        }
        return best
    }

    private const val GAMUT_STEPS = 14

    /** CIE L*a*b* (D65). */
    data class Lab(val l: Float, val a: Float, val b: Float) {
        val chroma: Float get() = hypot(a, b)
        val hue: Float get() = ((Math.toDegrees(atan2(b, a).toDouble()).toFloat()) + 360f) % 360f

        /** sRGB, or null when it's outside sRGB. */
        fun toSrgbOrNull(): Color? {
            val fy = (l + 16f) / 116f
            val fx = fy + a / 500f
            val fz = fy - b / 200f
            val x = WHITE_X * finv(fx)
            val y = WHITE_Y * finv(fy)
            val z = WHITE_Z * finv(fz)
            val r = gammaEncode(3.2404542f * x - 1.5371385f * y - 0.4985314f * z)
            val g = gammaEncode(-0.9692660f * x + 1.8760108f * y + 0.0415560f * z)
            val bl = gammaEncode(0.0556434f * x - 0.2040259f * y + 1.0572252f * z)
            val fits = listOf(r, g, bl).all { it in -GAMUT_EPSILON..1f + GAMUT_EPSILON }
            return if (fits) Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), bl.coerceIn(0f, 1f)) else null
        }

        companion object {
            fun of(color: Color): Lab {
                val r = gammaDecode(color.red)
                val g = gammaDecode(color.green)
                val b = gammaDecode(color.blue)
                val x = (0.4124564f * r + 0.3575761f * g + 0.1804375f * b) / WHITE_X
                val y = (0.2126729f * r + 0.7151522f * g + 0.0721750f * b) / WHITE_Y
                val z = (0.0193339f * r + 0.1191920f * g + 0.9503041f * b) / WHITE_Z
                val fx = f(x)
                val fy = f(y)
                val fz = f(z)
                return Lab(116f * fy - 16f, 500f * (fx - fy), 200f * (fy - fz))
            }

            private const val WHITE_X = 0.95047f
            private const val WHITE_Y = 1.0f
            private const val WHITE_Z = 1.08883f
            private const val DELTA = 6f / 29f
            private const val GAMUT_EPSILON = 0.0005f

            private fun f(t: Float): Float = if (t > DELTA * DELTA * DELTA) cbrt(t) else t / (3f * DELTA * DELTA) + 4f / 29f
            private fun finv(t: Float): Float = if (t > DELTA) t * t * t else 3f * DELTA * DELTA * (t - 4f / 29f)

            private fun gammaDecode(c: Float): Float =
                if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

            private fun gammaEncode(c: Float): Float =
                if (c <= 0.0031308f) 12.92f * c else (1.055f * c.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()
        }
    }
}
