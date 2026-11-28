package io.github.meet46.omnibar

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The laptop a Ghost Keyboard session talks to. */
data class GhostLaptop(val ip: String, val port: Int, val pin: String)

/**
 * One /ghost/poll answer: the laptop window's FULL text at [seq]; [done] = the window closed.
 * [send] counts the Enters pressed in the window (script v3.1; 0 before), [sendText] is the
 * text at the latest one.
 */
data class GhostPoll(val seq: Int, val text: String, val done: Boolean, val send: Int = 0, val sendText: String = "")

/**
 * Ghost Keyboard's laptop rules: status codes and replies. Pure (org.json only), unit-tested.
 * Ghost needs receiver script v3; everything else keeps working with v2.
 */
object GhostRules {

    const val NEEDS_TKINTER = "Laptop needs Tkinter: reinstall Python from python.org with tcl/tk"
    private const val BAD_REPLY = "PC sent a bad reply"

    /**
     * A non-200 answer from the /ghost/ endpoints: 404 = an older script without Ghost (v1/v2), 501 = the
     * script runs but Python has no Tkinter for the window. Others as for every laptop call.
     */
    fun failureForCode(code: Int, serverError: String? = null): BeamException = when (code) {
        404 -> BeamException(BeamFailure.OldScript, PcBridgeRules.OLD_SCRIPT)
        501 -> BeamException(BeamFailure.Rejected, NEEDS_TKINTER)
        else -> PcBridgeRules.failureForCode(code, serverError)
    }

    /** POST /ghost/start → the session number. */
    fun parseStart(body: String): Int {
        val json = parse(body)
        val session = json.optInt("session", -1)
        if (!json.optBoolean("ok") || session <= 0) throw BeamException(BeamFailure.Server, BAD_REPLY)
        return session
    }

    /** GET /ghost/poll → seq, full text, done. */
    fun parsePoll(body: String): GhostPoll {
        val json = parse(body)
        if (!json.optBoolean("ok") || !json.has("seq")) throw BeamException(BeamFailure.Server, BAD_REPLY)
        return GhostPoll(
            seq = json.optInt("seq", 0),
            text = json.optString("text", ""),
            done = json.optBoolean("done", false),
            send = json.optInt("send", 0),
            sendText = json.optString("send_text", ""),
        )
    }

    /** The "error" text of an error body, if any. */
    fun errorText(body: String): String? = try {
        JSONObject(body).optString("error").takeIf { it.isNotEmpty() }
    } catch (_: JSONException) {
        null
    }

    private fun parse(body: String): JSONObject = try {
        JSONObject(body)
    } catch (_: JSONException) {
        throw BeamException(BeamFailure.Server, BAD_REPLY)
    }
}

/**
 * HTTP for Ghost Keyboard (receiver script v3): POST /ghost/start, GET /ghost/poll (a long
 * poll: the laptop answers when its text changes, or after 20 s), POST /ghost/stop, all with
 * the X-Omni-Pin header. Its own client, so polls can wait 30 s without touching the 3 s
 * client the other laptop features use. Never throws; returns Result. Never logs the text.
 */
object GhostClient {

    private const val TAG = "OmniGhost"
    private const val PIN_HEADER = "X-Omni-Pin"
    private const val CONNECT_SECONDS = 3L
    private const val POLL_READ_SECONDS = 30L
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(POLL_READ_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    /** POST /ghost/start {"app"}: opens the laptop's window; the session number. */
    suspend fun start(context: Context, laptop: GhostLaptop, app: String): Result<Int> = call(context, laptop) {
        val body = JSONObject().put("app", app).toString().toRequestBody(JSON)
        val response = client.newCall(request(laptop, "ghost/start").post(body).build()).await()
        response.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw failure(it.code, text)
            GhostRules.parseStart(text).also { session -> Log.i(TAG, "started session $session") }
        }
    }

