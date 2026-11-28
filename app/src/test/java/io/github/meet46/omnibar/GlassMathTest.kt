package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.GlassMath
import io.github.meet46.omnibar.ui.theme.GlassTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassMathTest {

    @Test
    fun boxBlurKeepsFlatImagesAndOpacity() {
        val grey = GlassMath.grey(120)
        val pixels = IntArray(30 * 20) { grey }
        GlassMath.boxBlur(pixels, 30, 20, radius = 4, passes = 3)
        assertTrue(pixels.all { it == grey })
    }

    @Test
    fun boxBlurSpreadsAHardEdge() {
        val w = 40
        val h = 4
        val pixels = IntArray(w * h) { i -> if (i % w < w / 2) GlassMath.grey(0) else GlassMath.grey(255) }
        GlassMath.boxBlur(pixels, w, h, radius = 4, passes = 3)
        val row = (0 until w).map { pixels[it] and 0xFF }
        // Monotonic ramp across the edge, extremes kept far from it, opaque everywhere.
        assertTrue(row.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(0, row.first())
        assertEquals(255, row.last())
        assertTrue(row[w / 2 - 1] in 1..254 && row[w / 2] in 1..254)
        assertTrue(pixels.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun compositingAndContrast() {
        assertEquals(GlassMath.grey(128), GlassMath.over(GlassMath.grey(255), 0.5f, GlassMath.grey(0)))
        assertEquals(21.0, GlassMath.contrast(GlassMath.grey(0), GlassMath.grey(255)), 0.01)
        assertEquals(1.0, GlassMath.contrast(GlassMath.grey(77), GlassMath.grey(77)), 0.001)
        assertEquals(255, GlassMath.luminanceLevel(GlassMath.grey(255)))
        assertEquals(64, GlassMath.luminanceLevel(GlassMath.grey(64)))
    }

    @Test
    fun extremesFindDarkAndBrightPercentiles() {
        val w = 10
        val pixels = IntArray(w * 10) { i -> if (i < 50) GlassMath.grey(20) else GlassMath.grey(230) }
        val (dark, bright) = GlassMath.extremes(pixels, w, 0, 10)
        assertEquals(20, dark)
        assertEquals(230, bright)
    }

    @Test
    fun contrastGuardOnlyRaisesTheTintWhenNeeded() {
        val light = GlassTokens.CARD_TINT_LIGHT
        val secondary = GlassTokens.TEXT_SECONDARY_LIGHT
        // Bright wallpaper behind light glass: the spec alpha is enough.
        assertEquals(
            GlassTokens.CARD_ALPHA_LIGHT,
            GlassMath.guardedAlpha(light, secondary, 235, GlassTokens.CARD_ALPHA_LIGHT, GlassTokens.FALLBACK_ALPHA_LIGHT),
            0.001f,
        )
        // Black app behind light glass: raised until the secondary text passes (or capped).
        val raised = GlassMath.guardedAlpha(light, secondary, 0, GlassTokens.CARD_ALPHA_LIGHT, GlassTokens.FALLBACK_ALPHA_LIGHT)
        assertTrue(raised > GlassTokens.CARD_ALPHA_LIGHT)
        assertTrue(raised <= GlassTokens.FALLBACK_ALPHA_LIGHT)
        val card = GlassMath.over(light, raised, GlassMath.grey(0))
        assertTrue(GlassMath.contrast(secondary, card) >= GlassTokens.MIN_CONTRAST)
    }
}
