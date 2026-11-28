package io.github.meet46.omnibar

import io.github.meet46.omnibar.ui.theme.DashText
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import io.github.meet46.omnibar.ui.components.IconTile
import io.github.meet46.omnibar.ui.components.OmniSwitch
import io.github.meet46.omnibar.ui.components.drawBorder
import io.github.meet46.omnibar.ui.components.pressable
import io.github.meet46.omnibar.ui.components.tick
import io.github.meet46.omnibar.ui.components.toggle
import io.github.meet46.omnibar.ui.theme.LocalBarPalette
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniBarTheme
import io.github.meet46.omnibar.ui.theme.OmniColors
import io.github.meet46.omnibar.ui.theme.OmniMotion
import io.github.meet46.omnibar.ui.theme.OmniShapes
import io.github.meet46.omnibar.ui.theme.OmniSizes
import io.github.meet46.omnibar.ui.theme.OmniSpacing
import io.github.meet46.omnibar.ui.theme.OmniType
import io.github.meet46.omnibar.ui.theme.ProvideBarPalette
import io.github.meet46.omnibar.ui.theme.rememberBarPalette

/**
 * The small "Typing from laptop · Stop" pill shown while Ghost Keyboard runs: its own
 * overlay window (application overlay, wrap content, top centre below the status bar). Not
 * focusable, so the app keeps focus and its keyboard stays usable. Asks for the display's
 * fastest mode only while it animates in or out, never for the whole session. Call on the
 * main thread.
 */
class GhostPillWindow(private val context: Context, private val onStop: () -> Unit) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var owner: OverlayLifecycleOwner? = null
    private var shown by mutableStateOf(false)

    /** Once the appear spring has settled: no refresh-rate preference any more. */
    private val releaseRefreshRate = Runnable {
        val layout = root ?: return@Runnable
        val p = params ?: return@Runnable
        HighRefreshRate.release(p)
        try {
            windowManager?.updateViewLayout(layout, p)
        } catch (_: Exception) {
        }
    }

    fun show() {
        val wm = windowManager ?: return
        if (root != null) return
        val lifecycle = OverlayLifecycleOwner().also { it.create() }
        val layout = FrameLayout(context)
        lifecycle.attachTo(layout)
        val style = PreferencesManager(context).barStyle
        layout.addView(
            ComposeView(context).apply {
                setContent {
                    OmniBarTheme {
                        ProvideBarPalette(rememberBarPalette(style)) {
                            GhostPill(visible = shown, onStop = onStop)
                        }
                    }
                }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val density = context.resources.displayMetrics.density
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // The pill sits s8 below the status bar; the window starts PILL_SHADOW_ROOM above it.
            y = statusBarHeight(wm) + ((OmniSpacing.s8 - PILL_SHADOW_ROOM).value * density).toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
            title = "Omni-Bar Ghost Keyboard"
        }
        // The fastest refresh rate for the appear animation only.
        HighRefreshRate.request(p, context)
        try {
            wm.addView(layout, p)
            root = layout
            params = p
            owner = lifecycle
            shown = true
            main.postDelayed(releaseRefreshRate, APPEAR_SETTLE_MS)
        } catch (_: Exception) {
            lifecycle.destroy()
        }
    }

    /** Fades out (at the fastest refresh rate), then removes the window. */
    fun hide() {
        val layout = root ?: return
        main.removeCallbacks(releaseRefreshRate)
        params?.let { p ->
            HighRefreshRate.request(p, context)
            try {
                windowManager?.updateViewLayout(layout, p)
            } catch (_: Exception) {
            }
        }
        root = null
        params = null
        shown = false
        val lifecycle = owner
        owner = null
        main.postDelayed({
            try {
                windowManager?.removeView(layout)
            } catch (_: Exception) {
            }
            lifecycle?.destroy()
        }, OmniMotion.CLOSE_MS.toLong())
    }

    private fun statusBarHeight(wm: WindowManager): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout())
                .top
        } else {
            val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id != 0) context.resources.getDimensionPixelSize(id) else 0
        }
}

