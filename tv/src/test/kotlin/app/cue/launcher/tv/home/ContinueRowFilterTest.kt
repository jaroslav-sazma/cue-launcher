package app.cue.launcher.tv.home

import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.home.RowFiltersTest.Companion.JELLYFIN
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ContinueRowFilterTest {

    @Test
    fun `a filter shows only its titles and starts the row at their first card`() {
        val row = row()
        row.onFocused("n2")

        row.applyFilter(ContinueFilter.Service(JELLYFIN))

        assertEquals(listOf("j1", "j2"), row.cardKeys)
        assertEquals("j1", row.rememberedKey)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `with focus on a card, another filter moves it to the first card of the refiltered row`() {
        val row = row()
        row.onFocused("n2")
        row.hasFocus = true

        row.applyFilter(ContinueFilter.Service(JELLYFIN))

        assertEquals(PendingFocus.Card("j1"), row.pendingFocus)
    }

    @Test
    fun `with focus on the filter card, another filter leaves focus where it is`() {
        val row = row()
        row.onFilterFocused()
        row.hasFocus = true

        row.applyFilter(ContinueFilter.Service(JELLYFIN))

        assertEquals("j1", row.rememberedKey)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `the options count every title but the hidden ones, whatever the filter`() {
        val row = row()
        row.applyFilter(ContinueFilter.Service(NETFLIX))

        row.hide("j1")

        val options = row.filterOptions
        assertEquals(3, options.first().count)
        assertEquals(listOf(2, 1), options.filter { it.group == FilterGroup.Service }.map { it.count })
    }

    @Test
    fun `hiding a card with focus coming back hands it to the card now at its index`() {
        val row = row()
        row.onFocused("j1")
        row.reclaimFocus()

        row.hide("j1")

        assertEquals(listOf("n1", "n2", "j2"), row.cardKeys)
        assertEquals("n2", row.rememberedKey)
        assertEquals(PendingFocus.Card("n2"), row.pendingFocus)
    }

    @Test
    fun `hiding the last title of the filter falls back to all of them`() {
        val row = row()
        row.applyFilter(ContinueFilter.Service(JELLYFIN))
        row.hide("j1")
        row.onFocused("j2")
        row.reclaimFocus()

        row.hide("j2")

        assertEquals(ContinueFilter.All, row.filter)
        assertEquals(listOf("n1", "n2"), row.cardKeys)
        assertEquals(PendingFocus.Card("n1"), row.pendingFocus)
    }

    @Test
    fun `the hidden titles the store keeps stay out of a row read anew, as after a restart`() {
        val row = ContinueRowState()

        row.accept(ContinueState.Items(titles()), permanentlyDenied = false, hidden = mapOf("n2" to 0L, "j1" to 0L))

        assertEquals(listOf("n1", "j2"), row.cardKeys)
        assertEquals(listOf("n1", "j2"), row.unfiltered.map { it.key })
    }

    @Test
    fun `a hidden title stays hidden while Watch Next has not moved its last engagement`() {
        val row = ContinueRowState()
        val titles = titles().map { it.copy(lastEngagementMillis = 100L) }

        row.accept(ContinueState.Items(titles), permanentlyDenied = false, hidden = mapOf("n2" to 100L))
        row.accept(ContinueState.Items(titles.reversed()), permanentlyDenied = false)

        assertEquals(listOf("j2", "j1", "n1"), row.cardKeys)
    }

    @Test
    fun `watching a hidden title again brings it back`() {
        val row = ContinueRowState()
        row.accept(ContinueState.Items(titles()), permanentlyDenied = false, hidden = mapOf("n2" to 0L))

        val watched = listOf(continueItem("n2", NETFLIX).copy(lastEngagementMillis = 5L)) +
            titles().filter { it.key != "n2" }
        row.accept(ContinueState.Items(watched), permanentlyDenied = false)

        assertEquals(listOf("n2", "n1", "j1", "j2"), row.cardKeys)
    }

    @Test
    fun `a title hidden in this session comes back too once it is watched again`() {
        val row = row()
        row.hide("j1")

        val watched = titles().map { if (it.key == "j1") it.copy(lastEngagementMillis = 9L) else it }
        row.accept(ContinueState.Items(watched), permanentlyDenied = false)

        assertEquals(listOf("n1", "j1", "n2", "j2"), row.cardKeys)
    }

    @Test
    fun `a pending focus whose card never took it drops the row's claim and hands on away, then gives up`() {
        val row = row()
        row.onFocused("j1")
        row.hasFocus = true
        row.accept(ContinueState.Items(titles().filter { it.key != "j1" }), permanentlyDenied = false)
        val missed = requireNotNull(row.pendingFocus)

        row.onPendingFocusMissed(missed)

        assertEquals(PendingFocus.Away, row.pendingFocus)
        row.onPendingFocusMissed(PendingFocus.Away)
        assertNull(row.pendingFocus)
        row.accept(ContinueState.Items(titles().filter { it.key != "n2" && it.key != "j1" }), permanentlyDenied = false)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `a refresh keeps the filter and the hidden titles`() {
        val row = row()
        row.applyFilter(ContinueFilter.Service(NETFLIX))
        row.hide("n1")

        row.accept(ContinueState.Items(listOf(continueItem("n3", NETFLIX)) + titles()), permanentlyDenied = false)

        assertEquals(ContinueFilter.Service(NETFLIX), row.filter)
        assertEquals(listOf("n3", "n2"), row.cardKeys)
    }

    private fun titles() = listOf(
        continueItem("n1", NETFLIX),
        continueItem("j1", JELLYFIN),
        continueItem("n2", NETFLIX),
        continueItem("j2", JELLYFIN),
    )

    private fun row() = ContinueRowState().apply {
        accept(ContinueState.Items(titles()), permanentlyDenied = false)
    }
}
