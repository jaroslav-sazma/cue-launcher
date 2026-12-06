package app.cue.launcher.tv.continuewatching

import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HiddenContinueTest {

    @Test
    fun `a title is hidden while its last engagement has not moved past the stored one`() {
        val hidden = mapOf("a" to 100L)

        assertTrue(item("a", 100L).isHiddenBy(hidden))
        assertTrue(item("a", 90L).isHiddenBy(hidden))
        assertFalse(item("a", 101L).isHiddenBy(hidden))
        assertFalse(item("b", 0L).isHiddenBy(hidden))
    }

    @Test
    fun `the record of a title that left Watch Next is pruned, one still hiding its title is kept`() {
        val items = listOf(item("kept", 100L), item("other", 5L))

        val stale = staleHidden(items, mapOf("kept" to 100L, "gone" to 50L))

        assertEquals(listOf("gone"), stale)
    }

    @Test
    fun `the record of a title watched again is pruned too`() {
        assertEquals(listOf("a"), staleHidden(listOf(item("a", 200L)), mapOf("a" to 100L)))
    }

    @Test
    fun `an empty read prunes nothing, since a failed first read looks the same`() {
        assertEquals(emptyList<String>(), staleHidden(emptyList(), mapOf("a" to 100L)))
    }

    private fun item(key: String, engagement: Long) = continueItem(key, NETFLIX).copy(lastEngagementMillis = engagement)
}
