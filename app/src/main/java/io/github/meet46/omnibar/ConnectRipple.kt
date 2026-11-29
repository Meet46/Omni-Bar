package io.github.meet46.omnibar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import io.github.meet46.omnibar.ui.theme.OmniBarTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalHapticFeedback
import io.github.meet46.omnibar.ui.components.confirm
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion

/**
 * The "connected" moment, NameDrop style: a wave of light ripples down from the top of the
 * screen (where the camera is), the content bends like liquid as it passes, a thin iridescent
 * rim rides the wavefront and a soft glow blooms at the top, then it all settles. One Confirm
 * haptic. Runs each time [trigger] goes up (0 = never). Android 13+ (a RuntimeShader); older
 * phones, and reduced motion, just show the content.
 */
@Composable
fun ConnectRipple(
    trigger: Int,
    modifier: Modifier = Modifier,
    durationMs: Int = RIPPLE_MS,
    haptic: Boolean = true,
    onDone: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val progress = remember { Animatable(1f) }
    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !reduced
    val shader = remember(supported) { if (supported) RippleShader.create() else null }
    LaunchedEffect(trigger) {
        if (trigger == 0) return@LaunchedEffect
        if (shader == null) {
            onDone()
            return@LaunchedEffect
        }
        if (haptic) haptics.confirm()
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMs, easing = RippleEasing))
        onDone()
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            renderEffect = if (shader != null && p < 1f && size.width > 0f) {
                RippleShader.effect(shader, size.width, size.height, p).asComposeRenderEffect()
            } else {
                null
            }
        },
    ) { content() }
}

/**
 * The ripple over whatever is on screen (another app, the bar): the screen as it is now (a
 * screenshot) is shown in a full-screen accessibility overlay that takes no touches, rippled,
 * then the overlay goes and the real screen is there again, unchanged. Main thread.
 */
class ScreenRippleWindow(private val context: Context) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var owner: OverlayLifecycleOwner? = null

    fun play(screen: Bitmap, haptic: Boolean, onDone: () -> Unit) {
        val wm = windowManager ?: return onDone()
        val lifecycle = OverlayLifecycleOwner().also { it.create() }
        val layout = FrameLayout(context)
        lifecycle.attachTo(layout)
        val image = screen.asImageBitmap()
        layout.addView(
            ComposeView(context).apply {
                setContent {
                    OmniBarTheme {
                        ConnectRipple(trigger = 1, durationMs = SCREEN_RIPPLE_MS, haptic = haptic, onDone = {
                            remove()
                            onDone()
                        }) {
                            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        }
                    }
                }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        val bounds = wm.maximumWindowMetrics.bounds
        val p = WindowManager.LayoutParams(
            bounds.width(),
            bounds.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            windowAnimations = 0
            title = "Omni-Bar ripple"
        }
        HighRefreshRate.request(p, context)
        try {
            wm.addView(layout, p)
            root = layout
            owner = lifecycle
        } catch (_: Exception) {
            lifecycle.destroy()
            onDone()
        }
    }

    fun remove() {
        val layout = root ?: return
        root = null
        try {
            windowManager?.removeView(layout)
        } catch (_: Exception) {
        }
        owner?.destroy()
        owner = null
    }
}

/** Over another app the screen is a still picture meanwhile, so a little quicker. */
private const val SCREEN_RIPPLE_MS = 1700

/** The whole ripple, start to settled. */
private const val RIPPLE_MS = 2200
/** Fast out of the top, gently easing as it reaches the bottom (like NameDrop's wave). */
private val RippleEasing = CubicBezierEasing(0.45f, 0.05f, 0.35f, 1f)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object RippleShader {

    fun create(): Any = RuntimeShader(AGSL)

    fun effect(shader: Any, width: Float, height: Float, progress: Float): RenderEffect {
        val s = shader as RuntimeShader
        s.setFloatUniform("size", width, height)
        // From the camera at the top centre.
        s.setFloatUniform("origin", width / 2f, height * ORIGIN_Y)
        s.setFloatUniform("progress", progress)
        return RenderEffect.createRuntimeShaderEffect(s, "content")
    }

    private const val ORIGIN_Y = 0.012f

    private const val AGSL = """
        uniform shader content;
        uniform float2 size;
        uniform float2 origin;
        uniform float progress;

        half3 iridescent(float t) {
            return half3(0.62 + 0.38 * sin(t), 0.62 + 0.38 * sin(t + 2.094), 0.62 + 0.38 * sin(t + 4.189));
        }

        half4 main(float2 p) {
            float2 d = p - origin;
            float dist = length(d);
            float2 dir = dist > 0.001 ? d / dist : float2(0.0, 1.0);
            float maxR = length(size);
            float r = progress * maxR * 1.05;
            float fade = 1.0 - smoothstep(0.72, 1.0, progress);

            // The wavefront band: the content bends outward like a lens passing through it.
            float band = 0.13 * maxR;
            float x = (dist - r) / band;
            float bend = x * exp(-x * x * 1.6);
            float amp = 66.0 * (1.0 - 0.5 * progress) * fade;
            float2 at = p - dir * bend * amp;
            half4 c = content.eval(at);

            // A light wash just behind the front.
            float behind = smoothstep(0.0, -1.6, x) * (1.0 - smoothstep(-1.6, -6.0, x));
            c.rgb += half3(0.12) * behind * fade;

            // The thin iridescent rim on the wavefront.
            float rim = exp(-pow((dist - r) / 18.0, 2.0));
            float halo = exp(-pow((dist - r) / 70.0, 2.0));
            float hue = atan(d.y, d.x) * 2.0 + progress * 9.0;
            half3 tint = iridescent(hue);
            c.rgb += tint * halo * 0.22 * fade;
            c.rgb = mix(c.rgb, tint, rim * 0.9 * fade);

            // A soft glow blooming at the top, where it all starts.
            float bloom = exp(-dist / (0.12 * maxR)) * sin(min(progress * 2.2, 1.0) * 3.14159);
            c.rgb += half3(0.55, 0.62, 1.0) * bloom * 0.55;

            return half4(clamp(c.rgb, 0.0, 1.0), c.a);
        }
    """
}
