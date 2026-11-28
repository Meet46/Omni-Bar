package io.github.meet46.omnibar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import io.github.meet46.omnibar.ui.theme.BarStyle
import io.github.meet46.omnibar.ui.theme.OmniBackdrop
import io.github.meet46.omnibar.ui.theme.OmniMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.util.function.Consumer

/**
 * Root view of the overlay window. ComposeView is final, so key/touch handling for
 * BACK and outside taps lives in this wrapper.
 */
@SuppressLint("ViewConstructor")
class OverlayRootLayout(
    context: Context,
    private val onDismissRequest: () -> Unit,
    /** Any touch on the bar's window (it may still be opening as not focusable). */
    private val onTouchDown: () -> Unit = {},
) : FrameLayout(context) {

    private var backCallback: Any? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                onDismissRequest()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onDismissRequest()
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouchDown()
        return super.dispatchTouchEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onDismissRequest()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerBackCallback()
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            unregisterBackCallback()
        }
        super.onDetachedFromWindow()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun registerBackCallback() {
        val dispatcher = findOnBackInvokedDispatcher() ?: return
        val callback = OnBackInvokedCallback { onDismissRequest() }
        try {
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            backCallback = callback
        } catch (_: Exception) {
            backCallback = null
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun unregisterBackCallback() {
        val callback = backCallback as? OnBackInvokedCallback ?: return
        try {
            findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(callback)
        } catch (_: Exception) {
        }
        backCallback = null
    }
}

/**
 * Shows / hides the floating Omni-Bar window. Works from any Context
 * (the accessibility service or MainActivity).
 *
 * With [keepWarm] (the service), the window, lifecycle owner and composition are built once
 * by [prepare] and stay attached while hidden: View.GONE, not focusable, not touchable, no
 * dim/blur. Opening then only flips flags, visibility and state. Without it (the dashboard
 * preview when the service is off) the window is added per open and removed on close.
 */
class OverlayController(
    context: Context,
    private val keepWarm: Boolean = false,
    /** Called once the bar has closed (window hidden or removed). */
    private val onClosed: () -> Unit = {},
    /** Hide (true) / restore (false) our other overlays, e.g. the edge pill. */
    private val onOtherOverlaysHidden: (Boolean) -> Unit = {},
) {

    private val context: Context = context
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val preferences = PreferencesManager(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Bar state holder; survives between opens. */
    val state = OmniBarState().also { it.historyManager = HistoryManager(preferences) }

    private var root: OverlayRootLayout? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var attached = false
    /** Visible, or animating out. */
    private var showing = false
    private var firstScanJob: Job? = null
    private var backdropJob: Job? = null
    /** This open uses the Glass style. */
    private var glass = false

    // Backdrop (dim + optional cross-window blur), animated in/out with the bar.
    private var backdropLevel = 0f
    private var blurListener: Any? = null
    private var blurEnabled: Boolean
        get() = state.blurActive
        set(value) {
            state.blurActive = value
        }

    private val safetyRemoval = Runnable { onExitFinished() }

    fun isShowing(): Boolean = showing

    /**
     * Warm start: builds the window and runs the first composition (and a measure pass)
     * offscreen, so the first open doesn't pay for it. No-op without overlay permission;
     * [show] then builds it on demand.
     */
    fun prepare() {
        if (!keepWarm || attached) return
        if (!Settings.canDrawOverlays(context)) return
        if (ensureWindow()) {
            mainHandler.post { warmMeasure() }
        }
    }

    /**
     * Shows the bar immediately with shimmer chips; [firstScan] (the trigger-time windows,
     * walked off the main thread) fills them in when it returns. [rescan] serves the
     * toolbar's Re-scan. With [autoFocus] false the input starts unfocused and the keyboard
     * stays hidden until the user taps the field.
     */
    fun show(
        autoFocus: Boolean,
        firstScan: suspend () -> BarContent,
        rescan: suspend () -> BarContent,
        /** Glass backdrop (already requested before this call); null = tint-only glass. */
        backdrop: (suspend () -> GlassBackdrop?)? = null,
    ) {
        if (showing) return
        val wm = windowManager ?: run {
            Toast.makeText(context, "Could not open Omni-Bar", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ensureWindow()) {
            // Nothing of ours is on screen at this point, so a Toast is allowed.
            Toast.makeText(context, "Could not show Omni-Bar", Toast.LENGTH_LONG).show()
            return
        }
        state.barStyle = preferences.barStyle
        glass = state.barStyle == BarStyle.Glass
        // Glass draws its own frosted backdrop: no blur-behind, just a light dim.
        blurEnabled = !glass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wm.isCrossWindowBlurEnabled
        backdropLevel = 0f
        // Open as not focusable, so the app below stays the active window and readable while
        // the first scan runs (see [allowFocus]). The dashboard preview opens with the
        // keyboard, so it's focusable at once.
        focusDeferred = !autoFocus
        focusExtendedForWeb = false
        openedAt = SystemClock.uptimeMillis()
        // If the system dropped our window (e.g. overlay permission revoked and re-granted),
        // rebuild it once.
        var revealed = revealWindow(wm, autoFocus)
        if (!revealed) {
            discardWindow()
            revealed = ensureWindow() && revealWindow(wm, autoFocus)
        }
        if (!revealed) {
            focusDeferred = false
            focusExtendedForWeb = false
            Toast.makeText(context, "Could not show Omni-Bar", Toast.LENGTH_LONG).show()
            return
        }
        val layout = root ?: return
        if (focusDeferred) {
            mainHandler.removeCallbacks(allowFocusAfterCap)
            mainHandler.postDelayed(allowFocusAfterCap, FOCUS_DEFER_MAX_MS)
        }

        state.rescan = rescan
        state.beginOpen(autoFocus)
        showing = true
        state.visible = true

        if (!glass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) registerBlurListener(wm)
        // The dim fades in Compose (one layer alpha); the window only gets its blur, once.
        applyBackdrop(1f)
        startJankWatch(layout)

        val openId = state.openId
        firstScanJob?.cancel()
        firstScanJob = scope.launch {
            val content = try {
                firstScan()
            } catch (_: Exception) {
                BarContent.fallback()
            }
            // The scan is done: the input can take focus (and the keyboard) now.
            if (state.openId == openId) allowFocus("scan done")
            if (showing && state.openId == openId) state.setContent(content)
        }
        backdropJob?.cancel()
        backdropJob = if (glass && backdrop != null) {
            scope.launch {
                val image = try {
                    backdrop()
                } catch (_: Exception) {
                    null
                }
                // Tint-only glass stays if it's unavailable (or this open already closed).
                if (image != null && showing && state.visible && state.openId == openId) state.backdrop = image
            }
        } else {
            null
        }
    }

    /** Makes the hidden window visible, focusable and touchable. False if the update failed. */
    private fun revealWindow(wm: WindowManager, autoFocus: Boolean): Boolean {
        val layout = root ?: return false
        val p = params ?: return false
        applyShownParams(p, autoFocus)
        layout.visibility = View.VISIBLE
        return try {
            wm.updateViewLayout(layout, p)
            true
        } catch (_: Exception) {
            layout.visibility = View.GONE
            false
        }
    }

    /** Builds the window (hidden) if it isn't attached yet. */
    private fun ensureWindow(): Boolean {
        if (attached) return true
        val wm = windowManager ?: return false
        val owner = OverlayLifecycleOwner()
        owner.create()
        val layout = OverlayRootLayout(
            context,
            onDismissRequest = { onBack() },
            // A tap while the bar is still opening as not focusable (e.g. on the input): focus now.
            onTouchDown = { allowFocus("touch") },
        )
        owner.attachTo(layout)
        val composeView = ComposeView(context).apply {
            // Keep the composition across hide/show; it's disposed only with the owner.
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))
            setContent {
                OmniBarUI(
                    state = state,
                    onRequestDismiss = { requestDismiss() },
                    onExitFinished = { mainHandler.post { onExitFinished() } },
                )
            }
        }
        layout.addView(
            composeView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        layout.visibility = View.GONE

        // Fixed-size, full-screen transparent window: the card's height can change (Grab text)
        // without resizing the window. The card is drawn barTopOffset from the top in Compose.
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            HIDDEN_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Origin at the screen's top-left (LAYOUT_IN_SCREEN | LAYOUT_NO_LIMITS, no inset
            // fitting), so Compose window coordinates are screen coordinates for the glass backdrop.
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            dimAmount = 0f
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title = "Omni-Bar"
        }

        try {
            wm.addView(layout, p)
        } catch (_: Exception) {
            owner.destroy()
            return false
        }
        root = layout
        lifecycleOwner = owner
        params = p
        attached = true
        return true
    }

    /** Measures the hidden composition once so layout code is warm too. */
    private fun warmMeasure() {
        val layout = root ?: return
        if (showing) return
        try {
            val width = context.resources.displayMetrics.widthPixels
            layout.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
        } catch (_: Exception) {
        }
    }

    // ---- Opening as not focusable while the first scan reads the app below ----

    /**
     * The bar is shown but not focusable yet. While our full-screen window has focus, the
     * app below is neither the active window nor in the accessibility window list (it's
     * covered), and Android blocks reading it mid-scan. Not focusable, the app stays the
     * active window and fully readable.
     */
    private var focusDeferred = false
    /** A web page is still building its tree: the cap is [FOCUS_DEFER_WEB_MAX_MS]. */
    private var focusExtendedForWeb = false
    private var openedAt = 0L
    private val allowFocusAfterCap = Runnable {
        allowFocus("${if (focusExtendedForWeb) FOCUS_DEFER_WEB_MAX_MS else FOCUS_DEFER_MAX_MS} ms cap")
    }

    /**
     * The first scan is polling a web view that's still building its accessibility tree:
     * wait up to [FOCUS_DEFER_WEB_MAX_MS] (from opening) instead of [FOCUS_DEFER_MAX_MS]
     * before taking focus. The scan finishing or a touch still gives focus at once. Safe to
     * call from any thread.
     */
    fun extendFocusDeferForWeb() {
        mainHandler.post {
            if (!focusDeferred || focusExtendedForWeb) return@post
            focusExtendedForWeb = true
            val remaining = (openedAt + FOCUS_DEFER_WEB_MAX_MS - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            mainHandler.removeCallbacks(allowFocusAfterCap)
            mainHandler.postDelayed(allowFocusAfterCap, remaining)
            Log.i("OmniScan", "focus: extended cap to $FOCUS_DEFER_WEB_MAX_MS ms for a loading web page")
        }
    }

    /**
     * Makes the bar focusable (input focus, keyboard, Back): when the first scan is done, on
     * the first touch, or after [FOCUS_DEFER_MAX_MS], whichever comes first. One window
     * update, only while a deferral is pending.
     */
    private fun allowFocus(reason: String) {
        if (!focusDeferred) return
        focusDeferred = false
        focusExtendedForWeb = false
        mainHandler.removeCallbacks(allowFocusAfterCap)
        val layout = root ?: return
        val p = params ?: return
        // Hidden for a Re-scan: its restore applies this (see withOverlayHidden).
        if (!showing || overlayHidden) return
        p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        try {
            windowManager?.updateViewLayout(layout, p)
        } catch (_: Exception) {
        }
        Log.i("OmniScan", "focus: bar focusable after $reason (${SystemClock.uptimeMillis() - openedAt} ms)")
    }

    private fun applyShownParams(p: WindowManager.LayoutParams, autoFocus: Boolean) {
        p.flags = SHOWN_FLAGS
        if (focusDeferred) p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        p.dimAmount = 0f
        // Every bar animation runs at the display's highest refresh rate.
        HighRefreshRate.request(p, context)
        val keyboardState = if (autoFocus) {
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        } else {
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        @Suppress("DEPRECATION")
        p.softInputMode = keyboardState or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (blurEnabled) p.flags = p.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            p.blurBehindRadius = 0
        }
    }

    private fun applyHiddenParams(p: WindowManager.LayoutParams) {
        p.flags = HIDDEN_FLAGS
        p.dimAmount = 0f
        HighRefreshRate.release(p)
        @Suppress("DEPRECATION")
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) p.blurBehindRadius = 0
    }

    private fun blurRadiusPx(): Int =
        if (preferences.reducedBlur) OmniBackdrop.BLUR_RADIUS_REDUCED_PX else OmniBackdrop.BLUR_RADIUS_PX

    // ---- Temporarily hiding the bar (Re-scan) ----

    /** Inside [withOverlayHidden]: the window is invisible and must not get dim/blur back. */
    private var overlayHidden = false

    /**
     * Runs [block] with the bar fully out of the way, then ALWAYS restores it.
     *
     * Our full-screen touchable window covers the app below, so while it's shown the system
     * drops that app from the accessibility window list (and a screenshot would include the
     * bar). This makes the window INVISIBLE, not focusable and not touchable with no dim/blur,
     * hides our other overlays (edge pill), waits 2 frames + 50 ms for the window state to
     * reach the system, runs [block], and puts everything back exactly as it was. The
     * composition is untouched, so text, Grab mode, filter and scroll positions survive.
     *
     * Call on the main thread. The bar is invisible while [block] runs: Re-scan reads the
     * screen in it (web retries included, so up to ~0.7 s on a page still loading), and
     * Grab text reads a loading page in it after the card has faded out.
     */
    suspend fun <T> withOverlayHidden(block: suspend () -> T): T {
        val layout = root
        val p = params
        val wm = windowManager
        if (overlayHidden || !showing || layout == null || p == null || wm == null) return block()

        val savedFlags = p.flags
        val savedDim = p.dimAmount
        val savedBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) p.blurBehindRadius else 0
        val openId = state.openId
        overlayHidden = true
        onOtherOverlaysHidden(true)
        try {
            layout.visibility = View.INVISIBLE
            p.flags = (savedFlags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and
                WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv() and
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
            p.dimAmount = 0f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) p.blurBehindRadius = 0
            val t0 = SystemClock.uptimeMillis()
            try {
                wm.updateViewLayout(layout, p)
            } catch (_: Exception) {
            }
            val t1 = SystemClock.uptimeMillis()
            awaitFrames(HIDE_SETTLE_FRAMES)
            val t2 = SystemClock.uptimeMillis()
            delay(HIDE_SETTLE_MS)
            val t3 = SystemClock.uptimeMillis()
            val result = block()
            Log.i(
                "OmniScan",
                "hide: layout ${t1 - t0} ms, frames ${t2 - t1} ms, settle ${t3 - t2} ms, " +
                    "block ${SystemClock.uptimeMillis() - t3} ms",
            )
            return result
        } finally {
            overlayHidden = false
            // Restore only if this open is still on screen; a close meanwhile has already
            // switched the window to its hidden (GONE) state.
            if (showing && state.visible && state.openId == openId && root === layout && params === p) {
                p.flags = savedFlags
                // Focus allowed while hidden (the scan finished, or the 600 ms cap): apply it.
                if (!focusDeferred) p.flags = p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                p.dimAmount = savedDim
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) p.blurBehindRadius = savedBlur
                layout.visibility = View.VISIBLE
                try {
                    wm.updateViewLayout(layout, p)
                } catch (_: Exception) {
                }
                // The backdrop may have animated meanwhile; re-apply its current level.
                applyBackdrop(backdropLevel)
            }
            // The edge pill stays hidden while the bar is open.
            onOtherOverlaysHidden(showing)
        }
    }

    private suspend fun awaitFrames(count: Int) {
        repeat(count) {
            suspendCancellableCoroutine { continuation ->
                val callback = Choreographer.FrameCallback { if (continuation.isActive) continuation.resume(Unit) }
                Choreographer.getInstance().postFrameCallback(callback)
                continuation.invokeOnCancellation { Choreographer.getInstance().removeFrameCallback(callback) }
            }
        }
    }

    /**
     * Cross-window blur behind the bar (Obsidian, when the system allows it): on at [level] 1,
     * off at 0. One window update per change, never per frame: the dim is drawn and animated
     * in Compose (a full-screen layer's alpha), so no animation goes through the window manager.
     */
    private fun applyBackdrop(level: Float) {
        if (level == backdropLevel && level == 0f) return
        backdropLevel = level
        val layout = root ?: return
        val p = params ?: return
        if (!showing || overlayHidden) return
        p.dimAmount = 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (blurEnabled) {
                p.flags = p.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                p.blurBehindRadius = (blurRadiusPx() * level).toInt()
            } else {
                p.flags = p.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                p.blurBehindRadius = 0
            }
        }
        try {
            windowManager?.updateViewLayout(layout, p)
        } catch (_: Exception) {
        }
    }

    // ---- Blur jank watch: if opening with full blur drops frames, use the reduced radius ----

    private var jankFrameNanos = 0L
    private var jankStartNanos = 0L
    private var jankLastNanos = 0L
    private var jankDropped = 0

    private val jankCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!showing || !blurEnabled || preferences.reducedBlur) return
            if (jankStartNanos == 0L) {
                jankStartNanos = frameTimeNanos
            } else if (frameTimeNanos - jankLastNanos > jankFrameNanos * OmniBackdrop.JANK_FRAME_FACTOR) {
                jankDropped++
            }
            jankLastNanos = frameTimeNanos
            if (jankDropped >= OmniBackdrop.JANK_FRAMES_TO_REDUCE) {
                preferences.reducedBlur = true
                applyBackdrop(backdropLevel)
                return
            }
            if (frameTimeNanos - jankStartNanos < OmniMotion.OPEN_JANK_WATCH_MS * NANOS_PER_MS) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private fun startJankWatch(layout: View) {
        val choreographer = Choreographer.getInstance()
        choreographer.removeFrameCallback(jankCallback)
        if (!blurEnabled || preferences.reducedBlur) return
        val refreshRate = layout.display?.refreshRate?.takeIf { it > 0f } ?: DEFAULT_REFRESH_RATE
        jankFrameNanos = (NANOS_PER_SECOND / refreshRate).toLong()
        jankStartNanos = 0L
        jankLastNanos = 0L
        jankDropped = 0
        // Skip the frame that applies the new window state; measure the animation after it.
        choreographer.postFrameCallback { choreographer.postFrameCallback(jankCallback) }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerBlurListener(wm: WindowManager) {
        val listener = Consumer<Boolean> { enabled ->
            // Blur can turn off at runtime (e.g. battery saver): fall back to the stronger dim.
            if (!glass && enabled != blurEnabled) {
                blurEnabled = enabled
                applyBackdrop(backdropLevel)
            }
        }
        try {
            wm.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
            blurListener = listener
        } catch (_: Exception) {
            blurListener = null
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun unregisterBlurListener() {
        @Suppress("UNCHECKED_CAST")
        val listener = blurListener as? Consumer<Boolean> ?: return
        try {
            windowManager?.removeCrossWindowBlurEnabledListener(listener)
        } catch (_: Exception) {
        }
        blurListener = null
    }

    /** Back: steps out of Pick text (its part editor first), otherwise closes the bar. */
    private fun onBack() {
        when {
            state.pickEditing != null -> state.closePickEditor()
            state.pickMode -> state.exitPick()
            else -> requestDismiss()
        }
    }

    /**
     * Pick text shows the real screen: the dim / blur fades out while it's on and back in
     * when it returns to the bar (both at the bar's open / close speeds).
     */
    private fun followPickMode() {
        scope.launch {
            snapshotFlow { state.cardHidden }.collect { picking ->
                if (!showing || !state.visible) return@collect
                applyBackdrop(if (picking) 0f else 1f)
            }
        }
    }

    init {
        followPickMode()
    }

    /** Starts the exit animation; the window is hidden once it finishes. */
    fun requestDismiss() {
        if (!showing || !state.visible) return
        state.visible = false
        // Closing: no point making it focusable now (it's hidden as not focusable anyway).
        focusDeferred = false
        focusExtendedForWeb = false
        mainHandler.removeCallbacks(allowFocusAfterCap)
        applyBackdrop(0f)
        // Fallback in case the exit animation never reports back.
        mainHandler.removeCallbacks(safetyRemoval)
        mainHandler.postDelayed(safetyRemoval, SAFETY_REMOVAL_MS)
    }

    /** Hides immediately and tears the window down (service unbinding / destroy). */
    fun dismissNow() {
        state.visible = false
        onExitFinished()
        firstScanJob?.cancel()
        firstScanJob = null
        discardWindow()
    }

    private fun onExitFinished() {
        mainHandler.removeCallbacks(safetyRemoval)
        // Ignore the warm-start report and reports from a close that was reversed by a reopen.
        if (!showing || state.visible) return
        showing = false
        focusDeferred = false
        focusExtendedForWeb = false
        mainHandler.removeCallbacks(allowFocusAfterCap)

        firstScanJob?.cancel()
        firstScanJob = null
        backdropJob?.cancel()
        backdropJob = null
        Choreographer.getInstance().removeFrameCallback(jankCallback)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) unregisterBlurListener()

        val layout = root
        if (layout != null) {
            try {
                val imm = context.getSystemService(InputMethodManager::class.java)
                imm?.hideSoftInputFromWindow(layout.windowToken, 0)
            } catch (_: Exception) {
            }
        }
        state.clearAfterClose()

        if (keepWarm && layout != null) {
            val p = params
            layout.visibility = View.GONE
            if (p != null) {
                applyHiddenParams(p)
                try {
                    windowManager?.updateViewLayout(layout, p)
                } catch (_: Exception) {
                    discardWindow()
                }
            }
        } else {
            discardWindow()
        }
        onClosed()
    }

    /** Removes the window and disposes its composition. */
    private fun discardWindow() {
        val layout = root
        val owner = lifecycleOwner
        root = null
        lifecycleOwner = null
        params = null
        attached = false
        if (layout != null) {
            try {
                windowManager?.removeView(layout)
            } catch (_: Exception) {
            }
        }
        owner?.destroy()
    }

    private companion object {
        const val SAFETY_REMOVAL_MS = 1200L
        const val HIDE_SETTLE_FRAMES = 2
        const val HIDE_SETTLE_MS = 50L
        /** The bar opens as not focusable for at most this long on normal screens (see allowFocus). */
        const val FOCUS_DEFER_MAX_MS = 600L
        /** Extended cap while a Chrome / WebView page is still building its accessibility tree. */
        const val FOCUS_DEFER_WEB_MAX_MS = 1200L
        const val NANOS_PER_MS = 1_000_000L
        const val NANOS_PER_SECOND = 1_000_000_000f
        const val DEFAULT_REFRESH_RATE = 60f

        /** Window origin = screen top-left, in both states. */
        const val SCREEN_LAYOUT_FLAGS = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        const val HIDDEN_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            SCREEN_LAYOUT_FLAGS

        // Full-screen window: outside taps are handled in Compose (no FLAG_WATCH_OUTSIDE_TOUCH).
        const val SHOWN_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            SCREEN_LAYOUT_FLAGS
    }
}
