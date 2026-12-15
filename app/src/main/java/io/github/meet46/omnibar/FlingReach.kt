package io.github.meet46.omnibar

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Toss only listens while the laptop is really there: it answered a quiet ping in the last few
 * minutes. No Wi-Fi / hotspot, the lid closed, another network: no answer, so the motion sensor
 * stays off and a flick does nothing (no "Sending…" pill that can only fail). Any bridge call that
 * reaches the laptop (Beam, From PC, the widget…) counts as an answer too.
 */
object FlingReach {

    /** An answer is trusted this long; the watcher asks again well before. */
    const val FRESH_MS = 6 * 60_000L

    @Volatile private var seenAt = 0L
    @Volatile private var checking = false

    /** Main thread: told when [ready] may have changed (the service re-syncs the sensor). */
    @Volatile var onChange: (() -> Unit)? = null

    fun ready(): Boolean = FlingReachRules.ready(seenAt, SystemClock.elapsedRealtime())

    /** The laptop answered (a ping, or any bridge call). */
    fun seen() {
        val was = ready()
        seenAt = SystemClock.elapsedRealtime()
        if (!was) changed()
    }

    /** It didn't (no network, unreachable). */
    fun lost() {
        val was = ready()
        seenAt = 0L
        if (was) changed()
    }

    /**
     * One quiet ping to the saved address. No scan for the laptop here: asking every network the
     * phone joins (an office or café Wi-Fi…) would look like a scan; a Beam or From PC still finds a
     * laptop that moved, and that answer turns toss on.
     */
    fun check(context: Context) {
        if (checking) return
        val app = context.applicationContext
        val prefs = PreferencesManager(app)
        if (prefs.laptopIp.isBlank() || !Fling.isEnabled(app)) {
            lost()
            return
        }
        checking = true
        PcBridgeClient.appScope.launch {
            val ok = PcBridgeClient.ping(app, prefs.laptopIp.trim(), prefs.laptopPort, prefs.pin, find = false).isSuccess
            checking = false
            withContext(Dispatchers.Main) {
                Log.i(TAG, if (ok) "laptop answered: toss on" else "laptop not answering: toss off")
                if (ok) seen() else lost()
            }
        }
    }

    private fun changed() {
        val notify = onChange ?: return
        Handler(Looper.getMainLooper()).post { notify() }
    }

    private const val TAG = "OmniFling"
}

/** Pure rule (unit-tested). */
object FlingReachRules {
    fun ready(seenAt: Long, now: Long): Boolean = seenAt > 0L && now - seenAt in 0 until FlingReach.FRESH_MS

    /** After the screen wakes or the phone unlocks, the first moment is picking it up, not a toss. */
    const val WAKE_GRACE_MS = 1_500L

    fun justWoke(listeningSince: Long, now: Long): Boolean = now - listeningSince in 0 until WAKE_GRACE_MS
}

/**
 * Asks the laptop while the screen is on: at once on screen-on / unlock and when the network
 * changes, then every [EVERY_MS]. Screen off: nothing runs. Main thread.
 */
class FlingReachWatcher(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var running = false
    private var networkCallbackOn = false

    private val tick = object : Runnable {
        override fun run() {
            FlingReach.check(context)
            handler.postDelayed(this, EVERY_MS)
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = soon()
        override fun onLost(network: Network) = soon()
    }

    /** Starts or stops with the screen; checks right away when (re)started or [now] is set. */
    fun sync(now: Boolean = false) {
        val power = context.getSystemService(PowerManager::class.java)
        val want = power?.isInteractive == true && Fling.isEnabled(context) &&
            PreferencesManager(context).laptopIp.isNotBlank()
        if (!want) {
            stop()
            FlingReach.lost()
            return
        }
        if (!networkCallbackOn) {
            try {
                connectivity?.registerDefaultNetworkCallback(networkCallback, handler)
                networkCallbackOn = true
            } catch (e: Exception) {
                Log.w("OmniFling", "network callback: ${e.javaClass.simpleName}")
            }
        }
        if (!running || now) {
            running = true
            handler.removeCallbacks(tick)
            handler.post(tick)
        }
    }

    /** The network changed: ask again in a moment (it settles first). */
    private fun soon() {
        if (!running) return
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, SETTLE_MS)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
        if (networkCallbackOn) {
            try {
                connectivity?.unregisterNetworkCallback(networkCallback)
            } catch (_: Exception) {
            }
            networkCallbackOn = false
        }
    }

    private companion object {
        const val EVERY_MS = 2 * 60_000L
        const val SETTLE_MS = 1_500L
    }
}
