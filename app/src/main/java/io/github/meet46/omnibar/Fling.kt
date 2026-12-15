package io.github.meet46.omnibar

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Fling: toss the phone toward the laptop and what's on screen opens
 * there, where you were: a YouTube video at the same second, the page in the browser, the place
 * in Maps, the selected text, else a picture of the screen.
 */
object Fling {

    private const val KEY_ENABLED = "fling_enabled"

    fun isEnabled(context: Context): Boolean = PreferencesManager(context).prefs.getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        PreferencesManager(context).prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isEnabledKey(key: String?) = key == KEY_ENABLED
}

/** What a throw sends. [label] is what the chip says ("YouTube · 0:36"). */
sealed interface FlingItem {
    val label: String

    /** A page (or a Maps place, or a YouTube video whose link is known): opens in the laptop's browser. */
    data class Page(val url: String, override val label: String) : FlingItem

    /** A YouTube video known by its title: the laptop finds it and opens it at [seconds]. */
    data class Video(
        val title: String,
        val channel: String,
        val seconds: Long,
        val music: Boolean,
    ) : FlingItem {
        override val label: String get() = (if (music) "YouTube Music · " else "YouTube · ") + FlingRules.clock(seconds)
    }

    /** Selected text: goes on the laptop's clipboard. */
    data class Words(val text: String) : FlingItem {
        override val label: String get() = "Selected text"
    }

    /** A picture of the screen: opens on the laptop (and is on its clipboard). */
    class Screen(val picture: SnapPicture) : FlingItem {
        override val label: String get() = "This screen"
    }

    /** Google Photos shows a photo ("Photo taken on …"): its original is looked up next. */
    data class PhotoRef(val description: String) : FlingItem {
        override val label: String get() = "Photo"
    }

    /** A photo's original file, byte for byte, with its own name. */
    class Photo(val picture: SnapPicture, val name: String) : FlingItem {
        override val label: String get() = "Original photo · " + FlingPhotoRules.sizeLabel(picture.bytes.size.toLong())
    }
}

/** Fling's rules. Pure Kotlin (no Android calls), covered by JVM tests. */
object FlingRules {

    const val YOUTUBE = "com.google.android.youtube"
    const val YOUTUBE_MUSIC = "com.google.android.apps.youtube.music"
    const val MAPS = "com.google.android.apps.maps"
    const val MAPS_SEARCH_BOX = "com.google.android.apps.maps:id/search_omnibox_text_box"

    /** Script v6 has the youtube command and opens flung pictures. */
    const val SCRIPT_VERSION = 6
    const val OLD_SCRIPT = "Update the laptop script for Fling (Copy Script again)"
    const val NOTHING = "Nothing to fling on this screen"
    const val OLD_SCRIPT_CATCH = "Update the laptop script for Catch (Copy Script again)"

    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val HOURS = Regex("""(\d+)\s*hours?""")
    private val MINUTES = Regex("""(\d+)\s*minutes?""")
    private val SECONDS = Regex("""(\d+)\s*seconds?""")

    private const val SYSTEM_UI = "com.android.systemui"

    /**
     * Nothing to toss from the home screen, the notification shade or Omni-Bar itself: a toss
     * there is ignored without a word (a catch works anywhere but the shade and Omni-Bar, where
     * flicks can be practised).
     */
    fun ignoredApp(pkg: String?, homePackage: String?, ownPackage: String): Boolean =
        pkg == null || pkg == homePackage || pkg == SYSTEM_UI || pkg == ownPackage

    /** Which way a flick goes: the twist of the wrist decides (measured on the user's flicks). */
    enum class Way { TOSS, CATCH, NONE }

    /** Below this twist (degrees) the way isn't clear: nothing happens (better than the wrong way). */
    const val MIN_TWIST_DEG = 6f

    /**
     * The flick's twist about the vertical (degrees; +/− = the two ways the wrist turns) → toss
     * or catch. The user's tosses toward the laptop twisted −10° to −33°, their catches toward
     * themselves +29° to +50° (push / pull and tipping were mixed, the twist never was).
     */
    fun way(yawDeg: Float): Way = when {
        yawDeg <= -MIN_TWIST_DEG -> Way.TOSS
        yawDeg >= MIN_TWIST_DEG -> Way.CATCH
        else -> Way.NONE
    }


