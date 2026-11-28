package io.github.meet46.omnibar

import io.github.meet46.omnibar.VolumeKeyGesture.Action
import io.github.meet46.omnibar.VolumeKeyGesture.Companion.HOLD_MS
import io.github.meet46.omnibar.VolumeKeyGesture.Companion.MAX_HOLD_STEPS
import io.github.meet46.omnibar.VolumeKeyGesture.Companion.REPEAT_MS
import io.github.meet46.omnibar.VolumeKeyGesture.Companion.WINDOW_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeyGestureTest {

    private val key = VolumeKeyGesture()
    private val log = mutableListOf<Action>()

    /** Runs every tick that falls due up to [until], like the service's handler. */
    private fun runUntil(until: Long) {
        while (true) {
            val due = key.nextTickAt() ?: return
            if (due > until) return
            log += key.tick(due)
        }
    }

    private fun press(at: Long, holdFor: Long = 80) {
        runUntil(at)
        log += key.keyDown(at)
        runUntil(at + holdFor)
        key.keyUp(at + holdFor)
    }

    private fun steps() = log.filterIsInstance<Action.Step>().sumOf { it.count }
    private fun toggles() = log.count { it == Action.ToggleBar }
    private fun closes() = log.count { it == Action.CloseBar }

    @Test
    fun onePressIsOneStepAfterTheWindow() {
        press(at = 1000)
        runUntil(1000 + WINDOW_MS - 1)
        assertEquals(0, steps())
        runUntil(1000 + WINDOW_MS)
        assertEquals(1, steps())
        assertEquals(0, toggles())
        runUntil(10_000)
        assertEquals(1, steps())
    }

    @Test
    fun twoQuickPressesToggleTheBarAndChangeNothing() {
        press(at = 1000)
        press(at = 1200)
        runUntil(10_000)
        assertEquals(1, toggles())
        assertEquals(0, steps())
    }

    @Test
    fun twoSlowPressesAreTwoSteps() {
        press(at = 1000)
        press(at = 1000 + WINDOW_MS + 50)
        runUntil(10_000)
        assertEquals(0, toggles())
        assertEquals(2, steps())
    }

    @Test
    fun holdingKeepsStepping() {
        press(at = 1000, holdFor = 2000)
        runUntil(10_000)
        // The press's own step, then one every REPEAT_MS from HOLD_MS until it's let go.
        val repeats = (2000 - HOLD_MS) / REPEAT_MS + 1
        assertEquals(1 + repeats.toInt(), steps())
        assertTrue("about 12 steps a second", steps() in 20..25)
        assertEquals(0, toggles())
    }

    @Test
    fun letGoStopsTheSteps() {
        press(at = 1000, holdFor = 600)
        val afterLetGo = steps().also { runUntil(10_000) }
        assertEquals(afterLetGo, steps())
        assertNull(key.nextTickAt())
    }

    @Test
    fun mashingClosesTheBarAgainAndEveryPressCounts() {
        press(at = 1000)
        press(at = 1180)   // looks like a double press: the bar toggles
        press(at = 1360)   // a third: mashing
        press(at = 1540)
        press(at = 1720)
        runUntil(10_000)
        assertEquals(1, toggles())
        assertEquals(1, closes())
        assertEquals(5, steps())
    }

    @Test
    fun afterMashingADoublePressOpensTheBarAgain() {
        press(at = 1000)
        press(at = 1180)
        press(at = 1360)
        runUntil(5000)
        log.clear()
        press(at = 5000)
        press(at = 5200)
        runUntil(10_000)
        assertEquals(1, toggles())
        assertEquals(0, steps())
    }

    @Test
    fun aHeldMashKeepsStepping() {
        press(at = 1000)
        press(at = 1180)
        press(at = 1360, holdFor = 1000)
        runUntil(10_000)
        assertEquals(1, closes())
        assertTrue(steps() > 3 + 5)
    }

    @Test
    fun theTogglingPressNeverRepeats() {
        press(at = 1000)
        press(at = 1200, holdFor = 2000)
        runUntil(10_000)
        assertEquals(1, toggles())
        assertEquals(0, steps())
    }

    @Test
    fun aLostKeyUpStopsAfterTheCap() {
        runUntil(1000)
        log += key.keyDown(1000)
        runUntil(1_000_000)
        assertEquals(1 + MAX_HOLD_STEPS, steps())
        assertNull(key.nextTickAt())
    }

    @Test
    fun bothKeysHeldIsNotAVolumeChange() {
        runUntil(1000)
        log += key.keyDown(1000)
        runUntil(1100)
        key.chord()   // the other volume key went down too (accessibility shortcut)
        runUntil(4000)
        key.keyUp(4000)
        runUntil(10_000)
        assertEquals(0, steps())
        assertEquals(0, toggles())
    }

    @Test
    fun resetDropsTheWaitingStep() {
        log += key.keyDown(1000)
        key.keyUp(1080)
        key.reset()
        runUntil(10_000)
        assertEquals(0, steps())
    }
}
