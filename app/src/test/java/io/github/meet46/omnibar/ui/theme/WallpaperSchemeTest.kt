package io.github.meet46.omnibar.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WallpaperSchemeTest {

    private fun lab(color: Color) = WallpaperScheme.Lab.of(color)

    @Test
    fun knownColoursConvert() {
        val white = lab(Color.White)
        assertEquals(100f, white.l, 0.1f)
        assertEquals(0f, white.chroma, 0.5f)
        assertEquals(0f, lab(Color.Black).l, 0.1f)
        // sRGB red: L* 53.2, a* 80.1, b* 67.2
        val red = lab(Color(0xFFFF0000))
        assertEquals(53.2f, red.l, 0.3f)
        assertEquals(80.1f, red.a, 0.5f)
        assertEquals(67.2f, red.b, 0.5f)
    }

    @Test
    fun roundTripsThroughLab() {
        listOf(Color(0xFF3A7D44), Color(0xFFE07A5F), Color(0xFF81B29A), Color(0xFF3D405B)).forEach { c ->
            val back = lab(c).toSrgbOrNull()
            assertNotNull(back)
            assertEquals(c.red, back!!.red, 0.002f)
            assertEquals(c.green, back.green, 0.002f)
            assertEquals(c.blue, back.blue, 0.002f)
        }
    }

    @Test
    fun tonesHitTheirLightnessAndStayInGamut() {
        for (hue in 0 until 360 step 15) {
            for (tone in listOf(4f, 12f, 20f, 30f, 80f, 90f)) {
                val c = WallpaperScheme.tone(tone, 48f, hue.toFloat())
                assertTrue("tone $tone hue $hue", abs(lab(c).l - tone) < 0.6f)
            }
        }
    }

    @Test
    fun aGreenWallpaperGivesGreenRoles() {
        val dash = WallpaperScheme.build(seed = Color(0xFF6B8E3A), second = Color(0xFFD9A0B5), third = Color(0xFFE39B4A))
        assertNotNull(dash)
        val primary = lab(dash!!.primary)
        assertEquals(80f, primary.l, 0.6f)
        assertTrue("primary keeps the wallpaper hue", abs(primary.hue - lab(Color(0xFF6B8E3A)).hue) < 6f)
        // Tertiary comes from the wallpaper's pink, not a fixed turn.
        assertTrue(abs(lab(dash.tertiary).hue - lab(Color(0xFFD9A0B5)).hue) < 8f)
        // Text on the containers is readable: big lightness gaps.
        assertTrue(lab(dash.onPrimaryContainer).l - lab(dash.primaryContainer).l > 55f)
        assertTrue(lab(dash.primary).l - lab(dash.onPrimary).l > 55f)
        assertTrue(lab(dash.card).l < 13f)
    }

    @Test
    fun aGreyWallpaperUsesTheSystemPalette() {
        assertNull(WallpaperScheme.build(seed = Color(0xFF808080), second = null, third = null))
        assertNull(WallpaperScheme.build(seed = Color(0xFF202124), second = Color(0xFFE0E0E0), third = null))
    }
}
