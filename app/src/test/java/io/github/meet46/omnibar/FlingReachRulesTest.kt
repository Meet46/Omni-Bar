package io.github.meet46.omnibar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlingReachRulesTest {

    @Test
    fun tossListensOnlyAfterARecentAnswer() {
        val now = 10_000_000L
        assertFalse("never answered", FlingReachRules.ready(0L, now))
        assertTrue("answered just now", FlingReachRules.ready(now, now))
        assertTrue("answered 5 min ago", FlingReachRules.ready(now - 5 * 60_000L, now))
        assertFalse("answered 7 min ago: stale", FlingReachRules.ready(now - 7 * 60_000L, now))
        assertFalse("clock went backwards", FlingReachRules.ready(now + 1_000L, now))
    }

    @Test
    fun theFirstMomentAfterWakingIsAPickUp() {
        val since = 5_000L
        assertTrue(FlingReachRules.justWoke(since, since + 300L))
        assertTrue(FlingReachRules.justWoke(since, since + 1_499L))
        assertFalse(FlingReachRules.justWoke(since, since + 1_500L))
        assertFalse(FlingReachRules.justWoke(since, since + 10_000L))
    }
}