    /** Maps' search box texts that aren't a place. */
    private val MAPS_HINTS = setOf("search here", "search google maps", "search")

    /** "Eiffel Tower" → a Google Maps link that opens that place on the laptop. */
    fun mapsUrl(place: String): String =
        "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(place.trim(), "UTF-8")

    /** Maps' search box text → the place, or null (empty, the hint). */
    fun mapsPlace(text: String?, showingHint: Boolean): String? {
        val place = text?.trim().orEmpty()
        if (showingHint || place.isEmpty() || place.lowercase() in MAPS_HINTS) return null
        return place
    }

    private const val DIRECTIONS_TO = "Directions to "

    /** Maps' "Directions to Taj Mahal" button label → "Taj Mahal"; null otherwise. */
    fun placeFromDirections(label: String?): String? {
        if (label == null || !label.startsWith(DIRECTIONS_TO, ignoreCase = true)) return null
        return label.substring(DIRECTIONS_TO.length).trim().takeIf { it.isNotEmpty() }
    }

    /** A media session's position now (seconds), from its last report. */
    fun playbackSeconds(positionMs: Long, updatedAtMs: Long, speed: Float, playing: Boolean, nowMs: Long): Long {
        if (positionMs < 0) return 0
        val moved = if (playing && updatedAtMs > 0 && nowMs > updatedAtMs) ((nowMs - updatedAtMs) * speed).toLong() else 0L
        return (positionMs + moved) / 1000
    }

    /** YouTube's player text "1 hours 2 minutes 3 seconds elapsed of …" → 3723; null if it isn't one. */
    fun secondsFromPlayerText(text: String?): Long? {
        val elapsed = text?.substringBefore(" of ")?.lowercase() ?: return null
        if (!elapsed.contains("second") && !elapsed.contains("minute") && !elapsed.contains("hour")) return null
        fun part(regex: Regex) = regex.find(elapsed)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return part(HOURS) * 3600 + part(MINUTES) * 60 + part(SECONDS)
    }

    /** A YouTube video id ("dQw4w9WgXcQ"), as some players give in their media id. */
    fun isVideoId(text: String?): Boolean = text != null && VIDEO_ID.matches(text)

    fun watchUrl(videoId: String, seconds: Long, music: Boolean): String {
        val host = if (music) "music.youtube.com" else "www.youtube.com"
        return "https://$host/watch?v=$videoId" + if (seconds > 0) "&t=${seconds}s" else ""
    }

    /** 83 → "1:23", 3725 → "1:02:05". */
    fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val hours = s / 3600
        val minutes = (s % 3600) / 60
        val rest = s % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, rest) else "%d:%02d".format(minutes, rest)
    }

    /** How far the flying card curves sideways (-1 left … 1 right): a clockwise spin (z < 0) goes right. */
    fun throwCurve(spinX: Float, spinZ: Float): Float {
        if (abs(spinZ) < abs(spinX) * 0.5f) return 0f
        return (-spinZ / FULL_CURVE_SPIN).coerceIn(-1f, 1f)
    }

    private const val FULL_CURVE_SPIN = 12f

    /** "https://www.youtube.com/watch?v=x" → "Page · youtube.com". */
    fun pageLabel(url: String): String {
        val host = url.substringAfter("://", url).substringBefore('/').substringBefore('?').removePrefix("www.").removePrefix("m.")
        return if (host.isEmpty()) "Page" else "Page · $host"
    }

    /**
     * The laptop's answer → what the chip says. "Already open on laptop": the same page came in
     * the last minute and wasn't opened again (to bring the laptop's tab here, flick toward you).
     */
    fun openedMessage(answer: String, laptop: String, video: Boolean = false): String = when {
        answer.startsWith("Already", ignoreCase = true) -> "Already open on $laptop · to bring its tab here, flick toward you"
        video -> answer
        else -> "Opened on $laptop"
    }

    /** The laptop's error → what the chip says (an old script doesn't know Fling's command). */
    fun failureMessage(message: String?): String = when {
        message == null -> "Couldn't fling"
        message.contains("unknown command", ignoreCase = true) -> OLD_SCRIPT
        else -> message
    }
}

/**
 * Media sessions of players on screen, from their media notifications: the accessibility
 * service gets every notification event, and a player's carries its session token. With the
 * token Omni-Bar reads the title, channel and position (no Notification access needed, which
 * payment apps would count against Omni-Bar).
 */
