package io.github.meet46.omnibar

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Ghost Keyboard's setting, texts and chip. Off: no target lookup, no chip, no command. */
object GhostKeyboard {

    private const val KEY_ENABLED = "ghost_enabled"

    const val CHIP_ID = "ghost:keyboard"
    const val START_LABEL = "Ghost Keyboard"
    const val STOP_LABEL = "Stop Ghost Keyboard"
    const val NO_TARGET = "Tap a text box in the app first, then open the bar"
    const val PASSWORD_OFF = "Ghost Keyboard is off for password boxes"
    const val STARTED = "Ghost Keyboard on"
    const val STOPPED = "Ghost Keyboard stopped"
    const val ENDED = "Ghost Keyboard ended"
    const val BOX_CLOSED = "Ghost Keyboard ended: text box closed"
    const val LOST = "Lost connection to laptop"

    /**
     * The setting as last read, as Compose state, so the bar's "ghost" command follows it
     * without a Context. Refreshed by every [isEnabled] (each bar open reads it).
     */
    var enabledNow by mutableStateOf(true)
        private set

    fun isEnabled(context: Context): Boolean {
        val enabled = PreferencesManager(context).prefs.getBoolean(KEY_ENABLED, true)
        if (enabledNow != enabled) enabledNow = enabled
        return enabled
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        PreferencesManager(context).prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        enabledNow = enabled
        if (!enabled) GhostKeyboardSession.stopFromPhone()
    }

    /**
     * [chips] with the Ghost Keyboard chip first: "Stop Ghost Keyboard" while a session runs,
     * else "Ghost Keyboard" when a focused text box was found; otherwise unchanged.
     */
    fun withChip(chips: List<ScrapedChip>, hasTarget: Boolean, running: Boolean): List<ScrapedChip> {
        if (!running && !hasTarget) return chips
        val chip = ScrapedChip(
            id = CHIP_ID,
            label = if (running) STOP_LABEL else START_LABEL,
            value = "",
            type = ChipType.SYSTEM,
            action = ChipAction.GHOST_KEYBOARD,
        )
        return (listOf(chip) + chips.filter { it.id != CHIP_ID }).take(ChipParser.MAX_CHIPS)
    }

    /** Why "ghost" can't start: a password box has focus, or no text box does. */
    fun unavailableMessage(passwordFocused: Boolean): String = if (passwordFocused) PASSWORD_OFF else NO_TARGET
}

/** What has input focus in an app, as far as Ghost Keyboard is concerned. */
enum class GhostFocus { None, Password, TextBox }

/** What a text box reports to accessibility, for the placeholder check ([GhostText.prefix]). */
data class GhostBox(
    val text: String?,
    val hint: String? = null,
    val showingHint: Boolean = false,
    val description: String? = null,
    /** -1 when the box reports no cursor. */
    val selectionStart: Int = -1,
    val selectionEnd: Int = -1,
    val packageName: String = "",
    val viewId: String? = null,
)

/** Ghost Keyboard's text rules. Pure, unit-tested. */
object GhostText {

    /** Ghost Keyboard types only into editable boxes, and never into password boxes. */
    fun focusOf(editable: Boolean, password: Boolean): GhostFocus = when {
        !editable -> GhostFocus.None
        password -> GhostFocus.Password
        else -> GhostFocus.TextBox
    }

    /** WhatsApp (and Business): the chat's message box, and what it shows while empty. */
    private val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
    private const val WHATSAPP_ENTRY_ID = ":id/entry"
    private val WHATSAPP_PLACEHOLDERS = setOf("message", "type a message")

    /**
     * The text box's own text, kept in front of the laptop's text; empty when that text is
     * only a placeholder ([isPlaceholder]).
     */
    fun prefix(box: GhostBox): String = if (isPlaceholder(box)) "" else box.text.orEmpty()

    /**
     * The box's text is a placeholder, not something the user typed, if ANY of these hold:
     * - it says it's showing its hint, or its text is its hint or its content description;
     * - it's WhatsApp's message box showing "Message" / "Type a message" (WhatsApp puts the
     *   placeholder in the text itself, with no hint and isShowingHintText false);
     * - it reports no cursor (selection -1): normal text boxes always report one when they
     *   hold real text, and WhatsApp's empty box doesn't. Unsure → treat it as a placeholder:
     *   dropping a draft is better than typing after "Message".
     */
    fun isPlaceholder(box: GhostBox): Boolean {
        val text = box.text
        if (text.isNullOrEmpty()) return false
        return box.showingHint ||
            text == box.hint ||
            text == box.description ||
            isWhatsAppPlaceholder(box) ||
            box.selectionStart < 0
    }

