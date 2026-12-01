package io.github.meet46.omnibar

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import io.github.meet46.omnibar.ui.theme.WallpaperScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The laptop as the Laptop widget shows it. */
enum class LaptopLock { LOCKED, UNLOCKED, ASLEEP, AWAY, NOT_SET_UP, UNKNOWN }

/** The widget's wording (pure, unit-tested). */
object LaptopSwitchRules {

    /** GET /lockstate's answer → what the widget shows. */
    fun fromAnswer(answer: Result<Boolean>): LaptopLock = answer.fold(
        onSuccess = { locked -> if (locked) LaptopLock.LOCKED else LaptopLock.UNLOCKED },
        onFailure = { fromFailure(it) },
    )

    fun fromFailure(e: Throwable): LaptopLock = when ((e as? BeamException)?.failure) {
        // On Wi-Fi but no answer: the lid is closed (or it's off).
        BeamFailure.Unreachable -> LaptopLock.ASLEEP
        BeamFailure.NoNetwork -> LaptopLock.AWAY
        BeamFailure.NotSetUp -> LaptopLock.NOT_SET_UP
        else -> LaptopLock.UNKNOWN
    }

    fun status(state: LaptopLock): String = when (state) {
        LaptopLock.LOCKED -> "Locked"
        LaptopLock.UNLOCKED -> "Unlocked"
        LaptopLock.ASLEEP -> "Asleep"
        LaptopLock.AWAY -> "Not on Wi-Fi"
        LaptopLock.NOT_SET_UP -> "Not set up"
        LaptopLock.UNKNOWN -> "Can't tell"
    }

    /** What a tap does. */
    fun action(state: LaptopLock): String = when (state) {
        LaptopLock.LOCKED -> "Tap to unlock"
        LaptopLock.UNLOCKED -> "Tap to lock"
        LaptopLock.ASLEEP -> "Open the lid, then tap"
        LaptopLock.AWAY -> "Join the laptop's Wi-Fi"
        LaptopLock.NOT_SET_UP -> "Tap to set up"
        LaptopLock.UNKNOWN -> "Tap to check"
    }

    /** One word for a button (the Mono widget's toggle). */
    fun verb(state: LaptopLock): String = when (state) {
        LaptopLock.LOCKED -> "UNLOCK"
        LaptopLock.UNLOCKED -> "LOCK"
        LaptopLock.ASLEEP -> "OPEN LID"
        LaptopLock.AWAY -> "NO WI-FI"
        LaptopLock.NOT_SET_UP -> "SET UP"
        LaptopLock.UNKNOWN -> "CHECK"
    }

    fun parse(saved: String?): LaptopLock = LaptopLock.entries.firstOrNull { it.name == saved } ?: LaptopLock.UNKNOWN

    const val CHECKING = "Checking…"
    const val WAKING = "Waiting for it to wake…"
    const val LOCKING = "Locking…"
    const val UNLOCKING = "Unlocking…"
    const val LOCKED = "Laptop locked"
}

/**
 * One tap to lock or unlock the laptop from the home-screen widget. Locking needs nothing; unlocking always goes through
 * the fingerprint prompt ([BiometricActivity], which can show over the lock screen). The last
 * known state is kept so both show it at once, and everything that learns the laptop's
 * state (the bar, the prompt, a lock) reports it here.
 */
object LaptopSwitch {

    private const val TAG = "OmniSwitch"
    private const val PREF_STATE = "laptop_switch_state"
    const val EXTRA_TOGGLE = "io.github.meet46.omnibar.TOGGLE"

    /** Refreshes close together ask the laptop once. */
    private const val FRESH_MS = 5_000L
    /** Phone unlocked: the widget refreshes at most this often. */
    const val ON_UNLOCK_MS = 60_000L

    private val mutex = Mutex()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var checkedAt = 0L

    /** "Locking…" etc. while something is under way; null otherwise. */
    @Volatile var busy: String? = null
        private set

    fun saved(context: Context): LaptopLock {
        val prefs = PreferencesManager(context)
        if (prefs.laptopIp.isBlank()) return LaptopLock.NOT_SET_UP
        return LaptopSwitchRules.parse(prefs.prefs.getString(PREF_STATE, null))
    }

    fun name(context: Context): String {
        val prefs = PreferencesManager(context)
        return prefs.laptopIp.takeIf { it.isNotBlank() }?.let { prefs.laptopName(it) } ?: "Laptop"
    }

    /** The laptop's state is now known to be [state] (ends any busy text). */
    fun remember(context: Context, state: LaptopLock) {
        val app = context.applicationContext
        PreferencesManager(app).prefs.edit().putString(PREF_STATE, state.name).apply()
        checkedAt = SystemClock.elapsedRealtime()
        busy = null
        changed(app)
    }

