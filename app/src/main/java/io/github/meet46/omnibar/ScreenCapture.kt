package io.github.meet46.omnibar

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Picture
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.meet46.omnibar.ui.theme.GlassMath
import io.github.meet46.omnibar.ui.theme.GlassTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Blurred, downscaled copy of the screen behind the bar. Memory only: never written
 * anywhere, and dropped when the bar closes.
 */
class GlassBackdrop(
    val image: ImageBitmap,
    /** Full screen size the image stands for (it's drawn scaled up to this). */
    val screenWidth: Int,
    val screenHeight: Int,
    /** Darkest / brightest grey level (0–255) where the card sits, for the contrast guard. */
    val darkestGrey: Int,
    val brightestGrey: Int,
) {
    /** Contrast-guarded tint alpha, per theme (0 light, 1 dark), computed once. */
    internal val guardCache = arrayOfNulls<Float>(2)
}

/**
 * Screenshots through the accessibility service (API 30+, `canTakeScreenshot`). Reusable:
 * [capture] gives the raw screen, [captureBackdrop] the glass backdrop. Failures (old API,
 * secure window, the 1-per-second limit) return null and never throw.
 */
object ScreenCapture {

    private const val TAG = "OmniGlass"

    /** Rows of the screen (as a fraction) the card can cover, for the contrast guard. */
    private const val CARD_BAND_FRACTION = 0.45f

    fun supported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /**
     * Takes a screenshot now. The request is issued synchronously, before this suspends, so
     * calling it right before showing the overlay captures the screen without our bar.
     * Returns the hardware buffer wrapped in a (hardware) bitmap, or null.
     */
    suspend fun capture(service: AccessibilityService): Shot? {
        if (!supported()) return null
        return captureApi30(service)
    }

    /** A captured screen. Call [close] when done (releases the hardware buffer). */
    class Shot(val bitmap: Bitmap, private val buffer: HardwareBuffer) {
        fun close() {
            try {
                bitmap.recycle()
            } catch (_: Exception) {
            }
            try {
                buffer.close()
            } catch (_: Exception) {
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureApi30(service: AccessibilityService): Shot? =
        suspendCancellableCoroutine { continuation ->
            try {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    service.mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                            val buffer = result.hardwareBuffer
                            val bitmap = try {
                                Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                            } catch (_: Exception) {
                                null
                            }
                            if (bitmap == null) {
                                buffer.close()
                                if (continuation.isActive) continuation.resume(null)
                                return
                            }
                            val shot = Shot(bitmap, buffer)
                            if (continuation.isActive) continuation.resume(shot) else shot.close()
                        }

                        override fun onFailure(errorCode: Int) {
                            // e.g. ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT (1 per second).
                            Log.i(TAG, "Screenshot unavailable (error $errorCode)")
                            if (continuation.isActive) continuation.resume(null)
                        }
                    },
                )
            } catch (e: Exception) {
                Log.i(TAG, "Screenshot request failed: ${e.javaClass.simpleName}")
                if (continuation.isActive) continuation.resume(null)
            }
        }

    /**
     * Screenshot → 1/6 scale → box blur (radius 12 at that scale) on Dispatchers.Default.
     * Null when unavailable or when the screen is blacked out (secure window).
     */
    suspend fun captureBackdrop(service: AccessibilityService): GlassBackdrop? {
        val shot = capture(service) ?: return null
        return withContext(Dispatchers.Default) {
            try {
                buildBackdrop(shot.bitmap)
            } catch (e: Exception) {
                Log.i(TAG, "Backdrop failed: ${e.javaClass.simpleName}; tint-only glass")
                null
            } finally {
                shot.close()
            }
        }
    }

    private fun buildBackdrop(screen: Bitmap): GlassBackdrop? {
        val started = SystemClock.elapsedRealtimeNanos()
        val fullW = screen.width
        val fullH = screen.height
        val w = (fullW / GlassTokens.DOWNSCALE).coerceAtLeast(1)
        val h = (fullH / GlassTokens.DOWNSCALE).coerceAtLeast(1)

        val small = downscale(screen, w, h)
        val scaledAt = SystemClock.elapsedRealtimeNanos()
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        small.recycle()
        // Force opaque: the blur and the contrast guard assume an opaque backdrop.
        for (i in pixels.indices) pixels[i] = pixels[i] or OPAQUE

        val radius = GlassTokens.BLUR_RADIUS / GlassTokens.BLUR_PASSES
        GlassMath.boxBlur(pixels, w, h, radius, GlassTokens.BLUR_PASSES)
        val blurredAt = SystemClock.elapsedRealtimeNanos()

        val (darkest, brightest) = GlassMath.extremes(pixels, w, 0, (h * CARD_BAND_FRACTION).toInt())
        Log.i(
            TAG,
            "downscale ${"%.1f".format((scaledAt - started) / NANOS_PER_MS)} ms, " +
                "blur ${"%.1f".format((blurredAt - scaledAt) / NANOS_PER_MS)} ms, " +
                "stats ${"%.1f".format((SystemClock.elapsedRealtimeNanos() - blurredAt) / NANOS_PER_MS)} ms",
        )
        if (GlassMath.luminance(GlassMath.grey(brightest)) < GlassTokens.SECURE_BLACK_LUMINANCE) {
            Log.i(TAG, "Screen is blacked out (secure window); tint-only glass")
            return null
        }
        val blurred = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        blurred.prepareToDraw()
        val ms = (SystemClock.elapsedRealtimeNanos() - started) / NANOS_PER_MS
        Log.i(TAG, "Backdrop ${w}x$h from ${fullW}x$fullH in ${"%.1f".format(ms)} ms")
        return GlassBackdrop(blurred.asImageBitmap(), fullW, fullH, darkest, brightest)
    }

    /**
     * Downscales the (hardware) screenshot to a small software bitmap. Preferred path: let
     * the GPU draw it small (Picture → hardware bitmap) so only the small image is read back.
     * Fallback: software copy of the full image, then scale.
     */
    private fun downscale(screen: Bitmap, w: Int, h: Int): Bitmap {
        if (screen.config == Bitmap.Config.HARDWARE) {
            try {
                val picture = Picture()
                val canvas = picture.beginRecording(w, h)
                canvas.drawBitmap(screen, null, Rect(0, 0, w, h), null)
                picture.endRecording()
                val gpuSmall = Bitmap.createBitmap(picture, w, h, Bitmap.Config.HARDWARE)
                val soft = gpuSmall.copy(Bitmap.Config.ARGB_8888, false)
                gpuSmall.recycle()
                if (soft != null) return soft
            } catch (_: Exception) {
                // Fall through to the software path.
            }
        }
        val software = if (screen.config == Bitmap.Config.ARGB_8888) screen else screen.copy(Bitmap.Config.ARGB_8888, false)
        val small = Bitmap.createScaledBitmap(software, w, h, true)
        if (software !== screen && software !== small) software.recycle()
        return small
    }

    private const val OPAQUE = 0xFF shl 24
    private const val NANOS_PER_MS = 1_000_000.0
}
