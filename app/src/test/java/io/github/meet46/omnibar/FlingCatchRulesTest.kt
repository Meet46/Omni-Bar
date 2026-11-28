package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlingCatchRulesTest {

    @Test
    fun theTwistSaysWhichWay() {
        // The user's recorded flicks: tosses toward the laptop, catches toward themselves.
        for (yaw in listOf(-10f, -12f, -16f, -22f, -29f, -33f)) assertEquals(FlingRules.Way.TOSS, FlingRules.way(yaw))
        for (yaw in listOf(29f, 30f, 36f, 37f, 39f, 50f)) assertEquals(FlingRules.Way.CATCH, FlingRules.way(yaw))
        // Hardly any twist: unclear, nothing happens.
        assertEquals(FlingRules.Way.NONE, FlingRules.way(3f))
        assertEquals(FlingRules.Way.NONE, FlingRules.way(-5f))
    }

    @Test
    fun whatTheChipSaysWhenItLands() {
        assertEquals("YouTube · 0:50 from MyLaptop", FlingCatchRules.landedLabel("video", "https://www.youtube.com/watch?v=x&t=50s", 50, "Brave", 0, false, "MyLaptop"))
        assertEquals("Page · apps.apple.com from MyLaptop", FlingCatchRules.landedLabel("page", "https://apps.apple.com/us/app/x", null, "Brave", 0, false, "MyLaptop"))
        assertEquals("Photo · 6.7 MB from MyLaptop", FlingCatchRules.landedLabel("picture", null, null, "Photos", 6_744_335, true, "MyLaptop"))
        assertEquals("Terminal window from MyLaptop", FlingCatchRules.landedLabel("picture", null, null, "Terminal", 131_674, false, "MyLaptop"))
    }

    @Test
    fun onlyWebAddressesOpen() {
        assertTrue(FlingCatchRules.isWebUrl("https://x.com/home"))
        assertTrue(FlingCatchRules.isWebUrl("http://192.168.0.1/"))
        assertFalse(FlingCatchRules.isWebUrl("javascript:alert(1)"))
        assertFalse(FlingCatchRules.isWebUrl("file:///sdcard/x"))
        assertFalse(FlingCatchRules.isWebUrl(null))
    }
}