    private fun isWhatsAppPlaceholder(box: GhostBox): Boolean {
        if (box.packageName !in WHATSAPP_PACKAGES || box.viewId?.endsWith(WHATSAPP_ENTRY_ID) != true) return false
        val label = box.text.orEmpty().trim().trimEnd('…', '.').trim().lowercase()
        return label in WHATSAPP_PLACEHOLDERS
    }

    /** What the text box shows: its own text, then everything typed in the laptop's window. */
    fun full(prefix: String, laptopText: String): String = prefix + laptopText
}

/** A control in the text box's window, as accessibility reports it (for [GhostSend]). */
data class GhostControl(
    val viewId: String?,
    /** Content description, or its text. */
    val label: String?,
    val clickable: Boolean,
    val enabled: Boolean,
    val visible: Boolean,
    val centerX: Int,
    val centerY: Int,
)

/**
 * Enter in the laptop's window: which control is the app's Send button. Pure, unit-tested.
 * Only a control that says "Send" (its label starts with the word, or its view id has it) and
 * nothing else risky (voice notes, attachments, money, sharing); the one nearest the text box,
 * on about the same row. Never in payment apps.
 */
object GhostSend {

    const val SENT = "Sent"
    const val PRESSED_SEND = "Pressed Send on the phone"
    const val PRESSED_ENTER = "Pressed Enter on the phone"
    const val NOT_WRITTEN = "Couldn't put the text in the phone's box, so nothing was sent"
    const val NO_SEND = "Can't send here (no Send button). Shift+Enter for a new line"
    const val PAYMENT_APP = "Sending is off in payment apps"
    const val BOX_GONE = "The phone's text box is gone"

    /** UPI / wallet apps: Enter never presses anything there. */
    private val PAYMENT_APPS = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp", // BHIM
        "com.dreamplug.androidapp", // CRED
        "com.mobikwik_new",
        "com.freecharge.android",
        "in.amazon.mShop.android.shopping", // Amazon Pay lives in the shopping app
    )

    /** A "send" control with any of these words is something else (or too risky to press). */
    private val EXCLUDED_WORDS = setOf(
        "voice", "audio", "record", "mic", "money", "pay", "payment", "upi", "cash", "transfer", "gift",
        "sticker", "gif", "media", "photo", "image", "video", "attach", "attachment", "camera", "location",
        "contact", "file", "document", "share", "post", "forward",
    )

    private val WORD = Regex("[A-Z]?[a-z]+|[A-Z]+(?![a-z])|\\d+")

    fun allowedIn(packageName: String): Boolean = packageName !in PAYMENT_APPS

    /** "send_button" / "sendButton" / "btnSend" → its lower-case words. */
    fun words(value: String?): List<String> =
        if (value.isNullOrEmpty()) emptyList() else WORD.findAll(value).map { it.value.lowercase() }.toList()

    fun isSendControl(control: GhostControl): Boolean {
        if (!control.clickable || !control.enabled || !control.visible) return false
        val idWords = words(control.viewId?.substringAfter(":id/"))
        val labelWords = words(control.label)
        if ((idWords + labelWords).any { it in EXCLUDED_WORDS || it.removeSuffix("s") in EXCLUDED_WORDS }) return false
        // "Send to…" is a share sheet, not this box's Send.
        if (labelWords.take(2) == listOf("send", "to")) return false
        return labelWords.firstOrNull() == "send" || "send" in idWords
    }

    /**
     * The Send control nearest the text box's centre, at most [maxRowDistance] above or below
     * it (the same row, give or take); -1 if there's none.
     */
    fun pick(controls: List<GhostControl>, boxX: Int, boxY: Int, maxRowDistance: Int): Int {
        var best = -1
        var bestDistance = Long.MAX_VALUE
        controls.forEachIndexed { index, control ->
            if (!isSendControl(control)) return@forEachIndexed
            val dy = (control.centerY - boxY).toLong()
            if (kotlin.math.abs(dy) > maxRowDistance) return@forEachIndexed
            val dx = (control.centerX - boxX).toLong()
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best
    }
}

/** One full-text update from the laptop. */
data class GhostUpdate(val seq: Int, val text: String)

