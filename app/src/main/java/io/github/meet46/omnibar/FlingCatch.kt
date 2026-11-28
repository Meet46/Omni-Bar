package io.github.meet46.omnibar

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import org.json.JSONObject

/**
 * Fling's catch: a flick on the phone's home screen brings what's in
 * the laptop's front window onto the phone. A YouTube video opens in the YouTube app at the same
 * second (the laptop pauses it), a page opens in the browser, a photo open on the laptop comes
 * as its own file, anything else as a full-quality picture of that window.
 */
data class Caught(
    /** "video", "page" or "picture". */
    val kind: String,
    /** The laptop app it came from ("Brave"). */
    val app: String,
    val url: String?,
    val seconds: Long?,
    val name: String?,
    val size: Long,
    /** A photo's own file (else a picture of the window). */
    val original: Boolean,
    /** Small picture of the laptop window, for the landing card. */
    val thumb: ByteArray?,
)

/** Catch's rules. Pure Kotlin, covered by JVM tests. */
object FlingCatchRules {

    const val YOUTUBE_PACKAGE = "com.google.android.youtube"
    const val PHOTOS_PACKAGE = "com.google.android.apps.photos"

    /** What the chip says once it landed ("YouTube · 0:50 from MyLaptop"). */
    fun landedLabel(kind: String, url: String?, seconds: Long?, app: String, size: Long, original: Boolean, laptop: String): String = when (kind) {
        "video" -> "YouTube · ${FlingRules.clock(seconds ?: 0)} from $laptop"
        "page" -> FlingRules.pageLabel(url.orEmpty()) + " from $laptop"
        else -> if (original) "Photo · ${FlingPhotoRules.sizeLabel(size)} from $laptop" else "$app window from $laptop"
    }

    /** A caught page is opened only if it is a web address. */
    fun isWebUrl(url: String?): Boolean =
        url != null && (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))
}

object FlingCatch {

    private const val TAG = "OmniFling"

    /** Asks the laptop what's in front (and pauses a video there, to continue it here). */
    suspend fun fetch(context: Context): Result<Caught> {
        val prefs = PreferencesManager(context)
        return PcBridgeClient.catchWindow(context, prefs.laptopIp, prefs.laptopPort, prefs.pin, pause = true).mapCatching { json ->
            parse(json)
        }
    }

    private fun parse(json: JSONObject): Caught {
        val kind = json.optString("kind")
        if (kind !in setOf("video", "page", "picture")) throw BeamException(BeamFailure.Server, "Nothing to catch on the laptop")
        val thumb = json.optString("thumb").takeIf { it.isNotEmpty() }?.let {
            try {
                Base64.decode(it, Base64.DEFAULT)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        return Caught(
            kind = kind,
            app = json.optString("app").ifEmpty { "Laptop" },
            url = json.optString("url").takeIf { it.isNotEmpty() },
            seconds = if (json.has("seconds")) json.optLong("seconds") else null,
            name = json.optString("name").takeIf { it.isNotEmpty() },
            size = json.optLong("size"),
            original = json.optBoolean("original"),
            thumb = thumb,
        )
    }

    fun thumbnail(caught: Caught): Bitmap? = caught.thumb?.let {
        try {
            BitmapFactory.decodeByteArray(it, 0, it.size)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Gets it ready to open: for a picture, downloads and keeps it (Pictures/Omni-Bar, and the
     * clipboard). Success carries the intent to start and what the chip says.
     */
    suspend fun prepare(context: Context, caught: Caught): Result<Pair<Intent, String>> {
        val laptop = FlingSender.laptop(context)
        val label = FlingCatchRules.landedLabel(caught.kind, caught.url, caught.seconds, caught.app, caught.size, caught.original, laptop)
        if (caught.kind == "video" || caught.kind == "page") {
            val url = caught.url?.takeIf { FlingCatchRules.isWebUrl(it) }
                ?: return Result.failure(BeamException(BeamFailure.Server, "The laptop sent no address"))
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (caught.kind == "video" && isInstalled(context, FlingCatchRules.YOUTUBE_PACKAGE)) intent.setPackage(FlingCatchRules.YOUTUBE_PACKAGE)
            return Result.success(intent to label)
        }
        val prefs = PreferencesManager(context)
        return PcBridgeClient.catchFile(context, prefs.laptopIp, prefs.laptopPort, prefs.pin).mapCatching { (bytes, mime, name) ->
            val uri = SnapImages.keepFromLaptop(context, bytes, mime, name, toClipboard = false).getOrThrow()
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Straight into Google Photos, not an "Open with" chooser.
            if (isInstalled(context, FlingCatchRules.PHOTOS_PACKAGE)) intent.setPackage(FlingCatchRules.PHOTOS_PACKAGE)
            intent to label
        }
    }

    /** Starts what was caught; false if nothing on the phone can open it. */
    fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        Log.i(TAG, "catch: couldn't open (${e.javaClass.simpleName}), trying without the app")
        try {
            context.startActivity(Intent(intent).setPackage(null))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: Exception) {
        false
    }
}
