package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Profiles are one value per 20 ms (SENSOR_DELAY_GAME): jolt = acceleration besides gravity
 * (m/s²), spin = turning speed (rad/s). The toss numbers are the user's own (logged on their
 * phone): jolt 20–38, spin 7–12, a third to two thirds of a second.
 */
class FlingGestureTest {

    private val step = 20L

    private class Run(val gesture: FlingGesture) {
        var time = 0L
        var tosses = 0
    }

    private fun Run.feed(jolt: List<Float>, spin: List<Float>) {
        for (i in jolt.indices) {
            // The jolt along any axis: |a| = g + jolt.
            if (gesture.accel(time, 0f, FlingGesture.GRAVITY + jolt[i], 0f)) tosses++
            if (gesture.gyro(time + step / 2, 0f, 0f, spin[i])) tosses++
            time += step
        }
    }

    private fun Run.still(n: Int) = feed(List(n) { 0.3f }, List(n) { 0.2f })

    private fun run() = Run(FlingGesture())

    /** The user's toss: spin up to ~9 rad/s, jolt up to ~26, about 0.3 s, then held. */
    private val tossJolt = listOf(6f, 14f, 22f, 26f, 18f, 9f, 12f, 6f, 3f, 1f)
    private val tossSpin = listOf(3f, 6f, 9f, 8.5f, 6f, 4f, 2f, 1f, 0.5f, 0.3f)

    @Test
    fun aTossCounts() {
        val r = run()
        r.still(20)
        r.feed(tossJolt, tossSpin)
        r.still(10)
        assertEquals(1, r.tosses)
    }

    @Test
    fun theUsersWeakerTossesCountToo() {
        // Logged: side 19.9, spin 8.3 → jolt ~17.
        val r = run()
        r.still(20)
        r.feed(listOf(5f, 11f, 17f, 13f, 7f, 3f, 1f), listOf(3f, 6.5f, 8.3f, 6f, 3f, 1f, 0.4f))
        r.still(10)
        assertEquals(1, r.tosses)
    }

    @Test
    fun onceThenAPause() {
        val r = run()
        r.still(20)
        r.feed(tossJolt, tossSpin)
        r.still(10)
        r.feed(tossJolt, tossSpin)
        r.still(10)
        assertEquals("not again within 2 s", 1, r.tosses)
        r.still(100)
        r.feed(tossJolt, tossSpin)
        r.still(10)
        assertEquals(2, r.tosses)
    }

    @Test
    fun pickingUpAndPuttingDownDoNotCount() {
        val r = run()
        r.still(20)
        // Picking up: a moderate push, a slow turn toward the face.
        r.feed(listOf(4f, 8f, 11f, 9f, 6f, 4f, 3f, 2f, 1f), listOf(1f, 2f, 3f, 3f, 2.5f, 2f, 1f, 0.5f, 0.3f))
        r.still(30)
        // Putting it down hard: a sharp knock, hardly any turning.
        r.feed(listOf(3f, 5f, 19f, 8f, 2f, 1f), listOf(1f, 1.5f, 2f, 1f, 0.4f, 0.2f))
        r.still(30)
        assertEquals(0, r.tosses)
    }

    @Test
    fun turningToLandscapeDoesNotCount() {
        val r = run()
        r.still(20)
        r.feed(listOf(2f, 4f, 6f, 5f, 3f, 1f, 0.5f), listOf(3f, 6f, 7f, 5f, 2f, 0.8f, 0.3f))
        r.still(20)
        assertEquals(0, r.tosses)
    }

    @Test
    fun fiddlingAndWalkingDoNotCount() {
        val r = run()
        r.still(20)
        // Handling the phone: a second of moving it about, then three more with sharp moments,
        // never still in between.
        val n = 200
        val jolt = List(n) { i -> if (i >= 50 && i % 25 == 10) 20f else 5f + (i % 3) }
        val spin = List(n) { i -> if (i >= 50 && i % 25 == 11) 8f else 2.5f + (i % 2) }
        r.feed(jolt, spin)
        r.still(20)
        assertEquals(0, r.tosses)
    }

    @Test
    fun aTossMustStartFromAStillHand() {
        val r = run()
        r.still(20)
        // Moving around for a second, straight into a toss.
        r.feed(List(50) { 4f } + tossJolt, List(50) { 2f } + tossSpin)
        r.still(20)
        assertEquals(0, r.tosses)
    }

