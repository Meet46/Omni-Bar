package io.github.meet46.omnibar.ui.theme

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Glass theme numbers as plain ARGB ints, plus the
 * pure math behind the frosted backdrop: box blur, alpha compositing, WCAG contrast and the
 * contrast guard. No Android types, so all of it is unit-tested.
 */
object GlassTokens {
    // Card tint over the blurred backdrop.
    const val CARD_TINT_LIGHT = 0xFFFFFFFF.toInt()
    const val CARD_TINT_DARK = 0xFF161616.toInt()
    const val CARD_ALPHA_LIGHT = 0.55f
    const val CARD_ALPHA_DARK = 0.50f

    /**
     * Tint-only fallback (no screenshot: API < 30, secure window, rate limit). Light 85% as
     * specified; dark is 88% instead of 80% because 80% fails 4.5:1 for secondary text
     * inside the inner pills over a white screen (see GlassContrastTest).
     */
    const val FALLBACK_ALPHA_LIGHT = 0.85f
    const val FALLBACK_ALPHA_DARK = 0.88f

    /** Inner surfaces (input pill, preview pill, neutral chips): white @ 45% / 10%. */
    const val INNER_LIGHT = 0x73FFFFFF
    const val INNER_DARK = 0x1AFFFFFF

    const val TEXT_PRIMARY_LIGHT = 0xFF1B1B1B.toInt()
    const val TEXT_SECONDARY_LIGHT = 0xFF5F5F5F.toInt()
    const val TEXT_PRIMARY_DARK = 0xFFFFFFFF.toInt()
    const val TEXT_SECONDARY_DARK = 0xFFB5B5B5.toInt()

    const val NOISE_ALPHA = 0.03f
    const val BORDER_TOP_ALPHA = 0.45f
    const val BORDER_BOTTOM_ALPHA = 0.10f
    const val SHADOW_ALPHA = 0.18f
    /** Window dim behind the glass bar (no blur-behind flag in glass mode). */
    const val DIM = 0.10f

    /** Screenshot downscale factor and blur radius at that scale. */
    const val DOWNSCALE = 6
    const val BLUR_RADIUS = 12
    /** Box-blur passes of radius BLUR_RADIUS / BLUR_PASSES (2 passes ≈ a tent/Gaussian). */
    const val BLUR_PASSES = 2

    const val MIN_CONTRAST = 4.5
    /** A blurred screenshot this dark everywhere means secure (blacked-out) content. */
    const val SECURE_BLACK_LUMINANCE = 0.004
}

object GlassMath {