object FlingMedia {

    private const val TAG = "OmniFling"
    private val tokens = ConcurrentHashMap<String, MediaSession.Token>()

    /** Remembers a player's session from its notification event. */
    fun remember(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != FlingRules.YOUTUBE && pkg != FlingRules.YOUTUBE_MUSIC) return
        val notification = event.parcelableData as? Notification ?: return
        val token = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notification.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        } else {
            @Suppress("DEPRECATION")
            notification.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION)
        } ?: return
        if (tokens.put(pkg, token) != token) Log.i(TAG, "media session of $pkg remembered")
    }

    /** The video playing (or paused) in [pkg], with its controller (to pause it after a throw). */
    fun video(context: Context, pkg: String): Pair<FlingItem, MediaController>? {
        val token = tokens[pkg] ?: return null
        val controller = try {
            MediaController(context, token)
        } catch (_: Exception) {
            tokens.remove(pkg)
            return null
        }
        val metadata = controller.metadata ?: return null
        val state = controller.playbackState
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
        if (title.isEmpty()) return null
        val channel = (metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST))
            ?.trim().orEmpty()
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val seconds = if (state == null) {
            0L
        } else {
            FlingRules.playbackSeconds(state.position, state.lastPositionUpdateTime, state.playbackSpeed, playing, SystemClock.elapsedRealtime())
        }
        val music = pkg == FlingRules.YOUTUBE_MUSIC
        val mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        Log.i(TAG, "media: ${metadata.keySet().sorted()} id=${mediaId?.take(40)} at ${seconds}s playing=$playing")
        val item = if (FlingRules.isVideoId(mediaId)) {
            FlingItem.Page(FlingRules.watchUrl(mediaId!!, seconds, music), (if (music) "YouTube Music · " else "YouTube · ") + FlingRules.clock(seconds))
        } else {
            FlingItem.Video(title, channel, seconds, music)
        }
        return item to controller
    }
}

/** What's on screen when the phone is thrown. */
object FlingCapture {

    private const val TAG = "OmniFling"
    /** Smaller pictures upload faster (a screen is ~180 KB instead of ~270 KB). */
    private const val JPEG_QUALITY = 80
    private const val MAX_NODES = 600

    /** The captured item and, for a video, its player (paused once the laptop plays it). */
    class Captured(val item: FlingItem, val player: MediaController?)

    /**
     * What's on screen, read from the app (video, page, place, selected text); null if none
     * of those (then the screen picture goes, [screenItem]). Call before anything of ours shows.
     */
    suspend fun captureTree(service: AccessibilityService): Captured? {
        val started = SystemClock.uptimeMillis()
        val captured = withContext(Dispatchers.Default) { fromScreen(service) }
        Log.i(TAG, "captured ${captured?.item?.label ?: "no app content"} in ${SystemClock.uptimeMillis() - started} ms")
        return captured
    }

    private fun fromScreen(service: AccessibilityService): Captured? {
        val windows = try {
            service.windows
        } catch (_: Exception) {
            emptyList<AccessibilityWindowInfo>()
        }
        val root = service.rootInActiveWindow
        val pkg = root?.packageName?.toString()
        Log.i(TAG, "front app: $pkg")
        try {
            if (pkg == FlingRules.YOUTUBE || pkg == FlingRules.YOUTUBE_MUSIC) {
                FlingMedia.video(service, pkg)?.let { (item, player) -> return Captured(item, player) }
            }
            // A browser's page first: its address bar is one quick read, while walking a whole
            // web page for selected text takes ~0.3 s (and Chrome doesn't share it anyway).
            HandoffDetector.pageAddress(windows)?.let { return Captured(FlingItem.Page(it, FlingRules.pageLabel(it)), null) }
            root?.let(::selectedText)?.let { return Captured(FlingItem.Words(it), null) }
            if (pkg == FlingPhotoRules.PHOTOS && root != null) {
                val views = root.findAccessibilityNodeInfosByViewId(FlingPhotoRules.PHOTO_VIEW)
                val photo = views.firstNotNullOfOrNull { node ->
                    node.contentDescription?.toString()?.takeIf { FlingPhotoRules.photoTime(it) != null }
                }
                if (photo != null) return Captured(FlingItem.PhotoRef(photo), null)
            }
            if (pkg == FlingRules.MAPS && root != null) {
                val boxes = root.findAccessibilityNodeInfosByViewId(FlingRules.MAPS_SEARCH_BOX)
                val place = boxes.firstNotNullOfOrNull { FlingRules.mapsPlace(it.text?.toString(), it.isShowingHintText) }
                    ?: mapsDirectionsPlace(root)
                Log.i(TAG, "maps: ${boxes.size} search box(es), place ${if (place == null) "not found" else "found"}")
                if (place != null) return Captured(FlingItem.Page(FlingRules.mapsUrl(place), "Maps · $place"), null)
            }
        } catch (e: Exception) {
            Log.i(TAG, "reading the screen failed: ${e.javaClass.simpleName}")
        }
        return null
    }

