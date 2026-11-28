package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.GlassMath
import io.github.meet46.omnibar.ui.theme.GlassTokens
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tint-only fallback glass (no screenshot) must keep text at 4.5:1 whatever app is behind
 * it: checked over pure black and pure white screens, on the card and inside inner pills.
 */
class GlassContrastTest {

    private val screens = listOf(GlassMath.grey(0), GlassMath.grey(255))

    private fun assertReadable(name: String, text: Int, background: Int) {
        val ratio = GlassMath.contrast(text, background)
        assertTrue("$name: ${"%.2f".format(ratio)}:1 < 4.5:1", ratio >= GlassTokens.MIN_CONTRAST)
    }

    private fun check(theme: String, tint: Int, alpha: Float, inner: Int, primary: Int, secondary: Int) {
        for (screen in screens) {
            val card = GlassMath.over(tint, alpha, screen)
            val pill = GlassMath.over(inner, card)
            val over = if (screen == screens[0]) "black" else "white"
            assertReadable("$theme primary on card over $over", primary, card)
            assertReadable("$theme secondary on card over $over", secondary, card)
            assertReadable("$theme primary in pill over $over", primary, pill)
            assertReadable("$theme secondary in pill over $over", secondary, pill)
        }
    }

    @Test
    fun lightFallbackIsReadable() = check(
        "light",
        GlassTokens.CARD_TINT_LIGHT,
        GlassTokens.FALLBACK_ALPHA_LIGHT,
        GlassTokens.INNER_LIGHT,
        GlassTokens.TEXT_PRIMARY_LIGHT,
        GlassTokens.TEXT_SECONDARY_LIGHT,
    )

    @Test
    fun darkFallbackIsReadable() = check(
        "dark",
        GlassTokens.CARD_TINT_DARK,
        GlassTokens.FALLBACK_ALPHA_DARK,
        GlassTokens.INNER_DARK,
        GlassTokens.TEXT_PRIMARY_DARK,
        GlassTokens.TEXT_SECONDARY_DARK,
    )

    @Test
    fun specifiedDarkEightyPercentFailsInPillsOverWhite() {
        // Why FALLBACK_ALPHA_DARK is 0.88 rather than 0.80.
        val card = GlassMath.over(GlassTokens.CARD_TINT_DARK, 0.80f, GlassMath.grey(255))
        val pill = GlassMath.over(GlassTokens.INNER_DARK, card)
        assertTrue(GlassMath.contrast(GlassTokens.TEXT_SECONDARY_DARK, pill) < GlassTokens.MIN_CONTRAST)
    }
}