    fun setBusy(context: Context, text: String?) {
        busy = text
        changed(context.applicationContext)
    }

    private fun changed(app: Context) {
        try {
            LaptopWidget.updateAll(app)
        } catch (e: Exception) {
            Log.w(TAG, "widget update failed: ${e.javaClass.simpleName}")
        }
    }

    /** Asks the laptop (unless it was asked in the last [maxAgeMs]) and keeps the answer. */
    suspend fun refresh(context: Context, maxAgeMs: Long = FRESH_MS): LaptopLock = mutex.withLock {
        val app = context.applicationContext
        if (SystemClock.elapsedRealtime() - checkedAt < maxAgeMs) return saved(app)
        val prefs = PreferencesManager(app)
        if (prefs.laptopIp.isBlank()) return LaptopLock.NOT_SET_UP.also { remember(app, it) }
        val state = LaptopSwitchRules.fromAnswer(PcBridgeClient.isLocked(app, prefs.laptopIp.trim(), prefs.laptopPort, prefs.pin))
        // A tap meanwhile knows better.
        if (busy == null) remember(app, state)
        state
    }

    fun refreshSoon(context: Context, maxAgeMs: Long = FRESH_MS) {
        val app = context.applicationContext
        PcBridgeClient.appScope.launch { refresh(app, maxAgeMs) }
    }

    /** Locks the laptop (no fingerprint needed); the result shows on the widget. */
    fun lock(context: Context) {
        val app = context.applicationContext
        val prefs = PreferencesManager(app)
        setBusy(app, LaptopSwitchRules.LOCKING)
        PcBridgeClient.appScope.launch {
            val result = PcBridgeClient.command(app, prefs.laptopIp.trim(), prefs.laptopPort, prefs.pin, LaptopCommand.LOCK, "")
            result.fold(
                onSuccess = { remember(app, LaptopLock.LOCKED) },
                onFailure = { e ->
                    remember(app, LaptopSwitchRules.fromFailure(e))
                    withContext(Dispatchers.Main) { Toast.makeText(app, e.beamMessage, Toast.LENGTH_SHORT).show() }
                },
            )
        }
    }

