package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Grab text rules on small synthetic trees (screen 1000 × 2000). */
class GrabExtractorTest {

    private val width = 1000
    private val height = 2000

    private fun node(
        text: String? = null,
        left: Int = 0,
        top: Int = 0,
        right: Int = 900,
        bottom: Int = top + 50,
        description: String? = null,
        hint: String? = null,
        className: String = "android.widget.TextView",
        visible: Boolean = true,
        clickable: Boolean = false,
        editable: Boolean = false,
        password: Boolean = false,
        showingHint: Boolean = false,
        children: List<FixtureNode> = emptyList(),
    ) = FixtureNode(
        NodeInfo(
            text = text,
            contentDescription = description,
            hintText = hint,
            className = className,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            visibleToUser = visible,
            clickable = clickable,
            editable = editable,
            password = password,
            showingHint = showingHint,
        ),
        children,
    )

    private fun group(vararg children: FixtureNode, top: Int = 0, bottom: Int = height, description: String? = null, className: String = "android.view.ViewGroup") =
        node(top = top, bottom = bottom, right = width, description = description, className = className, children = children.toList())

    private fun extract(vararg roots: FixtureNode): Extraction = Fixture(width, height, roots.toList()).extract()

    private fun blocks(vararg roots: FixtureNode): List<String> = extract(*roots).blocks.map { it.text }

    // ---- Hard exclusions only ----

    @Test
    fun onlyInvisibleOffScreenPasswordAndHintTextIsExcluded() {
        assertEquals(
            listOf("On screen paragraph", "Typed search query", "Clickable post text in a container"),
            blocks(
                group(
                    node("On screen paragraph", top = 100),
                    node("Not visible to the user", top = 200, visible = false),
                    node("Recycled item below the screen", top = 2100),
                    node("Old page to the left", left = -1000, right = -10, top = 300),
                    node("hunter2", top = 400, password = true, editable = true),
                    node("Search", hint = "Search", top = 500, editable = true, showingHint = true),
                    node("Typed search query", hint = "Search", top = 600, editable = true),
                    node(top = 700, description = "Clickable post text in a container", className = "android.view.ViewGroup", clickable = true),
                ),
            ),
        )
    }

    @Test
    fun textWinsOverDescriptionAndDescriptionsAreKept() {
        assertEquals(
            listOf("Text wins", "Share", "Double tap to play or pause"),
            blocks(
                group(
                    node("Text wins", top = 100, description = "Something else"),
                    node(top = 300, description = "Share", className = "android.widget.ImageButton", clickable = true),
                    node(top = 500, description = "Double tap to play or pause", className = "android.view.View"),
                ),
            ),
        )
    }

    @Test
    fun noiseIsDemotedNotDeleted() {
        val extraction = extract(
            group(
                node("A real comment about the recipe", top = 100),
                node("4:50 pm", top = 300),
                node("2h", top = 400),
                node("Yesterday", top = 500),
                node("ok", top = 600),
                node("224", top = 700),
                node("Reply", top = 800),
            ),
        )
        assertEquals(listOf("A real comment about the recipe", "224", "Reply"), extraction.blocks.map { it.text })
        assertEquals(listOf("4:50 pm", "2h", "Yesterday", "ok"), extraction.demoted.map { it.text })
    }

    @Test
    fun timestampsAreRecognised() {
        listOf(
            "4:50 pm", "4:50PM", "16:50", "Yesterday", "Today", "Monday", "Sat", "12/11/2026", "2h", "3d", "1w",
            "edited", "16 hours ago", "1 year ago", "Mon 4:50 pm · Edited", "Yesterday, 16:50", " / 17:06", "12 Nov",
        ).forEach { assertTrue(it, GrabExtractor.isTimestamp(it)) }
        listOf("Meet me at 4", "2 tbsp butter", "Hindi", "100", "Today is a good day").forEach {
            assertFalse(it, GrabExtractor.isTimestamp(it))
        }
        assertTrue(GrabExtractor.isDemoted("😂"))
        assertFalse(GrabExtractor.isDemoted("😂😂😂"))
        assertFalse(GrabExtractor.isDemoted("Hi there"))
    }

