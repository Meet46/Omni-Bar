package io.github.meet46.omnibar

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Why a beam failed. [soft] failures are setup problems (warning pill); the rest offer Retry. */
enum class BeamFailure(val soft: Boolean) {
    NotSetUp(soft = true),
    NoNetwork(soft = true),
    /** The laptop runs script v1 (no /pull or /cmd). */
    OldScript(soft = true),
    /** The laptop refused the request (400), e.g. "Nothing to open". */
    Rejected(soft = true),
    WrongPin(soft = false),
    Unreachable(soft = false),
    Server(soft = false),
}

/** /ping answer: the laptop's host name and the receiver script's major version (0 = unknown). */
data class LaptopInfo(val host: String, val scriptVersion: Int) {
    /** Script v2+: /pull and /cmd exist. */
    val supportsPull: Boolean get() = scriptVersion >= PcBridgeRules.PULL_SCRIPT_VERSION
}

class BeamException(val failure: BeamFailure, message: String) : Exception(message)

/** What From PC got: text, or (script v5) a picture when the laptop's clipboard has no text. */
sealed interface PulledClip {
    /** [picturesSupported]: the script sends pictures; an older one can't, so "empty" may hide one. */
    data class Text(val text: String, val picturesSupported: Boolean) : PulledClip
    class Picture(val picture: SnapPicture) : PulledClip
}

/** Pure Windows-bridge rules (validation, messages). Unit-tested. */
object PcBridgeRules {

    const val DEFAULT_PORT = PreferencesManager.DEFAULT_PORT
    const val NOT_SET_UP = "Set your laptop IP in Omni-Bar first"
    const val NO_NETWORK = "Connect to Wi-Fi, or turn on your hotspot for the laptop"
    const val WRONG_PIN = "Wrong PIN"

    private val IPV4 = Regex("""^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$""")
    private val PIN = Regex("""^\d{4}$""")

    /** IPv4, or IPv6 (Find my laptop saves one on IPv6-only networks such as an iPhone hotspot). */
    fun isValidIp(ip: String): Boolean = IPV4.matches(ip.trim()) || isIpv6(ip.trim())

    private val IPV6_CHARS = Regex("""^[0-9a-fA-F:.]+$""")

    fun isIpv6(ip: String): Boolean =
        ip.count { it == ':' } >= 2 && IPV6_CHARS.matches(ip) &&
            runCatching { java.net.InetAddress.getByName(ip) is java.net.Inet6Address }.getOrDefault(false)

    /** The address as a URL host: IPv6 in brackets ("http://[2409:…]:8765/"). */
    fun urlHost(ip: String): String = ip.trim().let { if (':' in it) "[$it]" else it }
    fun isValidPort(port: Int): Boolean = port in 1..65535
    fun parsePort(text: String): Int? = text.trim().toIntOrNull()?.takeIf { isValidPort(it) }
    fun isValidPin(pin: String): Boolean = PIN.matches(pin)

    const val OLD_SCRIPT = "Update the laptop script (Copy Script again)"
    const val PULL_SCRIPT_VERSION = 2

    fun unreachable(ip: String, port: Int) = "Could not reach PC at $ip:$port"

    private val SERVER_VERSION = Regex("""OmniReceiver/(\d+)""")

    /** "OmniReceiver/2.0 Python/3.12.1" → 2; anything else → 0 (unknown). */
    fun scriptVersion(serverHeader: String?): Int =
        serverHeader?.let { SERVER_VERSION.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0

    /**
     * Maps a non-200 HTTP status to a failure. [serverError] is the body's "error" text:
     * 400s show it (capitalised); 404 means the laptop runs the old script (v1).
     */
    fun failureForCode(code: Int, serverError: String? = null): BeamException = when (code) {
        401 -> BeamException(BeamFailure.WrongPin, WRONG_PIN)
        404 -> BeamException(BeamFailure.OldScript, OLD_SCRIPT)
        // 413: a picture (or text) over the laptop's limit; its own words.
        400, 413 -> BeamException(
            BeamFailure.Rejected,
            serverError?.trim()?.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercaseChar() } ?: "PC error $code",
        )
        else -> BeamException(BeamFailure.Server, "PC error $code")
    }

