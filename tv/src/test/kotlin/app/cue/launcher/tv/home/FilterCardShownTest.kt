package app.cue.launcher.tv.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// A Home row's filter card shows only while its row holds focus or its panel is open, so never under
// the header, and the anchor never stands on it.
class FilterCardShownTest {

    @Test
    fun `the card shows while focus is in its own row and nowhere else`() {
        val home = LauncherHome()

        home.focusContinue("n1")
        assertTrue(home.state.filterCardShown(FilterRow.Continue))
        assertFalse(home.state.filterCardShown(FilterRow.News))

        home.focusDock(LauncherHome.YOUTUBE)
        assertFalse(home.state.filterCardShown(FilterRow.Continue))
        assertFalse(home.state.filterCardShown(FilterRow.News))

        home.focusNews("w1")
        assertFalse(home.state.filterCardShown(FilterRow.Continue))
        assertTrue(home.state.filterCardShown(FilterRow.News))
    }

    @Test
    fun `an active filter shows its card only once focus enters the row`() {
        val home = LauncherHome()
        home.state.row.applyFilter(ContinueFilter.Service(RowFiltersTest.JELLYFIN))
        home.focusDock(LauncherHome.YOUTUBE)
        assertFalse(home.state.filterCardShown(FilterRow.Continue))

        home.focusContinue("j1")

        assertTrue(home.state.filterCardShown(FilterRow.Continue))
        assertTrue(home.state.filters.isTinted(FilterRow.Continue))
    }

    @Test
    fun `up from a card the header hides the card and the anchor stays on the card`() {
        val home = LauncherHome()
        home.focusContinue("n2")

        home.state.headerHasFocus = true

        assertFalse(home.state.filterCardShown(FilterRow.Continue))
        assertEquals(Anchor(AnchorArea.Continue, "n2"), home.state.ghost)
    }

    @Test
    fun `up from the card itself it hides, the ghost goes to the first card, and down lands there`() {
        val home = LauncherHome()
        home.focusContinueFilter()

        home.state.headerHasFocus = true

        assertFalse(home.state.filterCardShown(FilterRow.Continue))
        assertFalse(home.state.row.filterFocused)
        assertEquals(Anchor(AnchorArea.Continue, "n1"), home.state.ghost)

        home.state.onHeaderDown()
        assertSame(home.state.row.requesterFor("n1"), home.state.focus.pending?.requester)
        home.land()
        assertTrue(home.state.filterCardShown(FilterRow.Continue))
        assertFalse(home.state.row.filterFocused)
    }

    @Test
    fun `the anchor leaves the card for the first card, not for the card focus came from`() {
        val home = LauncherHome()
        home.focusContinue("n2")
        home.state.showContinueOptions(home.title("n2"))
        home.state.onBack()
        home.focusContinueFilter()
        assertEquals("n2", home.state.row.rememberedKey)

        home.state.headerHasFocus = true

        assertEquals(Anchor(AnchorArea.Continue, "n1"), home.state.anchor())
        assertEquals("n1", home.state.row.rememberedKey)
    }

    @Test
    fun `a header panel opened after leaving the card keeps it hidden, the ghost on the first poster`() {
        val home = LauncherHome()
        home.focusNews("w2")
        home.focusNewsFilter()
        home.state.headerHasFocus = true

        home.state.onHeaderOk(HeaderItem.Settings)
        home.state.headerHasFocus = false

        assertFalse(home.state.filterCardShown(FilterRow.News))
        assertEquals(Anchor(AnchorArea.News, "w1"), home.state.ghost)
    }

    @Test
    fun `Back clears a filter on the card only while focus is on it`() {
        val home = LauncherHome()
        home.state.row.applyFilter(ContinueFilter.Service(RowFiltersTest.JELLYFIN))
        home.focusContinueFilter()
        assertEquals(BackStep.ClearCardFilter, home.state.backStep())

        home.state.headerHasFocus = true

        assertEquals(BackStep.ToAnchor, home.state.backStep())
        home.state.onBack()
        assertEquals(ContinueFilter.Service(RowFiltersTest.JELLYFIN), home.state.row.filter)
    }

    @Test
    fun `the Home tab takes the anchor off the card at once, not when the first card lands`() {
        val home = LauncherHome()
        home.focusContinueFilter()
        home.state.headerHasFocus = true

        home.state.onHeaderOk(HeaderItem.Tab(TvPage.Home))

        assertFalse(home.state.row.filterFocused)
        assertFalse(home.state.filterCardShown(FilterRow.Continue))
        assertEquals(Anchor(AnchorArea.Continue, "n1"), home.state.ghost)
    }

    @Test
    fun `the card shows under its own panel wherever focus was, and Back lands on it`() {
        val home = LauncherHome()
        home.focusNews("w2")
        home.state.showNewsOptions(home.news("w2"), discoverRow = null)
        home.state.chooseTitle(requireNotNull(home.state.titleOptions), TitleOption.GenreFilter)
        home.focusDock(LauncherHome.YOUTUBE)

        assertTrue(home.state.filterCardShown(FilterRow.News))

        home.state.onBack()
        assertSame(home.state.news.filterRequester, home.state.focus.pending?.requester)
        home.land()
        assertTrue(home.state.filterCardShown(FilterRow.News))
    }

    @Test
    fun `a panel a card of the row opened keeps the card, another page hides it`() {
        val home = LauncherHome()
        home.focusContinue("n1")
        home.state.showContinueOptions(home.title("n1"))
        assertTrue(home.state.filterCardShown(FilterRow.Continue))
        home.state.onBack()

        home.state.selectPage(TvPage.Apps)

        assertFalse(home.state.filterCardShown(FilterRow.Continue))
    }

    @Test
    fun `wherever the walk goes, the anchor is never on the filter card`() {
        val home = LauncherHome()
        val steps = listOf<(LauncherHome) -> Unit>(
            { it.focusContinueFilter() },
            { it.state.headerHasFocus = true },
            { it.state.onHeaderDown() },
            { it.land() },
            { it.focusDock(LauncherHome.YOUTUBE) },
            { it.state.headerHasFocus = true },
            { it.focusNewsFilter() },
            { it.state.headerHasFocus = true },
            { it.state.onBack() },
            { it.land() },
            { it.focusContinue("n2") },
            { it.state.headerHasFocus = true },
            { it.state.onHeaderOk(HeaderItem.Tab(TvPage.Home)) },
            { it.land() },
        )
        steps.forEach { step ->
            step(home)
            val anchor = home.state.anchor()
            assertNotEquals(FILTER_KEY, anchor?.key, "the anchor $anchor stands on a filter card")
            if (home.state.inHeader) {
                assertFalse(home.state.filterCardShown(FilterRow.Continue), "a card shows under the header")
                assertFalse(home.state.filterCardShown(FilterRow.News), "a card shows under the header")
            }
        }
    }
}
