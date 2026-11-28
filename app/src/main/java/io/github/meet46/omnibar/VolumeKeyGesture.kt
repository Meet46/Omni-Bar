package io.github.meet46.omnibar

/**
 * The trigger volume key's gestures. Pure (times are uptime ms passed in) and unit-tested; the
 * accessibility service runs the actions and calls [tick] at [nextTickAt].
 *
 * - One press: one volume step, once the double-press window has passed (a second press may follow).
 * - Two quick presses: the bar opens (or closes).
 * - A third quick press: that was mashing the key, not the bar. The bar closes again, all three
 *   presses become volume steps, and every further quick press is a step at once.
 * - Holding: a volume step every [REPEAT_MS] until the key is let go. Android sends no key
 *   repeats to an accessibility service that filters keys, so the hold is timed here.
 */
class VolumeKeyGesture {

    sealed interface Action {
        data class Step(val count: Int) : Action
        data object ToggleBar : Action
        data object CloseBar : Action
    }

    private var down = false
    /** The first press, waiting to see whether a second one follows (its step is due after the window). */
    private var pendingPressAt: Long? = null
    /** The second press of a double press (the bar toggled). */
    private var toggledAt: Long? = null
    /** Presses before this are mashing: a step at once. */
    private var mashUntil = 0L
    /** The held key repeats (never the press that toggled the bar). */
    private var holdArmed = false
    private var nextRepeatAt = 0L
    private var holdSteps = 0

    fun keyDown(now: Long): List<Action> {
        down = true
        holdArmed = true
        holdSteps = 0
        nextRepeatAt = now + HOLD_MS
        if (now < mashUntil) {
            mashUntil = now + WINDOW_MS
            return listOf(Action.Step(1))
        }
        val toggled = toggledAt
        toggledAt = null
        if (toggled != null && now - toggled < WINDOW_MS) {
            mashUntil = now + WINDOW_MS
            return listOf(Action.CloseBar, Action.Step(3))
        }
        val actions = mutableListOf<Action>()
        val pending = pendingPressAt
        if (pending != null) {
            pendingPressAt = null
            if (now - pending < WINDOW_MS) {
                toggledAt = now
                holdArmed = false
                return listOf(Action.ToggleBar)
            }
            // Its timer is late: it was a single press.
            actions += Action.Step(1)
        }
        pendingPressAt = now
        return actions
    }

    fun keyUp(now: Long) {
        down = false
        holdArmed = false
        if (now < mashUntil) mashUntil = now + WINDOW_MS
    }

    /** Timer: a single press's step once the window has passed, and the held key's steps. */
    fun tick(now: Long): List<Action> {
        val actions = mutableListOf<Action>()
        val pending = pendingPressAt
        if (pending != null && now - pending >= WINDOW_MS) {
            pendingPressAt = null
            actions += Action.Step(1)
        }
        if (down && holdArmed && now >= nextRepeatAt) {
            actions += Action.Step(1)
            nextRepeatAt = now + REPEAT_MS
            // A lost key-up can't step the volume forever.
            if (++holdSteps >= MAX_HOLD_STEPS) holdArmed = false
        }
        return actions
    }

    /** When [tick] should run next; null = nothing waiting. */
    fun nextTickAt(): Long? {
        val pendingDue = pendingPressAt?.plus(WINDOW_MS)
        val repeatDue = if (down && holdArmed) nextRepeatAt else null
        return listOfNotNull(pendingDue, repeatDue).minOrNull()
    }

    /**
     * The other volume key is held too (both keys: Android's accessibility shortcut): that's
     * not a volume change, so the waiting step and the hold stop.
     */
    fun chord() {
        pendingPressAt = null
        holdArmed = false
    }

    /** Screen off or service gone: forget everything, no late steps. */
    fun reset() {
        down = false
        pendingPressAt = null
        toggledAt = null
        mashUntil = 0L
        holdArmed = false
        holdSteps = 0
    }

    companion object {
        /** Two presses closer than this are a double press. */
        const val WINDOW_MS = 350L
        /** Held key: one step this often. */
        const val REPEAT_MS = 80L
        /** Held key: the first repeat step (the single press's own step comes at [WINDOW_MS]). */
        const val HOLD_MS = WINDOW_MS + REPEAT_MS
        const val MAX_HOLD_STEPS = 100
    }
}
