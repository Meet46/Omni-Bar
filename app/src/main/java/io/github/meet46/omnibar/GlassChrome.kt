package io.github.meet46.omnibar

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.meet46.omnibar.ui.theme.BarPalette
import io.github.meet46.omnibar.ui.theme.GlassFixed
import io.github.meet46.omnibar.ui.theme.GlassMath
import io.github.meet46.omnibar.ui.theme.GlassTokens
import io.github.meet46.omnibar.ui.theme.OmniSizes
import java.util.Random
import kotlin.math.roundToInt

/**
 * What the glass card draws behind itself. All values are read in the draw phase, so the
 * 150 ms crossfade and the expand animation only redraw (nothing is blurred while animating).
 */
@Stable
class GlassSource(
    /** Blurred screenshot, or null (tint-only glass). */
    val backdrop: () -> GlassBackdrop?,
    /** 0 = tint-only (fallback opacity), 1 = backdrop fully shown (normal tint). */
    val reveal: () -> Float,
    /** The card's top-left on screen, in px. */
    val cardOffset: () -> Offset,
) {
    companion object {
        /** Dashboard hero: real transparency over its gradient, no screenshot. */
        val Preview = GlassSource(backdrop = { null }, reveal = { 1f }, cardOffset = { Offset.Zero })
    }
}

/** Small monochrome grain tile, generated once and tiled over the card at 3%. */
private object GlassNoise {
    private const val SIZE = 96
    private const val SEED = 0x0B5EL

    val image: ImageBitmap by lazy {
        val random = Random(SEED)
        val pixels = IntArray(SIZE * SIZE) { GlassMath.grey(random.nextInt(256)) }
        Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

/**
 * Glass card chrome: soft shadow outside the card, the blurred
 * backdrop scaled up to full screen (bilinear) and clipped to the card, the tint, 3% grain,
 * then the content and a 1.dp gradient border. Drawn at the laid-out height minus [hiddenPx]
 * like the Obsidian chrome, so expand/collapse only redraws.
 */
internal fun Modifier.glassChrome(
    palette: BarPalette,
    shape: Shape,
    elevated: Boolean,
    source: GlassSource,
    hiddenPx: () -> Float,
): Modifier = drawWithCache {
    val borderPx = OmniSizes.hairline.toPx()
    // Blurred once, drawn nine-sliced: a height change never re-blurs.
    val cornerPx = (shape.createOutline(size, layoutDirection, this) as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
    val shadow = ShadowNinePatch.of(cornerPx, GlassFixed.shadowBlur.toPx(), GlassFixed.shadow)
    val noise = ShaderBrush(ImageShader(GlassNoise.image, TileMode.Repeated, TileMode.Repeated))
    val stroke = Stroke(borderPx)
    val path = Path()
    val white = Color.White
    onDrawWithContent {
        val height = (size.height - hiddenPx()).coerceAtLeast(0f)
        val outline = shape.createOutline(Size(size.width, height), layoutDirection, this)
        path.reset()
        path.addOutline(outline)

        // Shadow only outside the card, so it never greys the translucent glass.
        if (elevated) {
            clipPath(path, ClipOp.Difference) { shadow.draw(this, 0f, 0f, size.width, height, outsideOnly = true) }
        }

        val backdrop = source.backdrop()
        val reveal = if (backdrop != null) source.reveal().coerceIn(0f, 1f) else 0f
        if (backdrop != null && reveal > 0f) {
            val origin = source.cardOffset()
            clipPath(path) {
                drawImage(
                    image = backdrop.image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(backdrop.image.width, backdrop.image.height),
                    dstOffset = IntOffset(-origin.x.roundToInt(), -origin.y.roundToInt()),
                    dstSize = IntSize(backdrop.screenWidth, backdrop.screenHeight),
                    alpha = reveal,
                    filterQuality = FilterQuality.Low, // bilinear
                )
            }
        }

        // Tint: fallback opacity until the backdrop is in, then the (contrast-guarded) glass tint.
        val readyAlpha = if (backdrop != null) guardedAlpha(palette, backdrop) else palette.cardAlpha
        val withBackdrop = if (backdrop != null) reveal else source.reveal()
        val tintAlpha = palette.cardFallbackAlpha + (readyAlpha - palette.cardFallbackAlpha) * withBackdrop
        drawOutline(outline, palette.cardColor.copy(alpha = tintAlpha))
        drawOutline(outline, noise, alpha = GlassTokens.NOISE_ALPHA)

        drawContent()

        val inner = shape.createOutline(
            Size((size.width - borderPx).coerceAtLeast(0f), (height - borderPx).coerceAtLeast(0f)),
            layoutDirection,
            this,
        )
        val border = Brush.verticalGradient(
            0f to white.copy(alpha = GlassTokens.BORDER_TOP_ALPHA),
            1f to white.copy(alpha = GlassTokens.BORDER_BOTTOM_ALPHA),
            startY = 0f,
            endY = height,
        )
        translate(borderPx / 2f, borderPx / 2f) { drawOutline(inner, border, style = stroke) }
    }
}

/**
 * Contrast guard: raise the tint over a very dark (light theme) or very bright (dark theme)
 * backdrop so secondary text keeps 4.5:1. Cached per backdrop.
 */
private fun guardedAlpha(palette: BarPalette, backdrop: GlassBackdrop): Float {
    val key = if (palette.dark) 1 else 0
    backdrop.guardCache[key]?.let { return it }
    val tint = if (palette.dark) GlassTokens.CARD_TINT_DARK else GlassTokens.CARD_TINT_LIGHT
    val text = if (palette.dark) GlassTokens.TEXT_SECONDARY_DARK else GlassTokens.TEXT_SECONDARY_LIGHT
    val extreme = if (palette.dark) backdrop.brightestGrey else backdrop.darkestGrey
    val alpha = GlassMath.guardedAlpha(tint, text, extreme, palette.cardAlpha, palette.cardFallbackAlpha)
    backdrop.guardCache[key] = alpha
    return alpha
}
