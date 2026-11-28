package io.github.meet46.omnibar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

/** When Google Photos says a photo was taken (local time, to the minute). */
data class PhotoTime(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int)

/** Fling's original photos: pure rules (no Android calls), covered by JVM tests. */
object FlingPhotoRules {

    const val PHOTOS = "com.google.android.apps.photos"
    const val PHOTO_VIEW = "com.google.android.apps.photos:id/photos_photofragment_components_background_photo_view"

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val DAY_MONTH_YEAR = Regex("""(\d{1,2})\s+([A-Za-z]{3,9})\.?,?\s+(\d{4})""")
    private val MONTH_DAY_YEAR = Regex("""([A-Za-z]{3,9})\.?\s+(\d{1,2}),?\s+(\d{4})""")
    private val TIME = Regex("""(\d{1,2})[:.](\d{2})\s*([AaPp]\.?\s?[Mm]\.?)?""")

    /**
     * Google Photos' "Photo taken on 23 Nov 2026 6:32 pm" (or "Nov 23, 2026 6:32 PM", or 24-hour
     * "18:32") → its date and minute; null for anything else (videos, other screens).
     */
    fun photoTime(description: String?): PhotoTime? {
        val text = description?.trim() ?: return null
        if (!text.startsWith("Photo", ignoreCase = true)) return null
        val dmy = DAY_MONTH_YEAR.find(text)
        val mdy = MONTH_DAY_YEAR.find(text)
        val (day, monthName, year) = when {
            dmy != null && month(dmy.groupValues[2]) != null -> Triple(dmy.groupValues[1], dmy.groupValues[2], dmy.groupValues[3])
            mdy != null && month(mdy.groupValues[1]) != null -> Triple(mdy.groupValues[2], mdy.groupValues[1], mdy.groupValues[3])
            else -> return null
        }
        val time = TIME.find(text.substringAfter(year)) ?: return null
        var hour = time.groupValues[1].toInt()
        val minute = time.groupValues[2].toInt()
        val half = time.groupValues[3].lowercase().filter { it.isLetter() }
        if (half == "pm" && hour < 12) hour += 12
        if (half == "am" && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        return PhotoTime(year.toInt(), month(monthName)!!, day.toInt(), hour, minute)
    }

    /** 1–12, or null. */
    private fun month(name: String): Int? = MONTHS.indexOf(name.take(3).lowercase()).takeIf { it >= 0 }?.plus(1)

    /**
     * Of several photos taken in the same minute, the one on screen: [distances] are how far each
     * one's small picture is from the screen's (smaller = closer). Its index, or -1 if none.
     */
    fun closest(distances: List<Double>): Int = distances.indices.minByOrNull { distances[it] } ?: -1

    /** Mean difference of two grey fingerprints (0–255). */
    fun distance(a: IntArray, b: IntArray): Double {
        if (a.size != b.size || a.isEmpty()) return Double.MAX_VALUE
        var sum = 0L
        for (i in a.indices) sum += abs(a[i] - b[i])
        return sum.toDouble() / a.size
    }

    /** Where a picture of [w]×[h] sits when fitted (centred) on a [screenW]×[screenH] screen. */
    fun fitted(w: Int, h: Int, screenW: Int, screenH: Int): IntArray {
        if (w <= 0 || h <= 0) return intArrayOf(0, 0, screenW, screenH)
        val scale = minOf(screenW.toDouble() / w, screenH.toDouble() / h)
        val fw = (w * scale).roundToInt().coerceIn(1, screenW)
        val fh = (h * scale).roundToInt().coerceIn(1, screenH)
        return intArrayOf((screenW - fw) / 2, (screenH - fh) / 2, fw, fh)
    }

    /** "8.3 MB" / "640 KB". */
    fun sizeLabel(bytes: Long): String =
        if (bytes >= 1_000_000) "%.1f MB".format(bytes / 1_000_000.0) else "${(bytes / 1000).coerceAtLeast(1)} KB"
}

/**
 * Google Photos' original files for Fling: which photo is on screen (its "taken on" minute,
 * then, among several from that minute, the one that looks like the screen) and its bytes,
 * exactly as stored. Needs photo access (READ_MEDIA_IMAGES), asked for on the dashboard.
 */
object FlingPhotos {

    private const val TAG = "OmniFling"
    private const val MINUTE_MS = 60_000L
    /** Larger than the receiver takes: the screen goes instead. */
    private const val MAX_BYTES = 64_000_000L
    private const val PRINT = 32
    private const val THUMB = 256

    val permission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    /** Asked for together: the photos, and their location left in (an identical copy). */
    val permissions: Array<String>
        get() = arrayOf(permission, Manifest.permission.ACCESS_MEDIA_LOCATION)

    fun hasAccess(context: Context): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Photo access: all photos, only the ones picked ("Select photos", Android 14+), or none. */
    enum class Access { ALL, SELECTED, NONE }