    /** POST /cmd success text; the server's "message", or a generic one. */
    fun commandMessage(serverMessage: String?): String =
        serverMessage?.trim()?.takeIf { it.isNotEmpty() } ?: "Done on laptop"

    /**
     * The one command to run on a new laptop (receiver 6.5+): sets the receiver to start by
     * itself with Windows (and again if it ever ends), remembers the PIN and port, starts it.
     */
    fun installLine(pin: String, port: Int) = "python omni_windows_receiver.py --install $pin $port"
}

/**
 * HTTP client for the Windows receiver (omni_windows_receiver.py): GET /ping, POST /clip,
 * and (script v2) GET /pull and POST /cmd, all with the X-Omni-Pin header. Never throws;
 * returns Result.
 */
object PcBridgeClient {

    private const val TAG = "OmniBridge"
    private const val TIMEOUT_SECONDS = 3L
    private const val PIN_HEADER = "X-Omni-Pin"
    private val JSON = "application/json; charset=utf-8".toMediaType()

    /** Shared client: 3 s connect / read / write timeouts. */
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private const val PICTURE_SECONDS = 30L
    private const val ACCEPT_PICTURE_HEADER = "X-Omni-Accept-Image"
    private const val OPEN_PICTURE_HEADER = "X-Omni-Open"
    private const val PICTURE_NAME_HEADER = "X-Omni-Name"

