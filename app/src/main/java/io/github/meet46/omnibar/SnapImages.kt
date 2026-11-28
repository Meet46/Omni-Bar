package io.github.meet46.omnibar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** A picture ready to send: JPEG or PNG bytes. */
class SnapPicture(val bytes: ByteArray, val mime: String)

/** Snap to Laptop's rules (pure, unit-tested). */
object SnapRules {

    const val MAX_IMAGE_BYTES = 30_000_000
    /** Longest side sent to the laptop: sharp in a document, light on the clipboard. */
    const val MAX_EDGE = 2560
    const val JPEG_QUALITY = 90
    /** A PNG (a screenshot) up to this size and MAX_EDGE goes exactly as it is. */
    const val KEEP_PNG_BYTES = 8_000_000L
    const val PNG = "image/png"
    const val JPEG = "image/jpeg"
    /** Laptop script with pictures (POST /clip/image, pictures in GET /pull). */
    const val PICTURES_SCRIPT_VERSION = 5

    const val SENT = "Picture on laptop clipboard · Ctrl+V"
    const val GOT = "Picture from laptop · saved & copied"
    const val NOT_A_PICTURE = "Couldn't read that picture"
    const val TOO_BIG = "That picture is over 30 MB"
    const val NO_CAMERA = "No camera app found"
    const val NO_SAVE = "Couldn't save the picture on the phone"
    const val NO_TEXT_OLD_SCRIPT = "No text on laptop clipboard (update the laptop script to get pictures)"

    /** The laptop answered From PC with a picture (not the JSON text answer). */
    fun isPictureType(contentType: String?): Boolean = contentType?.trim()?.startsWith("image/", ignoreCase = true) == true

    /** "image/png" / "image/jpeg" from a picture's first bytes; null for anything else. */
    fun mimeOf(bytes: ByteArray): String? = when {
        bytes.size >= PNG_MAGIC.size && PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] } -> PNG
        bytes.size >= JPEG_MAGIC.size && JPEG_MAGIC.indices.all { bytes[it] == JPEG_MAGIC[it] } -> JPEG
        else -> null
    }

    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

    /** [width] × [height] scaled down (never up) so the longest side is at most [maxEdge]. */
    fun targetSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= maxEdge || longest <= 0) return width to height
        val scale = maxEdge.toFloat() / longest
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /** A screenshot-sized PNG goes exactly as it is (no re-encoding, no quality loss). */
    fun keepAsIs(mime: String?, width: Int, height: Int, bytes: Long): Boolean =
        mime == PNG && width > 0 && height > 0 && max(width, height) <= MAX_EDGE && bytes in 1..KEEP_PNG_BYTES

    /** "Omni-Bar 2026-11-24 13.14.56.png". */
    fun fileName(mime: String, time: Date): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(time)
        return "Omni-Bar $stamp" + if (mime == PNG) ".png" else ".jpg"
    }
}

/**
 * Pictures for Snap to Laptop: reading one to send (rotated the way it's shown, at most
 * 2560 px), keeping one from the laptop (Pictures/Omni-Bar + the clipboard), the camera's
 * output file, and the picture on the phone's clipboard.
 */
object SnapImages {

    private const val TAG = "OmniSnap"
    private const val ALBUM = "Omni-Bar"
    private const val CAMERA_FILE = "share/snap-camera.jpg"

    /** Reads and prepares the picture at [uri]. Call off the main thread. */
    fun prepare(context: Context, uri: Uri): Result<SnapPicture> = try {
        val resolver = context.contentResolver
        val type = resolver.getType(uri)
        val length = try {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        } catch (_: Exception) {
            -1L
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val picture = if (SnapRules.keepAsIs(type ?: bounds.outMimeType, bounds.outWidth, bounds.outHeight, length)) {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("no stream")
            SnapPicture(bytes, SnapRules.mimeOf(bytes) ?: throw IOException("not a PNG"))
        } else {
            encode(decode(context, uri))
        }
        if (picture.bytes.size > SnapRules.MAX_IMAGE_BYTES) {
            Result.failure(BeamException(BeamFailure.Rejected, SnapRules.TOO_BIG))
        } else {
            Result.success(picture)
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the picture: ${e.javaClass.simpleName}: ${e.message}")
        Result.failure(BeamException(BeamFailure.Rejected, SnapRules.NOT_A_PICTURE))
    }

    /** ImageDecoder turns photos the way the camera's EXIF says (BitmapFactory wouldn't); at most 2560 px. */
    private fun decode(context: Context, uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val (w, h) = SnapRules.targetSize(info.size.width, info.size.height)
            decoder.setTargetSize(w, h)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    /** JPEG 90; transparent pictures stay PNG (JPEG would turn the see-through parts black). */
    private fun encode(bitmap: Bitmap): SnapPicture = try {
        val png = bitmap.hasAlpha()
        val out = ByteArrayOutputStream()
        bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, SnapRules.JPEG_QUALITY, out)
        SnapPicture(out.toByteArray(), if (png) SnapRules.PNG else SnapRules.JPEG)
    } finally {
        bitmap.recycle()
    }

    /** Saves a picture from the laptop in Pictures/Omni-Bar and copies it. Call off the main thread. */
    fun keepFromLaptop(
        context: Context,
        bytes: ByteArray,
        mime: String,
        name: String? = null,
        /** Fling's catch opens the picture instead (the clipboard preview would cover it). */
        toClipboard: Boolean = true,
    ): Result<Uri> {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            // Fling's catch keeps a photo's own name.
            put(MediaStore.Images.Media.DISPLAY_NAME, name?.takeIf { it.isNotBlank() } ?: SnapRules.fileName(mime, Date()))
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        var uri: Uri? = null
        return try {
            uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IOException("no MediaStore row")
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException("no output stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            if (toClipboard) {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newUri(resolver, "Omni-Bar picture", uri))
            }
            Result.success(uri)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't keep the picture: ${e.javaClass.simpleName}: ${e.message}")
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            Result.failure(BeamException(BeamFailure.Rejected, SnapRules.NO_SAVE))
        }
    }

    /** Where the camera writes the photo (one file, replaced each time). */
    fun cameraUri(context: Context): Uri {
        val file = File(context.cacheDir, CAMERA_FILE)
        file.parentFile?.mkdirs()
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /**
     * The picture on the phone's clipboard (a copied picture or screenshot), or null when it
     * holds text or nothing. Read at tap time from the focused bar, like the text.
     */
    fun clipboardPicture(context: Context): Uri? = try {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        if (clip != null && clip.itemCount > 0 && clip.description.hasMimeType("image/*")) clip.getItemAt(0).uri else null
    } catch (_: SecurityException) {
        null
    }
}