    /** GET /ghost/poll: waits (up to 20 s on the laptop) for text newer than [since]. */
    suspend fun poll(context: Context, laptop: GhostLaptop, session: Int, since: Int): Result<GhostPoll> =
        call(context, laptop) {
            val path = "ghost/poll?session=$session&since=$since"
            val response = client.newCall(request(laptop, path).get().build()).await()
            response.use {
                val text = it.body?.string().orEmpty()
                if (!it.isSuccessful) throw failure(it.code, text)
                GhostRules.parsePoll(text)
            }
        }

    /** POST /ghost/stop {"session"}: closes the laptop's window. */
    suspend fun stop(context: Context, laptop: GhostLaptop, session: Int): Result<Unit> = call(context, laptop) {
        val body = JSONObject().put("session", session).toString().toRequestBody(JSON)
        val response = client.newCall(request(laptop, "ghost/stop").post(body).build()).await()
        response.use {
            if (!it.isSuccessful) throw failure(it.code, it.body?.string().orEmpty())
            Log.i(TAG, "stopped session $session")
        }
    }

    /**
     * POST /ghost/sent (script v3.1): the phone's answer to Enter [send]. [cleared] = the text
     * box is empty now, so the laptop takes the sent text out of its window.
     */
    suspend fun reportSent(
        context: Context,
        laptop: GhostLaptop,
        session: Int,
        send: Int,
        ok: Boolean,
        cleared: Boolean,
        message: String,
    ): Result<Unit> = call(context, laptop) {
        val body = JSONObject()
            .put("session", session)
            .put("send", send)
            .put("ok", ok)
            .put("cleared", cleared)
            .put("message", message)
            .toString()
            .toRequestBody(JSON)
        val response = client.newCall(request(laptop, "ghost/sent").post(body).build()).await()
        response.use {
            if (!it.isSuccessful) throw failure(it.code, it.body?.string().orEmpty())
        }
    }

    private fun request(laptop: GhostLaptop, path: String): Request.Builder =
        Request.Builder().url("http://${PcBridgeRules.urlHost(laptop.ip)}:${laptop.port}/$path").header(PIN_HEADER, laptop.pin.trim())

    private fun failure(code: Int, body: String): BeamException {
        Log.i(TAG, "HTTP $code")
        return GhostRules.failureForCode(code, GhostRules.errorText(body))
    }

    /** Same checks and error mapping as the other laptop calls. */
    private suspend fun <T> call(context: Context, laptop: GhostLaptop, block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            if (laptop.ip.isBlank()) return@withContext Result.failure(BeamException(BeamFailure.NotSetUp, PcBridgeRules.NOT_SET_UP))
            if (!hasLocalNetwork(context)) return@withContext Result.failure(BeamException(BeamFailure.NoNetwork, PcBridgeRules.NO_NETWORK))
            if (!LocalNetworkAccess.granted(context)) {
                return@withContext Result.failure(BeamException(BeamFailure.NotSetUp, LocalNetworkAccess.NOT_GRANTED))
            }
            try {
                Result.success(block())
            } catch (e: BeamException) {
                Result.failure(e)
            } catch (e: IOException) {
                Log.i(TAG, "request failed: ${e.javaClass.simpleName}")
                Result.failure(BeamException(BeamFailure.Unreachable, PcBridgeRules.unreachable(laptop.ip, laptop.port)))
            } catch (e: IllegalArgumentException) {
                Result.failure(BeamException(BeamFailure.Unreachable, PcBridgeRules.unreachable(laptop.ip, laptop.port)))
            } catch (e: SecurityException) {
                Result.failure(BeamException(BeamFailure.Unreachable, PcBridgeRules.unreachable(laptop.ip, laptop.port)))
            }
        }

    /** Runs the call; cancelling the coroutine cancels the request (a stop never waits for a poll). */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }

            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) continuation.resumeWithException(e)
            }
        })
    }

    /** Wi-Fi or Ethernet: the laptop is only reachable on the local network. */
    private fun hasLocalNetwork(context: Context): Boolean = try {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val caps = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        caps != null && (
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            )
    } catch (_: SecurityException) {
        false
    }
}
