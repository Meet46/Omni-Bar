package io.github.meet46.omnibar

/** What a chip represents. Order of declaration = display order. */
enum class ChipType { OTP, UPI, PHONE, URL, CODE, SYSTEM }

enum class ChipAction { COPY, WHATSAPP, BEAM_TO_PC, BEAM_CLIPBOARD, RESCAN, OPEN_WIFI, OPEN_ON_LAPTOP, GHOST_KEYBOARD }

data class ScrapedChip(
    val id: String,
    val label: String,
    val value: String,
    val type: ChipType,
    val action: ChipAction,
)

/**
 * Turns visible screen text into action chips. Pure Kotlin (no Android APIs) so it is
 * covered by plain JVM unit tests.
 */
object ChipParser {

    const val MAX_CHIPS = 12
    private const val PREVIEW_MAX = 22
    private const val OTP_KEYWORD_WINDOW = 40

    private val UPI_REGEX =
        Regex("""(?<![\w.\-@])([a-zA-Z0-9][a-zA-Z0-9.\-_]{1,255}@[a-zA-Z]{2,64})(?![\w.@\-])""")
    private val INDIAN_PHONE_REGEX =
        Regex("""(?<![\d+])(?:\+?91[\s-]?|0)?([6-9]\d{4}[\s-]?\d{5})(?!\d)""")
    private val INTL_PHONE_REGEX =
        Regex("""(?<![\w+])\+(?!91)\d{1,3}[\s-]?\d[\d\s-]{5,13}\d(?!\d)""")
    private val URL_REGEX =
        Regex("""https?://[^\s<>"'`]+""")
    private val OTP_REGEX =
        Regex("""(?<!\d)(?<!\d[.,:/\-])\d{4,8}(?!\d)(?![.,:/\-]\d)""")
    private val CODE_REGEX =
        Regex("""\b(?=[A-Z0-9]*\d)(?=[A-Z0-9]*[A-Z])[A-Z0-9]{8,20}\b""")

    private val EMAIL_DOMAINS = setOf("gmail", "yahoo", "outlook", "hotmail", "icloud", "proton")
    private val OTP_KEYWORDS = listOf(
        "otp", "code", "verification", "verify", "pin", "passcode", "one time", "one-time",
    )
    private const val URL_TRAILING = ".,;:!?)]}"

    /**
     * Chips shown when nothing useful is found (or the scraper is unavailable).
     * Re-scan lives in the toolbar, so it isn't repeated here.
     */
    fun fallbackChips(): List<ScrapedChip> = listOf(
        chip("Beam Clipboard to PC", "", ChipType.SYSTEM, ChipAction.BEAM_CLIPBOARD),
        chip("Open Wi-Fi Panel", "", ChipType.SYSTEM, ChipAction.OPEN_WIFI),
    )

    fun isFallback(chips: List<ScrapedChip>): Boolean =
        chips.isNotEmpty() && chips.all { it.type == ChipType.SYSTEM }

    /** Number of distinct things found (a phone's Copy + WhatsApp chips count once). */
    fun countItems(chips: List<ScrapedChip>): Int = chips
        .filter { it.type != ChipType.SYSTEM }
        .map { it.type to if (it.type == ChipType.PHONE) it.value.takeLast(10) else it.value }
        .distinct()
        .size

    fun parse(texts: List<String>): List<ScrapedChip> {
        val found = ArrayList<ScrapedChip>()
        for (text in texts) {
            if (text.isBlank()) continue
            parseText(text, found)
        }
        val ordered = found
            .distinctBy { Triple(it.type, it.value, it.action) }
            .sortedBy { it.type.ordinal } // stable: keeps each item's chips together
        return cap(ordered).ifEmpty { fallbackChips() }
    }

    /**
     * Keeps at most [MAX_CHIPS], dropping the lowest-priority chips first: later types
     * (CODE before URL before PHONE …), and within a type the extra "Open on Laptop" chips
     * before any item's Copy/Beam. Display order is unchanged.
     */
    private fun cap(ordered: List<ScrapedChip>): List<ScrapedChip> {
        if (ordered.size <= MAX_CHIPS) return ordered
        val kept = ordered.indices
            .sortedWith(compareBy({ ordered[it].type.ordinal }, { if (ordered[it].action == ChipAction.OPEN_ON_LAPTOP) 1 else 0 }))
            .take(MAX_CHIPS)
            .toSet()
        return ordered.filterIndexed { index, _ -> index in kept }
    }