    /** A place sheet's "Directions to Taj Mahal" button → "Taj Mahal", or null. */
    private fun mapsDirectionsPlace(root: AccessibilityNodeInfo): String? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < MAX_NODES) {
            val node = queue.removeFirst()
            seen++
            FlingRules.placeFromDirections(node.contentDescription?.toString())?.let { return it }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return null
    }

    /** Text selected anywhere in [root]'s window, or null. */
    private fun selectedText(root: AccessibilityNodeInfo): String? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < MAX_NODES) {
            val node = queue.removeFirst()
            seen++
            val text = node.text?.toString()
            val start = node.textSelectionStart
            val end = node.textSelectionEnd
            if (text != null && start in 0 until end && end <= text.length) {
                val picked = text.substring(start, end).trim()
                if (picked.isNotEmpty()) return picked
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return null
    }

    /**
     * A screenshot as an ordinary, opaque bitmap (the throw card, and the picture to send):
     * screenshots here come with a meaningless alpha channel, which drew the card see-through.
     * Closes [shot]. Null if it can't be read.
     */
    suspend fun opaqueScreen(shot: ScreenCapture.Shot): Bitmap? = withContext(Dispatchers.Default) {
        try {
            shot.bitmap.copy(Bitmap.Config.ARGB_8888, true)?.apply { setHasAlpha(false) }
        } catch (e: Exception) {
            Log.i(TAG, "screenshot failed: ${e.javaClass.simpleName}")
            null
        } finally {
            shot.close()
        }
    }

    /** The screen picture to send, from [opaqueScreen]'s bitmap (left as it is). */
    suspend fun screenItem(screen: Bitmap): Captured? = withContext(Dispatchers.Default) {
        try {
            val out = ByteArrayOutputStream()
            screen.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            Captured(FlingItem.Screen(SnapPicture(out.toByteArray(), "image/jpeg")), null)
        } catch (e: Exception) {
            Log.i(TAG, "screen picture failed: ${e.javaClass.simpleName}")
            null
        }
    }
}

/** The toss's buzz, right at the flick (no window of ours exists yet, so the system vibrator). */
object FlingHaptics {

    fun toss(context: Context) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                context.getSystemService(Vibrator::class.java)
            } ?: return
            val effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Touch feedback: follows the phone's haptics setting.
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            } else {
                vibrator.vibrate(effect)
            }
        } catch (_: Exception) {
            // No vibrator, or not allowed: the toss works without it.
        }
    }
}

/** Sends a thrown item to the saved laptop. Success carries what the chip says. */
object FlingSender {

    suspend fun send(context: Context, item: FlingItem): Result<String> {
        val prefs = PreferencesManager(context)
        val ip = prefs.laptopIp
        val port = prefs.laptopPort
        val pin = prefs.pin
        val result = when (item) {
            is FlingItem.Page -> PcBridgeClient.command(context, ip, port, pin, "open", item.url)
                .map { FlingRules.openedMessage(it, laptop(context)) }
            is FlingItem.Video -> {
                val arg = JSONObject()
                    .put("title", item.title)
                    .put("channel", item.channel)
                    .put("seconds", item.seconds)
                    .put("music", item.music)
                    .toString()
                PcBridgeClient.command(context, ip, port, pin, "youtube", arg, slow = true)
                    .map { FlingRules.openedMessage(it, laptop(context), video = true) }
            }
            is FlingItem.Words -> PcBridgeClient.send(context, ip, port, pin, item.text).map { "On the laptop's clipboard" }
            is FlingItem.Screen -> PcBridgeClient.sendPicture(context, ip, port, pin, item.picture, open = true)
                .map { "Screen sent to ${laptop(context)}" }
            is FlingItem.Photo -> PcBridgeClient.sendPicture(context, ip, port, pin, item.picture, open = true, name = item.name)
                .map { "Original photo on ${laptop(context)} · " + FlingPhotoRules.sizeLabel(item.picture.bytes.size.toLong()) }
            // Looked up into a Photo (or the screen) before sending; never sent as it is.
            is FlingItem.PhotoRef -> Result.failure(Exception(FlingRules.NOTHING))
        }
        return result.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(Exception(FlingRules.failureMessage(it.message))) },
        )
    }

    /** The laptop's name for the chip ("MyLaptop"), else "laptop". */
    fun laptop(context: Context): String {
        val prefs = PreferencesManager(context)
        val name = prefs.laptopName(prefs.laptopIp)
        return if (name.isBlank() || name == prefs.laptopIp) "laptop" else name
    }
}

