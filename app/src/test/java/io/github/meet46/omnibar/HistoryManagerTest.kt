package io.github.meet46.omnibar

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryManagerTest {

    @Test
    fun addsToFrontDedupesAndKeepsFive() {
        var list = emptyList<String>()
        listOf("1", "2", "3", "4", "5", "6").forEach { list = HistoryManager.added(list, it) }
        assertEquals(listOf("6", "5", "4", "3", "2"), list)
        list = HistoryManager.added(list, "3")
        assertEquals(listOf("3", "6", "5", "4", "2"), list)
    }

    @Test
    fun ignoresBlankValues() {
        assertEquals(listOf("a"), HistoryManager.added(listOf("a"), "   "))
    }
}