    private fun parseText(text: String, out: MutableList<ScrapedChip>) {
        // URLs first so other patterns can ignore matches inside them.
        val urlRanges = ArrayList<IntRange>()
        for (match in URL_REGEX.findAll(text)) {
            val url = match.value.trimEnd { it in URL_TRAILING }
            if (url.length <= "https://".length) continue
            urlRanges += match.range.first until match.range.first + url.length
            val preview = ellipsize(url.removePrefix("https://").removePrefix("http://"))
            out += chip("Copy Link · $preview", url, ChipType.URL, ChipAction.COPY)
            out += chip("Beam Link · $preview", url, ChipType.URL, ChipAction.BEAM_TO_PC)
            out += chip("Open on Laptop · $preview", url, ChipType.URL, ChipAction.OPEN_ON_LAPTOP)
        }

        for (match in UPI_REGEX.findAll(text)) {
            val upi = match.groupValues[1]
            val handle = upi.substringAfter('@').lowercase()
            if (handle in EMAIL_DOMAINS) continue
            out += chip("Copy UPI · ${ellipsize(upi)}", upi, ChipType.UPI, ChipAction.COPY)
        }

        val phoneRanges = ArrayList<IntRange>()
        for (match in INDIAN_PHONE_REGEX.findAll(text)) {
            val digits = match.groupValues[1].filter { it.isDigit() }
            if (digits.length != 10) continue
            phoneRanges += match.range
            val pretty = "${digits.take(5)} ${digits.drop(5)}"
            out += chip("Copy Number · $pretty", digits, ChipType.PHONE, ChipAction.COPY)
            out += chip("WhatsApp · $pretty", "91$digits", ChipType.PHONE, ChipAction.WHATSAPP)
        }
        for (match in INTL_PHONE_REGEX.findAll(text)) {
            val digits = match.value.filter { it.isDigit() }
            if (digits.length !in 8..15) continue
            phoneRanges += match.range
            val pretty = ellipsize("+$digits")
            out += chip("Copy Number · $pretty", digits, ChipType.PHONE, ChipAction.COPY)
            out += chip("WhatsApp · $pretty", digits, ChipType.PHONE, ChipAction.WHATSAPP)
        }

        for (match in OTP_REGEX.findAll(text)) {
            val range = match.range
            if (phoneRanges.any { it.overlaps(range) } || urlRanges.any { it.overlaps(range) }) continue
            val before = text.substring((range.first - OTP_KEYWORD_WINDOW).coerceAtLeast(0), range.first).lowercase()
            if (OTP_KEYWORDS.none { before.contains(it) }) continue
            val otp = match.value
            out += chip("Copy OTP · $otp", otp, ChipType.OTP, ChipAction.COPY)
            out += chip("Beam OTP · $otp", otp, ChipType.OTP, ChipAction.BEAM_TO_PC)
        }

        for (match in CODE_REGEX.findAll(text)) {
            if (urlRanges.any { it.overlaps(match.range) }) continue
            val code = match.value
            out += chip("Copy Code · ${ellipsize(code)}", code, ChipType.CODE, ChipAction.COPY)
            out += chip("Beam Code · ${ellipsize(code)}", code, ChipType.CODE, ChipAction.BEAM_TO_PC)
        }
    }

    private fun IntRange.overlaps(other: IntRange): Boolean =
        first <= other.last && other.first <= last

    private fun ellipsize(value: String): String =
        if (value.length > PREVIEW_MAX) value.take(PREVIEW_MAX - 1) + "…" else value

    private fun chip(label: String, value: String, type: ChipType, action: ChipAction) =
        ScrapedChip(
            id = "${type.name}:${action.name}:$value",
            label = label,
            value = value,
            type = type,
            action = action,
        )
}
