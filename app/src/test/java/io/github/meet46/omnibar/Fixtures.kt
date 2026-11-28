package io.github.meet46.omnibar

import org.json.JSONArray
import org.json.JSONObject

/** A node from a recorded tree dump (debug TreeDumpReceiver format). */
class FixtureNode(val info: NodeInfo, val children: List<FixtureNode>)

/** Recorded tree dumps as a [NodeTree], for running the real extractor in JVM tests. */
object FixtureTree : NodeTree<FixtureNode> {
    override fun info(node: FixtureNode) = node.info
    override fun childCount(node: FixtureNode) = node.children.size
    override fun child(node: FixtureNode, index: Int) = node.children[index]
}

/** One recorded screen: its size and the app windows' roots (our own package excluded). */
class Fixture(val width: Int, val height: Int, val roots: List<FixtureNode>) {

    fun walk(maxNodes: Int = GrabExtractor.MAX_NODES): TreeWalk =
        GrabExtractor.walk(FixtureTree, roots, width, height, maxNodes = maxNodes)

    fun extract(): Extraction = GrabExtractor.extract(walk(), width, height)

    /** Shown blocks' texts. */
    fun blocks(): List<String> = extract().blocks.map { it.text }

    /** Demoted ("Show N more") blocks' texts. */
    fun demoted(): List<String> = extract().demoted.map { it.text }

    companion object {
        private const val APPLICATION_WINDOW = 1

        fun load(name: String): Fixture {
            val stream = Fixture::class.java.classLoader!!.getResourceAsStream("fixtures/$name.json")
                ?: error("missing fixture $name")
            val json = JSONObject(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val screen = json.getJSONObject("screen")
            val windows = json.getJSONArray("windows")
            val roots = ArrayList<FixtureNode>()
            for (i in 0 until windows.length()) {
                val window = windows.getJSONObject(i)
                if (window.optInt("type") != APPLICATION_WINDOW) continue
                window.optJSONObject("root")?.let { roots += parse(it) }
            }
            return Fixture(screen.getInt("width"), screen.getInt("height"), roots)
        }

        /** Iterative (deep web pages would overflow a recursive parser's stack). */
        private fun parse(rootJson: JSONObject): FixtureNode {
            class Frame(val json: JSONObject, val children: ArrayList<FixtureNode> = ArrayList(), var next: Int = 0)
            val stack = ArrayDeque<Frame>()
            stack.addLast(Frame(rootJson))
            var result: FixtureNode? = null
            while (stack.isNotEmpty()) {
                val frame = stack.last()
                val kids = frame.json.optJSONArray("children") ?: JSONArray()
                if (frame.next < kids.length()) {
                    stack.addLast(Frame(kids.getJSONObject(frame.next++)))
                    continue
                }
                stack.removeLast()
                val node = FixtureNode(info(frame.json), frame.children)
                if (stack.isEmpty()) result = node else stack.last().children += node
            }
            return result!!
        }

        private fun info(json: JSONObject): NodeInfo {
            val bounds = json.getJSONArray("bounds")
            fun string(key: String) = if (json.isNull(key)) null else json.optString(key)
            return NodeInfo(
                text = string("text"),
                contentDescription = string("contentDescription"),
                hintText = string("hintText"),
                className = string("className"),
                viewId = string("viewIdResourceName"),
                left = bounds.getInt(0),
                top = bounds.getInt(1),
                right = bounds.getInt(2),
                bottom = bounds.getInt(3),
                visibleToUser = json.optBoolean("isVisibleToUser"),
                clickable = json.optBoolean("isClickable"),
                editable = json.optBoolean("isEditable"),
                password = json.optBoolean("isPassword"),
                showingHint = json.optBoolean("isShowingHintText"),
            )
        }
    }
}