    @Test
    fun theUsersAccidentalMovesDoNotCount() {
        // Logged on the home screen while just moving the phone: jolt 20.3 / spin 5.7 and
        // 28.1 / 5.9 (spinning too slowly), and 47.1 / 10.1 over 0.8 s (too long).
        val r = run()
        r.still(20)
        r.feed(listOf(6f, 14f, 20.3f, 15f, 8f, 4f, 2f, 1f), listOf(2.5f, 4f, 5.7f, 5f, 3f, 1.5f, 1f, 0.5f))
        r.still(30)
        r.feed(listOf(7f, 18f, 28.1f, 20f, 9f, 4f, 2f, 1f), listOf(3f, 5f, 5.9f, 5f, 3f, 1.5f, 1f, 0.5f))
        r.still(30)
        val long = List(40) { i -> if (i == 20) 47.1f else 8f }
        val longSpin = List(40) { i -> if (i == 22) 10.1f else 4f }
        r.feed(long, longSpin)
        r.still(30)
        assertEquals(0, r.tosses)
    }

    @Test
    fun theUsersGentlerRealTossesCount() {
        // Logged while trying: jolt 12.5 / spin 11.4 and 11.2 / 7.7, both under half a second.
        val r = run()
        r.still(20)
        r.feed(listOf(5f, 9f, 12.5f, 9f, 5f, 2f, 1f), listOf(4f, 8f, 11.4f, 8f, 4f, 1f, 0.4f))
        r.still(10)
        assertEquals(1, r.tosses)
        r.still(110)
        r.feed(listOf(5f, 8f, 11.2f, 8f, 5f, 2f, 1f), listOf(3f, 6f, 7.7f, 6f, 3f, 1f, 0.4f))
        r.still(10)
        assertEquals(2, r.tosses)
    }

    @Test
    fun aTossCountsWhenTheFlickEnds_evenIfTheHandDriftsOn() {
        // Logged as "kept moving": jolt 17.6 / spin 8.4 and 25.1 / 9.3, the hand still moving
        // a little after the flick.
        val r = run()
        r.still(20)
        var firedAt = -1L
        val jolt = listOf(6f, 14f, 25.1f, 18f, 8f, 5f) + List(25) { 4f }
        val spin = listOf(3f, 7f, 9.3f, 6f, 3f, 2f) + List(25) { 2f }
        for (i in jolt.indices) {
            r.feed(listOf(jolt[i]), listOf(spin[i]))
            if (r.tosses == 1 && firedAt < 0) firedAt = i.toLong()
        }
        assertEquals(1, r.tosses)
        // At the end of the flick (spin under 40 % of its peak), not after the drift.
        assertEquals(4L, firedAt)
        // Which way it spun, for the animation.
        assertEquals(9.3f, kotlin.math.abs(r.gesture.lastSpinZ), 0.01f)
    }

    @Test
    fun nothingIsTossedFromTheHomeScreen() {
        val own = "io.github.meet46.omnibar"
        val home = "com.nothing.launcher"
        assertEquals(true, FlingRules.ignoredApp(home, home, own))
        assertEquals(true, FlingRules.ignoredApp("com.android.systemui", home, own))
        assertEquals(true, FlingRules.ignoredApp(own, home, own))
        assertEquals(true, FlingRules.ignoredApp(null, home, own))
        assertEquals(false, FlingRules.ignoredApp("com.google.android.apps.photos", home, own))
        assertEquals(false, FlingRules.ignoredApp(FlingRules.YOUTUBE, home, own))
    }

    @Test
    fun withoutAGyroscopeTheJoltMustBeHarder() {
        val noGyro = Run(FlingGesture(hasGyro = false))
        noGyro.still(20)
        noGyro.feed(listOf(6f, 12f, 17f, 12f, 5f, 2f, 1f), List(7) { 0f })
        noGyro.still(10)
        assertEquals("17 isn't enough without the spin", 0, noGyro.tosses)
        noGyro.still(100)
        noGyro.feed(tossJolt, List(tossJolt.size) { 0f })
        noGyro.still(10)
        assertEquals(1, noGyro.tosses)
    }
}