    /** WCAG relative luminance of an opaque ARGB color. */
    fun luminance(argb: Int): Double =
        0.2126 * LINEAR[(argb shr 16) and 0xFF] +
            0.7152 * LINEAR[(argb shr 8) and 0xFF] +
            0.0722 * LINEAR[argb and 0xFF]

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** [top] (its RGB) at [alpha] over the opaque [bottom]. */
    fun over(top: Int, alpha: Float, bottom: Int): Int {
        fun mix(shift: Int): Int {
            val t = (top shr shift) and 0xFF
            val b = (bottom shr shift) and 0xFF
            return (t * alpha + b * (1f - alpha)).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** [top] using its own alpha channel, over the opaque [bottom]. */
    fun over(top: Int, bottom: Int): Int = over(top, ((top ushr 24) and 0xFF) / 255f, bottom)

    fun grey(level: Int): Int {
        val v = level.coerceIn(0, 255)
        return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }

    /**
     * Contrast guard: the card tint alpha to use over a blurred backdrop whose extreme pixel
     * (darkest for the light theme, brightest for the dark theme) is [extremeGrey], so that
     * [text] on the tinted card keeps [GlassTokens.MIN_CONTRAST]. Never below [baseAlpha],
     * never above [maxAlpha].
     */
    fun guardedAlpha(tint: Int, text: Int, extremeGrey: Int, baseAlpha: Float, maxAlpha: Float): Float {
        var alpha = baseAlpha
        val backdrop = grey(extremeGrey)
        while (alpha < maxAlpha && contrast(text, over(tint, alpha, backdrop)) < GlassTokens.MIN_CONTRAST) {
            alpha += ALPHA_STEP
        }
        return alpha.coerceAtMost(maxAlpha)
    }

    private const val ALPHA_STEP = 0.01f

    /**
     * In-place separable box blur of opaque RGB [pixels] ([width] × [height]), [passes]
     * times, edges clamped; the output is fully opaque. O(pixels) per pass whatever the
     * radius, with no divisions in the inner loop (fixed-point reciprocal).
     */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int) {
        if (radius <= 0 || width <= 0 || height <= 0) return
        val scratch = IntArray(pixels.size)
        repeat(passes) {
            blurLines(pixels, scratch, lines = height, length = width, stride = 1, lineStride = width, radius)
            blurLines(scratch, pixels, lines = width, length = height, stride = width, lineStride = 1, radius)
        }
    }

    private fun blurLines(
        src: IntArray,
        dst: IntArray,
        lines: Int,
        length: Int,
        stride: Int,
        lineStride: Int,
        radius: Int,
    ) {
        val window = radius * 2 + 1
        val reciprocal = (1 shl FIXED_SHIFT) / window + 1
        val last = length - 1
        for (line in 0 until lines) {
            val base = line * lineStride
            var r = 0
            var g = 0
            var b = 0
            for (k in -radius..radius) {
                val index = if (k < 0) 0 else if (k > last) last else k
                val p = src[base + index * stride]
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
            }
            var at = base
            for (i in 0 until length) {
                dst[at] = OPAQUE_BLACK or
                    (((r * reciprocal) ushr FIXED_SHIFT) shl 16) or
                    (((g * reciprocal) ushr FIXED_SHIFT) shl 8) or
                    ((b * reciprocal) ushr FIXED_SHIFT)
                val outIndex = i - radius
                val inIndex = i + radius + 1
                val outP = src[base + (if (outIndex < 0) 0 else outIndex) * stride]
                val inP = src[base + (if (inIndex > last) last else inIndex) * stride]
                r += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                g += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                b += (inP and 0xFF) - (outP and 0xFF)
                at += stride
            }
        }
    }

    private const val FIXED_SHIFT = 16
    private const val OPAQUE_BLACK = 0xFF shl 24

    /** sRGB channel value → linear, for 0..255. */
    private val LINEAR = DoubleArray(256) { c ->
        val s = c / 255.0
        if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    /**
     * Darkest and brightest grey level (5th / 95th luminance percentile, as 0–255) in rows
     * [fromRow] until [toRow]: where the card sits over the blurred backdrop.
     */
    fun extremes(pixels: IntArray, width: Int, fromRow: Int, toRow: Int): Pair<Int, Int> {
        val histogram = IntArray(256)
        var count = 0
        val start = fromRow.coerceAtLeast(0)
        val end = toRow.coerceAtMost(pixels.size / width.coerceAtLeast(1))
        // Every other pixel each way: the image is blurred, so neighbours are near-identical.
        for (row in start until end step SAMPLE_STEP) {
            for (col in 0 until width step SAMPLE_STEP) {
                histogram[luminanceLevel(pixels[row * width + col])]++
                count++
            }
        }
        if (count == 0) return 0 to 255
        return percentile(histogram, count, 0.05) to percentile(histogram, count, 0.95)
    }

    private const val SAMPLE_STEP = 2

    /** Grey level (0–255) with the same luminance as [argb] (binary search, no pow). */
    fun luminanceLevel(argb: Int): Int {
        val l = luminance(argb)
        var low = 0
        var high = 255
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (LINEAR[mid] <= l + LEVEL_EPSILON) low = mid else high = mid - 1
        }
        // Pick the nearer of the two neighbouring levels.
        return if (low < 255 && LINEAR[low + 1] - l < l - LINEAR[low]) low + 1 else low
    }

    private const val LEVEL_EPSILON = 1e-12

    private fun percentile(histogram: IntArray, count: Int, fraction: Double): Int {
        val target = (count * fraction).toInt()
        var seen = 0
        for (level in histogram.indices) {
            seen += histogram[level]
            if (seen > target) return level
        }
        return 255
    }
}
