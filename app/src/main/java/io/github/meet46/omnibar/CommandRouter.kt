package io.github.meet46.omnibar

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

/** What the input means right now. [preview] is the text for the preview pill. */
sealed interface Command {
    val preview: String

    data object Empty : Command {
        override val preview = ""
    }

    /** A command with bad arguments ("wa 123", "timer abc"). Enter shakes. */
    data class Invalid(override val preview: String) : Command

    data class WhatsApp(val digits: String) : Command {
        override val preview = "WhatsApp → ${CommandRouter.formatPhone(digits)}"
    }

    data class Beam(val text: String) : Command {
        override val preview = "Beam to PC → ${CommandRouter.ellipsize(text, CommandRouter.BEAM_PREVIEW_CHARS)}"
    }

    data object BeamClipboard : Command {
        override val preview = "Beam clipboard to PC"
    }

    /** "pull" / "from pc": laptop clipboard → phone (GET /pull). */
    data object PullFromPc : Command {
        override val preview = "Get laptop clipboard"
    }

    /** "pc lock" / "pc open …" / "pc search …": a laptop command (POST /cmd). */
    data class Laptop(val command: LaptopCommand) : Command {
        override val preview = command.preview
    }

    /** "pc unlock": unlock the locked laptop after a fingerprint (PcUnlock.kt). */
    data object PcUnlock : Command {
        override val preview = "Unlock laptop"
    }

    /** "snap" / "pc snap": Snap to Laptop. Enter opens the camera; the chips pick camera or photos. */
    data object Snap : Command {
        override val preview = "Snap a photo to laptop"
    }

    /** "ghost": Ghost Keyboard (start, or stop while it runs). */
    data object Ghost : Command {
        override val preview = "Ghost Keyboard · type from laptop"
    }

    data class OpenSettings(val panel: SettingsPanel) : Command {
        override val preview = panel.preview
    }

    data class Timer(val minutes: Int) : Command {
        override val preview = "Timer · $minutes min"
    }

    data class Search(val query: String) : Command {
        override val preview = "Search Google · $query"
    }

    data class Math(val result: MathResult.Success) : Command {
        override val preview = MathEvaluator.preview(result)
        /** What Enter copies: "2183", "847.46". */
        val clipboardValue: String get() = MathEvaluator.clipboardValue(result.value)
    }

    data class MathError(override val preview: String) : Command

    /** A typed or pasted link ([TypedLinkDetector]); [url] always has its scheme. */
    data class OpenLink(val url: String) : Command {
        override val preview = OPEN_LINK_PREVIEW
    }

    data class Text(val value: String) : Command {
        override val preview = "Enter to copy text"
    }

    companion object {
        const val OPEN_LINK_PREVIEW = "Open link · Enter"
    }
}

/**
 * An allow-listed laptop action for the receiver's POST /cmd {"cmd", "arg"} (script v2).
 * Pure data; the request is made by [PcBridgeClient.command].
 */
data class LaptopCommand(val cmd: String, val arg: String) {
    /** Preview-pill text (and the label while the request is in flight). */
    val preview: String
        get() = when (cmd) {
            LOCK -> "Lock laptop"
            OPEN -> "Open on laptop · ${CommandRouter.ellipsize(arg, CommandRouter.LAPTOP_ARG_PREVIEW_CHARS)}"
            else -> "Search on laptop · ${CommandRouter.ellipsize(arg, CommandRouter.LAPTOP_ARG_PREVIEW_CHARS)}"
        }

    companion object {
        const val LOCK = "lock"
        const val OPEN = "open"
        const val SEARCH = "search"

        val lock = LaptopCommand(LOCK, "")
        fun open(target: String) = LaptopCommand(OPEN, target)
        fun search(query: String) = LaptopCommand(SEARCH, query)
    }
}

enum class SettingsPanel(val preview: String, val successLabel: String) {
    Internet("Open Internet panel", "Opening Internet panel"),
    Bluetooth("Open Bluetooth settings", "Opening Bluetooth"),
    Hotspot("Open Hotspot settings", "Opening Hotspot"),
    Battery("Open Battery Saver", "Opening Battery Saver"),
}

/** Outcome of running an intent command. */
sealed interface CommandOutcome {
    /** Ran; the preview pill morphs to [label] and the bar closes. */
    data class Done(val label: String) : CommandOutcome
    /** Couldn't run; shown inline (warning pill + shake), the bar stays open. */
    data class SoftError(val message: String) : CommandOutcome
}