/** Room around the pill inside its window so its shadow isn't clipped. */
private val PILL_SHADOW_ROOM = OmniSpacing.s12
/** The appear spring (SpringOpen) settles well within this; then the refresh rate is let go. */
private const val APPEAR_SETTLE_MS = 500L
/**
 * The keyboard icon's slow, soft pulse after the session starts: alpha 1 → [PULSE_MIN_ALPHA]
 * → 1, [PULSE_CYCLES] times (3 s in all), then it stays still at full alpha.
 */
private const val PULSE_HALF_MS = 750
private const val PULSE_CYCLES = 2
private const val PULSE_MIN_ALPHA = 0.45f

/**
 * Opaque card tint (readable over any app), hairline border, 8dp shadow, like Pick text's
 * pill. Appears with a fade + 8dp drop on SpringOpen, leaves with the 140 ms close fade.
 */
@Composable
private fun GhostPill(visible: Boolean, onStop: () -> Unit) {
    val palette = LocalBarPalette.current
    val reduced = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val shape = OmniShapes.pill

    val presence = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        presence.animateTo(
            targetValue = if (visible) 1f else 0f,
            animationSpec = when {
                reduced -> OmniMotion.reducedFade()
                visible -> OmniMotion.SpringOpen
                else -> OmniMotion.closeTween()
            },
        )
    }
    // 3 s of pulse after the start, then still (nothing redraws while the session runs).
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        if (reduced) return@LaunchedEffect
        repeat(PULSE_CYCLES) {
            pulse.animateTo(PULSE_MIN_ALPHA, tween(PULSE_HALF_MS, easing = LinearEasing))
            pulse.animateTo(1f, tween(PULSE_HALF_MS, easing = LinearEasing))
        }
    }
    val dropPx = with(density) { OmniSpacing.s8.toPx() }

    Box(modifier = Modifier.padding(PILL_SHADOW_ROOM)) {
        Row(
            modifier = Modifier
                .graphicsLayer {
                    val p = presence.value
                    alpha = p.coerceIn(0f, 1f)
                    translationY = if (reduced) 0f else (p - 1f) * dropPx
                }
                .shadow(OmniSizes.textMenuElevation, shape)
                .clip(shape)
                .background(if (palette.glass) palette.cardColor else palette.cardColorOpaque)
                .drawBorder(OmniSizes.hairline, shape) { palette.innerBorder ?: palette.divider }
                .heightIn(min = OmniSizes.touchTarget)
                .padding(start = OmniSpacing.s16, end = OmniSpacing.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Keyboard,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier
                    .size(OmniSizes.icon)
                    .graphicsLayer { alpha = pulse.value },
            )
            Spacer(Modifier.width(OmniSpacing.s8))
            Text(text = "Typing from laptop", style = OmniType.toolbar, color = palette.textPrimary, maxLines = 1)
            Spacer(Modifier.width(OmniSpacing.s4))
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .pressable(enabled = visible, onClickLabel = "Stop Ghost Keyboard") {
                        haptics.tick()
                        onStop()
                    }
                    .padding(horizontal = OmniSpacing.s12),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "Stop", style = OmniType.toolbar, color = palette.accent, maxLines = 1)
            }
        }
    }
}

/** Dashboard row: "Ghost Keyboard" with its switch. Off: no chip, no command, nothing runs. */
@Composable
fun GhostSettingRow() {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var enabled by remember { mutableStateOf(GhostKeyboard.isEnabled(context)) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = enabled,
                interactionSource = null,
                indication = null,
                role = Role.Switch,
            ) { on ->
                haptics.toggle(on)
                GhostKeyboard.setEnabled(context, on)
                enabled = on
            }
            .heightIn(min = OmniSizes.touchTarget)
            .padding(horizontal = OmniSpacing.s16, vertical = OmniSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon = Icons.Rounded.Keyboard, color = OmniColors.accent)
        Spacer(Modifier.width(OmniSpacing.s8))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(OmniSpacing.s4),
        ) {
            Text(text = "Ghost Keyboard", style = DashText.rowTitle)
            Text(
                text = if (enabled) {
                    "Type on the laptop into the phone: tap a text box, open the bar, tap “Ghost Keyboard”."
                } else {
                    "Off: no chip and nothing runs."
                },
                style = DashText.rowCaption,
            )
        }
        Spacer(Modifier.width(OmniSpacing.s12))
        OmniSwitch(checked = enabled)
    }
}
