package io.github.meet46.omnibar.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.pill
import io.github.meet46.omnibar.ui.theme.LocalReducedMotion
import io.github.meet46.omnibar.ui.theme.OmniColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Omni Expressive shapes: soft polygons in the Material 3
 * Expressive family that morph into each other. All are normalized to the unit square.
 */
object OmniPolygons {

    val circle: RoundedPolygon = RoundedPolygon.circle(numVertices = 12).normalized()
    /** Scalloped 9-point cookie: the general icon tile. */
    val cookie9: RoundedPolygon = star(points = 9, innerRadius = 0.82f, rounding = 0.26f)
    /** Sunny 8-point burst: done / ready. */
    val sunny: RoundedPolygon = star(points = 8, innerRadius = 0.80f, rounding = 0.12f)
    /** Soft square with pinched sides: needs attention. */
    val cookie4: RoundedPolygon = star(points = 4, innerRadius = 0.84f, rounding = 0.40f, startDegrees = -45f)
    /** Four-leaf clover. */
    val clover4: RoundedPolygon = star(points = 4, innerRadius = 0.50f, rounding = 0.40f, innerRounding = 0.10f, startDegrees = -45f)
    val pentagon: RoundedPolygon = regular(sides = 5, rounding = 0.30f)
    /** Soft 10-point burst. */
    val softBurst: RoundedPolygon = star(points = 10, innerRadius = 0.86f, rounding = 0.10f)
    val pill: RoundedPolygon = RoundedPolygon.pill(width = 2f, height = 1.3f).normalized()

    /** The loading blob's shapes, in order (it loops back to the first). */
    val loaderMorphs: List<Morph> by lazy { loop(listOf(softBurst, cookie9, pentagon, pill, sunny, cookie4, circle)) }

    /** The dashboard header mark's shapes. */
    val markShapes: List<RoundedPolygon> = listOf(cookie9, sunny, clover4, cookie4, pentagon, softBurst)

    /** Icon tile shape for a status / accent colour. */
    fun tileFor(color: Color): RoundedPolygon = when (color) {
        OmniColors.success -> sunny
        OmniColors.warning -> cookie4
        else -> cookie9
    }

    private fun loop(shapes: List<RoundedPolygon>): List<Morph> =
        shapes.indices.map { Morph(shapes[it], shapes[(it + 1) % shapes.size]) }

    /** A star with [points] tips on the unit circle and valleys at [innerRadius]; first tip at [startDegrees]. */
    private fun star(
        points: Int,
        innerRadius: Float,
        rounding: Float,
        innerRounding: Float = rounding,
        startDegrees: Float = -90f,
    ): RoundedPolygon {
        val count = points * 2
        val vertices = FloatArray(count * 2)
        for (i in 0 until count) {
            val radius = if (i % 2 == 0) 1f else innerRadius
            val angle = (startDegrees + i * 180f / points) * PI.toFloat() / 180f
            vertices[2 * i] = radius * cos(angle)
            vertices[2 * i + 1] = radius * sin(angle)
        }
        val outer = CornerRounding(rounding)
        val inner = CornerRounding(innerRounding)
        return RoundedPolygon(vertices, perVertexRounding = List(count) { if (it % 2 == 0) outer else inner }).normalized()
    }

    private fun regular(sides: Int, rounding: Float, startDegrees: Float = -90f): RoundedPolygon {
        val vertices = FloatArray(sides * 2)
        for (i in 0 until sides) {
            val angle = (startDegrees + i * 360f / sides) * PI.toFloat() / 180f
            vertices[2 * i] = cos(angle)
            vertices[2 * i + 1] = sin(angle)
        }
        return RoundedPolygon(vertices, rounding = CornerRounding(rounding)).normalized()
    }
}

// ---------------------------------------------------------------------------------------------
// Drawing
// ---------------------------------------------------------------------------------------------

/** Fits the unit square into [size] (centred, aspect kept) and adds one cubic. */
private class UnitFit(size: Size) {
    val scale = min(size.width, size.height)
    val dx = (size.width - scale) / 2f
    val dy = (size.height - scale) / 2f

    fun add(path: Path, cubic: Cubic, first: Boolean) {
        if (first) path.moveTo(dx + cubic.anchor0X * scale, dy + cubic.anchor0Y * scale)
        path.cubicTo(
            dx + cubic.control0X * scale, dy + cubic.control0Y * scale,
            dx + cubic.control1X * scale, dy + cubic.control1Y * scale,
            dx + cubic.anchor1X * scale, dy + cubic.anchor1Y * scale,
        )
    }
}

/** [morph] at [progress] (0 = start shape, 1 = end shape) as a path filling [size]. */
fun Morph.toPath(progress: Float, size: Size, path: Path = Path()): Path {
    path.rewind()
    val fit = UnitFit(size)
    var first = true
    forEachCubic(progress) { cubic ->
        fit.add(path, cubic, first)
        first = false
    }
    path.close()
    return path
}

fun RoundedPolygon.toPath(size: Size, path: Path = Path()): Path {
    path.rewind()
    val fit = UnitFit(size)
    cubics.forEachIndexed { index, cubic -> fit.add(path, cubic, index == 0) }
    path.close()
    return path
}

// ---------------------------------------------------------------------------------------------
// Morph to a target shape (icon tiles, the header mark)
// ---------------------------------------------------------------------------------------------

/** A shape that morphs (with a quarter turn and a small pop) whenever its target changes. */
@Stable
class ShapeMorph internal constructor(initial: RoundedPolygon) {
    internal var morph by mutableStateOf(Morph(initial, initial))
    internal var current: RoundedPolygon = initial
    internal val progress = Animatable(1f)
    internal val turn = Animatable(0f)