/**
 * Listens to the accelerometer and gyroscope for a toss, only while it can matter: Fling on, a
 * laptop set up, the screen on and unlocked. Everything else (screen off, locked, Fling off)
 * costs nothing. Every burst of movement is logged with its peaks and verdict (`OmniFling`),
 * numbers only, so the toss can be tuned to how the user throws.
 */
class FlingSensor(
    private val context: Context,
    /** A flick: which way (toss / catch), and its spin (rad/s) around the phone's x and z axes. */
    private val onThrow: (way: FlingRules.Way, spinX: Float, spinZ: Float) -> Unit,
) : SensorEventListener {

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val handler = Handler(Looper.getMainLooper())
    private val gesture = FlingGesture(hasGyro = gyroscope != null)
    private var listening = false
    private var lastPhase = FlingGesture.Phase.IDLE
    private var listeningSince = 0L

    /** Starts or stops listening to match the conditions above. Main thread. */
    fun sync() {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val want = accelerometer != null &&
            Fling.isEnabled(context) &&
            PreferencesManager(context).laptopIp.isNotBlank() &&
            power?.isInteractive == true &&
            keyguard?.isKeyguardLocked != true &&
            FlingReach.ready()
        if (want == listening) return
        listening = want
        if (want) {
            listeningSince = SystemClock.elapsedRealtime()
            gesture.reset()
            lastPhase = FlingGesture.Phase.IDLE
            sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME, handler)
            gyroscope?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler) }
        } else {
            sensorManager?.unregisterListener(this)
        }
        Log.i(TAG, if (want) "listening for a toss (gyroscope: ${gyroscope != null})" else "not listening (laptop answered lately: ${FlingReach.ready()})")
    }

    fun stop() {
        if (listening) sensorManager?.unregisterListener(this)
        listening = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        val timeMs = event.timestamp / NANOS_PER_MS
        val tossed = if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            gesture.gyro(timeMs, v[0], v[1], v[2])
        } else {
            gesture.accel(timeMs, v[0], v[1], v[2])
        }
        if (lastPhase == FlingGesture.Phase.MOVING && gesture.phase == FlingGesture.Phase.IDLE) {
            Log.i(
                TAG,
                "burst %d ms: jolt %.1f m/s², spin %.1f rad/s → %s".format(
                    gesture.lastMs, gesture.lastJolt, gesture.lastTurn, if (tossed) "TOSS" else "no (${gesture.lastMiss})",
                ),
            )
            gesture.lastDirection?.let { d ->
                Log.i(
                    TAG,
                    "  direction: away %.1f toward %.1f first %s | tilt %.0f° yaw %.0f° | x %.0f° y %.0f° z %.0f°".format(
                        d.away, d.toward, d.first, d.tiltDeg, d.yawDeg, d.xDeg, d.yDeg, d.zDeg,
                    ),
                )
            }
        }
        lastPhase = gesture.phase
        if (tossed && FlingReachRules.justWoke(listeningSince, SystemClock.elapsedRealtime())) {
            Log.i(TAG, "flick ignored: the screen just woke / unlocked (picking the phone up)")
        } else if (tossed) {
            val way = FlingRules.way(gesture.lastDirection?.yawDeg ?: 0f)
            Log.i(TAG, "flick → $way")
            onThrow(way, gesture.lastSpinX, gesture.lastSpinZ)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val TAG = "OmniFling"
        const val NANOS_PER_MS = 1_000_000L
    }
}
