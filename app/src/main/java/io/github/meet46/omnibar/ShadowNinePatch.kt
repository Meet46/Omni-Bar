package io.github.meet46.omnibar

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * A soft shadow around a rounded rectangle, blurred ONCE into a small bitmap and drawn
 * nine-sliced at any size. Drawing it is a handful of texture copies, so a card that changes
 * height every frame (expand / collapse, content appearing) never re-blurs on the GPU — a
 * BlurMaskFilter there cost ~6 ms of RenderThread time per frame.
 */
internal class ShadowNinePatch private constructor(
    private val image: ImageBitmap,
    /** How far the shadow reaches outside the rectangle, px. */
    private val reach: Int,
    /** Slice size: the reach plus the corner (where the edges stop curving), px. */
    private val slice: Int,
) {

    /**
     * Draws the shadow of the rectangle [left], [top], [width] × [height] (px). With
     * [outsideOnly] the middle isn't drawn (translucent glass: the caller clips the rest).
     */
    fun draw(scope: DrawScope, left: Float, top: Float, width: Float, height: Float, outsideOnly: Boolean) {
        val l = (left - reach).roundToInt()
        val t = (top - reach).roundToInt()
        val r = (left + width + reach).roundToInt()
        val b = (top + height + reach).roundToInt()
        // Slices can't be larger than half the shadow (very short cards): shrink them evenly.
        val sx = minOf(slice, (r - l) / 2)
        val sy = minOf(slice, (b - t) / 2)
        val src = image.width
        val mid = src - slice * 2 // 1 px: the flat middle of the blurred rectangle
        fun piece(srcX: Int, srcY: Int, srcW: Int, srcH: Int, dstX: Int, dstY: Int, dstW: Int, dstH: Int) {
            if (dstW <= 0 || dstH <= 0) return
            scope.drawImage(image, IntOffset(srcX, srcY), IntSize(srcW, srcH), IntOffset(dstX, dstY), IntSize(dstW, dstH))
        }
        val innerW = r - l - sx * 2
        val innerH = b - t - sy * 2
        // Corners.
        piece(0, 0, slice, slice, l, t, sx, sy)
        piece(slice + mid, 0, slice, slice, r - sx, t, sx, sy)
        piece(0, slice + mid, slice, slice, l, b - sy, sx, sy)
        piece(slice + mid, slice + mid, slice, slice, r - sx, b - sy, sx, sy)
        // Edges.
        piece(slice, 0, mid, slice, l + sx, t, innerW, sy)
        piece(slice, slice + mid, mid, slice, l + sx, b - sy, innerW, sy)
        piece(0, slice, slice, mid, l, t + sy, sx, innerH)
        piece(slice + mid, slice, slice, mid, r - sx, t + sy, sx, innerH)
        if (!outsideOnly) piece(slice, slice, mid, mid, l + sx, t + sy, innerW, innerH)
    }

    companion object {
        private val cache = HashMap<Triple<Int, Int, Int>, ShadowNinePatch>()

        /** The shadow for corner radius [cornerPx], blur [blurPx] and [color]; made once, then reused. */
        fun of(cornerPx: Float, blurPx: Float, color: Color): ShadowNinePatch {
            val key = Triple(cornerPx.roundToInt(), blurPx.roundToInt(), color.toArgb())
            return synchronized(cache) { cache.getOrPut(key) { create(cornerPx, blurPx, color) } }
        }

        private fun create(cornerPx: Float, blurPx: Float, color: Color): ShadowNinePatch {
            val reach = ceil(blurPx).toInt() + 1
            val corner = ceil(cornerPx).toInt()
            val slice = reach + corner
            val size = slice * 2 + 1
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color.toArgb()
                if (blurPx > 0f) maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
            }
            val rect = RectF(reach.toFloat(), reach.toFloat(), (size - reach).toFloat(), (size - reach).toFloat())
            Canvas(bitmap).drawRoundRect(rect, cornerPx, cornerPx, paint)
            bitmap.prepareToDraw()
            return ShadowNinePatch(bitmap.asImageBitmap(), reach, slice)
        }
    }
}
