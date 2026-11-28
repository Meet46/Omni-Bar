package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pick text selection in the bar's state holder. */
class PickStateTest {

    private val items = listOf(
        PickItem("Dr Karan Rajan", 390, 294, 844, 372),
        PickItem("Founder @loamscience invisible fiber", 48, 695, 1036, 760),
        PickItem("www.loamscience.com", 108, 833, 641, 892),
    )
    private val block = TextBlock("Dr Karan Rajan", 294, 390)

    private fun state() = OmniBarState().apply {
        setContent(BarContent(emptyList(), listOf(block), pickItems = items))
    }

    @Test
    fun tapSelectsAndCopyTextIsInReadingOrder() {
        val state = state()
        state.enterPick()
        assertTrue(state.pickMode)
        state.togglePick(2)
        state.togglePick(0)
        assertEquals("Dr Karan Rajan\nwww.loamscience.com", state.pickedText)
        state.togglePick(0)
        assertEquals("www.loamscience.com", state.pickedText)
    }

    @Test
    fun longPressChoosesPartOfABox() {
        val state = state()
        state.enterPick()
        state.editPick(1)
        assertEquals(1, state.pickEditing)
        state.applyPickPart(1, "invisible fiber")
        assertNull(state.pickEditing)
        assertEquals("invisible fiber", state.pickedText)
    }

    @Test
    fun cancelAndListLeavePickText() {
        val state = state()
        state.enterPick()
        state.togglePick(0)
        state.exitPick()
        assertFalse(state.pickMode)
        assertTrue(state.pickSelection.isEmpty())

        state.enterPick()
        state.pickToList()
        assertFalse(state.pickMode)
        assertTrue(state.grabMode)
    }

    @Test
    fun aNewScanClearsTheSelection() {
        val state = state()
        state.enterPick()
        state.togglePick(1)
        state.setContent(BarContent(emptyList(), listOf(block), pickItems = items.take(2)))
        assertTrue(state.pickMode)
        assertTrue(state.pickSelection.isEmpty())
        state.setContent(BarContent(emptyList(), emptyList()))
        assertFalse(state.pickMode)
    }
}
