package io.github.meet46.omnibar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.BlurMaskFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniBarTheme
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import kotlin.math.abs

/**
 * Root of the edge-pill window. It consumes every touch itself: a tap opens the bar,
 * a drag (beyond the touch slop, any direction) moves the window.
 */
@SuppressLint("ViewConstructor")
private class EdgePillLayout(
    context: Context,
    private val onTouch: (MotionEvent) -> Boolean,
) : FrameLayout(context) {
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = onTouch(event)
}

/**
 * The optional floating edge trigger. Owned by the
 * accessibility service; shown only when the preference is on and overlay permission exists.
 */
class EdgePillController(
    private val context: Context,
    private val preferences: PreferencesManager,
    private val onTap: () -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var root: EdgePillLayout? = null
    private var owner: OverlayLifecycleOwner? = null
    private var params: WindowManager.LayoutParams? = null

    private val pressed = mutableStateOf(false)
    private val hidden = mutableStateOf(false)
    /** Which way the pill hugs: an edge, or nothing (left floating where it was dropped). */
    private val side = mutableStateOf(PillSide.RIGHT)

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    private val mainHandler = Handler(Looper.getMainLooper())

    /** After the release spring has settled: no refresh-rate preference (saves battery). */
    private val releaseRefreshRate = Runnable {
        val layout = root ?: return@Runnable
        val p = params ?: return@Runnable
        HighRefreshRate.release(p)
        update(layout, p)
    }

    /** Adds or removes the pill to match the preference + permission. */
    fun sync() {
        val shouldShow = preferences.edgePillEnabled && Settings.canDrawOverlays(context)
        if (shouldShow && root == null) show() else if (!shouldShow && root != null) remove()
    }

    /**
     * Hides the pill while the bar is open: at once (one redraw at alpha 0, so it never keeps
     * rendering alongside the bar's opening animation on the shared render thread) and stops
     * taking touches. Its window stays visible: hiding the window would rebuild its surface
     * inside the bar's first frame. Shown again after the bar has closed, with a fade.
     */
    fun setHidden(value: Boolean) {
        if (hidden.value == value) return
        hidden.value = value
        val layout = root ?: return
        val p = params ?: return
        p.flags = if (value) {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        update(layout, p)
    }

    /** Applies the saved position (e.g. preference changed) when not dragging. */
    fun applySavedY() {
        val layout = root ?: return
        val p = params ?: return
        if (dragging) return
        p.y = clampY(preferences.edgePillY)
        placeX(p, preferences.edgePillX)
        update(layout, p)
    }

    /** x from the saved value: the right edge, or where it was left (kept on screen). */
    private fun placeX(p: WindowManager.LayoutParams, saved: Int) {
        val max = maxX(p.width)
        p.x = if (saved == PreferencesManager.EDGE_PILL_RIGHT) max else saved.coerceIn(0, max)
        side.value = sideOf(p.x, max)
    }

    private fun sideOf(x: Int, max: Int): PillSide = when {
        x >= max -> PillSide.RIGHT
        x <= 0 -> PillSide.LEFT
        else -> PillSide.FREE
    }

    private fun maxX(windowWidth: Int): Int = (screenWidth() - windowWidth).coerceAtLeast(0)

    fun remove() {
        mainHandler.removeCallbacks(releaseRefreshRate)
        val layout = root ?: return
        root = null
        params = null
        dragging = false
        pressed.value = false
        try {
            windowManager?.removeView(layout)
        } catch (_: Exception) {
        }
        owner?.destroy()
        owner = null
    }

    private fun show() {
        val wm = windowManager ?: return
        val density = context.resources.displayMetrics.density
        val lifecycle = OverlayLifecycleOwner().also { it.create() }
        val layout = EdgePillLayout(context, ::handleTouch)
        lifecycle.attachTo(layout)
        layout.addView(
            ComposeView(context).apply {
                setContent {
                    OmniBarTheme {
                        EdgePill(pressed = pressed.value, hidden = hidden.value, side = side.value)
                    }
                }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        layout.contentDescription = "Open Omni-Bar"

        val p = WindowManager.LayoutParams(
            (OmniSizes.edgePillTouchWidth.value * density).toInt(),
            (OmniSizes.edgePillWindowHeight.value * density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            title = "Omni-Bar edge pill"
        }
        p.y = clampY(preferences.edgePillY, p.height)
        placeX(p, preferences.edgePillX)
        if (hidden.value) p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

        try {
            wm.addView(layout, p)
            root = layout
            params = p
            owner = lifecycle
        } catch (_: Exception) {
            lifecycle.destroy()
        }
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        val layout = root ?: return false
        val p = params ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = p.x
                startY = p.y
                dragging = false
                pressed.value = true
                // The press, drag and release springs run at the display's fastest rate.
                mainHandler.removeCallbacks(releaseRefreshRate)
                HighRefreshRate.request(p, context)
                update(layout, p)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragging = true
                if (dragging) {
                    p.x = (startX + dx.toInt()).coerceIn(0, maxX(p.width))
                    p.y = clampY(startY + dy.toInt())
                    // While moving it's drawn in the middle of its window (under the finger).
                    side.value = PillSide.FREE
                    update(layout, p)
                }
            }
            MotionEvent.ACTION_UP -> {
                pressed.value = false
                mainHandler.postDelayed(releaseRefreshRate, REFRESH_HOLD_MS)
                if (dragging) {
                    dragging = false
                    drop(layout, p)
                } else {
                    layout.performClick()
                    onTap()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed.value = false
                mainHandler.postDelayed(releaseRefreshRate, REFRESH_HOLD_MS)
                if (dragging) {
                    dragging = false
                    drop(layout, p)
                }
            }
        }
        return true
    }

    /**
     * Let go after a drag: near the left or right edge it snaps to that edge; anywhere else it
     * stays where it was dropped (out of the thumb's way). The position is remembered.
     */
    private fun drop(layout: EdgePillLayout, p: WindowManager.LayoutParams) {
        val max = maxX(p.width)
        val snap = (SNAP_DP * context.resources.displayMetrics.density).toInt()
        p.x = when {
            p.x <= snap -> 0
            p.x >= max - snap -> max
            else -> p.x
        }
        side.value = sideOf(p.x, max)
        update(layout, p)
        preferences.edgePillY = p.y
        preferences.edgePillX = if (p.x >= max) PreferencesManager.EDGE_PILL_RIGHT else p.x
    }

    private fun screenWidth(): Int {
        val wm = windowManager ?: return context.resources.displayMetrics.widthPixels
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.width()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels
        }
    }

    /**
     * Between the status bar and the gesture / navigation bar: dragged under either, the pill
     * was hidden and couldn't be grabbed again.
     */
    private fun clampY(y: Int, windowHeight: Int = params?.height ?: 0): Int {
        val (top, bottom) = systemBars()
        val max = (screenHeight() - bottom - windowHeight).coerceAtLeast(top)
        return y.coerceIn(top, max)
    }

    /** Heights of the status bar (top) and the gesture / navigation bar (bottom), in px. */
    private fun systemBars(): Pair<Int, Int> {
        val wm = windowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val insets = wm.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            return insets.top to insets.bottom
        }
        val res = context.resources
        fun dimen(name: String): Int {
            val id = res.getIdentifier(name, "dimen", "android")
            return if (id != 0) res.getDimensionPixelSize(id) else 0
        }
        return dimen("status_bar_height") to dimen("navigation_bar_height")
    }

    private fun screenHeight(): Int {
        val wm = windowManager ?: return context.resources.displayMetrics.heightPixels
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.heightPixels
        }
    }

    private companion object {
        /** The release spring (SpringOpen) settles well within this. */
        const val REFRESH_HOLD_MS = 500L

        /** Dropped this close to the left or right edge: it snaps onto that edge. */
        const val SNAP_DP = 48
    }

    private fun update(layout: EdgePillLayout, p: WindowManager.LayoutParams) {
        try {
            windowManager?.updateViewLayout(layout, p)
        } catch (_: Exception) {
        }
    }
}