    /** Draws the shape filling this draw scope (times [inset]) in [color]. */
    fun DrawScope.drawShape(color: Color, path: Path, inset: Float = 1f) {
        val p = progress.value.coerceIn(0f, 1f)
        morph.toPath(p, size, path)
        val pop = 1f + POP * sin(PI.toFloat() * p)
        rotate(turn.value) { scale(inset * pop) { drawPath(path, color) } }
    }

    private companion object {
        const val POP = 0.10f
    }
}

@Composable
fun rememberShapeMorph(target: RoundedPolygon): ShapeMorph {
    val reduced = LocalReducedMotion.current
    val state = remember { ShapeMorph(target) }
    LaunchedEffect(target) {
        if (state.current === target) return@LaunchedEffect
        state.morph = Morph(state.current, target)
        state.current = target
        if (reduced) {
            state.progress.snapTo(1f)
            return@LaunchedEffect
        }
        state.progress.snapTo(0f)
        launch { state.turn.animateTo(state.turn.value + QUARTER_TURN, spring(dampingRatio = 0.55f, stiffness = 220f)) }
        state.progress.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 260f))
    }
    return state
}

private const val QUARTER_TURN = 90f

// ---------------------------------------------------------------------------------------------
// Loading blob (replaces the spinner): morphs through seven shapes while it turns.
// ---------------------------------------------------------------------------------------------

private const val LOADER_STEP_MS = 650
/** Part of each step spent morphing; the rest holds the shape. */
private const val LOADER_MORPH_FRACTION = 0.7f
/** The shape fills this much of the indicator's box. */
private const val LOADER_INSET = 0.86f
private val LoaderEasing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)

@Composable
fun MorphLoader(color: Color, modifier: Modifier = Modifier) {
    if (LocalReducedMotion.current) {
        Spacer(
            modifier.drawWithCache {
                val path = OmniPolygons.cookie9.toPath(size)
                onDrawBehind { scale(LOADER_INSET) { drawPath(path, color) } }
            }
        )
        return
    }
    val morphs = OmniPolygons.loaderMorphs
    val cycle = rememberInfiniteTransition(label = "loader").animateFloat(
        initialValue = 0f,
        targetValue = morphs.size.toFloat(),
        animationSpec = infiniteRepeatable(tween(morphs.size * LOADER_STEP_MS, easing = LinearEasing)),
        label = "loaderCycle",
    )
    Spacer(
        modifier.drawWithCache {
            val path = Path()
            // Two full turns per loop, part steady, part with each morph.
            val stepTurn = 720f / morphs.size
            onDrawBehind {
                val value = cycle.value
                val step = value.toInt().coerceIn(0, morphs.lastIndex)
                val within = value - step
                val morphed = LoaderEasing.transform((within / LOADER_MORPH_FRACTION).coerceAtMost(1f))
                morphs[step].toPath(morphed, size, path)
                rotate(step * stepTurn + stepTurn * (0.4f * within + 0.6f * morphed)) {
                    scale(LOADER_INSET) { drawPath(path, color) }
                }
            }
        }
    )
}

// ---------------------------------------------------------------------------------------------
// Header mark: the app's pill-and-dot glyph on a slowly morphing shape. Tap to morph now.
// ---------------------------------------------------------------------------------------------

private const val MARK_STEP_MS = 3200L
private const val MARK_PILL_WIDTH = 0.50f
private const val MARK_PILL_HEIGHT = 0.20f
private const val MARK_DOT = 0.10f

@Composable
fun MorphMark(
    container: Color,
    pill: Color,
    dot: Color,
    modifier: Modifier = Modifier,
    /** Bumped by a tap: jump to the next shape now. */
    nudge: Int = 0,
) {
    val reduced = LocalReducedMotion.current
    val shapes = OmniPolygons.markShapes
    var index by remember { mutableStateOf(0) }
    LaunchedEffect(nudge) {
        if (nudge > 0) index = (index + 1) % shapes.size
        if (reduced) return@LaunchedEffect
        while (true) {
            delay(MARK_STEP_MS)
            index = (index + 1) % shapes.size
        }
    }
    val morph = rememberShapeMorph(shapes[index])
    Box(
        modifier = modifier.drawWithCache {
            val path = Path()
            onDrawBehind {
                with(morph) { drawShape(container, path) }
                // The app's glyph: a white pill with a coloured dot (never turns).
                val w = size.width * MARK_PILL_WIDTH
                val h = size.height * MARK_PILL_HEIGHT
                val left = (size.width - w) / 2f
                val top = (size.height - h) / 2f
                drawRoundRect(
                    color = pill,
                    topLeft = androidx.compose.ui.geometry.Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f),
                )
                val r = size.width * MARK_DOT / 2f
                drawCircle(color = dot, radius = r, center = androidx.compose.ui.geometry.Offset(left + h / 2f, top + h / 2f))
            }
        },
    )
}

// ---------------------------------------------------------------------------------------------
// Pop-in: a done check that springs in with a little spin.
// ---------------------------------------------------------------------------------------------

private const val POP_FROM_SCALE = 0.3f
private const val POP_FROM_TURN = -60f

@Composable
fun PopIn(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val reduced = LocalReducedMotion.current
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduced) progress.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 520f))
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            val s = POP_FROM_SCALE + (1f - POP_FROM_SCALE) * p
            scaleX = s
            scaleY = s
            rotationZ = POP_FROM_TURN * (1f - p)
            alpha = p.coerceIn(0f, 1f)
        },
        contentAlignment = Alignment.Center,
        content = content,
    )
}