/** Parses the input (pure Kotlin, unit-tested) and runs the resulting command. */
object CommandRouter {

    const val BEAM_PREVIEW_CHARS = 30
    const val TIMER_MAX_MINUTES = 1440
    const val NEED_NUMBER = "Need a 10-digit number"
    const val TIMER_HELP = "Timer needs minutes, e.g. timer 5"
    const val BEAM_HELP = "Type the text to beam, e.g. beam hello"
    const val OPEN_HELP = "Open what? e.g. youtube"
    const val SEARCH_HELP = "Search what? e.g. pc search paneer recipe"
    const val LAPTOP_ARG_PREVIEW_CHARS = 30
    const val OPENING_LINK = "Opening link"
    const val NO_APP_FOR_LINK = "No app can open this link"

    private val WA = Regex("""^wa(?:\s+(.*))?$""")
    /** "pc lock", "pc open <target>", "pc search <query>", "pc ? <query>" (any case). */
    private val PC_COMMAND = Regex(
        """^pc\s+(lock|open|search|\?)(?:\s+(.*))?$""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val BEAM = Regex("""^beam(?:\s+(.*))?$""", RegexOption.DOT_MATCHES_ALL)
    private val TIMER = Regex("""^timer(?:\s+(.*))?$""")
    private val SEARCH = Regex("""^(?:\?|g)\s+(.+)$""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val NON_DIGIT = Regex("""\D""")
    private val WHITESPACE = Regex("""\s+""")
    private val WHOLE_NUMBER = Regex("""^\d+$""")

    /**
     * Checked in order: wa, beam, pull / from pc, pc unlock, snap, pc lock|open|search|?, pc, wifi/net, bt,
     * hotspot, battery, ghost, timer, ?/g, math, link, text.
     */
    fun parse(input: String): Command {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Command.Empty
        val lower = trimmed.lowercase()

        WA.matchEntire(lower)?.let { match ->
            var digits = NON_DIGIT.replace(match.groupValues[1], "")
            // Trunk prefix: "09876543210" is the same 10-digit number.
            if (digits.length == PHONE_DIGITS + 1 && digits.startsWith("0")) digits = digits.substring(1)
            return when {
                digits.length < PHONE_DIGITS -> Command.Invalid(NEED_NUMBER)
                digits.length == PHONE_DIGITS -> Command.WhatsApp(INDIA_CODE + digits)
                else -> Command.WhatsApp(digits)
            }
        }
        BEAM.matchEntire(lower)?.let {
            // Keep the original casing of the beamed text.
            val text = trimmed.substring(BEAM_KEYWORD.length).trim()
            return if (text.isEmpty()) Command.Invalid(BEAM_HELP) else Command.Beam(text)
        }
        // Laptop commands come before plain "pc" (beam clipboard).
        if (lower == "pull" || WHITESPACE.replace(lower, " ") == "from pc") return Command.PullFromPc
        if (WHITESPACE.replace(lower, " ") == "pc unlock") return Command.PcUnlock
        if (lower == "snap" || WHITESPACE.replace(lower, " ") == "pc snap") return Command.Snap
        PC_COMMAND.matchEntire(trimmed)?.let { match ->
            // Keep the original casing of the argument (search queries, links).
            val arg = match.groupValues[2].trim()
            when (match.groupValues[1].lowercase()) {
                LaptopCommand.LOCK -> if (arg.isEmpty()) return Command.Laptop(LaptopCommand.lock)
                LaptopCommand.OPEN ->
                    return if (arg.isEmpty()) Command.Invalid(OPEN_HELP) else Command.Laptop(LaptopCommand.open(arg))
                else ->
                    return if (arg.isEmpty()) Command.Invalid(SEARCH_HELP) else Command.Laptop(LaptopCommand.search(arg))
            }
        }
        when (lower) {
            "pc" -> return Command.BeamClipboard
            "wifi", "net" -> return Command.OpenSettings(SettingsPanel.Internet)
            "bt" -> return Command.OpenSettings(SettingsPanel.Bluetooth)
            "hotspot" -> return Command.OpenSettings(SettingsPanel.Hotspot)
            "battery" -> return Command.OpenSettings(SettingsPanel.Battery)
            "ghost" -> return Command.Ghost
        }
        TIMER.matchEntire(lower)?.let { match ->
            val arg = match.groupValues[1].trim()
            val minutes = if (WHOLE_NUMBER.matches(arg)) arg.toIntOrNull() else null
            return if (minutes != null && minutes in 1..TIMER_MAX_MINUTES) Command.Timer(minutes) else Command.Invalid(TIMER_HELP)
        }
        SEARCH.matchEntire(trimmed)?.let { match ->
            val query = match.groupValues[1].trim()
            if (query.isNotEmpty()) return Command.Search(query)
        }
        return when (val math = MathEvaluator.evaluate(trimmed)) {
            is MathResult.Success -> Command.Math(math)
            is MathResult.Error -> Command.MathError(math.message)
            // Only once nothing else claimed the input: every command and math keep working.
            MathResult.NotMath -> TypedLinkDetector.detect(trimmed)?.let { Command.OpenLink(it) } ?: Command.Text(trimmed)
        }
    }

    /** "919876543210" → "+91 98765 43210"; other numbers → "+<digits>". */
    fun formatPhone(digits: String): String =
        if (digits.length == INDIA_CODE.length + PHONE_DIGITS && digits.startsWith(INDIA_CODE)) {
            val local = digits.substring(INDIA_CODE.length)
            "+$INDIA_CODE ${local.substring(0, 5)} ${local.substring(5)}"
        } else {
            "+$digits"
        }

    fun ellipsize(text: String, max: Int): String {
        val oneLine = text.replace('\n', ' ')
        return if (oneLine.length <= max) oneLine else oneLine.take(max).trimEnd() + "…"
    }

    /**
     * Runs an intent command (WhatsApp, settings, timer, search, link). Every intent uses
     * FLAG_ACTIVITY_NEW_TASK and failures come back as [CommandOutcome.SoftError]
     * (shown inline in the bar, never as a Toast).
     */
    fun execute(context: Context, command: Command): CommandOutcome = when (command) {
        is Command.WhatsApp ->
            if (SystemActions.openWhatsApp(context, command.digits)) {
                CommandOutcome.Done("Opening WhatsApp")
            } else {
                CommandOutcome.SoftError("WhatsApp not found")
            }
        is Command.OpenSettings -> openSettings(context, command.panel)
        is Command.Timer -> {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, command.minutes * SECONDS_PER_MINUTE)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Omni-Bar")
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                CommandOutcome.Done("Timer set · ${command.minutes} min")
            } catch (_: ActivityNotFoundException) {
                CommandOutcome.SoftError("No timer app found")
            } catch (_: SecurityException) {
                // The Clock app is there but refused (a missing permission): say so, not "no app".
                CommandOutcome.SoftError("The Clock app didn't allow the timer")
            }
        }
        is Command.Search -> {
            val uri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(command.query))
            if (start(context, Intent(Intent.ACTION_VIEW, uri))) {
                CommandOutcome.Done("Opening Google")
            } else {
                CommandOutcome.SoftError("No browser found")
            }
        }
        is Command.OpenLink ->
            if (SystemActions.openLink(context, command.url)) {
                CommandOutcome.Done(OPENING_LINK)
            } else {
                CommandOutcome.SoftError(NO_APP_FOR_LINK)
            }
        else -> CommandOutcome.SoftError("Nothing to run")
    }

    private fun openSettings(context: Context, panel: SettingsPanel): CommandOutcome {
        val opened = when (panel) {
            SettingsPanel.Internet -> SystemActions.openInternetPanel(context)
            SettingsPanel.Bluetooth -> start(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            SettingsPanel.Hotspot ->
                start(context, Intent(ACTION_TETHER_SETTINGS)) ||
                    start(context, Intent(Settings.ACTION_WIRELESS_SETTINGS))
            SettingsPanel.Battery -> start(context, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        }
        return if (opened) CommandOutcome.Done(panel.successLabel) else CommandOutcome.SoftError("Couldn't open settings")
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private const val BEAM_KEYWORD = "beam"
    private const val INDIA_CODE = "91"
    private const val PHONE_DIGITS = 10
    private const val SECONDS_PER_MINUTE = 60

    /** Settings.ACTION_TETHER_SETTINGS is hidden from the public SDK; this is its value. */
    private const val ACTION_TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"
}
