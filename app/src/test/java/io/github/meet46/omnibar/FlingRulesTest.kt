package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlingRulesTest {

    @Test
    fun youtubePlayerTextGivesTheSecond() {
        assertEquals(36L, FlingRules.secondsFromPlayerText("0 minutes 36 seconds elapsed of 3 minutes 33 seconds"))
        assertEquals(3723L, FlingRules.secondsFromPlayerText("1 hours 2 minutes 3 seconds of 2 hours 0 minutes 0 seconds"))
        assertEquals(60L, FlingRules.secondsFromPlayerText("1 minute 0 seconds of 4 minutes 2 seconds"))
        assertNull(FlingRules.secondsFromPlayerText("Video player"))
        assertNull(FlingRules.secondsFromPlayerText(null))
    }

    @Test
    fun mediaPositionMovesOnWhilePlaying() {
        // Reported 30 s at t=1000; now t=6000, playing at normal speed → 35 s.
        assertEquals(35L, FlingRules.playbackSeconds(30_000, 1_000, 1f, playing = true, nowMs = 6_000))
        // Paused: stays.
        assertEquals(30L, FlingRules.playbackSeconds(30_000, 1_000, 1f, playing = false, nowMs = 6_000))
        // Double speed.
        assertEquals(40L, FlingRules.playbackSeconds(30_000, 1_000, 2f, playing = true, nowMs = 6_000))
        assertEquals(0L, FlingRules.playbackSeconds(-1, 0, 1f, playing = true, nowMs = 6_000))
    }

    @Test
    fun watchLinksAndClock() {
        assertTrue(FlingRules.isVideoId("dQw4w9WgXcQ"))
        assertFalse(FlingRules.isVideoId("dQw4w9WgXc"))
        assertFalse(FlingRules.isVideoId("Never Gonna"))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=83s", FlingRules.watchUrl("dQw4w9WgXcQ", 83, music = false))
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", FlingRules.watchUrl("dQw4w9WgXcQ", 0, music = true))
        assertEquals("1:23", FlingRules.clock(83))
        assertEquals("0:05", FlingRules.clock(5))
        assertEquals("1:02:05", FlingRules.clock(3725))
    }

    @Test
    fun mapsPlaces() {
        assertEquals("Eiffel Tower", FlingRules.mapsPlace(" Eiffel Tower ", showingHint = false))
        assertNull(FlingRules.mapsPlace("Search here", showingHint = false))
        assertNull(FlingRules.mapsPlace("Eiffel Tower", showingHint = true))
        assertNull(FlingRules.mapsPlace("", showingHint = false))
        assertEquals("https://www.google.com/maps/search/?api=1&query=Eiffel+Tower%2C+Paris", FlingRules.mapsUrl("Eiffel Tower, Paris"))
    }

    @Test
    fun labelsAndMessages() {
        assertEquals("Page · youtube.com", FlingRules.pageLabel("https://m.youtube.com/watch?v=x"))
        assertEquals("Page · en.wikipedia.org", FlingRules.pageLabel("https://en.wikipedia.org/wiki/Fling"))
        assertEquals("YouTube · 0:36", FlingItem.Video("Never Gonna Give You Up", "Rick Astley", 36, music = false).label)
        assertEquals(FlingRules.OLD_SCRIPT, FlingRules.failureMessage("Unknown command"))
        assertEquals("Could not reach PC at 1.2.3.4:8765", FlingRules.failureMessage("Could not reach PC at 1.2.3.4:8765"))
    }
}