    fun access(context: Context): Access = when {
        hasAccess(context) -> Access.ALL
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED -> Access.SELECTED
        else -> Access.NONE
    }

    /** What the chip adds when the screen went instead of the photo for want of access. */
    fun accessHint(context: Context): String? = when (access(context)) {
        Access.ALL -> null
        Access.SELECTED -> "for originals, Omni-Bar › Original photos › Allow all"
        Access.NONE -> "allow photo access in Omni-Bar for the original"
    }

    private fun hasLocation(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    private class Candidate(val id: Long, val name: String, val mime: String, val size: Long)

    /**
     * The original of the photo Google Photos shows as [description], read whole; null when it
     * isn't on the phone (cloud only), can't be read, or there's no photo access.
     */
    suspend fun original(context: Context, description: String, screen: Bitmap?): FlingItem.Photo? = withContext(Dispatchers.IO) {
        if (!hasAccess(context)) return@withContext null
        val time = FlingPhotoRules.photoTime(description) ?: return@withContext null
        val started = SystemClock.uptimeMillis()
        val from = Calendar.getInstance().apply {
            clear()
            set(time.year, time.month - 1, time.day, time.hour, time.minute, 0)
        }.timeInMillis
        val candidates = try {
            query(context, from, from + MINUTE_MS)
        } catch (e: Exception) {
            Log.i(TAG, "photo lookup failed: ${e.javaClass.simpleName}")
            emptyList()
        }
        val pick = when {
            candidates.isEmpty() -> null
            candidates.size == 1 -> candidates[0]
            else -> closestToScreen(context, candidates, screen)
        }
        if (pick == null || pick.size > MAX_BYTES) {
            Log.i(TAG, "photo \"$description\": ${candidates.size} on the phone from that minute, none to send")
            return@withContext null
        }
        var uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, pick.id)
        // The file exactly as stored: otherwise Android zeroes the photo's GPS location in the copy.
        if (hasLocation(context)) uri = MediaStore.setRequireOriginal(uri)
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            Log.i(TAG, "photo read failed: ${e.javaClass.simpleName}")
            null
        } ?: return@withContext null
        Log.i(TAG, "photo \"$description\": ${pick.name} (${FlingPhotoRules.sizeLabel(bytes.size.toLong())}) of ${candidates.size} in ${SystemClock.uptimeMillis() - started} ms")
        FlingItem.Photo(SnapPicture(bytes, pick.mime), pick.name)
    }

    /** Photos taken in [from, to) (by date taken, or the file's date when it has none). */
    private fun query(context: Context, from: Long, to: Long): List<Candidate> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
        )
        val selection = "(${MediaStore.Images.Media.DATE_TAKEN} >= ? AND ${MediaStore.Images.Media.DATE_TAKEN} < ?) OR " +
            "(${MediaStore.Images.Media.DATE_TAKEN} IS NULL AND ${MediaStore.Images.Media.DATE_MODIFIED} >= ? AND ${MediaStore.Images.Media.DATE_MODIFIED} < ?)"
        val args = arrayOf(from.toString(), to.toString(), (from / 1000).toString(), (to / 1000).toString())
        val found = mutableListOf<Candidate>()
        context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                found += Candidate(
                    id = c.getLong(0),
                    name = c.getString(1) ?: "photo",
                    mime = c.getString(2) ?: "image/jpeg",
                    size = c.getLong(3),
                )
            }
        }
        return found
    }

    /** Among same-minute photos, the one whose small picture best matches the screen. */
    private fun closestToScreen(context: Context, candidates: List<Candidate>, screen: Bitmap?): Candidate? {
        if (screen == null) return candidates.first()
        val distances = candidates.map { candidate ->
            try {
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, candidate.id)
                val thumb = context.contentResolver.loadThumbnail(uri, Size(THUMB, THUMB), null)
                val rect = FlingPhotoRules.fitted(thumb.width, thumb.height, screen.width, screen.height)
                val shown = Bitmap.createBitmap(screen, rect[0], rect[1], rect[2], rect[3])
                val d = FlingPhotoRules.distance(print(thumb), print(shown))
                thumb.recycle()
                shown.recycle()
                d
            } catch (_: Exception) {
                Double.MAX_VALUE
            }
        }
        Log.i(TAG, "photo match: ${distances.joinToString { "%.0f".format(it) }}")
        return candidates.getOrNull(FlingPhotoRules.closest(distances))
    }

    /** A 32×32 grey fingerprint (finer than 12×12: photos from one burst look almost alike). */
    private fun print(bitmap: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(bitmap, PRINT, PRINT, true)
        val pixels = IntArray(PRINT * PRINT)
        small.getPixels(pixels, 0, PRINT, 0, 0, PRINT, PRINT)
        if (small !== bitmap) small.recycle()
        return IntArray(pixels.size) { i ->
            val p = pixels[i]
            (((p shr 16) and 0xFF) * 30 + ((p shr 8) and 0xFF) * 59 + (p and 0xFF) * 11) / 100
        }
    }
}