    @Test
    fun exactDuplicatesOnce() {
        assertEquals(
            listOf("Same caption", "Different caption"),
            blocks(group(node("Same caption", top = 100), node("Same caption", top = 300), node("Different caption", top = 500))),
        )
    }

    // ---- Merging ----

    @Test
    fun siblingsMergeWhenAdjacent() {
        val paragraph = group(
            node("Masala chai is made by ", top = 100, bottom = 160),
            node("brewing", left = 600, top = 100, right = 780, bottom = 160),
            node(" black tea with spices", top = 175, bottom = 235),
            top = 100, bottom = 235,
        )
        assertEquals(listOf("Masala chai is made by brewing black tea with spices"), blocks(group(paragraph)))
    }

    @Test
    fun neverMergesAcrossParentsOrGaps() {
        val first = group(node("First paragraph line", top = 100, bottom = 160), top = 100, bottom = 160)
        val second = group(node("Second paragraph line", top = 170, bottom = 230), top = 170, bottom = 230)
        val farApart = group(node("Heading text", top = 500, bottom = 560), node("Body far below", top = 700, bottom = 760), top = 500, bottom = 760)
        assertEquals(
            listOf("First paragraph line", "Second paragraph line", "Heading text", "Body far below"),
            blocks(group(first, second, farApart)),
        )
    }

    @Test
    fun containerDescriptionRepeatingItsTextsGivesWayToThem() {
        val counter = group(
            node("2.1M", top = 100, bottom = 160),
            node("followers", top = 160, bottom = 220),
            top = 100, bottom = 220, description = "2.1Mfollowers",
        )
        assertEquals(listOf("2.1M\nfollowers"), blocks(group(counter)))
    }

    @Test
    fun fragmentsRepeatingTheirParentsTextOnce() {
        val cell = node(
            "Flavoured tea",
            top = 100,
            className = "android.view.View",
            children = listOf(node("Flavoured", top = 100, right = 300), node("tea", left = 300, top = 100)),
        )
        assertEquals(listOf("Flavoured tea"), blocks(group(cell)))
    }

    // ---- Walk ----

    @Test
    fun deepTreesAreWalkedCompletelyWithoutRecursion() {
        var deep = node("Text at depth 5000", top = 100)
        repeat(5000) { deep = group(deep) }
        assertEquals(listOf("Text at depth 5000"), Fixture(width, height, listOf(deep)).blocks())
    }

    @Test
    fun theScreensTextIsReadBeforeTheScrolledPastPage() {
        // Chrome right after a scroll: the page's container and the part above the screen are
        // "visible" with zero-height bounds at the top edge (so neither can be skipped), the
        // part below is invisible. Reading stops once the bar takes focus, modelled here by a
        // small node budget: the screen's text must be read before the 500 nodes above it.
        val above = node(
            className = "android.view.View", top = 126, bottom = 126, right = width,
            children = (0 until 500).map { node("Paragraph above the screen $it", top = 126, bottom = 126) },
        )
        val onScreen = node("The paragraph you are reading now", top = 600, bottom = 700)
        val below = node(
            className = "android.view.View", top = 2000, bottom = 2000, right = width, visible = false,
            children = (0 until 300).map { node("Paragraph below the screen $it", top = 2000, bottom = 2000, visible = false) },
        )
        val page = node(className = "android.view.View", top = 126, bottom = 126, right = width, children = listOf(above, onScreen, below))
        val fixture = Fixture(width, height, listOf(group(page)))

        val cut = fixture.walk(maxNodes = 10)
        assertTrue(cut.capped)
        assertEquals(listOf("The paragraph you are reading now"), GrabExtractor.extract(cut, width, height).blocks.map { it.text })

        // Read completely, the result is the same and the nodes are in document order.
        val full = fixture.walk()
        assertFalse(full.capped)
        assertEquals(listOf("The paragraph you are reading now"), GrabExtractor.extract(full, width, height).blocks.map { it.text })
        assertEquals("Paragraph above the screen 0", full.nodes[3].info.text)
        full.nodes.forEachIndexed { i, n -> assertTrue("parent before child", n.parent < i) }
    }

    @Test
    fun anInvisibleParentOnScreenStillHasItsVisibleChildrenRead() {
        // Chrome also marks some on-screen containers invisible while their text is visible.
        val container = node(
            className = "android.view.View", top = 100, bottom = 400, right = width, visible = false,
            children = listOf(node("Visible text in an invisible container", top = 150, bottom = 210)),
        )
        assertEquals(listOf("Visible text in an invisible container"), blocks(group(container)))
    }

