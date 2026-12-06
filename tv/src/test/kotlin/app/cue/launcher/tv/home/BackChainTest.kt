package app.cue.launcher.tv.home

import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.R
import app.cue.launcher.tv.home.LauncherHome.Companion.YOUTUBE
import app.cue.launcher.tv.home.RowFiltersTest.Companion.JELLYFIN
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.news.DISCOVER_ALL
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

// Back's rewind, 01-UX-CHOVANI.md §9. Each scenario sets up a state in which its step applies and,
// wherever the state allows, every later step would apply too; the step taken being the expected one
// proves that no earlier step applied and that the order holds.
class BackChainTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    fun `Back takes the first step of the rewind that applies`(scenario: Scenario) {
        val home = LauncherHome()
        scenario.setup(home)

        val step = home.state.onBack()

        assertEquals(scenario.expected, step)
        scenario.check(home)
    }

    @Test
    fun `from deep in Discover Back rewinds step by step to Home's start and stays there`() {
        val home = LauncherHome()
        home.state.selectPage(TvPage.Discover)
        home.land()
        val second = home.state.discover.rows[1].id
        home.focusDiscover(second, home.state.discover.rowState(second).cardKeys.last())

        val steps = List(5) {
            home.state.onBack().also { home.land() }
        }

        assertEquals(
            listOf(BackStep.ToRowStart, BackStep.ToSectionStart, BackStep.ToHome, BackStep.AtStart, BackStep.AtStart),
            steps,
        )
        assertEquals(TvPage.Home, home.state.page)
        assertEquals("n1", home.state.row.rememberedKey)
        assertEquals(home.actions.string(R.string.tv_toast_back_at_start), home.state.toast.message?.text)
    }

    @Test
    fun `from a filtered News row Back goes to its first card, clears the filter, then back to Continue`() {
        val home = LauncherHome()
        home.state.feed.choose(NEWS_ALL_GENRES)
        home.focusNews("c1")

        val steps = List(4) {
            home.state.onBack().also { home.land() }
        }

        assertEquals(
            listOf(BackStep.ToRowStart, BackStep.ClearRowFilter, BackStep.ToSectionStart, BackStep.AtStart),
            steps,
        )
        assertEquals("comedy", home.state.newsGenres.applied)
        assertEquals(HomeArea.Continue, home.state.homeArea)
    }

    @Test
    fun `the launcher never ends, every Back at the start is taken and moves nothing`() {
        val home = LauncherHome()
        home.focusContinue("n1")

        repeat(3) { assertEquals(BackStep.AtStart, home.state.onBack()) }
        assertNull(home.state.focus.pending)
    }

    class Scenario(
        private val name: String,
        val expected: BackStep,
        val setup: LauncherHome.() -> Unit,
        val check: LauncherHome.() -> Unit,
    ) {
        override fun toString(): String = name
    }

    companion object {
        @JvmStatic
        fun scenarios(): List<Scenario> = layerScenarios() + rowScenarios() + sectionScenarios()

        private fun layerScenarios() = listOf(
            Scenario("2 · the filter panel undoes its change over a move and a mid-row card", BackStep.RevertFilter, {
                state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
                focusContinue("j2")
                state.filters.open(FilterRow.Continue)
                state.filters.step(-1)
                state.dock.startMove(NETFLIX)
            }) {
                assertNull(state.filters.panel)
                assertEquals(ContinueFilter.Service(JELLYFIN), state.row.filter)
                assertFocusOn(state.row.filterRequester)
            },
            Scenario("3 · a dock move is cancelled before a panel or the header", BackStep.CancelMove, {
                focusDock(YOUTUBE)
                state.dock.startMove(YOUTUBE)
                state.dock.step(-1)
                state.headerHasFocus = true
            }) {
                assertNull(state.dock.move)
                assertEquals(actions.string(R.string.tv_toast_move_cancelled), state.toast.message?.text)
            },
            Scenario("4 · any other panel closes before the header returns", BackStep.ClosePanel, {
                focusDock(YOUTUBE)
                state.showDockOptions(app(YOUTUBE))
                state.headerHasFocus = true
            }) {
                assertNull(state.options)
                assertFocusOn(state.dock.requesterFor(YOUTUBE))
            },
            Scenario("5 · the header returns to its anchor, a mid-row card of a filtered row", BackStep.ToAnchor, {
                state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
                focusContinue("j2")
                state.headerHasFocus = true
            }) {
                assertFocusOn(state.row.requesterFor("j2"))
                assertEquals(ContinueFilter.Service(JELLYFIN), state.row.filter)
            },
        )

        private fun rowScenarios() = listOf(
            Scenario("6 · the filter card clears its active filter", BackStep.ClearCardFilter, {
                state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
                focusContinueFilter()
            }) {
                assertEquals(ContinueFilter.All, state.row.filter)
                assertEquals(actions.string(R.string.tv_toast_filter_cleared), state.toast.message?.text)
                assertFocusOn(state.row.requesterFor("n1"))
            },
            Scenario("7 · the filter card without a filter counts as before the first card", BackStep.ToRowStart, {
                focusContinueFilter()
            }) {
                assertNull(state.toast.message)
                assertFocusOn(state.row.requesterFor("n1"))
            },
            Scenario("7 · a mid-row card of a filtered row goes to the row's first card first", BackStep.ToRowStart, {
                state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
                focusContinue("j2")
            }) {
                assertEquals(ContinueFilter.Service(JELLYFIN), state.row.filter)
                assertFocusOn(state.row.requesterFor("j1"))
            },
            Scenario("7 · the dock's second tile goes to its first", BackStep.ToRowStart, { focusDock(YOUTUBE) }) {
                assertFocusOn(state.dock.requesterFor(NETFLIX))
            },
            Scenario("7 · a Discover row's later card goes to that row's first card", BackStep.ToRowStart, {
                state.selectPage(TvPage.Discover)
                val row = state.discover.rows[1]
                focusDiscover(row.id, row.items.last().key)
            }) {
                val row = state.discover.rows[1]
                assertFocusOn(state.discover.rowState(row.id).requesterFor(row.items.first().key))
                assertEquals(TvPage.Discover, state.page)
            },
            Scenario("8 · the first card of a filtered Continue row clears the filter", BackStep.ClearRowFilter, {
                state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
                focusContinue("j1")
            }) {
                assertEquals(ContinueFilter.All, state.row.filter)
                assertEquals(actions.string(R.string.tv_toast_filter_cleared), state.toast.message?.text)
            },
            Scenario("8 · the first card of a News row in another genre clears it", BackStep.ClearRowFilter, {
                state.feed.choose("crime")
                focusNews("c1")
            }) {
                assertEquals("comedy", state.newsGenres.applied)
                assertEquals(actions.string(R.string.tv_toast_filter_cleared), state.toast.message?.text)
            },
        )

        private fun sectionScenarios() = listOf(
            Scenario("9 · the dock's first tile goes to Home's first card", BackStep.ToSectionStart, {
                focusDock(NETFLIX)
            }) {
                assertEquals(TvPage.Home, state.page)
                assertEquals(HomeArea.Continue, state.homeArea)
                assertFocusOn(state.row.requesterFor("n1"))
            },
            Scenario("9 · the Apps grid has no row start, a later app goes to the first", BackStep.ToSectionStart, {
                state.selectPage(TvPage.Apps)
                focusGrid(YOUTUBE)
            }) {
                assertEquals(TvPage.Apps, state.page)
                assertFocusOn(state.grid.requesterFor(NETFLIX))
            },
            Scenario("9 · a later Discover row's first card goes to the first row", BackStep.ToSectionStart, {
                state.selectPage(TvPage.Discover)
                val row = state.discover.rows[1]
                focusDiscover(row.id, row.items.first().key)
            }) {
                assertEquals(DISCOVER_ALL, state.discover.activeRowId)
                assertFocusOn(state.discover.rowState(DISCOVER_ALL).requesterFor("w1"))
            },
            Scenario("10 · Apps at its first app switches to Home", BackStep.ToHome, {
                state.selectPage(TvPage.Apps)
                focusGrid(NETFLIX)
            }) {
                assertEquals(TvPage.Home, state.page)
                assertFocusOn(state.row.requesterFor("n1"))
            },
            Scenario("10 · Discover at its first card switches to Home", BackStep.ToHome, {
                state.selectPage(TvPage.Discover)
                focusDiscover(DISCOVER_ALL, "w1")
            }) {
                assertEquals(TvPage.Home, state.page)
                assertEquals(HomeArea.Continue, state.homeArea)
            },
            Scenario("10 · the header without an anchor on Discover switches to Home", BackStep.ToHome, {
                state.feed.accept(NewsInput())
                state.selectPage(TvPage.Discover)
                state.headerHasFocus = true
            }) {
                assertEquals(TvPage.Home, state.page)
            },
            Scenario("11 · Home's first card says Back does nothing more", BackStep.AtStart, { focusContinue("n1") }) {
                assertEquals(actions.string(R.string.tv_toast_back_at_start), state.toast.message?.text)
                assertNull(state.focus.pending)
            },
        )

        private fun LauncherHome.assertFocusOn(expected: FocusRequester) {
            assertSame(expected, state.focus.pending?.requester)
        }
    }
}