    /** Lock or unlock, whichever the laptop needs: it's asked first (it may have changed). */
    fun toggleIntent(context: Context): Intent =
        Intent(context, BiometricActivity::class.java)
            .putExtra(EXTRA_TOGGLE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

    fun togglePendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 1, toggleIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Not set up: the dashboard. */
    fun setupPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/** The Laptop widget's look, chosen on the dashboard. */
enum class LaptopWidgetStyle(val label: String) {
    /** Tinted glass card with a two-part Locked | Unlocked bar. */
    GLASS("Glass"),
    /** Black and white, with an ON-style toggle. */
    MONO("Mono"),
    /** The wallpaper's own colours (Omni Expressive). */
    FLEX("Flex"),
}

/** Home-screen "Laptop" widget: the laptop's state; tap to lock or unlock. Three looks. */
class LaptopWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
        // A new widget (or the app updated): ask the laptop, but only while Omni-Bar is on.
        // No periodic updates (updatePeriodMillis = 0): Android waking Omni-Bar every 30 min
        // kept its process alive while it was off, and Google Pay refused payments.
        if (OmniAccessibilityService.instance != null) LaptopSwitch.refreshSoon(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        update(context, manager, intArrayOf(id))
    }

    override fun onReceive(context: Context, intent: android.content.Intent) {
        super.onReceive(context, intent)
        // Woken just for the widget while Omni-Bar is off: don't stay around.
        OffGuard.whenIdle()
    }

    companion object {
        private const val PREF_STYLE = "laptop_widget_style"

        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val BLACK = 0xFF000000.toInt()
        private const val MONO_CARD = 0xFF0F0F10.toInt()
        private const val MONO_TRACK = 0xFF262628.toInt()
        private const val MONO_KNOB_OFF = 0xFF3A3A3C.toInt()
        private const val MONO_GREY = 0xFF8E8E93.toInt()
        private const val MONO_GREY_ON_WHITE = 0xFF6E6E73.toInt()
        private const val GLASS_ALPHA = 0xA8
        private const val GLASS_SOFT = 0xA6FFFFFF.toInt()
        private const val GLASS_LINE = 0x40FFFFFF
        private const val GLASS_CHIP = 0x33FFFFFF
        private const val GLASS_SEGMENT_OFF = 0x24FFFFFF
        private const val GLASS_ICON_OFF = 0x8CFFFFFF.toInt()
        private const val FLEX_SOFT_ON = 0xCCFFFFFF.toInt()

        fun style(context: Context): LaptopWidgetStyle =
            LaptopWidgetStyle.entries.firstOrNull { it.name == PreferencesManager(context).prefs.getString(PREF_STYLE, null) }
                ?: LaptopWidgetStyle.GLASS

        fun setStyle(context: Context, style: LaptopWidgetStyle) {
            PreferencesManager(context).prefs.edit().putString(PREF_STYLE, style.name).apply()
            updateAll(context)
        }

        fun ids(context: Context): IntArray {
            val manager = AppWidgetManager.getInstance(context) ?: return IntArray(0)
            return manager.getAppWidgetIds(ComponentName(context, LaptopWidget::class.java))
        }

        fun hasAny(context: Context): Boolean = ids(context).isNotEmpty()

        fun updateAll(context: Context) {
            val ids = ids(context)
            if (ids.isNotEmpty()) update(context, AppWidgetManager.getInstance(context), ids)
        }

        /**
         * Asks the home screen to place the widget (the launcher shows its own "Add" dialog).
         * False when the launcher can't.
         */
        fun requestPin(context: Context): Boolean = try {
            val manager = AppWidgetManager.getInstance(context)
            manager != null && manager.isRequestPinAppWidgetSupported &&
                manager.requestPinAppWidget(ComponentName(context, LaptopWidget::class.java), null, null)
        } catch (e: Exception) {
            Log.w("OmniSwitch", "couldn't ask to pin the widget: ${e.javaClass.simpleName}")
            false
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val style = style(context)
            val square = when (style) {
                LaptopWidgetStyle.GLASS -> R.layout.laptop_widget_glass
                LaptopWidgetStyle.MONO -> R.layout.laptop_widget_mono
                LaptopWidgetStyle.FLEX -> R.layout.laptop_widget_flex
            }
            val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Short and wide: the pill; taller: the card.
                RemoteViews(
                    mapOf(
                        SizeF(100f, 40f) to build(context, style, R.layout.laptop_widget_pill),
                        SizeF(100f, 110f) to build(context, style, square),
                    )
                )
            } else {
                build(context, style, square)
            }
            manager.updateAppWidget(ids, views)
        }

        /** The widget's colours, from the wallpaper (the system palette can be monochrome on Nothing). */
        private class Palette(context: Context) {
            private val seed = WallpaperScheme.seed(context) ?: WallpaperScheme.DEFAULT_SEED
            fun primary(tone: Float, chroma: Float) = WallpaperScheme.tone(tone, minOf(seed.chroma, chroma), seed.hue).toArgb()
            fun tertiary(tone: Float, chroma: Float) = WallpaperScheme.tone(tone, chroma, seed.accentHue).toArgb()
        }

        /** Tints a white shape or icon: colour from [argb]'s RGB, opacity from its alpha. */
        private fun RemoteViews.paint(id: Int, argb: Int) {
            setInt(id, "setColorFilter", argb or BLACK)
            setInt(id, "setImageAlpha", argb ushr 24)
        }

        private fun build(context: Context, style: LaptopWidgetStyle, layout: Int): RemoteViews {
            val state = LaptopSwitch.saved(context)
            val busy = LaptopSwitch.busy
            val name = LaptopSwitch.name(context)
            val status = busy ?: LaptopSwitchRules.status(state)
            val on = state == LaptopLock.UNLOCKED && busy == null
            val known = (state == LaptopLock.LOCKED || state == LaptopLock.UNLOCKED) && busy == null
            val icon = when {
                !known -> R.drawable.ic_laptop
                on -> R.drawable.ic_laptop_unlocked
                else -> R.drawable.ic_lock_outline
            }
            val colors = Palette(context)
            val pill = layout == R.layout.laptop_widget_pill
            return RemoteViews(context.packageName, layout).apply {
                setTextViewText(R.id.widget_name, name)
                setTextViewText(R.id.widget_status, status)
                when (style) {
                    LaptopWidgetStyle.GLASS -> glass(colors, state, on, known, icon, status, busy, pill)
                    LaptopWidgetStyle.MONO -> mono(state, on, known, icon, busy, pill)
                    LaptopWidgetStyle.FLEX -> flex(colors, on, icon, pill)
                }
                setContentDescription(R.id.widget_root, "$name: $status. ${LaptopSwitchRules.action(state)}")
                val tap = if (state == LaptopLock.NOT_SET_UP) LaptopSwitch.setupPendingIntent(context) else LaptopSwitch.togglePendingIntent(context)
                setOnClickPendingIntent(R.id.widget_root, tap)
            }
        }

        private fun RemoteViews.glass(
            colors: Palette,
            state: LaptopLock,
            on: Boolean,
            known: Boolean,
            icon: Int,
            status: String,
            busy: String?,
            pill: Boolean,
        ) {
            val accent = colors.primary(62f, 52f)
            paint(R.id.widget_bg, (colors.primary(26f, 36f) and 0x00FFFFFF) or (GLASS_ALPHA shl 24))
            paint(R.id.widget_stroke, GLASS_LINE)
            setTextColor(R.id.widget_name, if (pill) GLASS_SOFT else WHITE)
            setTextColor(R.id.widget_status, if (pill) WHITE else GLASS_SOFT)
            paint(R.id.widget_icon_bg, if (on) accent else GLASS_CHIP)
            setImageViewResource(R.id.widget_icon, icon)
            paint(R.id.widget_icon, if (known) WHITE else GLASS_ICON_OFF)
            if (pill) return
            val left = known && !on
            paint(R.id.seg_left_bg, if (left) accent else GLASS_SEGMENT_OFF)
            paint(R.id.seg_right_bg, if (on) accent else GLASS_SEGMENT_OFF)
            paint(R.id.seg_left_icon, if (left) WHITE else GLASS_ICON_OFF)
            paint(R.id.seg_right_icon, if (on) WHITE else GLASS_ICON_OFF)
            paint(R.id.seg_handle, if (known) WHITE else GLASS_ICON_OFF)
        }

        private fun RemoteViews.mono(state: LaptopLock, on: Boolean, known: Boolean, icon: Int, busy: String?, pill: Boolean) {
            if (pill) {
                // Like the ON toggle: white knob on black; inverted when unlocked.
                paint(R.id.widget_bg, if (on) WHITE else MONO_CARD)
                setViewVisibility(R.id.widget_stroke, View.GONE)
                paint(
                    R.id.widget_icon_bg,
                    when {
                        on -> BLACK
                        known -> WHITE
                        else -> MONO_KNOB_OFF
                    },
                )
                setImageViewResource(R.id.widget_icon, icon)
                paint(
                    R.id.widget_icon,
                    when {
                        on -> WHITE
                        known -> BLACK
                        else -> MONO_GREY
                    },
                )
                setTextColor(R.id.widget_status, if (on) BLACK else WHITE)
                setTextColor(R.id.widget_name, if (on) MONO_GREY_ON_WHITE else MONO_GREY)
                return
            }
            paint(R.id.widget_bg, MONO_CARD)
            setTextColor(R.id.widget_name, MONO_GREY)
            setTextColor(R.id.widget_status, WHITE)
            paint(R.id.widget_track, if (on) WHITE else MONO_TRACK)
            val label = if (busy != null) "…" else LaptopSwitchRules.verb(state)
            if (on) {
                setViewVisibility(R.id.knob_left, View.GONE)
                setViewVisibility(R.id.knob_right, View.VISIBLE)
                paint(R.id.knob_right_bg, BLACK)
                setImageViewResource(R.id.knob_right_icon, icon)
                paint(R.id.knob_right_icon, WHITE)
                setViewVisibility(R.id.track_label_right, View.GONE)
                setViewVisibility(R.id.track_label_left, View.VISIBLE)
                setTextViewText(R.id.track_label_left, label)
                setTextColor(R.id.track_label_left, BLACK)
            } else {
                setViewVisibility(R.id.knob_right, View.GONE)
                setViewVisibility(R.id.knob_left, View.VISIBLE)
                paint(R.id.knob_left_bg, if (known) WHITE else MONO_KNOB_OFF)
                setImageViewResource(R.id.knob_left_icon, icon)
                paint(R.id.knob_left_icon, if (known) BLACK else MONO_GREY)
                setViewVisibility(R.id.track_label_left, View.GONE)
                setViewVisibility(R.id.track_label_right, View.VISIBLE)
                setTextViewText(R.id.track_label_right, label)
                setTextColor(R.id.track_label_right, MONO_GREY)
            }
        }

        private fun RemoteViews.flex(colors: Palette, on: Boolean, icon: Int, pill: Boolean) {
            // Locked: a soft wallpaper container; unlocked: the strong primary.
            paint(R.id.widget_bg, if (on) colors.primary(45f, 56f) else colors.primary(90f, 26f))
            if (pill) setViewVisibility(R.id.widget_stroke, View.GONE)
            setTextColor(R.id.widget_status, if (on) WHITE else colors.primary(12f, 24f))
            setTextColor(R.id.widget_name, if (on) FLEX_SOFT_ON else colors.primary(35f, 18f))
            paint(R.id.widget_icon_bg, if (on) colors.primary(92f, 26f) else colors.tertiary(82f, 40f))
            setImageViewResource(R.id.widget_icon, icon)
            paint(R.id.widget_icon, if (on) colors.primary(30f, 52f) else colors.tertiary(18f, 36f))
        }
    }
}
