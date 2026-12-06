package app.cue.launcher.tv.continuewatching

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FocusKeepingTest {

    @Test
    fun `a refresh that adds a title at the front keeps focus on the same title`() {
        assertEquals("b", keptKey(listOf("a", "b", "c"), listOf("new", "a", "b", "c"), "b"))
    }

    @Test
    fun `a title moved to the front after playback keeps focus`() {
        assertEquals("c", keptKey(listOf("a", "b", "c"), listOf("c", "a", "b"), "c"))
    }

    @Test
    fun `a finished title hands focus to the neighbour now at its index`() {
        assertEquals("c", keptKey(listOf("a", "b", "c"), listOf("a", "c"), "b"))
    }

    @Test
    fun `the last title vanishing hands focus to the one before it`() {
        assertEquals("b", keptKey(listOf("a", "b", "c"), listOf("a", "b"), "c"))
    }

    @Test
    fun `a row that had no focus yet starts at its first title`() {
        assertEquals("a", keptKey(emptyList(), listOf("a", "b"), null))
    }

    @Test
    fun `the access card replaced by titles hands focus to the first title`() {
        assertEquals("a", keptKey(listOf("permission"), listOf("a", "b"), "permission"))
    }

    @Test
    fun `an emptied row keeps no key`() {
        assertNull(keptKey(listOf("a"), emptyList(), "a"))
    }
}