/**
 * Two-tone so it shows on any background: #1C1C1E at 75% with a white 85% 1.dp border and a
 * soft 4.dp black 25% shadow. Rest 5×64; touched 7×72 with the fill at 90% (SpringPress);
 * release springs back (SpringOpen). Every animated value is read only while drawing (size,
 * fill) or in the layer (alpha): a press never recomposes or re-measures anything.
 */
/** Where the pill sits in its window: against the right or left edge, or centred (floating). */
private enum class PillSide { LEFT, RIGHT, FREE }

@Composable
private fun EdgePill(pressed: Boolean, hidden: Boolean, side: PillSide) {
    val reduced = LocalReducedMotion.current
    val press = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        press.animateTo(
            targetValue = if (pressed) 1f else 0f,
            animationSpec = when {
                reduced -> OmniMotion.reducedFade()
                pressed -> OmniMotion.SpringPress
                else -> OmniMotion.SpringOpen // snap back after a tap/drag
            },
        )
    }
    // Hidden at once (the window is invisible meanwhile); back with a fade.
    val shown = remember { Animatable(if (hidden) 0f else 1f) }
    LaunchedEffect(hidden) {
        if (hidden) {
            shown.snapTo(0f)
        } else {
            shown.animateTo(1f, if (reduced) OmniMotion.reducedFade() else OmniMotion.swapTween())
        }
    }
    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown.value }
            .drawWithCache {
                val end = OmniSpacing.s4.toPx()
                val border = OmniSizes.edgePillBorder.toPx()
                val restWidth = OmniSizes.edgePillWidth.toPx()
                val pressedWidth = OmniSizes.edgePillWidthActive.toPx()
                val restHeight = OmniSizes.edgePillHeight.toPx()
                val pressedHeight = OmniSizes.edgePillHeightActive.toPx()
                val shadowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = OmniColors.edgePillShadow.toArgb()
                    maskFilter = BlurMaskFilter(OmniSizes.edgePillShadow.toPx(), BlurMaskFilter.Blur.NORMAL)
                }
                val stroke = Stroke(border)
                onDrawBehind {
                    val p = press.value
                    val width = restWidth + (pressedWidth - restWidth) * p
                    val height = restHeight + (pressedHeight - restHeight) * p
                    val left = when (side) {
                        PillSide.RIGHT -> size.width - end - width
                        PillSide.LEFT -> end
                        PillSide.FREE -> (size.width - width) / 2f
                    }
                    val top = (size.height - height) / 2f
                    val radius = CornerRadius(width / 2f)
                    drawIntoCanvas {
                        it.nativeCanvas.drawRoundRect(left, top, left + width, top + height, width / 2f, width / 2f, shadowPaint)
                    }
                    val fillAlpha = OmniColors.EDGE_PILL_FILL_ALPHA +
                        (OmniColors.EDGE_PILL_FILL_ALPHA_PRESSED - OmniColors.EDGE_PILL_FILL_ALPHA) * p.coerceIn(0f, 1f)
                    drawRoundRect(OmniColors.edgePillFill.copy(alpha = fillAlpha), Offset(left, top), Size(width, height), radius)
                    // Border inside the pill's edge.
                    val inset = border / 2f
                    drawRoundRect(
                        color = OmniColors.edgePillBorder,
                        topLeft = Offset(left + inset, top + inset),
                        size = Size(width - border, height - border),
                        cornerRadius = CornerRadius((width - border) / 2f),
                        style = stroke,
                    )
                }
            },
    )
}
