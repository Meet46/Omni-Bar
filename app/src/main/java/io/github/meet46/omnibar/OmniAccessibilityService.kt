package io.github.meet46.omnibar

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import io.github.meet46.omnibar.ui.theme.BarStyle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

class OmniAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferences by lazy { PreferencesManager(this) }
    private var overlayController: OverlayController? = null

    /** Trigger key: single press, double press, mashing, holding. */
    private val volumeKey = VolumeKeyGesture()
    /** The trigger is Volume Up (steps go up). */
    private var volumeKeyUp = false
    /** We took the trigger key's last ACTION_DOWN, so its ACTION_UP is ours too. */
    private var volumeKeyTaken = false
    /** The other volume key is down. */
    private var otherVolumeKeyHeld = false
    private val volumeTick = Runnable {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager != null && !powerManager.isInteractive) {
            volumeKey.reset()
        } else {
            runVolumeKey(volumeKey.tick(SystemClock.uptimeMillis()))
        }
    }

    private var edgePill: EdgePillController? = null

    /** Fling: the throw detector (motion sensor only while unlocked) and the throw in progress. */
    private var flingSensor: FlingSensor? = null
    /** Asks the laptop while the screen is on: toss listens only when it answered. */
    private var flingReach: FlingReachWatcher? = null
    private var flingJob: Job? = null
    private var screenReceiverOn = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            Log.i(SCAN_TAG, "fling: ${intent?.action?.substringAfterLast('.')}")
            flingReach?.sync(now = intent?.action != Intent.ACTION_SCREEN_OFF)
            flingSensor?.sync()
            // Phone unlocked: a Laptop widget on the home screen shows the laptop as it is now.
            if (intent?.action == Intent.ACTION_USER_PRESENT && context != null && LaptopWidget.hasAny(context)) {
                LaptopSwitch.refreshSoon(context, LaptopSwitch.ON_UNLOCK_MS)
            }
        }
    }

    /** Strong reference: SharedPreferences only keeps listeners weakly. */
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            PreferencesManager.KEY_EDGE_PILL_ENABLED -> edgePill?.sync()
            PreferencesManager.KEY_EDGE_PILL_Y, PreferencesManager.KEY_EDGE_PILL_X -> edgePill?.applySavedY()
            PreferencesManager.KEY_LAPTOP_IP -> {
                flingReach?.sync(now = true)
                flingSensor?.sync()
            }
            else -> if (Fling.isEnabledKey(key)) {
                flingReach?.sync(now = true)
                flingSensor?.sync()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        if (overlayController == null) overlayController = newController()
        if (edgePill == null) edgePill = EdgePillController(this, preferences, onTap = { openBar() })
        preferences.prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        edgePill?.sync()
        // Warm start: build the overlay window + composition now (hidden, not touchable), so
        // opening only toggles visibility and state.
        handler.post { overlayController?.prepare() }
        refreshPaymentTargets()
        startFling()
    }

    private fun startFling() {
        if (flingSensor == null) flingSensor = FlingSensor(this, onThrow = { way, x, z -> flick(way, x, z) })
        FlingReach.onChange = { flingSensor?.sync() }
        if (flingReach == null) flingReach = FlingReachWatcher(this)
        flingReach?.sync(now = true)
        if (!screenReceiverOn) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
            screenReceiverOn = true
            // Test hook: `adb shell am broadcast -a io.github.meet46.omnibar.FLING_TEST` throws without
            // moving the phone. Only senders holding DUMP (adb's shell, the system) can send it.
            val test = IntentFilter(FLING_TEST_ACTION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(flingTestReceiver, test, android.Manifest.permission.DUMP, null, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(flingTestReceiver, test, android.Manifest.permission.DUMP, null)
            }
        }
        flingSensor?.sync()
    }

    private val flingTestReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val catch = intent?.getBooleanExtra("catch", false) == true
            Log.i(SCAN_TAG, "fling: test ${if (catch) "catch" else "toss"} from adb")
            flick(if (catch) FlingRules.Way.CATCH else FlingRules.Way.TOSS)
        }
    }

    /**
     * A flick: the twist of the wrist says which way. Toss (toward the laptop) sends what's on
     * screen; catch (toward you) brings the laptop's front window here, from any app.
     */
    private fun flick(way: FlingRules.Way, spinX: Float = 0f, spinZ: Float = 0f) {
        if (flingJob?.isActive == true || isBarShowing() || turningOff) return
        val front = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (_: Exception) {
            null
        }
        when (way) {
            FlingRules.Way.NONE -> Log.i(SCAN_TAG, "fling: no clear way, nothing done")
            FlingRules.Way.CATCH -> if (front == packageName || front == null || FlingRules.ignoredApp(front, null, packageName)) {
                Log.i(SCAN_TAG, "fling: catch ignored in $front")
            } else {
                catchFromLaptop()
            }
            FlingRules.Way.TOSS -> fling(spinX, spinZ)
        }
    }

    /**
     * The phone was tossed toward the laptop: read what's on screen (before anything of ours
     * shows), send it at once with the chip saying what's going, then how it went. A video
     * that now plays on the laptop pauses here.
     */
    private fun fling(spinX: Float = 0f, spinZ: Float = 0f) {
        if (flingJob?.isActive == true || isBarShowing() || turningOff) return
        val front = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (_: Exception) {
            null
        }
        // Nothing to toss from the home screen, the shade or Omni-Bar itself.
        if (FlingRules.ignoredApp(front, homePackage, packageName)) {
            Log.i(SCAN_TAG, "fling: ignored in $front")
            return
        }
        // The buzz at the very moment of the flick.
        FlingHaptics.toss(this)
        flingJob = scope.launch {
            val service = this@OmniAccessibilityService
            // The screenshot is asked for now, before anything of ours shows: it is the card
            // that flies off (and what goes when the app has nothing else to give).
            val shotTask = async { ScreenCapture.capture(service) }
            val fromApp = FlingCapture.captureTree(service)
            val screen = shotTask.await()?.let { FlingCapture.opaqueScreen(it) }
            val thrower = FlingThrowWindow(service)
            val chip = FlingChipWindow(service)
            val flown = CompletableDeferred<Unit>()
            try {
                if (screen != null) thrower.play(screen, FlingRules.throwCurve(spinX, spinZ)) { flown.complete(Unit) } else flown.complete(Unit)
                val photo = fromApp?.item as? FlingItem.PhotoRef
                val captured = when {
                    // Google Photos: the photo's original file (else the screen, as before).
                    photo != null -> FlingPhotos.original(service, photo.description, screen)
                        ?.let { FlingCapture.Captured(it, null) }
                        ?: screen?.let { FlingCapture.screenItem(it) }
                    fromApp != null -> fromApp
                    else -> screen?.let { FlingCapture.screenItem(it) }
                }
                val photoHint = if (photo != null) FlingPhotos.accessHint(service) else null
                if (captured == null) {
                    flown.await()
                    chip.show(FlingChip.Failed(FlingRules.NOTHING))
                    delay(FLING_FAILED_MS)
                    return@launch
                }
                val sending = async { FlingSender.send(applicationContext, captured.item) }
                // The card leaves first; then the chip says how it's going.
                flown.await()
                thrower.remove()
                if (!sending.isCompleted) chip.show(FlingChip.Sending(captured.item.label, FlingSender.laptop(service)))
                sending.await().fold(
                    onSuccess = { message ->
                        chip.show(FlingChip.Done(if (photoHint != null) "$message · $photoHint" else message))
                        try {
                            captured.player?.transportControls?.pause()
                        } catch (_: Exception) {
                        }
                        delay(FLING_DONE_MS)
                    },
                    onFailure = { error ->
                        chip.show(FlingChip.Failed(error.message ?: "Couldn't fling"))
                        delay(FLING_FAILED_MS)
                    },
                )
            } finally {
                withContext(NonCancellable) {
                    chip.hide()
                    thrower.remove()
                    screen?.recycle()
                }
            }
        }
    }

    /**
     * Fling's catch (a flick toward you): asks the laptop what's in front, drops its
     * window in as a card, then opens it here (YouTube at the same second, the page, the photo).
     */
    private fun catchFromLaptop() {
        FlingHaptics.toss(this)
        flingJob = scope.launch { runCatch() }
    }

    private suspend fun runCatch() {
        run {
            val service = this@OmniAccessibilityService
            val chip = FlingChipWindow(service)
            val lander = FlingLandWindow(service)
            try {
                chip.show(FlingChip.Catching(FlingSender.laptop(service)))
                val caught = FlingCatch.fetch(applicationContext).getOrElse { error ->
                    chip.show(FlingChip.Failed(error.message ?: "Couldn't catch"))
                    delay(FLING_FAILED_MS)
                    return
                }
                Log.i(SCAN_TAG, "fling: caught ${caught.kind} from ${caught.app}")
                // The picture (if any) downloads while the card falls.
                val ready = scope.async { FlingCatch.prepare(applicationContext, caught) }
                val landed = CompletableDeferred<Unit>()
                val thumb = FlingCatch.thumbnail(caught)
                if (thumb != null) lander.play(thumb) { landed.complete(Unit) } else landed.complete(Unit)
                landed.await()
                ready.await().fold(
                    onSuccess = { (intent, label) ->
                        if (FlingCatch.open(service, intent)) {
                            lander.land()
                            chip.show(FlingChip.Done(label))
                            // NameDrop's ripple over what just arrived, once it's on screen.
                            scope.launch {
                                awaitScreenSettled()
                                playScreenRipple(haptic = false)
                            }
                        } else {
                            lander.remove()
                            chip.show(FlingChip.Failed("Nothing on the phone opens this"))
                        }
                        delay(FLING_DONE_MS)
                    },
                    onFailure = { error ->
                        lander.remove()
                        chip.show(FlingChip.Failed(error.message ?: "Couldn't catch"))
                        delay(FLING_FAILED_MS)
                    },
                )
            } finally {
                withContext(NonCancellable) {
                    chip.hide()
                    lander.remove()
                }
            }
        }
    }

    private var screenRippling = false

    /**
     * The NameDrop-style ripple over whatever is on screen (Android 13+): a screenshot of the
     * screen, rippled in an overlay, then gone. One at a time.
     */
    suspend fun playScreenRipple(haptic: Boolean) {
        if (screenRippling || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        screenRippling = true
        val screen = ScreenCapture.capture(this)?.let { FlingCapture.opaqueScreen(it) }
        if (screen == null) {
            screenRippling = false
            return
        }
        ScreenRippleWindow(this).play(screen, haptic) {
            screen.recycle()
            screenRippling = false
        }
    }

    /**
     * Waits until the app that just opened has drawn: at least [CATCH_RIPPLE_DELAY_MS], then
     * until its screen hasn't changed for [SETTLED_MS] (a page loading keeps changing), at most
     * [SETTLE_MAX_MS]. Otherwise the ripple would play over a half-drawn (white) screen.
     */
    private suspend fun awaitScreenSettled() {
        val start = SystemClock.uptimeMillis()
        delay(CATCH_RIPPLE_DELAY_MS)
        while (SystemClock.uptimeMillis() - start < SETTLE_MAX_MS &&
            SystemClock.uptimeMillis() - lastScreenChange < SETTLED_MS
        ) {
            delay(SETTLE_POLL_MS)
        }
    }

    /** The laptop answered after being asleep: it's back, show it. */
    fun laptopWokeUp() {
        Log.i(SCAN_TAG, "laptop answered again after sleeping: ripple")
        scope.launch {
            // Let the bar's toolbar change (Asleep → Lock) show first.
            delay(WAKE_RIPPLE_DELAY_MS)
            playScreenRipple(haptic = true)
        }
    }

    /** The home screen app and the payment apps' icon names, for [PaymentGuard.tappedApp]. */
    private var homePackage: String? = null
    private var paymentLabels: Map<String, String> = emptyMap()

    private fun refreshPaymentTargets() {
        homePackage = try {
            packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
        } catch (_: Exception) {
            null
        }
        paymentLabels = PaymentGuard.installedLabels(this)
    }

    /** When another app's screen last changed (the catch ripple waits for it to settle). */
    private var lastScreenChange = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if ((event?.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) &&
            event.packageName?.toString() != packageName
        ) {
            lastScreenChange = SystemClock.uptimeMillis()
        }
        // Players' notifications carry their media session: Fling reads a video's title and time.
        if (event?.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            FlingMedia.remember(event)
            return
        }
        // A tap that is about to open a payment app: turn off before it starts (it checks at once).
        if (event?.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && PaymentGuard.isEnabled(this)) {
            val tapPackage = event.packageName?.toString()
            var texts = event.text.map { it.toString() } + listOfNotNull(event.contentDescription?.toString())
            var hit = PaymentGuard.tappedApp(tapPackage, texts, homePackage, paymentLabels)
            // The app drawer (and folders) can put the name in a label inside the tapped icon,
            // not on the tap itself: look inside before deciding it isn't a payment app.
            if (hit == null && tapPackage == homePackage) {
                val inner = labelsInside(event)
                texts = texts + inner
                hit = PaymentGuard.tappedApp(tapPackage, inner, homePackage, paymentLabels)
            }
            if (tapPackage == homePackage) {
                // Private: other apps' names are never logged; only names with "pay" in them
                // (what a missed payment-app tap would show), to see why one wasn't recognised.
                val payNames = texts.filter { it.contains("pay", ignoreCase = true) }.take(3)
                Log.i(PAY_TAG, "launcher tap → ${hit ?: "not a payment app"}" + if (hit == null && payNames.isNotEmpty()) " (saw $payNames)" else "")
            }
            hit?.let(::turnOffForPayments)
            return
        }
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // Overlay permission can be granted or revoked at any time; keep the edge pill in step.
        edgePill?.sync()
        // Fling's sensor follows screen on / unlocked. The screen broadcasts alone weren't enough
        // (after unlocking it stayed off); any window change (unlocking, home, an app) re-checks.
        flingSensor?.sync()
        PaymentGuard.appName(event.packageName)?.let { app ->
            // Reaching here means the tap wasn't caught: the payment app is already starting
            // with Omni-Bar on (newer ones check at once). Logged so it can be found and fixed.
            if (!turningOff) Log.w(PAY_TAG, "$app opened while Omni-Bar was still on: its tap wasn't recognised")
            turnOffForPayments(app)
        }
    }

    /** Names on the tapped view and up to two levels of views inside it (an icon's label). */
    private fun labelsInside(event: AccessibilityEvent): List<String> {
        val source = try {
            event.source
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val found = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            node.text?.toString()?.let(found::add)
            node.contentDescription?.toString()?.let(found::add)
            if (depth >= 2 || found.size > 12) return
            for (i in 0 until node.childCount) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                } ?: continue
                walk(child, depth + 1)
            }
        }
        walk(source, 0)
        return found.filter { it.isNotBlank() }
    }

    private var turningOff = false

    /**
     * A UPI app came to the front: they refuse payments while this service is on, so it turns
     * itself off (the bar and everything else of Omni-Bar go with it). The user turns it back
     * on after paying.
     */
    private fun turnOffForPayments(app: String) {
        if (turningOff || !PaymentGuard.isEnabled(this)) return
        turningOff = true
        Log.i(PAY_TAG, "$app: turning Omni-Bar's accessibility off (at ${SystemClock.uptimeMillis()})")
        // Nothing of ours may be on screen when the Toast shows.
        overlayController?.dismissNow()
        Toast.makeText(this, PaymentGuard.pausedMessage(app), Toast.LENGTH_LONG).show()
        disableSelf()
    }

    override fun onInterrupt() {
        // Nothing to interrupt: the service gives no spoken/haptic feedback.
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val triggerCode = if (preferences.triggerKey == PreferencesManager.TRIGGER_VOLUME_UP) {
            KeyEvent.KEYCODE_VOLUME_UP
        } else {
            KeyEvent.KEYCODE_VOLUME_DOWN
        }
        val otherCode = if (triggerCode == KeyEvent.KEYCODE_VOLUME_UP) KeyEvent.KEYCODE_VOLUME_DOWN else KeyEvent.KEYCODE_VOLUME_UP
        if (event.keyCode == otherCode) {
            // Watched, never taken: both keys held is Android's accessibility shortcut.
            otherVolumeKeyHeld = event.action == KeyEvent.ACTION_DOWN
            if (otherVolumeKeyHeld && volumeKeyTaken) {
                volumeKey.chord()
                scheduleVolumeTick()
            }
            return false
        }
        if (event.keyCode != triggerCode) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) return volumeKeyTaken  // the hold is timed by VolumeKeyGesture
                // Screen off: the system's own volume handling.
                val powerManager = getSystemService(PowerManager::class.java)
                volumeKeyTaken = powerManager == null || powerManager.isInteractive
                if (!volumeKeyTaken) return false
                volumeKeyUp = triggerCode == KeyEvent.KEYCODE_VOLUME_UP
                if (otherVolumeKeyHeld) {
                    volumeKey.chord()
                    scheduleVolumeTick()
                } else {
                    // Arrival time, not event.eventTime: presses reach the service late (through
                    // the accessibility filter), and the single-press timer runs on arrival time,
                    // so eventTime would end the double-press window early.
                    runVolumeKey(volumeKey.keyDown(SystemClock.uptimeMillis()))
                }
                return true
            }

            KeyEvent.ACTION_UP -> {
                if (!volumeKeyTaken) return false
                volumeKeyTaken = false
                volumeKey.keyUp(SystemClock.uptimeMillis())
                scheduleVolumeTick()
                return true
            }
        }
        return false
    }

    private fun runVolumeKey(actions: List<VolumeKeyGesture.Action>) {
        for (action in actions) {
            when (action) {
                is VolumeKeyGesture.Action.Step -> stepVolume(volumeKeyUp, action.count)
                VolumeKeyGesture.Action.ToggleBar -> toggleBar()
                VolumeKeyGesture.Action.CloseBar -> if (isBarShowing()) closeBar()
            }
        }
        scheduleVolumeTick()
    }

    private fun scheduleVolumeTick() {
        handler.removeCallbacks(volumeTick)
        volumeKey.nextTickAt()?.let { handler.postAtTime(volumeTick, it) }
    }

    /** Changes the active stream's volume by [steps] steps and shows the system volume UI. */
    private fun stepVolume(up: Boolean, steps: Int = 1) {
        val audioManager = getSystemService(AudioManager::class.java) ?: return
        val stream = when {
            audioManager.mode == AudioManager.MODE_IN_CALL ||
                audioManager.mode == AudioManager.MODE_IN_COMMUNICATION -> AudioManager.STREAM_VOICE_CALL
            audioManager.isMusicActive -> AudioManager.STREAM_MUSIC
            else -> AudioManager.STREAM_MUSIC // This phone's volume keys control media by default.
        }
        val direction = if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        try {
            val current = audioManager.getStreamVolume(stream)
            val min = audioManager.getStreamMinVolume(stream)
            val max = audioManager.getStreamMaxVolume(stream)
            val newIndex = (if (up) current + steps else current - steps).coerceIn(min, max)
            audioManager.setStreamVolume(stream, newIndex, AudioManager.FLAG_SHOW_UI)
        } catch (_: SecurityException) {
            try {
                repeat(steps) { audioManager.adjustStreamVolume(stream, direction, AudioManager.FLAG_SHOW_UI) }
            } catch (_: SecurityException) {
                // Do Not Disturb can block volume changes; nothing else to try.
            }
        }
    }

    private fun toggleBar() {
        if (overlayController?.isShowing() == true) closeBar() else openBar()
    }

    /**
     * Opens the bar. The input starts unfocused (no keyboard) unless [autoFocus] is true,
     * which the dashboard's "Launch Omni-Bar Preview" uses.
     */
    fun openBar(autoFocus: Boolean = false) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow 'Display over other apps' for Omni-Bar", Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
            return
        }
        val controller = overlayController ?: newController().also { overlayController = it }
        if (controller.isShowing()) return

        // Capture the window list NOW (trigger time, our bar not on screen yet), open the bar
        // immediately with shimmer chips, and walk those windows on Dispatchers.Default in
        // parallel. Our own package is always skipped.
        val windows = ScreenScraper.captureWindows(this)
        // Glass: request the screenshot BEFORE the overlay is revealed (Main.immediate runs
        // up to the takeScreenshot call synchronously). The bar opens at once with tint-only
        // glass and crossfades the blurred backdrop in when it's ready.
        val backdrop = if (preferences.barStyle == BarStyle.Glass && ScreenCapture.supported()) {
            scope.async { ScreenCapture.captureBackdrop(this@OmniAccessibilityService) }
        } else {
            null
        }
        try {
            controller.show(
                autoFocus = autoFocus,
                firstScan = {
                    scanOffMain(windows, "first scan", onWebRetry = { controller.extendFocusDeferForWeb() })
                },
                rescan = { rescan(controller) },
                backdrop = backdrop?.let { deferred -> { deferred.await() } },
            )
            if (controller.isShowing()) edgePill?.setHidden(true)
        } catch (_: Exception) {
            // Nothing of ours is on screen, so a Toast is allowed here.
            Toast.makeText(this, "Could not open Omni-Bar", Toast.LENGTH_SHORT).show()
        }
    }

    private fun newController() = OverlayController(
        this,
        keepWarm = true,
        onClosed = { edgePill?.setHidden(false) },
        onOtherOverlaysHidden = { hidden -> edgePill?.setHidden(hidden) },
    )

    /**
     * Re-scan while the bar is open: the window list is captured with the bar hidden (our
     * full-screen window otherwise hides the app below from the accessibility window list),
     * then the bar is restored at once and the windows are walked off the main thread, as
     * the first scan does.
     */
    private suspend fun rescan(controller: OverlayController): BarContent {
        val started = SystemClock.uptimeMillis()
        // The whole read (web retries included) happens with the bar out of the way: while
        // its full-screen window is on top, the system won't let us read the app below.
        val content = controller.withOverlayHidden {
            scanOffMain(ScreenScraper.captureWindows(this), "re-scan")
        }
        Log.i(SCAN_TAG, "re-scan: results after ${SystemClock.uptimeMillis() - started} ms (bar hidden meanwhile)")
        return content
    }

    /**
     * Scrape → chips + text blocks in one complete pass (no time limit: deterministic).
     * [windows] are the trigger-time windows; null (Re-scan) captures the current ones.
     */
    private suspend fun scanOffMain(
        windows: List<AccessibilityWindowInfo>?,
        label: String,
        /** A web page is still loading (first scan: lets the bar wait longer before taking focus). */
        onWebRetry: () -> Unit = {},
    ): BarContent =
        withContext(Dispatchers.Default) {
            try {
                val scanWindows = windows ?: ScreenScraper.captureWindows(this@OmniAccessibilityService)
                // Handoff: one small read of the browser's address bar on its own thread, started
                // with the scan (the bar soon covers the app and blocks reads); the scan never
                // waits for it, and a failure only means no chip.
                val handoff = async(Dispatchers.IO) {
                    runCatching { HandoffDetector.detect(this@OmniAccessibilityService, scanWindows) }.getOrNull()
                }
                // Ghost Keyboard: the focused text box, found the same way and at the same time.
                val ghostTarget = async(Dispatchers.IO) {
                    runCatching { GhostKeyboardSession.capture(this@OmniAccessibilityService, scanWindows) }.getOrNull()
                }
                val result = ScreenScraper.scrape(this@OmniAccessibilityService, scanWindows, label = label, onWebRetry = onWebRetry)
                val chips = GhostKeyboard.withChip(
                    HandoffDetector.withChip(ChipParser.parse(result.texts), handoff.await()),
                    hasTarget = ghostTarget.await() != null,
                    running = GhostKeyboardSession.isRunning,
                )
                BarContent(chips, result.blocks, result.demoted, result.picks, result.webSparse)
            } catch (_: Exception) {
                BarContent.fallback()
            }
        }

    fun closeBar() {
        overlayController?.requestDismiss()
    }

    /** The bar is on screen (opening, open or closing): the app below can't be written. */
    fun isBarShowing(): Boolean = overlayController?.isShowing() == true

    override fun onUnbind(intent: Intent?): Boolean {
        cleanUp()
        exitWhenOff()
        return super.onUnbind(intent)
    }

    /**
     * Turned off (by the user, the volume keys or the payment auto-off): nothing of Omni-Bar
     * keeps running. Payment apps check for running apps from outside the Play Store with
     * powerful permissions (Google Pay 359 refused payments while Omni-Bar's process was still
     * alive in the background with its accessibility off). Omni-Bar's own dashboard on screen
     * keeps the process (the user is using it); it ends when they leave.
     */
    private fun exitWhenOff() {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        if (state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return
        Log.i(SCAN_TAG, "accessibility off: ending Omni-Bar's process")
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, EXIT_DELAY_MS)
    }

    override fun onDestroy() {
        cleanUp()
        super.onDestroy()
    }

    private fun cleanUp() {
        handler.removeCallbacks(volumeTick)
        volumeKey.reset()
        volumeKeyTaken = false
        otherVolumeKeyHeld = false
        try {
            preferences.prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        } catch (_: Exception) {
        }
        edgePill?.remove()
        flingSensor?.stop()
        flingSensor = null
        flingReach?.stop()
        flingReach = null
        FlingReach.onChange = null
        if (screenReceiverOn) {
            try {
                unregisterReceiver(screenReceiver)
                unregisterReceiver(flingTestReceiver)
            } catch (_: Exception) {
            }
            screenReceiverOn = false
        }
        GhostKeyboardSession.onServiceDestroyed()
        scope.coroutineContext.cancelChildren()
        overlayController?.dismissNow()
        overlayController = null
        if (instanceRef?.get() === this) instanceRef = null
    }

    companion object {
        /** Lets the unbind finish before the process ends. */
        private const val EXIT_DELAY_MS = 300L
        /** Fling's chip: the result shows this long (a failure longer, to read it). */
        private const val FLING_DONE_MS = 1_600L
        private const val FLING_FAILED_MS = 3_200L
        private const val FLING_TEST_ACTION = "io.github.meet46.omnibar.FLING_TEST"
        /** After a catch: the opened app draws first. */
        private const val CATCH_RIPPLE_DELAY_MS = 700L
        private const val SETTLED_MS = 350L
        private const val SETTLE_MAX_MS = 2_500L
        private const val SETTLE_POLL_MS = 50L
        private const val WAKE_RIPPLE_DELAY_MS = 250L
        private const val SCAN_TAG = "OmniScan"
        /** Payment auto-off: launcher taps, when it turns off, misses. */
        private const val PAY_TAG = "OmniPay"

        private var instanceRef: WeakReference<OmniAccessibilityService>? = null

        val instance: OmniAccessibilityService?
            get() = instanceRef?.get()

        fun isRunning(): Boolean = instance != null
    }
}
