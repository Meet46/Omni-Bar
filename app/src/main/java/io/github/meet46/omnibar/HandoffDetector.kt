package io.github.meet46.omnibar

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** What a share to "Open on laptop" does. */
sealed interface HandoffShare {
    /** A link: open it in the laptop's browser. */
    data class Open(val url: String) : HandoffShare
    /** Text without a link: put it on the laptop's clipboard. */
    data class Send(val text: String) : HandoffShare
    /** Nothing usable was shared. */
    data object Empty : HandoffShare
}

/**
 * Handoff's link rules. Pure Kotlin (no Android calls), so they're covered by JVM tests.
 */
object HandoffLinks {

    private val URL = Regex("""(?i)\bhttps?://[^\s<>"'`]+""")

    /** Punctuation that ends a sentence, not a link ("…see https://x.com/a."). */
    private const val TRAILING = ".,;:!?'\"…”’"

    /**
     * A browser's address bar text that is certainly a page address: a full URL (with its
     * scheme), or a domain plus a path. Just a domain (Chrome's shortened form), a search
     * query or the hint are not certain enough.
     */
    private val DOMAIN_AND_PATH = Regex("""(?i)^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}(?::\d{1,5})?/\S+$""")

    /** A site's name alone, as a browser shows its home page ("example-shop.com", "example.co.in/"). */
    private val DOMAIN_ONLY = Regex("""(?i)^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}(?::\d{1,5})?/?$""")

    /** The first http(s) link in [text], without the punctuation around it; null if none. */
    fun firstUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        for (match in URL.findAll(text)) {
            val url = trimUrl(match.value)
            if (hasHost(url)) return url
        }
        return null
    }

    /**
     * Shared text → what to do: the first link in the text (the subject as a fallback,
     * where apps like YouTube put a title or link) opens on the laptop; otherwise the
     * text itself goes to the laptop's clipboard.
     */
    fun parseShare(text: String?, subject: String?): HandoffShare {
        firstUrl(text)?.let { return HandoffShare.Open(it) }
        firstUrl(subject)?.let { return HandoffShare.Open(it) }
        val body = text?.trim().orEmpty().ifEmpty { subject?.trim().orEmpty() }
        return if (body.isEmpty()) HandoffShare.Empty else HandoffShare.Send(body)
    }

    /**
     * The page address in a browser's address bar [text], as a full URL; null unless it's
     * certain (see [DOMAIN_AND_PATH]). A domain plus a path without a scheme gets https://,
     * which is what browsers hide.
     */
    fun addressBarUrl(text: String?): String? {
        val trimmed = text?.trim() ?: return null
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed.takeIf { hasHost(it) && firstUrl(it) == it }
        }
        if (DOMAIN_AND_PATH.matches(trimmed)) return "https://$trimmed"
        // Just a site's name ("example-shop.com"): Chrome shows the path on deeper pages, so this
        // is the site's home page (it was refused before, and such sites were sent as screenshots).
        return if (DOMAIN_ONLY.matches(trimmed)) "https://${trimmed.trimEnd('/')}/" else null
    }

    /** Drops trailing punctuation and closing brackets that aren't part of the link. */
    private fun trimUrl(raw: String): String {
        var url = raw
        while (url.isNotEmpty()) {
            val last = url.last()
            val drop = when (last) {
                in TRAILING -> true
                ')' -> url.count { it == '(' } < url.count { it == ')' }
                ']' -> url.count { it == '[' } < url.count { it == ']' }
                '}' -> url.count { it == '{' } < url.count { it == '}' }
                else -> false
            }
            if (!drop) break
            url = url.dropLast(1)
        }
        return url
    }

    /** "https://" followed by a real host (letters or digits, not just punctuation). */
    private fun hasHost(url: String): Boolean {
        val host = url.substringAfter("://", "").takeWhile { it != '/' && it != '?' && it != '#' }
        return host.any { it.isLetterOrDigit() }
    }
}

/**
 * "Continue on laptop": the page open in a known browser, read from its address bar. Only
 * Chrome, Brave, Edge and Samsung Internet, and only when the address bar holds a certain
 * page address ([HandoffLinks.addressBarUrl]); otherwise there's no chip.
 */
object HandoffDetector {

    /** The chip's id (also how the bar knows to show the Laptop icon). */
    const val CHIP_ID = "handoff:continue"
    const val CHIP_LABEL = "Continue on laptop"

    /** A known browser (its address bar can be read). */
    fun isBrowser(pkg: String?): Boolean = pkg != null && pkg in ADDRESS_BARS

    /** Known browsers → their address bar's view id. */
    private val ADDRESS_BARS = mapOf(
        "com.android.chrome" to "com.android.chrome:id/url_bar",
        "com.brave.browser" to "com.brave.browser:id/url_bar",
        "com.microsoft.emmx" to "com.microsoft.emmx:id/url_bar",
        "com.sec.android.app.sbrowser" to "com.sec.android.app.sbrowser:id/location_bar_edit_text",
    )

    /**
     * The page address shown in a known browser among [windows], or null (Handoff off, no
     * browser, the address bar being edited or not certain). Call off the main thread.
     */
    fun detect(service: AccessibilityService, windows: List<AccessibilityWindowInfo>): String? {
        if (!Handoff.isEnabled(service)) return null
        return pageAddress(windows)
    }

    /** The page address shown in a known browser among [windows] (Fling uses it too); null if none. */
    fun pageAddress(windows: List<AccessibilityWindowInfo>): String? {
        val started = SystemClock.uptimeMillis()
        var outcome = "no known browser in front"
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = try {
                rootOf(window)
            } catch (_: Exception) {
                null
            } ?: continue
            try {
                val barId = root.packageName?.toString()?.let { ADDRESS_BARS[it] } ?: continue
                val bars = root.findAccessibilityNodeInfosByViewId(barId)
                outcome = if (bars.isEmpty()) "address bar not readable" else "address bar not a certain page address"
                try {
                    for (bar in bars) {
                        // Being edited (the user typing a search) or showing its hint: no page address.
                        if (bar.isFocused || bar.isShowingHintText) continue
                        val url = HandoffLinks.addressBarUrl(bar.text?.toString()) ?: continue
                        Log.i(TAG, "handoff: page address found in ${SystemClock.uptimeMillis() - started} ms")
                        return url
                    }
                } finally {
                    bars.forEach { release(it) }
                }
            } catch (_: Exception) {
                outcome = "window went away while reading it"
            } finally {
                release(root)
            }
        }
        Log.i(TAG, "handoff: no chip ($outcome) in ${SystemClock.uptimeMillis() - started} ms")
        return null
    }

    /** The window's root without pre-fetching its whole tree (one small read). */
    private fun rootOf(window: AccessibilityWindowInfo): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            window.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_ANCESTORS)
        } else {
            window.root
        }

    private const val TAG = "OmniScan"

    /**
     * [chips] with "Continue on laptop" first when [url] is known: exactly one such chip,
     * and the list stays within [ChipParser.MAX_CHIPS] (the lowest-priority chip gives way).
     */
    fun withChip(chips: List<ScrapedChip>, url: String?): List<ScrapedChip> {
        if (url == null) return chips
        val chip = ScrapedChip(
            id = CHIP_ID,
            label = CHIP_LABEL,
            value = url,
            type = ChipType.URL,
            action = ChipAction.OPEN_ON_LAPTOP,
        )
        return (listOf(chip) + chips.filter { it.id != CHIP_ID }).take(ChipParser.MAX_CHIPS)
    }

    private fun release(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            node.recycle()
        }
    }
}