    @Test
    fun nodeLimitKeepsTheEndAndIsDeterministic() {
        val rows = (0 until 50).map { node("Row number $it", top = 20 + it * 39, bottom = 20 + it * 39 + 20) }
        val fixture = Fixture(width, height, listOf(group(*rows.toTypedArray())))
        val first = fixture.walk(maxNodes = 21)
        assertTrue(first.capped)
        val texts = GrabExtractor.extract(first, width, height).blocks.map { it.text }
        // Children are visited last first, so a cut keeps the end (still in reading order).
        assertEquals((30 until 50).map { "Row number $it" }, texts)
        assertEquals(texts, GrabExtractor.extract(fixture.walk(maxNodes = 21), width, height).blocks.map { it.text })
    }

    @Test
    fun emptyWebViewsAreReadAgain() {
        fun walk(vararg root: FixtureNode) = Fixture(width, height, root.toList()).walk()
        val stub = group(node(description = "Web View", className = "android.widget.FrameLayout", top = 0, bottom = 2000))
        assertTrue(GrabExtractor.webContentSparse(walk(stub), width, height))
        // Chrome: a "Web View" frame around the page's WebView counts as one page.
        val page = group(
            node(
                description = "Web View",
                className = "android.widget.FrameLayout",
                bottom = 2000,
                children = listOf(
                    node(
                        className = "android.webkit.WebView",
                        bottom = 2000,
                        children = listOf(node("One", top = 100), node("Two", top = 200), node("Three", top = 300)),
                    ),
                ),
            ),
        )
        assertFalse(GrabExtractor.webContentSparse(walk(page), width, height))
        assertFalse(GrabExtractor.webContentSparse(walk(group(node("A native screen", top = 100))), width, height))
    }

    // ---- Pick text ----

    @Test
    fun picksAreTheSmallestNodesWithScreenBounds() {
        val link = node(
            left = 600, top = 100, right = 780, bottom = 160, className = "android.view.View", description = "brewing", clickable = true,
            children = listOf(node("brewing", left = 600, top = 100, right = 780, bottom = 160)),
        )
        val paragraph = group(node("Made by ", top = 100, bottom = 160, right = 590), link, top = 100, bottom = 160)
        val offEdge = node("Cut off at the bottom", top = 1980, bottom = 2050)
        val picks = Fixture(width, height, listOf(group(paragraph, offEdge))).extract().picks
        assertEquals(
            listOf(
                PickItem("Made by", 0, 100, 590, 160),
                PickItem("brewing", 600, 100, 780, 160),
                PickItem("Cut off at the bottom", 0, 1980, 900, 2000),
            ),
            picks,
        )
    }

    @Test
    fun aContainerWithMoreTextThanItsChildrenKeepsItsBox() {
        val notice = node(
            "Be respectful. Learn more", top = 100, bottom = 200, className = "android.view.ViewGroup",
            children = listOf(node("Learn more", left = 500, top = 150, right = 700, bottom = 200, clickable = true)),
        )
        val picks = Fixture(width, height, listOf(group(notice))).extract().picks
        // The link inside repeats words of the paragraph around it: one highlight, no overlap.
        assertEquals(listOf("Be respectful. Learn more"), picks.map { it.text })
    }

    @Test
    fun picksUseRealTextOnly() {
        val row = group(
            node(top = 100, right = 100, description = "Avatar of So What India", className = "android.widget.ImageView"),
            node("Post text that is really on the screen", top = 300),
            node(top = 500, description = "Like", className = "android.view.View", clickable = true),
            node(top = 600, description = "Post options", className = "android.widget.Button", clickable = true),
        )
        assertEquals(listOf("Post text that is really on the screen"), Fixture(width, height, listOf(row)).extract().picks.map { it.text })
    }

