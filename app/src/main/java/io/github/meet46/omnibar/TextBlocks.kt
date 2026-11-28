package io.github.meet46.omnibar

/**
 * A piece of visible on-screen text, positioned by its top-left corner in screen pixels.
 * The text is unique within one scan, so it doubles as the Grab list key.
 */
data class TextBlock(val text: String, val top: Int, val left: Int)

/**
 * Everything one scrape produces: chips for the chip row, blocks for "Grab text", and the
 * demoted blocks (timestamps, 1–2 character words) for its collapsed "Show N more" group.
 */
data class BarContent(
    val chips: List<ScrapedChip>,
    val blocks: List<TextBlock>,
    val demoted: List<TextBlock> = emptyList(),
    /** On-screen text pieces for "Pick text". */
    val pickItems: List<PickItem> = emptyList(),
    /** A web page was still building its tree: Pick text reads it again, unobstructed. */
    val webSparse: Boolean = false,
) {
    /** Every grabbable block: shown ones first, then the demoted ones. */
    val blockCount: Int get() = blocks.size + demoted.size

    companion object {
        fun fallback() = BarContent(ChipParser.fallbackChips(), emptyList())
    }
}

/**
 * Grab list helpers (filter, highlight ranges, Copy all). Extraction lives in [GrabExtractor].
 * Pure Kotlin so it's covered by JVM unit tests.
 */
object TextBlocks {

    private val WHITESPACE = Regex("""\s+""")

    /** Whitespace-separated, non-empty search terms. */
    fun terms(query: String): List<String> =
        query.trim().split(WHITESPACE).filter { it.isNotEmpty() }

    /** Blocks containing every term of [query], case-insensitively. A blank query keeps all. */
    fun filter(blocks: List<TextBlock>, query: String): List<TextBlock> {
        val terms = terms(query)
        if (terms.isEmpty()) return blocks
        return blocks.filter { block -> terms.all { block.text.contains(it, ignoreCase = true) } }
    }

    /** Sorted, merged character ranges in [text] that match any term of [query]. */
    fun matchRanges(text: String, query: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        for (term in terms(query)) {
            var from = 0
            while (from <= text.length - term.length) {
                val index = text.indexOf(term, startIndex = from, ignoreCase = true)
                if (index < 0) break
                ranges += index until index + term.length
                from = index + term.length
            }
        }
        if (ranges.isEmpty()) return ranges
        ranges.sortBy { it.first }
        val merged = ArrayList<IntRange>()
        var current = ranges.first()
        for (range in ranges.drop(1)) {
            current = if (range.first <= current.last + 1) {
                current.first..maxOf(current.last, range.last)
            } else {
                merged += current
                range
            }
        }
        merged += current
        return merged
    }

    /** "Copy all": the given blocks joined with a blank line between them. */
    fun join(blocks: List<TextBlock>): String = blocks.joinToString("\n\n") { it.text }
}

/** "Pick text" selection helpers. Pure Kotlin, covered by JVM unit tests. */
object PickText {

    /**
     * The picked pieces as one text, in reading order (top, then left): pieces on the same
     * line (overlapping by more than half the shorter one's height) are joined with a space,
     * others start a new line. [picked] maps an item to its chosen text (the whole text, or
     * the part chosen with a long-press).
     */
    fun join(picked: List<Pair<PickItem, String>>): String {
        val ordered = picked
            .filter { it.second.isNotBlank() }
            .sortedWith(compareBy({ it.first.top }, { it.first.left }))
        val out = StringBuilder()
        var previous: PickItem? = null
        for ((item, text) in ordered) {
            val last = previous
            if (last != null) out.append(if (sameLine(last, item)) " " else "\n")
            out.append(text.trim())
            previous = item
        }
        return out.toString()
    }

    private fun sameLine(a: PickItem, b: PickItem): Boolean {
        val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return overlap * 2 > minOf(a.height, b.height)
    }

    /** Blocks this long get a visible highlight; shorter ones only light up when picked. */
    const val PROMINENT_WORDS = 4
    const val PROMINENT_CHARS = 20

    private val WORDS = Regex("""\s+""")

    /** 4+ words or 20+ characters: a sentence, not a name, a count or a label. */
    fun isProminent(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.codePointCount(0, trimmed.length) >= PROMINENT_CHARS) return true
        return trimmed.split(WORDS).count { it.isNotEmpty() } >= PROMINENT_WORDS
    }

    /**
     * Highlight rectangle (screen px) for each item: [padding] around its text, less where a
     * neighbour is close, so neighbouring highlights always keep [gap] between them and never
     * touch or overlap (items themselves never overlap). Items closer than [gap] get
     * highlights shrunk inside their bounds by up to half of it.
     */
    fun highlightRects(items: List<PickItem>, padding: Int, gap: Int): List<PickRect> {
        val minPad = -(gap / 2 + gap % 2)
        return items.map { a ->
            var left = padding
            var top = padding
            var right = padding
            var bottom = padding
            for (b in items) {
                if (b === a) continue
                // Neighbours level with this item (with room for both paddings).
                val rowOverlap = b.top - padding < a.bottom + padding && b.bottom + padding > a.top - padding
                val columnOverlap = b.left - padding < a.right + padding && b.right + padding > a.left - padding
                if (rowOverlap) {
                    if (b.left >= a.right) right = minOf(right, (b.left - a.right - gap).floorHalf())
                    if (b.right <= a.left) left = minOf(left, (a.left - b.right - gap).floorHalf())
                }
                if (columnOverlap) {
                    if (b.top >= a.bottom) bottom = minOf(bottom, (b.top - a.bottom - gap).floorHalf())
                    if (b.bottom <= a.top) top = minOf(top, (a.top - b.bottom - gap).floorHalf())
                }
            }
            PickRect(
                left = a.left - left.coerceAtLeast(minPad),
                top = a.top - top.coerceAtLeast(minPad),
                right = a.right + right.coerceAtLeast(minPad),
                bottom = a.bottom + bottom.coerceAtLeast(minPad),
            )
        }
    }

    /**
     * The item whose highlight contains ([x], [y]) (highlights never overlap), else the
     * nearest one within [slop] px, else -1. Small items (a count, "· 1h") stay easy to hit.
     */
    fun itemAt(rects: List<PickRect>, x: Float, y: Float, slop: Float): Int {
        var best = -1
        var bestDistance = slop
        for (index in rects.indices) {
            val r = rects[index]
            val dx = maxOf(r.left - x, 0f, x - r.right)
            val dy = maxOf(r.top - y, 0f, y - r.bottom)
            if (dx == 0f && dy == 0f) return index
            val distance = kotlin.math.hypot(dx, dy)
            if (distance <= bestDistance) {
                best = index
                bestDistance = distance
            }
        }
        return best
    }

    /** Half, rounded down (also for negatives), so two halves never add up to more. */
    private fun Int.floorHalf(): Int = Math.floorDiv(this, 2)
}

/** A highlight's rectangle in screen pixels. */
data class PickRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}