/**
 * Latest-wins hand-over from the poll loop to the thread that writes the text box: only the
 * newest update is kept, older ones are dropped, never queued. Thread-safe.
 */
class GhostMailbox {

    private var pending: GhostUpdate? = null
    private var newest = 0

    /** Keeps [update] unless it's older than one already seen. True if nothing was waiting (schedule a write). */
    @Synchronized
    fun offer(update: GhostUpdate): Boolean {
        if (update.seq <= newest) return false
        newest = update.seq
        val idle = pending == null
        pending = update
        return idle
    }

    /** The update to write now, or null. */
    @Synchronized
    fun take(): GhostUpdate? = pending.also { pending = null }

    /** An update that couldn't be written yet goes back, unless a newer one arrived meanwhile. */
    @Synchronized
    fun putBack(update: GhostUpdate) {
        if (pending == null) pending = update
    }
}

/** The phone's text box to type into: the focused editable when the bar opened. */
class GhostTarget(
    val node: AccessibilityNodeInfo,
    val packageName: String,
    val appLabel: String,
    /** Its own text before the session ([GhostText.prefix]). */
    val prefix: String,
) {
    fun withNode(other: AccessibilityNodeInfo) = GhostTarget(other, packageName, appLabel, prefix)

    /** After a send emptied the box, nothing of the old text stays in front. */
    fun withPrefix(other: String) = GhostTarget(node, packageName, appLabel, other)
}

/**
 * Ghost Keyboard: the laptop's window text appears live in the phone's focused text box.
 * One session at a time, run in an app-level scope (polls on Dispatchers.IO); the text box
 * is written on its own "OmniGhost" thread with ACTION_SET_TEXT (always the latest full
 * text), then the cursor goes to the end. Never logs the text, only lengths and seq numbers.
 */
object GhostKeyboardSession {

    private const val TAG = "OmniGhost"
    private const val MAX_RETRIES = 3
    private const val RETRY_DELAY_MS = 1000L
    /** While the bar is open the app below can't be written: wait this long, then try again. */
    private const val BAR_WAIT_MS = 120L
    /** Enter: looks for the Send button this many times, this far apart (it may appear late). */
    private const val SEND_LOOKS = 4
    private const val SEND_LOOK_MS = 120L
    /** After pressing Send / Enter, the app gets this long to empty the box. */
    private const val SEND_SETTLE_MS = 400L
    /** Send must sit within this share of the screen height above or below the box. */
    private const val SEND_ROW_FRACTION = 0.2f
    private const val SEND_SEARCH_LIMIT = 3000

    /** The focused text box found when the bar last opened; null if none (or Ghost is off). */
    @Volatile
    var pendingTarget: GhostTarget? = null
        private set

    /** When the bar last opened, a password box had focus (no chip; "ghost" says why). */
    @Volatile
    var passwordFocused: Boolean = false
        private set

    private var running by mutableStateOf(false)

