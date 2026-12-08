package io.github.meet46.omnibar

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Job

/**
 * While Omni-Bar is off (its accessibility service not running), no Omni-Bar process stays
 * alive in the background. Payment apps refuse to pay while an app from outside the Play Store
 * with powerful permissions is running: Google Pay 359 blocked payments when the home-screen
 * Laptop widget (refreshed by Android every 30 minutes) or anything else had woken Omni-Bar
 * after the payment auto-off had ended it.
 *
 * Whatever wakes the process (the widget, a tap on it, the dashboard, the share sheet, the
 * fingerprint prompt) asks [whenIdle] when it's done: two seconds later, if Omni-Bar is still
 * off, nothing of it is on screen and no laptop request is in flight, the process ends.
 */
object OffGuard {

    private const val TAG = "OmniOff"
    private const val CHECK_MS = 2_000L
    /** A laptop request still going after this long doesn't keep the process any longer. */
    private const val MAX_WAIT_MS = 45_000L

    private val main = Handler(Looper.getMainLooper())
    private var askedAt = 0L
    private var app: Application? = null

    /** Omni-Bar's accessibility switch is on in Settings (the system will connect the service). */
    private fun switchedOn(): Boolean {
        val context = app ?: return true
        val enabled = android.provider.Settings.Secure.getString(
            context.contentResolver,
            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val mine = android.content.ComponentName(context, OmniAccessibilityService::class.java)
        return enabled.split(':').any {
            android.content.ComponentName.unflattenFromString(it.trim()) == mine
        }
    }

    private val check = object : Runnable {
        override fun run() {
            // On (running, or switched on and about to be connected): the process is needed.
            if (OmniAccessibilityService.instance != null || switchedOn()) {
                askedAt = 0L
                return
            }
            // One of Omni-Bar's screens is in front: the user is using it; leaving it asks again.
            val state = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(state)
            if (state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) {
                askedAt = 0L
                return
            }
            // Waiting for another app to hand something back (the camera): ask again after.
            val waitLeft = keepUntil - SystemClock.elapsedRealtime()
            if (waitLeft > 0) {
                main.postDelayed(this, waitLeft + CHECK_MS)
                return
            }
            // A lock / unlock or a send still going: let it finish (up to a limit).
            val working = LaptopSwitch.busy != null ||
                PcBridgeClient.appScope.coroutineContext[Job]?.children?.any { it.isActive } == true
            if (working && SystemClock.elapsedRealtime() - askedAt < MAX_WAIT_MS) {
                main.postDelayed(this, CHECK_MS)
                return
            }
            Log.i(TAG, "Omni-Bar is off: ending its process (payment apps check for it)")
            Process.killProcess(Process.myPid())
        }
    }

    @Volatile private var keepUntil = 0L

    /**
     * An Omni-Bar screen opened another app that will hand something back (the camera taking a
     * photo for it): keep the process for up to [millis], then the usual check.
     */
    fun waitForResult(millis: Long) {
        keepUntil = SystemClock.elapsedRealtime() + millis
    }

    /** The other app handed it back (or the screen is back): no more waiting. */
    fun resultArrived() {
        keepUntil = 0L
    }

    /** Something that woke the process is done: end it soon if Omni-Bar is off. */
    fun whenIdle() {
        main.post {
            if (askedAt == 0L) askedAt = SystemClock.elapsedRealtime()
            main.removeCallbacks(check)
            main.postDelayed(check, CHECK_MS)
        }
    }

    /** Every Omni-Bar screen that goes out of sight asks. */
    fun watch(app: Application) {
        this.app = app
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStopped(activity: Activity) = whenIdle()
            override fun onActivityDestroyed(activity: Activity) = whenIdle()
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        })
    }
}

/** Omni-Bar's process: sets up [OffGuard] before anything else runs. */
class OmniBarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        OffGuard.watch(this)
        // Woken for something with no screen (the widget, a share target's file): ask too.
        OffGuard.whenIdle()
    }
}