    /**
     * Pictures: up to 30 MB each way, and the laptop runs a PowerShell clipboard step before it
     * answers, so reads and writes get 30 s (connecting still fails fast).
     */
    private val pictureClient: OkHttpClient by lazy {
        client.newBuilder()
            .readTimeout(PICTURE_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(PICTURE_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Application-level scope: a beam started from the bar finishes even if the bar is
     * dismissed (or the overlay composition goes away) meanwhile.
     */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * GET /ping. Success carries the laptop's host name and the script version from the
     * "Server: OmniReceiver/x.y" header (v2+ has /pull and /cmd). Reading the header
     * avoids probing /pull, which would send the laptop's clipboard.
     */
    suspend fun ping(context: Context, ip: String, port: Int, pin: String, find: Boolean = true): Result<LaptopInfo> =
        call(context, ip, port, find) { ip ->
            val request = Request.Builder()
                .url(url(ip, port, "ping"))
                .header(PIN_HEADER, pin.trim())
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw failure(response.code, body)
                val server = response.header("Server")
                val version = PcBridgeRules.scriptVersion(server)
                Log.i(TAG, "Ping OK, Server: $server (script v$version)")
                val host = try {
                    JSONObject(body).optString("host").ifBlank { ip }
                } catch (_: Exception) {
                    ip
                }
                LaptopInfo(host, version)
            }
        }

    /** POST /clip {"text": …}. The body is built with JSONObject so quotes, newlines, ₹ and emoji are escaped. */
    suspend fun send(context: Context, ip: String, port: Int, pin: String, text: String): Result<Unit> =
        call(context, ip, port) { ip ->
            val body = JSONObject().put("text", text).toString().toRequestBody(JSON)
            val request = Request.Builder()
                .url(url(ip, port, "clip"))
                .header(PIN_HEADER, pin.trim())
                .post(body)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw failure(response.code, response.body?.string().orEmpty())
            }
        }

    /**
     * GET /pull (script v2): the laptop's clipboard text ("" when it's empty). Script v5 sends a
     * picture instead when there's no text (it only does so for phones that say they take one).
     */
    suspend fun pull(context: Context, ip: String, port: Int, pin: String): Result<PulledClip> =
        call(context, ip, port) { ip ->
            val request = Request.Builder()
                .url(url(ip, port, "pull"))
                .header(PIN_HEADER, pin.trim())
                .header(ACCEPT_PICTURE_HEADER, "1")
                .get()
                .build()
            pictureClient.newCall(request).execute().use { response ->
                if (response.isSuccessful && SnapRules.isPictureType(response.header("Content-Type"))) {
                    val length = response.body?.contentLength() ?: -1L
                    if (length > SnapRules.MAX_IMAGE_BYTES) throw BeamException(BeamFailure.Rejected, SnapRules.TOO_BIG)
                    val bytes = response.body?.bytes() ?: ByteArray(0)
                    val mime = SnapRules.mimeOf(bytes) ?: throw BeamException(BeamFailure.Server, "PC sent a bad picture")
                    Log.i(TAG, "Pulled a picture: ${bytes.size} bytes $mime")
                    return@use PulledClip.Picture(SnapPicture(bytes, mime))
                }
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw failure(response.code, body)
                val json = try {
                    JSONObject(body)
                } catch (e: Exception) {
                    throw BeamException(BeamFailure.Server, "PC sent a bad reply").also {
                        Log.w(TAG, "Bad /pull body: ${e.message}")
                    }
                }
                val text = if (json.optBoolean("empty")) "" else json.optString("text")
                Log.i(TAG, "Pulled ${text.length} chars")
                val version = PcBridgeRules.scriptVersion(response.header("Server"))
                PulledClip.Text(text, picturesSupported = version >= SnapRules.PICTURES_SCRIPT_VERSION)
            }
        }

    /**
     * POST /clip/image (script v5): the picture goes on the laptop's clipboard. [open] (Fling,
     * script v6): it also opens on the laptop's screen (older scripts ignore it).
     */
    suspend fun sendPicture(
        context: Context,
        ip: String,
        port: Int,
        pin: String,
        picture: SnapPicture,
        open: Boolean = false,
        /** The photo's own file name (Fling's originals keep it on the laptop). */
        name: String? = null,
    ): Result<Unit> =
        call(context, ip, port) { ip ->
            val request = Request.Builder()
                .url(url(ip, port, "clip/image"))
                .header(PIN_HEADER, pin.trim())
                .apply { if (open) header(OPEN_PICTURE_HEADER, "1") }
                .apply { if (name != null) header(PICTURE_NAME_HEADER, java.net.URLEncoder.encode(name, "UTF-8")) }
                .post(picture.bytes.toRequestBody(picture.mime.toMediaType()))
                .build()
            pictureClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw failure(response.code, response.body?.string().orEmpty())
                Log.i(TAG, "Sent a picture: ${picture.bytes.size} bytes ${picture.mime}")
            }
        }

