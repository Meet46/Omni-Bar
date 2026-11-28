package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Grab list helpers. Extraction itself is covered by GrabExtractorTest / GrabFixturesTest. */
class TextBlocksTest {

    @Test
    fun filterIsCaseInsensitiveAndNeedsEveryTerm() {
        val blocks = listOf(
            TextBlock("Your Amazon order has shipped", 0, 0),
            TextBlock("Track your package", 10, 0),
            TextBlock("Amazon Pay balance", 20, 0),
        )
        assertEquals(blocks, TextBlocks.filter(blocks, "   "))
        assertEquals(
            listOf("Your Amazon order has shipped", "Amazon Pay balance"),
            TextBlocks.filter(blocks, "AMAZON").map { it.text },
        )
        assertEquals(
            listOf("Your Amazon order has shipped"),
            TextBlocks.filter(blocks, "amazon  ORDER").map { it.text },
        )
        assertTrue(TextBlocks.filter(blocks, "flipkart").isEmpty())
    }

    @Test
    fun matchRangesFindsAllOccurrencesAndMerges() {
        assertEquals(listOf(0..2, 7..9), TextBlocks.matchRanges("Pay to pay now", "pay"))
        // Overlapping / adjacent terms merge into one highlight.
        assertEquals(listOf(0..7), TextBlocks.matchRanges("OrderABC shipped", "order abc"))
        assertTrue(TextBlocks.matchRanges("hello", "").isEmpty())
    }

    @Test
    fun copyAllJoinsWithBlankLines() {
        val blocks = listOf(TextBlock("one", 0, 0), TextBlock("two", 1, 0), TextBlock("three", 2, 0))
        assertEquals("one\n\ntwo\n\nthree", TextBlocks.join(blocks))
    }
}
