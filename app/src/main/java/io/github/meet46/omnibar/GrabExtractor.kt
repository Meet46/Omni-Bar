package io.github.meet46.omnibar

/** The node properties Grab text uses, read from a live node or a test fixture. */
data class NodeInfo(
    val text: String? = null,
    val contentDescription: String? = null,
    val hintText: String? = null,
    val className: String? = null,
    val viewId: String? = null,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val visibleToUser: Boolean = true,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val password: Boolean = false,
    val showingHint: Boolean = false,
)

/** Read access to an accessibility tree: live AccessibilityNodeInfo, or parsed fixtures in tests. */
interface NodeTree<N> {
    fun info(node: N): NodeInfo
    fun childCount(node: N): Int
    fun child(node: N, index: Int): N?

    /** Done with [node] (recycles live nodes on old Android versions). */
    fun release(node: N) {}
}

/** One node reached by [GrabExtractor.walk]. */
class WalkedNode(
    val info: NodeInfo,
    /** Index of the parent in [TreeWalk.nodes]; -1 for a window root. */
    val parent: Int,
    val indexInParent: Int,
    val childCount: Int,
)

/** Every node one walk reached, in document order, plus whether the node limit cut it short. */
class TreeWalk(val nodes: List<WalkedNode>, val capped: Boolean)

/**
 * One piece of text on the real screen for "Pick text": the smallest node that shows it,
 * with its bounds in screen pixels (clipped to the screen).
 */