    @Test
    fun aRowOfSiblingsIsOneLine() {
        val author = group(
            node("So What India", left = 192, top = 1193, right = 533, bottom = 1254),
            node(left = 545, top = 1198, right = 597, bottom = 1250, description = "Verified", className = "android.view.View"),
            node("@sowhatindia", left = 609, top = 1193, right = 773, bottom = 1254),
            node("· 1h", left = 785, top = 1193, right = 862, bottom = 1254),
            node("@sowhatindia", left = 192, top = 1260, right = 1000, bottom = 1321),
            top = 1193, bottom = 1321,
        )
        assertEquals(
            listOf(PickItem("So What India @sowhatindia · 1h", 192, 1193, 862, 1254), PickItem("@sowhatindia", 192, 1260, 1000, 1321)),
            Fixture(width, height, listOf(group(author))).extract().picks,
        )
    }

    @Test
    fun overlappingItemsMergeAndSliversSplit() {
        // A link's own node inside its paragraph's lines (another parent): one item, in order.
        val link = node(className = "android.view.View", left = 400, top = 160, right = 600, bottom = 220, children = listOf(node("black tea", left = 400, top = 160, right = 600, bottom = 220)))
        val paragraph = group(node("Masala chai is made from brewing ", top = 100, bottom = 220), link, top = 100, bottom = 220)
        // Two cells sharing a 3 px edge, in different rows of a table.
        val cellA = group(node("Alternative names", left = 0, top = 400, right = 503, bottom = 460), top = 400, bottom = 460)
        val cellB = group(node("Spiced tea", left = 500, top = 400, right = 900, bottom = 460), top = 400, bottom = 460)
        val picks = Fixture(width, height, listOf(group(paragraph, cellA, cellB))).extract().picks
        assertEquals(listOf("Masala chai is made from brewing black tea", "Alternative names", "Spiced tea"), picks.map { it.text })
        assertEquals(501, picks[1].right)
        assertEquals(501, picks[2].left)
    }

    @Test
    fun onlySentencesAreProminent() {
        listOf("If you’re an investor and plan", "8:00 pm • 21 Nov 26 • 47.1K Views", "one two three four").forEach {
            assertTrue(it, PickText.isProminent(it))
        }
        listOf("747", "Relevant", "So What India", "View quotes", "@sowhatindia").forEach {
            assertFalse(it, PickText.isProminent(it))
        }
    }

    @Test
    fun highlightsKeepTheirGap() {
        val wide = PickItem("Far from anything", 100, 100, 500, 160)
        val left = PickItem("Left cell", 100, 400, 300, 460)
        val right = PickItem("Right cell", 300, 400, 500, 460) // touching: shrink inside
        val near = PickItem("Near below", 100, 470, 500, 530) // 10 px below the cells
        val rects = PickText.highlightRects(listOf(wide, left, right, near), padding = 16, gap = 6)
        assertEquals(PickRect(84, 84, 516, 176), rects[0])
        // Touching cells: each gives up half the gap.
        assertEquals(297, rects[1].right)
        assertEquals(303, rects[2].left)
        // 10 px apart vertically: (10 - 6) / 2 = 2 px each.
        assertEquals(462, rects[1].bottom)
        assertEquals(468, rects[3].top)
    }

    @Test
    fun tapsHitTheHighlightUnderThemOrTheNearestWithinSlop() {
        val rects = listOf(PickRect(100, 100, 500, 160), PickRect(600, 100, 650, 140), PickRect(100, 300, 900, 400))
        assertEquals(0, PickText.itemAt(rects, 300f, 130f, slop = 30f))
        assertEquals(2, PickText.itemAt(rects, 500f, 350f, slop = 30f))
        // Just outside the small "· 1h"-sized highlight: still it.
        assertEquals(1, PickText.itemAt(rects, 660f, 120f, slop = 30f))
        // Nowhere near anything.
        assertEquals(-1, PickText.itemAt(rects, 900f, 1000f, slop = 30f))
    }

    @Test
    fun pickedTextJoinsInReadingOrder() {
        val title = PickItem("Masala chai", 100, 100, 400, 160)
        val sameLine = PickItem("recipe", 420, 105, 600, 160)
        val below = PickItem("Brew black tea with spices", 100, 300, 900, 360)
        assertEquals(
            "Masala chai recipe\nBrew black tea",
            // Given out of order, with a chosen part for the last one.
            PickText.join(listOf(below to "Brew black tea", title to title.text, sameLine to sameLine.text)),
        )
        assertEquals("", PickText.join(emptyList()))
    }
}