    /**
     * POST /cmd {"cmd", "arg"} (script v2). Success carries the server's message. [slow]: the
     * laptop works before answering (Fling's YouTube lookup, a few seconds): reads wait 30 s,
     * so a slow answer isn't taken for a missing laptop.
     */
    suspend fun command(
        context: Context,
        ip: String,
        port: Int,
        pin: String,
        cmd: String,
        arg: String,
        slow: Boolean = false,
    ): Result<String> =
        call(context, ip, port) { ip ->
            val body = JSONObject().put("cmd", cmd).put("arg", arg).toString().toRequestBody(JSON)
            val request = Request.Builder()
                .url(url(ip, port, "cmd"))
                .header(PIN_HEADER, pin.trim())
                .post(body)
                .build()
            (if (slow) pictureClient else client).newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw failure(response.code, text)
                val message = PcBridgeRules.commandMessage(jsonString(text, "message"))
                Log.i(TAG, "Command $cmd: $message")
                message
            }
        }

    /**
     * GET /catch (script v6.3, Fling's catch): what's in the laptop's front window, as JSON.
     * [pause]: a YouTube video there is paused (it continues on the phone).
     */
    suspend fun catchWindow(context: Context, ip: String, port: Int, pin: String, pause: Boolean): Result<JSONObject> =
        call(context, ip, port) { ip ->
            val request = Request.Builder()
                .url(url(ip, port, if (pause) "catch?pause=1" else "catch"))
                .header(PIN_HEADER, pin.trim())
                .get()
                .build()
            pictureClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == HTTP_NOT_FOUND) throw BeamException(BeamFailure.Server, FlingRules.OLD_SCRIPT_CATCH)
                if (!response.isSuccessful) throw failure(response.code, body)
                JSONObject(body)
            }
        }

    /** GET /catch/file: the caught picture's bytes, type and name (a photo's own file). */
    suspend fun catchFile(context: Context, ip: String, port: Int, pin: String): Result<Triple<ByteArray, String, String?>> =
        call(context, ip, port) { ip ->
            val request = Request.Builder()
                .url(url(ip, port, "catch/file"))
                .header(PIN_HEADER, pin.trim())
                .get()
                .build()
            pictureClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw failure(response.code, response.body?.string().orEmpty())
                val bytes = response.body?.bytes() ?: throw BeamException(BeamFailure.Server, "PC sent no picture")
                val mime = response.header("Content-Type")?.substringBefore(';')?.trim() ?: "image/png"
                val name = response.header(PICTURE_NAME_HEADER)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
                Log.i(TAG, "Caught a picture: ${bytes.size} bytes $mime")
                Triple(bytes, mime, name)
            }
        }

    private const val HTTP_NOT_FOUND = 404

    private const val WAKE_WAIT_MS = 25_000L
    private const val WAKE_RETRY_MS = 1_500L

    /**
     * [isLocked], tried again while the laptop can't be reached (just woken: its Wi-Fi is
     * reconnecting), for up to 25 s. Any other answer or error comes back at once.
     */
    suspend fun waitForLaptop(context: Context, ip: String, port: Int, pin: String): Result<Boolean> {
        val deadline = SystemClock.elapsedRealtime() + WAKE_WAIT_MS
        while (true) {
            val answer = isLocked(context, ip, port, pin)
            val unreachable = (answer.exceptionOrNull() as? BeamException)?.failure == BeamFailure.Unreachable
            if (!unreachable || SystemClock.elapsedRealtime() >= deadline) return answer
            delay(WAKE_RETRY_MS)
        }
    }

    /** GET /lockstate (script v4): is the laptop locked? Only reads. */
    suspend fun isLocked(context: Context, ip: String, port: Int, pin: String): Result<Boolean> =
        call(context, ip, port) { ip ->
            val request = Request.Builder()
                .url(url(ip, port, "lockstate"))
                .header(PIN_HEADER, pin.trim())
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw failure(response.code, body)
                PcUnlockRules.isLocked(body) ?: throw BeamException(BeamFailure.Server, "PC sent a bad reply")
            }
        }

    private fun failure(code: Int, body: String): BeamException {
        Log.i(TAG, "HTTP $code: ${body.take(LOG_BODY_CHARS)}")
        return PcBridgeRules.failureForCode(code, jsonString(body, "error"))
    }

    private fun jsonString(body: String, key: String): String? = try {
        JSONObject(body).optString(key).takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    private const val LOG_BODY_CHARS = 200

    /** Sends using the saved IP / port / PIN. */
    suspend fun sendSaved(context: Context, text: String): Result<Unit> {
        val prefs = PreferencesManager(context)
        return send(context, prefs.laptopIp.trim(), prefs.laptopPort, prefs.pin.trim(), text)
    }

    /** Every call tells [FlingReach] whether the laptop answered (toss listens only then). */
    private suspend fun <T> call(context: Context, rawIp: String, port: Int, find: Boolean = true, block: (ip: String) -> T): Result<T> =
        callOnce(context, rawIp, port, find, block).also { result ->
            when ((result.exceptionOrNull() as? BeamException)?.failure) {
                null -> FlingReach.seen()
                BeamFailure.Unreachable, BeamFailure.NoNetwork -> FlingReach.lost()
                else -> Unit // the laptop answered with an error (wrong PIN…): it is there
            }
        }

    private suspend fun <T> callOnce(context: Context, rawIp: String, port: Int, find: Boolean, block: (ip: String) -> T): Result<T> =
        withContext(Dispatchers.IO) {
            val ip = rawIp.trim()
            if (ip.isBlank()) return@withContext Result.failure(BeamException(BeamFailure.NotSetUp, PcBridgeRules.NOT_SET_UP))
            if (!hasLocalNetwork(context)) {
                return@withContext Result.failure(BeamException(BeamFailure.NoNetwork, PcBridgeRules.NO_NETWORK))
            }
            if (!LocalNetworkAccess.granted(context)) {
                Log.w(TAG, "ACCESS_LOCAL_NETWORK not granted; LAN traffic would be dropped")
                return@withContext Result.failure(BeamException(BeamFailure.NotSetUp, LocalNetworkAccess.NOT_GRANTED))
            }
            val first = attempt(ip, port, block)
            if ((first.exceptionOrNull() as? BeamException)?.failure != BeamFailure.Unreachable) return@withContext first
            if (!find) return@withContext first
            // Find my laptop: the saved address didn't answer (another Wi-Fi or a hotspot gives
            // the laptop a new one). Look for the receiver here, keep its address, try once more.
            val prefs = PreferencesManager(context)
            if (ip != prefs.laptopIp.trim()) return@withContext first
            val found = LaptopFinder.find(context, port, prefs.pin) ?: return@withContext first
            if (found.ip == ip) return@withContext first
            Log.i(TAG, "Laptop moved: $ip -> ${found.ip} (${found.host})")
            prefs.laptopIp = found.ip
            prefs.rememberLaptopHost(found.ip, found.host)
            attempt(found.ip, port, block)
        }

    private fun <T> attempt(ip: String, port: Int, block: (ip: String) -> T): Result<T> =
        try {
            Result.success(block(ip))
        } catch (e: BeamException) {
            Log.w(TAG, "PC answered with an error: ${e.message}")
            Result.failure(e)
        } catch (e: IOException) {
            // Timeout, connection refused, unknown host, no route, cleartext blocked…
            Result.failure(unreachable(ip, port, e))
        } catch (e: IllegalArgumentException) {
            // Malformed host (e.g. "192.168.1") rejected by the URL builder.
            Result.failure(unreachable(ip, port, e))
        } catch (e: SecurityException) {
            // Missing INTERNET permission.
            Result.failure(unreachable(ip, port, e))
        }

    private fun unreachable(ip: String, port: Int, e: Exception): BeamException {
        Log.w(TAG, "Request to $ip:$port failed: ${e.javaClass.name}: ${e.message}", e)
        return BeamException(BeamFailure.Unreachable, PcBridgeRules.unreachable(ip, port))
    }

    private fun url(ip: String, port: Int, path: String): String {
        val url = "http://${PcBridgeRules.urlHost(ip)}:$port/$path"
        Log.i(TAG, "Request URL: [$url]")
        return url
    }

    /** Wi-Fi or Ethernet: the laptop is only reachable on the local network. */
    private fun hasLocalNetwork(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: run {
            Log.w(TAG, "No ConnectivityManager")
            return false
        }
        return try {
            val network = connectivity.activeNetwork
            val caps = connectivity.getNetworkCapabilities(network)
            val onLan = caps != null && (
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                )
            // Or the phone's own hotspot is on: the laptop can be one of its clients.
            val local = onLan || PhoneHotspot.isOn(connectivity.getLinkProperties(network)?.interfaceName)
            Log.i(TAG, "Active network=$network local=$local (hotspot=${local && !onLan}) caps=$caps")
            local
        } catch (e: SecurityException) {
            Log.w(TAG, "Network check failed: ${e.message}")
            false
        }
    }
}

/** Failure → user-facing message (falls back to a generic one). */
val Throwable.beamMessage: String get() = message ?: "Beam failed"

/** True for setup problems shown as a warning (no Retry). */
val Throwable.isSoftBeamFailure: Boolean get() = (this as? BeamException)?.failure?.soft ?: false
