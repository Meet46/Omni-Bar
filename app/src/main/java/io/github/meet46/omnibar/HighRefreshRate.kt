package io.github.meet46.omnibar

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.WindowManager

/**
 * Asks for the display's fastest mode (120 Hz on the phone) while our windows animate.
 * Without a request our overlay windows vote "no preference", and the system may run the
 * screen slower (e.g. 60 Hz under a video or a low-rate app).
 *
 * Only while needed: the bar's window requests it while it's shown, the edge pill only
 * while it's pressed or dragged, so an always-visible pill never keeps the screen at 120 Hz.
 */
object HighRefreshRate {

    /** The fastest mode at the current resolution, or null (single-mode display, no display). */
    fun fastestMode(context: Context): Display.Mode? {
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val current = display.mode
        return display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
    }

    /** Sets [p] to prefer the fastest mode (mode id and refresh rate). */
    fun request(p: WindowManager.LayoutParams, context: Context) {
        val mode = fastestMode(context) ?: return
        p.preferredDisplayModeId = mode.modeId
        p.preferredRefreshRate = mode.refreshRate
    }

    /** No preference again. */
    fun release(p: WindowManager.LayoutParams) {
        p.preferredDisplayModeId = 0
        p.preferredRefreshRate = 0f
    }
}
