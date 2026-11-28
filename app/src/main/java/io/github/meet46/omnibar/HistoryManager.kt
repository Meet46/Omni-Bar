package io.github.meet46.omnibar

/** Recent copies (newest first, max [MAX], no duplicates), stored in PreferencesManager.history. */
class HistoryManager(private val preferences: PreferencesManager) {

    fun items(): List<String> = preferences.history.take(MAX)

    /** Puts [value] at the front. Returns the new list. */
    fun add(value: String): List<String> {
        val updated = added(items(), value)
        preferences.history = updated
        return updated
    }

    /** Removes [value]. Returns the new list. */
    fun remove(value: String): List<String> {
        val updated = items().filter { it != value }
        preferences.history = updated
        return updated
    }

    companion object {
        const val MAX = 5

        /** Pure rule (unit-tested): front insert, dedupe, keep at most [MAX]. Blank values are ignored. */
        fun added(current: List<String>, value: String): List<String> {
            val clean = value.trim()
            if (clean.isEmpty()) return current.take(MAX)
            return (listOf(clean) + current.filter { it != clean }).take(MAX)
        }
    }
}
