package io.github.meet46.omnibar

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Fling's toss: a quick wrist flick, like tossing a card toward the
 * laptop, in any direction (the laptop is rarely straight ahead). Measured on the user's own
 * tosses: the phone spins fast (7–12 rad/s) and jolts hard (20–38 m/s² besides gravity), for
 * a third to two thirds of a second, from a still hand back to a still hand.
 *
 * So a toss = from still, a burst whose turning speed reaches [turn] AND whose acceleration
 * reaches [jolt] quickly (within [PEAK_WITHIN_MS]), and it counts the moment the flick ends:
 * the spin has dropped well below its peak ([RELEASE]). Not when the hand is still again:
 * after a real toss the hand drifts on, and waiting for stillness both lost tosses ("kept
 * moving") and made the toss feel late. Picking the phone up or putting it down jolts
 * without the spin; turning it to landscape spins without the jolt; fiddling isn't quick
 * from still. Pure Kotlin: feed accelerometer samples (m/s², gravity
 * included) to [accel] and gyroscope samples (rad/s) to [gyro]; either returns true once per toss.
 * Without a gyroscope, [hasGyro] false: the jolt alone, set higher.
 */
class FlingGesture(
    private val hasGyro: Boolean = true,
    /** Peak acceleration besides gravity (m/s²). */
    private val jolt: Float = if (hasGyro) JOLT else JOLT_NO_GYRO,
    /** Peak turning speed (rad/s). */
    private val turn: Float = TURN,
) {

    enum class Phase { IDLE, MOVING }

    var phase = Phase.IDLE
        private set

    /** The last burst's peaks (for tuning logs): acceleration besides gravity and turning speed. */
    var lastJolt = 0f
        private set
    var lastTurn = 0f
        private set
    var lastMs = 0L
        private set

    /** Why the last burst didn't count; null after a toss. */
    var lastMiss: String? = null
        private set

    /**
     * The flick's spin at its fastest (rad/s, phone axes): z is the turn in the screen's plane
     * (negative = clockwise seen from the front), x tips the top away. For the throw animation.
     */
    var lastSpinX = 0f
        private set
    var lastSpinZ = 0f
        private set

    /** The latest readings. */
    var joltNow = 0f
        private set
    var turnNow = 0f
        private set

    private var calmAt = Long.MIN_VALUE / 2
    private var startAt = 0L
    private var settleFrom = -1L
    private var peakJolt = 0f
    private var peakTurn = 0f
    private var peakTurnAt = 0L
    private var gx = 0f
    private var gz = 0f
    private var peakX = 0f
    private var peakZ = 0f
    private var cooldownUntil = Long.MIN_VALUE / 2
    private var hasAccel = false

    /**
     * Which way the flick went, measured for tuning (toss = toward the laptop, away from you;
     * catch = toward you): the push away / pull toward you (gravity removed, along the level
     * direction out of the phone's back), which came first, and how far the phone turned:
     * tipping its top away (+) or toward you (−), twisting left/right, and per phone axis.
     */
    class Direction(
        val away: Float,
        val toward: Float,
        val first: String,
        val tiltDeg: Float,
        val yawDeg: Float,
        val xDeg: Float,
        val yDeg: Float,
        val zDeg: Float,
    )

    var lastDirection: Direction? = null
        private set

    private var hasGravity = false
    private var upX = 0f
    private var upY = 0f
    private var upZ = 0f
    private var fwdX = 0f
    private var fwdY = 0f
    private var fwdZ = 0f
    private var sideX = 0f
    private var sideY = 0f
    private var sideZ = 0f
    private var away = 0f
    private var toward = 0f
    private var first = "-"
    private var tilt = 0.0
    private var yaw = 0.0
    private var angX = 0.0
    private var angY = 0.0
    private var angZ = 0.0
    private var lastGyroAt = 0L

    private fun trackGravity(x: Float, y: Float, z: Float) {
        val n = sqrt(x * x + y * y + z * z)
        if (n < 4f) return
        val ux = x / n
        val uy = y / n
        val uz = z / n
        if (!hasGravity) {
            upX = ux; upY = uy; upZ = uz
            hasGravity = true
        } else {
            upX += GRAVITY_ALPHA * (ux - upX); upY += GRAVITY_ALPHA * (uy - upY); upZ += GRAVITY_ALPHA * (uz - upZ)
        }
        // Away from you: out of the phone's back made level (lying flat: its top edge).
        var fx: Float
        var fy: Float
        var fz: Float
        if (abs(upZ) < 0.94f) {
            fx = upZ * upX; fy = upZ * upY; fz = -1f + upZ * upZ
        } else {
            fx = -upY * upX; fy = 1f - upY * upY; fz = -upY * upZ
        }
        val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-3f)
        fwdX = fx / fl; fwdY = fy / fl; fwdZ = fz / fl
        // Side = up × forward: turning about it tips the top away or toward you.
        sideX = upY * fwdZ - upZ * fwdY
        sideY = upZ * fwdX - upX * fwdZ
        sideZ = upX * fwdY - upY * fwdX
    }

    fun reset() {
        phase = Phase.IDLE
        calmAt = Long.MIN_VALUE / 2
        settleFrom = -1L
        hasAccel = false
        joltNow = 0f
        turnNow = 0f
    }

    /** Accelerometer sample (m/s², gravity included). True when it completes a toss. */
    fun accel(timeMs: Long, x: Float, y: Float, z: Float): Boolean {
        // The size of the acceleration doesn't change when the phone only turns, so |a| − g is
        // the push itself, whatever the phone's angle.
        joltNow = abs(sqrt(x * x + y * y + z * z) - GRAVITY)
        hasAccel = true
        if (phase == Phase.IDLE && joltNow < STILL_JOLT) trackGravity(x, y, z)
        if (phase == Phase.MOVING && hasGravity) {
            val g = GRAVITY
            val f = (x - upX * g) * fwdX + (y - upY * g) * fwdY + (z - upZ * g) * fwdZ
            if (f > away) away = f
            if (-f > toward) toward = -f
            if (first == "-" && abs(f) >= DIRECTION_FIRST) first = if (f > 0) "away" else "toward"
        }
        return step(timeMs)
    }

    /** Gyroscope sample (rad/s). True when it completes a toss. */
    fun gyro(timeMs: Long, x: Float, y: Float, z: Float): Boolean {
        turnNow = sqrt(x * x + y * y + z * z)
        gx = x
        gz = z
        if (phase == Phase.MOVING && lastGyroAt > 0) {
            val dt = ((timeMs - lastGyroAt).coerceIn(0L, 100L)) / 1000.0
            tilt += (x * sideX + y * sideY + z * sideZ) * dt
            yaw += (x * upX + y * upY + z * upZ) * dt
            angX += x * dt; angY += y * dt; angZ += z * dt
        }
        lastGyroAt = timeMs
        return if (hasAccel) step(timeMs) else false
    }

    private fun step(timeMs: Long): Boolean {
        val still = joltNow < STILL_JOLT && (!hasGyro || turnNow < STILL_TURN)
        when (phase) {
            Phase.IDLE -> {
                if (still) calmAt = timeMs
                if (timeMs < cooldownUntil) return false
                val moving = joltNow >= START_JOLT || (hasGyro && turnNow >= START_TURN)
                if (moving) {
                    if (timeMs - calmAt > RAMP_MS) return false // already moving: not from a still hand
                    phase = Phase.MOVING
                    away = 0f; toward = 0f; first = "-"
                    tilt = 0.0; yaw = 0.0; angX = 0.0; angY = 0.0; angZ = 0.0
                    startAt = timeMs
                    settleFrom = -1L
                    peakJolt = joltNow
                    peakTurn = turnNow
                    peakTurnAt = timeMs
                    peakX = gx
                    peakZ = gz
                }
            }
            Phase.MOVING -> {
                peakJolt = max(peakJolt, joltNow)
                if (turnNow > peakTurn) {
                    peakTurn = turnNow
                    peakTurnAt = timeMs
                    peakX = gx
                    peakZ = gz
                }
                val strong = peakJolt >= jolt && (!hasGyro || (peakTurn >= turn && peakTurnAt - startAt <= PEAK_WITHIN_MS))
                if (strong) {
                    // The flick is over once its spin has fallen well below the peak (no
                    // gyroscope: once the jolt has).
                    val over = if (hasGyro) {
                        turnNow < peakTurn * RELEASE && joltNow < max(RELEASE_JOLT, peakJolt * RELEASE)
                    } else {
                        joltNow < RELEASE_JOLT
                    }
                    if (over) {
                        finish(timeMs, null)
                        cooldownUntil = timeMs + COOLDOWN_MS
                        return true
                    }
                }
                if (timeMs - startAt > MAX_MOVE_MS) {
                    finish(timeMs, if (strong) "kept spinning" else "kept moving")
                    return false
                }
                val settled = joltNow < SETTLE_JOLT && (!hasGyro || turnNow < SETTLE_TURN)
                if (!settled) {
                    settleFrom = -1L
                    return false
                }
                if (settleFrom < 0) settleFrom = timeMs
                if (timeMs - settleFrom >= SETTLE_MS) finish(timeMs, "too gentle")
            }
        }
        return false
    }

    private fun finish(timeMs: Long, miss: String?) {
        phase = Phase.IDLE
        lastJolt = peakJolt
        lastTurn = peakTurn
        lastMs = timeMs - startAt
        lastMiss = miss
        lastSpinX = peakX
        lastSpinZ = peakZ
        lastDirection = Direction(
            away, toward, first,
            Math.toDegrees(tilt).toFloat(), Math.toDegrees(yaw).toFloat(),
            Math.toDegrees(angX).toFloat(), Math.toDegrees(angY).toFloat(), Math.toDegrees(angZ).toFloat(),
        )
        calmAt = if (miss == null) timeMs else calmAt
    }

    companion object {
        const val GRAVITY = 9.81f
        private const val GRAVITY_ALPHA = 0.1f
        /** The first push or pull past this says which way the flick started (m/s²). */
        private const val DIRECTION_FIRST = 6f
        /**
         * A toss reaches both, within [MAX_MOVE_MS]. Tuned on the user's logs: real tosses
         * 10–34 m/s² with 6.4–16 rad/s in 0.34–0.53 s; accidental ones (moving the phone
         * around) spun at 5.7–5.9 or lasted 0.63–0.81 s.
         */
        const val JOLT = 10f
        const val TURN = 6.2f
        const val JOLT_NO_GYRO = 22f
        /** A burst starts above either. */
        const val START_JOLT = 5f
        const val START_TURN = 2.5f
        /** Still before: below both, within [RAMP_MS] of the start. */
        const val STILL_JOLT = 2.5f
        const val STILL_TURN = 1.2f
        const val RAMP_MS = 400L
        /** A burst that never got strong ends when still for [SETTLE_MS]. */
        const val SETTLE_JOLT = 3f
        const val SETTLE_TURN = 1.5f
        const val SETTLE_MS = 80L
        /** The fastest spin comes within this of the start: a flick is quick from rest. */
        const val PEAK_WITHIN_MS = 400L
        /** The flick is over: spin (and jolt) below this share of their peaks… */
        const val RELEASE = 0.4f
        /** …and the jolt below this at least. */
        const val RELEASE_JOLT = 6f
        /** Longest burst. */
        const val MAX_MOVE_MS = 700L
        const val COOLDOWN_MS = 2_000L
    }
}