    /** A session is running (Compose state: the bar's chip and preview follow it). */
    val isRunning: Boolean get() = running

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())

    private class Session(
        val id: Int,
        val laptop: GhostLaptop,
        val context: Context,
        @Volatile var target: GhostTarget,
        val thread: HandlerThread,
        val writer: Handler,
        val mailbox: GhostMailbox = GhostMailbox(),
    ) {
        var job: Job? = null
        var pill: GhostPillWindow? = null
    }

    @Volatile
    private var active: Session? = null

    // ---- Target (at trigger time, in parallel with the scan) ----

    /**
     * Finds the focused editable text box among [windows] (other apps only) and remembers it
     * for this open; never a password box. Call off the main thread while the app is still
     * readable (the bar opens not focusable, so the app keeps focus during the first scan).
     */
    fun capture(service: AccessibilityService, windows: List<AccessibilityWindowInfo>): GhostTarget? {
        val found = if (GhostKeyboard.isEnabled(service)) findTarget(service, windows) else Found(null, password = false)
        passwordFocused = found.password
        pendingTarget = found.target
        return found.target
    }

    private class Found(val target: GhostTarget?, val password: Boolean)

    private fun findTarget(service: AccessibilityService, windows: List<AccessibilityWindowInfo>): Found {
        val own = service.packageName
        val roots = if (windows.isEmpty()) {
            listOfNotNull(service.rootInActiveWindow)
        } else {
            windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { window ->
                try {
                    window.root
                } catch (_: Exception) {
                    null
                }
            }
        }
        var password = false
        for (root in roots) {
            val pkg = root.packageName?.toString() ?: continue
            if (pkg == own) continue
            val focused = try {
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            } catch (_: Exception) {
                null
            } ?: continue
            when (GhostText.focusOf(focused.isEditable, focused.isPassword)) {
                GhostFocus.None -> continue
                GhostFocus.Password -> {
                    password = true
                    continue
                }
                GhostFocus.TextBox -> Unit
            }
            val box = GhostBox(
                text = focused.text?.toString(),
                hint = focused.hintText?.toString(),
                showingHint = focused.isShowingHintText,
                description = focused.contentDescription?.toString(),
                selectionStart = focused.textSelectionStart,
                selectionEnd = focused.textSelectionEnd,
                packageName = pkg,
                viewId = focused.viewIdResourceName,
            )
            val prefix = GhostText.prefix(box)
            val label = appLabel(service, pkg)
            // What the box reports, as flags and numbers only (never its text).
            Log.i(
                TAG,
                "target: focused text box in $pkg \"$label\" (text ${box.text?.length ?: -1}, " +
                    "${if (prefix.isEmpty() && !box.text.isNullOrEmpty()) "a placeholder, not kept" else "${prefix.length} kept"}; " +
                    "hint ${box.hint?.length ?: -1}, showingHint ${box.showingHint}, desc ${box.description?.length ?: -1}, " +
                    "selection ${box.selectionStart}-${box.selectionEnd}, id ${box.viewId})",
            )
            return Found(GhostTarget(focused, pkg, label, prefix), password = false)
        }
        Log.i(TAG, if (password) "target: a password box has focus (Ghost Keyboard is off for it)" else "target: no focused text box")
        return Found(null, password)
    }

    /** The app's name, or "" if it can't be seen (the laptop then says "your phone"). */
    private fun appLabel(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        ""
    }

    // ---- Session ----

    /**
     * Starts typing into the remembered text box for laptop session [id] (already opened on
     * the laptop). Call on the main thread. False (and the laptop window is closed again)
     * if there's no text box any more or Ghost is off.
     */
    fun begin(context: Context, laptop: GhostLaptop, id: Int): Boolean {
        val app = context.applicationContext
        val target = pendingTarget
        val service = OmniAccessibilityService.instance
        if (target == null || service == null || !GhostKeyboard.isEnabled(app)) {
            scope.launch { GhostClient.stop(app, laptop, id) }
            return false
        }
        // Only one session at a time.
        active?.let { end(it, message = null, stopLaptop = true, reason = "replaced") }
        val thread = HandlerThread(TAG).apply { start() }
        val session = Session(id, laptop, app, target, thread, Handler(thread.looper))
        active = session
        running = true
        session.pill = GhostPillWindow(service, onStop = ::stopFromPhone).also { it.show() }
        session.job = scope.launch { pollLoop(session) }
        Log.i(TAG, "session $id: started")
        return true
    }

    /** The bar's Stop chip / "ghost" command and the pill's Stop: end and close the laptop window. */
    fun stopFromPhone() {
        onMain { active?.let { end(it, message = null, stopLaptop = true, reason = "stopped on the phone") } }
    }

    /** Our accessibility service is going away: nothing of the session may outlive it (its pill window included). */
    fun onServiceDestroyed() {
        pendingTarget = null
        onMain { active?.let { end(it, message = null, stopLaptop = true, reason = "service destroyed") } }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private suspend fun pollLoop(session: Session) {
        var since = 0
        var lastText: String? = null
        var lastSend = 0
        var failures = 0
        while (currentCoroutineContext().isActive && active === session) {
            val reply = GhostClient.poll(session.context, session.laptop, session.id, since).getOrNull()
            if (!currentCoroutineContext().isActive) return
            if (reply == null) {
                failures++
                Log.i(TAG, "session ${session.id}: poll failed ($failures of ${MAX_RETRIES + 1})")
                if (failures > MAX_RETRIES) {
                    main.post { end(session, GhostKeyboard.LOST, stopLaptop = true, reason = "lost connection") }
                    return
                }
                delay(RETRY_DELAY_MS)
                continue
            }
            failures = 0
            if (reply.seq > since) {
                since = reply.seq
                if (reply.text != lastText) {
                    lastText = reply.text
                    Log.i(TAG, "session ${session.id}: seq ${reply.seq}, ${reply.text.length} chars")
                    if (session.mailbox.offer(GhostUpdate(reply.seq, reply.text))) session.writer.post { write(session) }
                }
            }
            // Enter in the laptop's window (script v3.1): after the writes queued so far.
            if (reply.send > lastSend) {
                lastSend = reply.send
                val sendId = reply.send
                val sendText = reply.sendText
                Log.i(TAG, "session ${session.id}: Enter $sendId (${sendText.length} chars)")
                session.writer.post { send(session, sendId, sendText) }
            }
            if (reply.done) {
                // After the last text is written (same thread, in order).
                session.writer.post {
                    main.post { end(session, GhostKeyboard.ENDED, stopLaptop = false, reason = "laptop window closed") }
                }
                return
            }
        }
    }

    /** On the writer thread: puts the latest text into the text box, cursor at the end. */
    private fun write(session: Session) {
        if (active !== session) return
        val update = session.mailbox.take() ?: return
        if (OmniAccessibilityService.instance?.isBarShowing() == true) {
            // The bar has focus: the app can't be written until it closes.
            session.mailbox.putBack(update)
            session.writer.postDelayed({ write(session) }, BAR_WAIT_MS)
            return
        }
        val node = liveTarget(session)
        if (node == null) {
            main.post { end(session, GhostKeyboard.BOX_CLOSED, stopLaptop = true, reason = "text box closed") }
            return
        }
        val full = GhostText.full(session.target.prefix, update.text)
        val written = setText(node, full)
        Log.i(TAG, "session ${session.id}: wrote seq ${update.seq} (${full.length} chars)${if (written) "" else ", the app refused it"}")
    }

    /** ACTION_SET_TEXT, then the cursor to the end. */
    private fun setText(node: AccessibilityNodeInfo, full: String): Boolean = try {
        node.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, full) },
        ).also { ok ->
            if (ok) {
                node.performAction(
                    AccessibilityNodeInfo.ACTION_SET_SELECTION,
                    Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, full.length)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, full.length)
                    },
                )
            }
        }
    } catch (_: Exception) {
        false
    }

    // ---- Send (Enter in the laptop's window) ----

    private class SendOutcome(val ok: Boolean, val cleared: Boolean, val message: String, val how: String)

    /**
     * On the writer thread: writes the text as it was at Enter, presses the app's Send button
     * (or the keyboard's Enter action when there's no Send button), and tells the laptop.
     * When the box is empty afterwards, the old text stops being the prefix and the laptop
     * takes the sent text out of its window.
     */
    private fun send(session: Session, sendId: Int, text: String) {
        if (active !== session) return
        if (OmniAccessibilityService.instance?.isBarShowing() == true) {
            session.writer.postDelayed({ send(session, sendId, text) }, BAR_WAIT_MS)
            return
        }
        val outcome = pressSend(session, text)
        if (outcome.cleared) session.target = session.target.withPrefix("")
        Log.i(TAG, "session ${session.id}: Enter $sendId: ${outcome.how}, ok ${outcome.ok}, box empty ${outcome.cleared}")
        scope.launch {
            GhostClient.reportSent(session.context, session.laptop, session.id, sendId, outcome.ok, outcome.cleared, outcome.message)
        }
    }

    private fun pressSend(session: Session, text: String): SendOutcome {
        if (!GhostSend.allowedIn(session.target.packageName)) {
            return SendOutcome(false, false, GhostSend.PAYMENT_APP, "payment app, not pressed")
        }
        val node = liveTarget(session) ?: return SendOutcome(false, false, GhostSend.BOX_GONE, "no text box")
        val full = GhostText.full(session.target.prefix, text)
        if (!setText(node, full)) return SendOutcome(false, false, GhostSend.NOT_WRITTEN, "text not written")
        // Apps often swap their mic for Send once the box has text: look a few times.
        repeat(SEND_LOOKS) { look ->
            val button = findSendButton(node)
            if (button != null) {
                val clicked = try {
                    button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } catch (_: Exception) {
                    false
                }
                if (clicked) {
                    val cleared = emptiedAfter(node, full)
                    return SendOutcome(true, cleared, if (cleared) GhostSend.SENT else GhostSend.PRESSED_SEND, "Send button")
                }
            }
            if (look < SEND_LOOKS - 1) Thread.sleep(SEND_LOOK_MS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeEnter = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            val pressed = try {
                node.actionList.any { it.id == imeEnter } && node.performAction(imeEnter)
            } catch (_: Exception) {
                false
            }
            if (pressed) {
                val cleared = emptiedAfter(node, full)
                return SendOutcome(true, cleared, if (cleared) GhostSend.SENT else GhostSend.PRESSED_ENTER, "keyboard Enter")
            }
        }
        return SendOutcome(false, false, GhostSend.NO_SEND, "no Send button")
    }

    /** The Send control nearest [box] in its window ([GhostSend.pick]), or null. */
    private fun findSendButton(box: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val root = try {
            box.window?.root
        } catch (_: Exception) {
            null
        } ?: return null
        val bounds = Rect()
        box.getBoundsInScreen(bounds)
        val boxX = bounds.centerX()
        val boxY = bounds.centerY()
        val nodes = ArrayList<AccessibilityNodeInfo>()
        val controls = ArrayList<GhostControl>()
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (queue.isNotEmpty() && seen < SEND_SEARCH_LIMIT) {
            val node = queue.removeFirst()
            seen++
            try {
                val clickable = node.isClickable || node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                if (clickable && node != box) {
                    node.getBoundsInScreen(bounds)
                    controls += GhostControl(
                        viewId = node.viewIdResourceName,
                        label = (node.contentDescription ?: node.text)?.toString(),
                        clickable = true,
                        enabled = node.isEnabled,
                        visible = node.isVisibleToUser,
                        centerX = bounds.centerX(),
                        centerY = bounds.centerY(),
                    )
                    nodes += node
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
            } catch (_: Exception) {
                // The window changed while reading it: use what was collected.
            }
        }
        val rowDistance = (OmniAccessibilityService.instance?.resources?.displayMetrics?.heightPixels ?: 0) * SEND_ROW_FRACTION
        return nodes.getOrNull(GhostSend.pick(controls, boxX, boxY, rowDistance.toInt()))
    }

    /** After pressing: is the box empty now (or showing its placeholder, or gone)? */
    private fun emptiedAfter(node: AccessibilityNodeInfo, written: String): Boolean {
        Thread.sleep(SEND_SETTLE_MS)
        val fresh = try {
            node.refresh()
        } catch (_: Exception) {
            false
        }
        if (!fresh) return true
        val text = node.text?.toString()
        if (text.isNullOrEmpty()) return true
        if (text == written) return false
        return GhostText.isPlaceholder(
            GhostBox(
                text = text,
                hint = node.hintText?.toString(),
                showingHint = node.isShowingHintText,
                description = node.contentDescription?.toString(),
                selectionStart = node.textSelectionStart,
                selectionEnd = node.textSelectionEnd,
                packageName = node.packageName?.toString().orEmpty(),
                viewId = node.viewIdResourceName,
            ),
        )
    }

    /**
     * The text box, refreshed; if it's gone, the focused editable in the same app (or null).
     * Never a password box.
     */
    private fun liveTarget(session: Session): AccessibilityNodeInfo? {
        val node = session.target.node
        val fresh = try {
            node.refresh()
        } catch (_: Exception) {
            false
        }
        if (fresh && !node.isPassword) return node
        val service = OmniAccessibilityService.instance ?: return null
        val refound = findInPackage(service, session.target.packageName) ?: return null
        session.target = session.target.withNode(refound)
        Log.i(TAG, "session ${session.id}: text box found again")
        return refound
    }

    private fun findInPackage(service: AccessibilityService, pkg: String): AccessibilityNodeInfo? = try {
        service.windows.orEmpty()
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .firstNotNullOfOrNull { window ->
                val root = window.root
                if (root?.packageName?.toString() != pkg) {
                    null
                } else {
                    root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                        ?.takeIf { GhostText.focusOf(it.isEditable, it.isPassword) == GhostFocus.TextBox }
                }
            }
    } catch (_: Exception) {
        null
    }

    /** On the main thread. [message]: a Toast (never while the bar is on screen). */
    private fun end(session: Session, message: String?, stopLaptop: Boolean, reason: String) {
        if (active !== session) return
        active = null
        running = false
        session.job?.cancel()
        session.pill?.hide()
        session.pill = null
        session.writer.removeCallbacksAndMessages(null)
        session.thread.quitSafely()
        if (stopLaptop) scope.launch { GhostClient.stop(session.context, session.laptop, session.id) }
        if (message != null && OmniAccessibilityService.instance?.isBarShowing() != true) {
            Toast.makeText(session.context, message, Toast.LENGTH_SHORT).show()
        }
        Log.i(TAG, "session ${session.id}: ended ($reason)")
    }
}
