package io.github.meet46.omnibar.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.ui.unit.Density
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Motion tokens. Defined once, reused everywhere. */
object OmniMotion {
    private const val OPEN_DAMPING = 0.78f
    private const val OPEN_STIFFNESS = 420f
    // Omni Expressive: presses squish deeper and bounce back a little more.
    private const val PRESS_DAMPING = 0.52f
    private const val PRESS_STIFFNESS = 600f
    private const val LAYOUT_DAMPING = 0.85f
    private const val LAYOUT_STIFFNESS = 380f

    val SpringOpen = spring<Float>(dampingRatio = OPEN_DAMPING, stiffness = OPEN_STIFFNESS)
    val SpringPress = spring<Float>(dampingRatio = PRESS_DAMPING, stiffness = PRESS_STIFFNESS)
    val SpringLayout = spring<IntSize>(dampingRatio = LAYOUT_DAMPING, stiffness = LAYOUT_STIFFNESS)

    // Same physics, typed for other animated values.
    val SpringOpenOffset = spring<IntOffset>(dampingRatio = OPEN_DAMPING, stiffness = OPEN_STIFFNESS)
    val SpringPressDp = spring<Dp>(dampingRatio = PRESS_DAMPING, stiffness = PRESS_STIFFNESS)
    val SpringOpenDp = spring<Dp>(dampingRatio = OPEN_DAMPING, stiffness = OPEN_STIFFNESS)
    val SpringLayoutFloat = spring<Float>(dampingRatio = LAYOUT_DAMPING, stiffness = LAYOUT_STIFFNESS)

    const val CLOSE_MS = 140
    const val CONTENT_SWAP_MS = 160
    const val SUCCESS_MORPH_MS = 180
    const val SUCCESS_HOLD_MS = 260L
    const val STATUS_CROSSFADE_MS = 250
    const val REDUCED_FADE_MS = 100
    const val STAGGER_MS = 30L
    const val STAGGER_MAX = 8

    /** Backdrop dim/blur ramps on the overlay window (milliseconds). */
    const val BACKDROP_IN_MS = 220L
    const val BACKDROP_OUT_MS = CLOSE_MS.toLong()

    const val OPEN_SCALE = 0.94f
    /** Flex: the bar opens from smaller and higher, with an overshoot. */
    const val OPEN_SCALE_EXPRESSIVE = 0.88f
    val OpenOffsetExpressive: Dp = 18.dp
    val SpringOpenExpressive = spring<Float>(dampingRatio = 0.62f, stiffness = 380f)
    const val CLOSE_SCALE = 0.97f
    const val PRESS_SCALE = 0.94f

    val OpenOffset: Dp = 12.dp
    val CloseOffset: Dp = 6.dp
    val ChipSlide: Dp = 8.dp
    val ContentSwapSlide: Dp = 4.dp

    /** Grab-list collapse (Back): the expand reveal reversed, but faster. */
    const val COLLAPSE_MS = 180
    /** The Grab list slides up this far while it fades in. */
    val RevealSlide: Dp = 8.dp

    fun collapseTween(): FiniteAnimationSpec<Float> = tween(COLLAPSE_MS, easing = FastOutSlowInEasing)

    /** One sweep of the shimmer highlight across a placeholder chip. */
    const val SHIMMER_MS = 1100

    /** How long to watch frame times after the bar opens (blur jank detection). */
    const val OPEN_JANK_WATCH_MS = 450L

    /** Inline feedback (rescan result, soft error) stays this long in the preview pill. */
    const val FEEDBACK_VISIBLE_MS = 2400L

    const val SHAKE_MS = 320
    /** Error shake: 0 → 8 → −8 → 6 → −4 → 0 dp over 320 ms. */
    val ShakeKeyframes: List<Dp> = listOf(0.dp, 8.dp, (-8).dp, 6.dp, (-4).dp, 0.dp)

    val CloseEasing = FastOutLinearInEasing

    fun <T> closeTween(): FiniteAnimationSpec<T> = tween(CLOSE_MS, easing = CloseEasing)
    fun <T> swapTween(): FiniteAnimationSpec<T> = tween(CONTENT_SWAP_MS, easing = LinearOutSlowInEasing)
    fun <T> morphTween(): FiniteAnimationSpec<T> = tween(SUCCESS_MORPH_MS)
    fun <T> reducedFade(): FiniteAnimationSpec<T> = tween(REDUCED_FADE_MS)

    /** Glass: the blurred backdrop crossfades in over the tint-only glass. */
    const val GLASS_BACKDROP_FADE_MS = 150
    fun backdropFade(): FiniteAnimationSpec<Float> = tween(GLASS_BACKDROP_FADE_MS, easing = LinearOutSlowInEasing)
    /** The dim behind the bar fading in as it opens (decelerating). */
    fun backdropIn(): FiniteAnimationSpec<Float> = tween(BACKDROP_IN_MS.toInt(), easing = LinearOutSlowInEasing)
    fun statusCrossfade(): FiniteAnimationSpec<Color> = tween(STATUS_CROSSFADE_MS)

    /** Runs the error shake on [offset] (pixels). Skipped under reduced motion. */
    suspend fun shake(offset: Animatable<Float, AnimationVector1D>, density: Density, reduced: Boolean) {
        if (reduced) return
        val steps = ShakeKeyframes.map { with(density) { it.toPx() } }
        val stepMs = SHAKE_MS / (steps.size - 1)
        offset.snapTo(steps.first())
        offset.animateTo(
            targetValue = steps.last(),
            animationSpec = keyframes {
                durationMillis = SHAKE_MS
                steps.forEachIndexed { index, value -> value at index * stepMs }
            },
        )
    }

    /** True when the user turned animations off (Developer options / Accessibility). */
    fun isReducedMotion(context: Context): Boolean = try {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    } catch (_: Exception) {
        false
    }
}

/** Provided at every composition root (overlay and dashboard). */
val LocalReducedMotion = staticCompositionLocalOf { false }