data class PickItem(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * One extraction: strings for the chips, the Grab text blocks, the demoted blocks
 * (timestamps, 1–2 character words) shown collapsed under "Show N more", and the
 * on-screen pieces for "Pick text".
 */
class Extraction(
    val texts: List<String>,
    val blocks: List<TextBlock>,
    val demoted: List<TextBlock>,
    val picks: List<PickItem>,
)

/**
 * Grab text extraction. Pure Kotlin (no Android types), so the same code runs on the live
 * accessibility tree and on recorded fixtures in the JVM tests.
 *
 * Inclusive and deterministic: visible text is never dropped on a heuristic. The only
 * exclusions are password fields, editable fields' hint text, nodes that aren't visible to
 * the user or lie off screen, and exact duplicates (our own package is skipped by the
 * caller). Noise is demoted, not deleted. The walk always completes (no time limit), so the
 * same tree always gives the same blocks in the same order.
 */
object GrabExtractor {

    /** Upper bound on nodes walked (a guard against runaway trees, not a time budget). */
    const val MAX_NODES = 20_000
    /** Fragments at most this far apart (px) are always adjacent lines. */
    const val MIN_LINE_GAP_PX = 12

    /** A web view with fewer text-bearing nodes than this hasn't built its tree yet. */
    const val WEB_MIN_TEXT_NODES = 3

    // ---- Walk ----

    /**
     * Walks every root (one per app window) without recursion, up to [maxNodes], and returns
     * the nodes in document order (pre-order, children by index). Subtrees of nodes that are
     * neither visible nor on screen are skipped. Every node handed out by [tree] is released.
     *
     * Each child is fetched only when it's about to be visited, and children are visited last
     * first. Right after a scroll Chrome marks the page above the screen "visible" (with
     * zero-height bounds at the top edge, so they can't be skipped safely) while the part
     * below is not; visited first-to-last, those hundreds of nodes were read before anything
     * on screen and used up the time before the bar takes focus and reading stops. Last first,
     * the screen's text is reached right after the cheap part below it. The order only changes
     * how soon things are read: the nodes are put back in document order, so the result is
     * the same.
     */
    fun <N> walk(
        tree: NodeTree<N>,
        roots: List<N>,
        screenWidth: Int,
        screenHeight: Int,
        maxNodes: Int = MAX_NODES,
    ): TreeWalk {
        /** A node whose children are still being fetched; released after its last one. */
        class Parent(val node: N, var remaining: Int)
        /** A node to visit: a root (node given) or a parent's child (fetched when popped). */
        class Task(val node: N?, val parent: Parent?, val parentIndex: Int, val index: Int)

        fun done(parent: Parent) {
            parent.remaining--
            if (parent.remaining == 0) tree.release(parent.node)
        }

        val visited = ArrayList<WalkedNode>()
        val stack = ArrayDeque<Task>()
        roots.forEachIndexed { index, root -> stack.addLast(Task(root, null, -1, index)) }
        var capped = false
        while (stack.isNotEmpty()) {
            if (visited.size >= maxNodes) {
                capped = true
                break
            }
            val task = stack.removeLast()
            val node: N = task.node ?: run {
                val parent = task.parent!!
                val child = try {
                    tree.child(parent.node, task.index)
                } catch (_: Exception) {
                    null
                }
                done(parent)
                child
            } ?: continue
            var keep = false
            try {
                val info = tree.info(node)
                val count = tree.childCount(node)
                val self = visited.size
                visited += WalkedNode(info, task.parentIndex, task.index, count)
                val prune = !info.visibleToUser && !onScreen(info, screenWidth, screenHeight)
                if (!prune && count > 0) {
                    val parent = Parent(node, count)
                    // Pushed first-to-last, so the last child is visited first.
                    for (i in 0 until count) stack.addLast(Task(null, parent, self, i))
                    keep = true
                }
            } catch (_: Exception) {
                // The node went stale while reading it: skip its subtree.
            } finally {
                if (!keep) tree.release(node)
            }
        }
        // Capped: release what's left (roots not visited, parents with children not fetched).
        while (stack.isNotEmpty()) {
            val task = stack.removeLast()
            if (task.node != null) tree.release(task.node) else done(task.parent!!)
        }
        return TreeWalk(inDocumentOrder(visited), capped)
    }

    /** The walked nodes in document order (pre-order, roots in order, children by index). */
    private fun inDocumentOrder(visited: List<WalkedNode>): List<WalkedNode> {
        val children = arrayOfNulls<MutableList<Int>>(visited.size)
        val roots = ArrayList<Int>()
        for (i in visited.indices) {
            val parent = visited[i].parent
            if (parent < 0) roots += i else (children[parent] ?: ArrayList<Int>().also { children[parent] = it }) += i
        }
        roots.sortBy { visited[it].indexInParent }
        val order = ArrayList<Int>(visited.size)
        val stack = ArrayDeque<Int>()
        for (root in roots.asReversed()) stack.addLast(root)
        while (stack.isNotEmpty()) {
            val i = stack.removeLast()
            order += i
            children[i]?.sortedByDescending { visited[it].indexInParent }?.forEach { stack.addLast(it) }
        }
        val newIndex = IntArray(visited.size)
        order.forEachIndexed { position, old -> newIndex[old] = position }
        return order.map { old ->
            val node = visited[old]
            val parent = if (node.parent < 0) -1 else newIndex[node.parent]
            WalkedNode(node.info, parent, node.indexInParent, node.childCount)
        }
    }

    private fun onScreen(info: NodeInfo, width: Int, height: Int): Boolean =
        minOf(info.right, width) > maxOf(info.left, 0) && minOf(info.bottom, height) > maxOf(info.top, 0)

    private fun visible(info: NodeInfo, width: Int, height: Int): Boolean =
        info.visibleToUser && onScreen(info, width, height)

    /** Nodes with text or a description: how much a read actually got. */
    fun textNodeCount(walk: TreeWalk): Int =
        walk.nodes.count { !it.info.text.isNullOrBlank() || !it.info.contentDescription.isNullOrBlank() }

    /** A browser or WebView page area (Chrome's, Gmail's message body). */
    fun isWebView(info: NodeInfo): Boolean =
        info.className?.endsWith("WebView") == true || info.contentDescription.equals("Web View", ignoreCase = true)

    /**
     * Web views build their accessibility tree lazily: true if a visible one holds fewer than
     * [WEB_MIN_TEXT_NODES] text-bearing nodes, so the caller should read again shortly.
     */
    fun webContentSparse(walk: TreeWalk, screenWidth: Int, screenHeight: Int): Boolean {
        val nodes = walk.nodes
        // Outermost web view above each node (self included), or -1: Chrome nests its page's
        // WebView inside a "Web View" frame, and both count as one page.
        val owner = IntArray(nodes.size)
        val textNodes = HashMap<Int, Int>()
        for (i in nodes.indices) {
            val info = nodes[i].info
            val parent = nodes[i].parent
            owner[i] = when {
                parent >= 0 && owner[parent] >= 0 -> owner[parent]
                isWebView(info) -> i.also { if (visible(info, screenWidth, screenHeight)) textNodes[i] = 0 }
                else -> -1
            }
            val web = owner[i]
            if (web != i && web >= 0 && web in textNodes && (!info.text.isNullOrBlank() || !info.contentDescription.isNullOrBlank())) {
                textNodes[web] = textNodes.getValue(web) + 1
            }
        }
        return textNodes.values.any { it < WEB_MIN_TEXT_NODES }
    }

    // ---- Extract ----

    private class Piece(
        val node: Int,
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    private class Block(first: Piece) {
        val text = StringBuilder(first.text)
        val firstNode = first.node
        var left = first.left
        var top = first.top
        var bottom = first.bottom
        var last = first

        fun add(piece: Piece, separator: String) {
            text.append(separator).append(piece.text)
            left = minOf(left, piece.left)
            top = minOf(top, piece.top)
            bottom = maxOf(bottom, piece.bottom)
            last = piece
        }
    }

    fun extract(walk: TreeWalk, screenWidth: Int, screenHeight: Int): Extraction {
        val nodes = walk.nodes
        val n = nodes.size
        val shown = BooleanArray(n) { visible(nodes[it].info, screenWidth, screenHeight) }

        // Chips: every visible string (hint text and passwords excluded).
        val texts = LinkedHashSet<String>()
        for (i in 0 until n) {
            if (!shown[i]) continue
            ownText(nodes[i].info)?.trim()?.let { texts += it }
            nodes[i].info.contentDescription?.trim()?.takeIf { it.isNotEmpty() }?.let { texts += it }
        }

        // 1–2. One piece per visible node (text, else content description), "said" removed.
        val pieceText = pieces(nodes, shown)
        // Pick text: real visible text only (node text, never a content description).
        val picks = picks(nodes, shown, screenWidth, screenHeight)

        // 3. Text over description: a container's description that is just its visible texts
        //    run together ("2.1Mfollowers" over "2.1M" + "followers") is dropped, and the
        //    texts themselves are kept. Nothing visible is lost.
        dropSummaries(nodes, pieceText)

        // 4. Merge siblings into paragraphs.
        val merged = merge(nodes, pieceText)

        // 5. Duplicates down the tree: a block whose text is already part of its nearest
        //    text-bearing ancestor's text (a link's description and its own text; a table
        //    cell's text and its fragments; a container's description and its label) repeats
        //    text that is kept anyway, so it's dropped. Nothing visible is lost.
        val normalized = arrayOfNulls<String>(n)
        for (i in 0 until n) pieceText[i]?.let { normalized[i] = normalize(it) }
        val nearestText = IntArray(n) { -1 } // nearest ancestor-or-self with a piece
        for (i in 0 until n) {
            val parent = nodes[i].parent
            nearestText[i] = if (normalized[i] != null) i else if (parent >= 0) nearestText[parent] else -1
        }
        val blocks = merged.filter { block ->
            val parent = nodes[block.firstNode].parent
            val above = if (parent >= 0) nearestText[parent] else -1
            above < 0 || !normalized[above]!!.contains(normalize(block.text.toString()))
        }

        // 6. Reading order (top, left, then tree order); identical text once; then the noise
        //    (only a timestamp / date, or a single 1–2 character word) is demoted.
        val ordered = blocks
            .map { TextBlock(it.text.toString().trim(), it.top, it.left) to it.firstNode }
            .filter { it.first.text.isNotEmpty() }
            .sortedWith(compareBy({ it.first.top }, { it.first.left }, { it.second }))
            .map { it.first }
        val seen = HashSet<String>()
        val kept = ArrayList<TextBlock>()
        val demoted = ArrayList<TextBlock>()
        for (block in ordered) {
            if (!seen.add(normalize(block.text))) continue
            if (isDemoted(block.text)) demoted += block else kept += block
        }
        return Extraction(texts.toList(), kept, demoted, picks)
    }

    /** "Pick text" pieces only (tests, and callers that don't need the blocks). */
    fun pickItems(walk: TreeWalk, screenWidth: Int, screenHeight: Int): List<PickItem> {
        val shown = BooleanArray(walk.nodes.size) { visible(walk.nodes[it].info, screenWidth, screenHeight) }
        return picks(walk.nodes, shown, screenWidth, screenHeight)
    }

    /**
     * One piece per visible node: its text, else its content description. Instagram's
     * "username said comment": the "username said" part isn't on screen (the username is, as
     * its own node), so only the comment is kept.
     */
    private fun pieces(nodes: List<WalkedNode>, shown: BooleanArray): Array<String?> {
        val pieceText = arrayOfNulls<String>(nodes.size)
        for (i in nodes.indices) {
            if (shown[i]) pieceText[i] = pieceText(nodes[i].info)
        }
        stripSaid(nodes, pieceText)
        return pieceText
    }

    /** "username said comment" → "comment", when the username is also its own text. */
    private fun stripSaid(nodes: List<WalkedNode>, pieceText: Array<String?>) {
        val allTexts = HashSet<String>()
        for (node in nodes) node.info.text?.trim()?.takeIf { it.isNotEmpty() }?.let { allTexts += it }
        for (i in nodes.indices) {
            val text = pieceText[i] ?: continue
            val match = SAID.matchEntire(text.trim()) ?: continue
            if (match.groupValues[1] in allTexts) pieceText[i] = match.groupValues[2]
        }
    }

    /** One node's text inside a Pick text item. */
    private class PickPart(val node: Int, val text: String, val top: Int, val bottom: Int)

    /** A Pick text item being built: one node, or several (a row of siblings, merged overlaps). */
    private class PickRow(first: PickPart, var left: Int, var top: Int, var right: Int, var bottom: Int) {
        val parts = arrayListOf(first)
        val firstNode: Int get() = parts.minOf { it.node }
        val last: PickPart get() = parts.last()

        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val area: Long get() = width.toLong() * height

        /** The parts' texts in document order, joined like a paragraph's fragments. */
        val text: String
            get() {
                val ordered = parts.sortedBy { it.node }
                val out = StringBuilder()
                var previous: PickPart? = null
                for (part in ordered) {
                    val before = previous
                    if (before != null) out.append(joiner(out.toString(), part.text, sameLine(before.top, before.bottom, part.top, part.bottom)))
                    out.append(part.text)
                    previous = part
                }
                return out.toString()
            }

        fun overlapArea(other: PickRow): Long {
            val w = minOf(right, other.right) - maxOf(left, other.left)
            val h = minOf(bottom, other.bottom) - maxOf(top, other.top)
            return if (w > 0 && h > 0) w.toLong() * h else 0L
        }

        fun contains(other: PickRow): Boolean =
            other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom

        fun absorb(other: PickRow) {
            parts += other.parts
            left = minOf(left, other.left)
            top = minOf(top, other.top)
            right = maxOf(right, other.right)
            bottom = maxOf(bottom, other.bottom)
        }

        fun toItem() = PickItem(text.trim(), left, top, right, bottom)
    }

    /**
     * "Pick text": real visible text only, so a box is always over words on the screen.
     *
     * 1. Node text only (never a content description: avatars, icons, badges and icon
     *    buttons get no box), visible and on screen, not a password or a field's hint.
     * 2. The smallest nodes: a container whose text is entirely covered by its nearest
     *    text-bearing descendants (a table cell over its words) gives way to them; a
     *    container with text its children don't cover keeps its box.
     * 3. Siblings of the same parent on the same row (name, @handle, "· 1h") become one line.
     * 4. Items never overlap: one inside another with the same words is a duplicate; any
     *    other overlap is merged into one item.
     *
     * Bounds are clipped to the screen; reading order (top, left, tree order).
     */
    private fun picks(nodes: List<WalkedNode>, shown: BooleanArray, screenWidth: Int, screenHeight: Int): List<PickItem> {
        val n = nodes.size
        val texts = arrayOfNulls<String>(n)
        for (i in 0 until n) {
            if (shown[i]) texts[i] = ownText(nodes[i].info)?.takeIf { it.isNotBlank() }
        }
        stripSaid(nodes, texts)

        // 2. Containers covered by their children.
        val nearestAbove = IntArray(n) { -1 }
        val below = HashMap<Int, MutableList<Int>>()
        for (i in 0 until n) {
            val parent = nodes[i].parent
            nearestAbove[i] = when {
                parent < 0 -> -1
                texts[parent] != null -> parent
                else -> nearestAbove[parent]
            }
            val above = nearestAbove[i]
            if (texts[i] != null && above >= 0) below.getOrPut(above) { ArrayList() } += i
        }
        for ((owner, parts) in below) {
            val own = texts[owner] ?: continue
            val joined = parts.joinToString("") { texts[it].orEmpty() }
            if (stripSpaces(joined).contains(stripSpaces(own))) texts[owner] = null
        }

        // 3. Rows: consecutive sibling items (document order) on the same line. A sibling
        //    holding text further down ends the run.
        val holdsText = BooleanArray(n)
        for (i in n - 1 downTo 0) {
            if (texts[i] != null) holdsText[i] = true
            val parent = nodes[i].parent
            if (holdsText[i] && parent >= 0) holdsText[parent] = true
        }
        val rows = ArrayList<PickRow>()
        val openRow = HashMap<Int, PickRow?>()
        for (i in 0 until n) {
            if (!holdsText[i]) continue
            val parent = nodes[i].parent
            val text = texts[i]?.trim()
            if (text.isNullOrEmpty()) {
                openRow[parent] = null
                continue
            }
            val info = nodes[i].info
            val left = info.left.coerceIn(0, screenWidth)
            val top = info.top.coerceIn(0, screenHeight)
            val right = info.right.coerceIn(0, screenWidth)
            val bottom = info.bottom.coerceIn(0, screenHeight)
            if (right <= left || bottom <= top) continue
            val created = PickRow(PickPart(i, text, top, bottom), left, top, right, bottom)
            val row = openRow[parent]
            if (row != null && sameLine(row.last.top, row.last.bottom, top, bottom)) {
                row.absorb(created)
            } else {
                rows += created
                openRow[parent] = created
            }
        }

        // 4. No overlaps. One inside a larger item with the same words is a duplicate; a real
        //    overlap (a quarter of the smaller one or more: a link inside its paragraph's
        //    lines) merges them; a sliver (table cells sharing an edge) is split down the middle.
        rows.sortWith(compareByDescending<PickRow> { it.area }.thenBy { it.firstNode })
        var changed = true
        while (changed) {
            changed = false
            loop@ for (a in rows.indices) {
                for (b in a + 1 until rows.size) {
                    val big = rows[a]
                    val small = rows[b]
                    val overlap = big.overlapArea(small)
                    if (overlap == 0L || overlap * OVERLAP_MERGE_DIVISOR < minOf(big.area, small.area)) continue
                    if (!(big.contains(small) && stripSpaces(big.text).contains(stripSpaces(small.text)))) big.absorb(small)
                    rows.removeAt(b)
                    changed = true
                    break@loop
                }
            }
        }
        for (a in rows.indices) {
            for (b in a + 1 until rows.size) splitSliver(rows[a], rows[b])
        }

        val seen = HashSet<PickItem>()
        return rows
            .sortedWith(compareBy({ it.top }, { it.left }, { it.firstNode }))
            .map { it.toItem() }
            .filter { it.text.isNotEmpty() && seen.add(it) }
    }

    /** Overlaps of at least 1/this of the smaller item merge; smaller ones are split. */
    private const val OVERLAP_MERGE_DIVISOR = 4

    /** A thin shared edge between two items: each keeps its side of the middle. */
    private fun splitSliver(a: PickRow, b: PickRow) {
        val w = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val h = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        if (w <= 0 || h <= 0) return
        if (w <= h) {
            val (first, second) = if (a.left <= b.left) a to b else b to a
            val middle = (maxOf(first.left, second.left) + minOf(first.right, second.right)) / 2
            first.right = minOf(first.right, middle)
            second.left = maxOf(second.left, middle)
        } else {
            val (upper, lower) = if (a.top <= b.top) a to b else b to a
            val middle = (maxOf(upper.top, lower.top) + minOf(upper.bottom, lower.bottom)) / 2
            upper.bottom = minOf(upper.bottom, middle)
            lower.top = maxOf(lower.top, middle)
        }
    }

    private fun sameLine(aTop: Int, aBottom: Int, bTop: Int, bBottom: Int): Boolean {
        val overlap = minOf(aBottom, bBottom) - maxOf(aTop, bTop)
        return overlap * 2 > minOf(aBottom - aTop, bBottom - bTop)
    }

    /** Separator between two joined texts: none at whitespace / punctuation edges. */
    private fun joiner(before: String, after: String, sameLine: Boolean): String {
        val last = before.lastOrNull() ?: return ""
        val first = after.firstOrNull() ?: return ""
        return when {
            last.isWhitespace() || first.isWhitespace() -> ""
            first in ATTACH_AFTER || last in ATTACH_BEFORE -> ""
            sameLine -> " "
            else -> "\n"
        }
    }

    /** The node's own text, unless it's a password or an editable field's hint. */
    private fun ownText(info: NodeInfo): String? {
        if (info.password) return null
        val text = info.text
        if (text.isNullOrBlank()) return null
        if (info.editable && (info.showingHint || text == info.hintText)) return null
        return text
    }

    /**
     * The text this node contributes on its own: its text, or its content description when it
     * has none (clickable or not). Untrimmed: a fragment's leading / trailing space matters
     * when it's joined to its neighbours.
     */
    private fun pieceText(info: NodeInfo): String? {
        if (info.password) return null
        ownText(info)?.let { return it }
        // An editable field showing its hint has no text of its own.
        if (info.editable && !info.text.isNullOrBlank()) return null
        return info.contentDescription?.takeIf { it.isNotBlank() }
    }

    /**
     * Drops a description-only piece (no text of its own) when it equals, ignoring
     * whitespace, the pieces of its nearest text-bearing descendants joined in order, and
     * there are at least two of them: it's a summary of visible text that is kept anyway.
     * With a single descendant (a link's description over its own text) the ancestor stays,
     * so it can join its paragraph, and the descendant is the duplicate.
     */
    private fun dropSummaries(nodes: List<WalkedNode>, pieceText: Array<String?>) {
        val n = nodes.size
        val nearestAbove = IntArray(n) { -1 } // nearest strict ancestor with a piece
        val below = HashMap<Int, MutableList<Int>>() // piece -> nearest pieces under it, in order
        for (i in 0 until n) {
            val parent = nodes[i].parent
            nearestAbove[i] = when {
                parent < 0 -> -1
                pieceText[parent] != null -> parent
                else -> nearestAbove[parent]
            }
            val above = nearestAbove[i]
            if (pieceText[i] != null && above >= 0) below.getOrPut(above) { ArrayList() } += i
        }
        for ((owner, parts) in below) {
            val own = pieceText[owner] ?: continue
            if (parts.size < 2 || !nodes[owner].info.text.isNullOrBlank()) continue
            val joined = parts.joinToString("") { pieceText[it].orEmpty() }
            if (stripSpaces(own) == stripSpaces(joined)) pieceText[owner] = null
        }
    }

    private fun stripSpaces(text: String): String = text.replace(WHITESPACE, "")

    /**
     * Merges consecutive sibling pieces (same direct parent, in child order) that are
     * vertically adjacent: on the same line, or on the next line. A sibling whose subtree
     * holds text in between ends the run. Never merges across parents.
     */
    private fun merge(nodes: List<WalkedNode>, pieceText: Array<String?>): List<Block> {
        val n = nodes.size
        val holdsText = BooleanArray(n) // the subtree holds a piece
        for (i in n - 1 downTo 0) {
            if (pieceText[i] != null) holdsText[i] = true
            val parent = nodes[i].parent
            if (holdsText[i] && parent >= 0) holdsText[parent] = true
        }
        // Nodes are in document order, so each parent's children come in child order.
        val runs = LinkedHashMap<Int, Block?>() // parent (or -1 for roots) -> open block
        val blocks = ArrayList<Block>()
        for (i in 0 until n) {
            if (!holdsText[i]) continue
            val parent = nodes[i].parent
            val text = pieceText[i]
            if (text == null) {
                // Text further down: the next piece among these siblings starts a new block.
                runs[parent] = null
                continue
            }
            val info = nodes[i].info
            val piece = Piece(i, text, info.left, info.top, info.right, info.bottom)
            val open = runs[parent]
            val separator = open?.let { continuation(it, piece) }
            if (open != null && separator != null) {
                open.add(piece, separator)
            } else {
                runs[parent] = Block(piece).also { blocks += it }
            }
        }
        return blocks
    }

    /** How [piece] continues [block] ("" / " " / "\n"), or null if it isn't adjacent. */
    private fun continuation(block: Block, piece: Piece): String? {
        val last = block.last
        val lastHeight = (last.bottom - last.top).coerceAtLeast(1)
        val pieceHeight = (piece.bottom - piece.top).coerceAtLeast(1)
        val overlap = minOf(last.bottom, piece.bottom) - maxOf(last.top, piece.top)
        val sameLine = overlap * 2 > minOf(lastHeight, pieceHeight)
        // Line spacing grows with text size: adjacent is up to half a line (at least 12 px).
        val lineGap = maxOf(MIN_LINE_GAP_PX, minOf(lastHeight, pieceHeight) / 2)
        val nextLine = !sameLine && piece.top >= last.top && piece.top - last.bottom < lineGap
        if (!sameLine && !nextLine) return null
        val before = block.text.lastOrNull()
        val after = piece.text.firstOrNull()
        return when {
            before == null || after == null -> ""
            before.isWhitespace() || after.isWhitespace() -> ""
            after in ATTACH_AFTER || before in ATTACH_BEFORE -> ""
            sameLine -> " "
            else -> "\n"
        }
    }

    /** Characters that join the previous fragment without a space ("tea" + "')"). */
    private const val ATTACH_AFTER = ".,;:!?)]}'’\"”%…"
    /** Characters that join the next fragment without a space ("(" + "usually"). */
    private const val ATTACH_BEFORE = "([{'‘\"“/"

    // ---- Noise (demoted, never deleted) ----

    private val WHITESPACE = Regex("""\s+""")

    /** Whitespace collapsed, for duplicate checks. Case is kept: only exact duplicates match. */
    fun normalize(text: String): String = text.replace(WHITESPACE, " ").trim()

    /** "username said comment" (Instagram's accessibility text for comments and captions). */
    private val SAID = Regex("""^(\S+)\s+said\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)

    /** Demoted to "Show N more": only a timestamp / date, or a single word of 1–2 characters. */
    fun isDemoted(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val singleShortWord = trimmed.none { it.isWhitespace() } && trimmed.codePointCount(0, trimmed.length) <= 2
        return singleShortWord || isTimestamp(trimmed)
    }

    private val TOKEN_SPLIT = Regex("""[\s,•·|]+""")
    private val TIME = Regex("""^\d{1,2}[:.]\d{2}(:\d{2})?([ap]\.?m\.?)?$""")
    private val AM_PM = Regex("""^[ap]\.?m\.?$""")
    private val NUMERIC_DATE = Regex("""^\d{1,4}[/.-]\d{1,2}([/.-]\d{2,4})?$""")
    private val RELATIVE = Regex("""^\d+(s|m|h|d|w|y|mo|min|mins|hr|hrs|sec|secs|wk|wks)$""")
    private val NUMBER = Regex("""^\d{1,4}$""")
    private val DATE_WORDS = setOf(
        "yesterday", "today", "tomorrow", "edited",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "mon", "tue", "tues", "wed", "thu", "thur", "thurs", "fri", "sat", "sun",
        "january", "february", "march", "april", "may", "june", "july", "august", "september",
        "october", "november", "december",
        "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
        "second", "seconds", "minute", "minutes", "hour", "hours", "day", "days", "week", "weeks",
        "month", "months", "year", "years", "sec", "secs", "min", "mins", "hr", "hrs",
    )
    private val DATE_FILLERS = setOf("ago", "at", "on", "a", "an", "just", "now", "(edited)", "/", "-", "–", "—")

    /**
     * Only a timestamp or date: "4:50 pm", "16:50", "Yesterday", "Today", "Monday",
     * "12/11/2026", "2h", "3d", "1w", "16 hours ago", "edited", "Mon 4:50 pm · Edited".
     */
    fun isTimestamp(text: String): Boolean {
        val tokens = text.lowercase().trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        var strong = false
        for (token in tokens) {
            val word = token.trimEnd('.')
            when {
                TIME.matches(token) || NUMERIC_DATE.matches(token) || RELATIVE.matches(token) ||
                    word in DATE_WORDS || AM_PM.matches(token) -> strong = true
                NUMBER.matches(token) || word in DATE_FILLERS -> Unit
                else -> return false
            }
        }
        return strong
    }
}
