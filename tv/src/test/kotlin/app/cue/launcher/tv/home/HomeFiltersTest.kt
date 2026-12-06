package app.cue.launcher.tv.home

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.R
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.home.RowFiltersTest.Companion.JELLYFIN
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.DISCOVER_ALL
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.item
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeFiltersTest {

    @Test
    fun `OK on the filter card opens the panel on the filter the row has`() {
        val home = Home()

        home.state.filters.open(FilterRow.Continue)

        assertEquals(FilterPanel.Continue(ContinueFilter.All), home.state.filters.panel)
        assertEquals(0, home.state.filters.selectedIndex())
    }

    @Test
    fun `a step in the panel refilters the row at once, without moving focus`() {
        val home = Home()
        home.state.filters.open(FilterRow.Continue)

        home.state.filters.step(1)

        assertEquals(ContinueFilter.Service(NETFLIX), home.state.row.filter)
        assertEquals(listOf("n1", "n2"), home.state.row.cardKeys)
        assertEquals(1, home.state.filters.selectedIndex())
        assertTrue(home.state.filters.panel != null)
        assertNull(home.state.focus.pending)
    }

    @Test
    fun `a step past either end of the panel stays on its last line`() {
        val home = Home()
        home.state.filters.open(FilterRow.Continue)

        home.state.filters.step(-1)

        assertEquals(ContinueFilter.All, home.state.row.filter)
    }

    @Test
    fun `right or OK keeps the filter and lands on the first card of the filtered row`() {
        val home = Home()
        home.state.filters.open(FilterRow.Continue)
        home.state.filters.step(2)

        home.state.filters.confirm()

        assertNull(home.state.filters.panel)
        assertEquals(ContinueFilter.Service(JELLYFIN), home.state.row.filter)
        assertFocusOn(home.state.row.requesterFor("j1"), home)
    }

    @Test
    fun `Back in the panel brings back the filter it opened with and focus to the filter card`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.state.filters.open(FilterRow.Continue)
        home.state.filters.step(-1)

        home.state.onBack()

        assertNull(home.state.filters.panel)
        assertEquals(ContinueFilter.Service(JELLYFIN), home.state.row.filter)
        assertFocusOn(home.state.row.filterRequester, home)
        assertNull(home.state.toast.message)
    }

    @Test
    fun `Back on the filter card with an active filter clears it, says so and goes to the first card`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.onContinueFilterCard()

        home.state.onBack()

        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertEquals(home.actions.string(R.string.tv_toast_filter_cleared), home.state.toast.message?.text)
        assertFocusOn(home.state.row.requesterFor("n1"), home)
    }

    @Test
    fun `Back on the filter card without a filter only goes to the first card`() {
        val home = Home()
        home.onContinueFilterCard()

        home.state.onBack()

        assertNull(home.state.toast.message)
        assertFocusOn(home.state.row.requesterFor("n1"), home)
    }

    @Test
    fun `Back on the first card of a filtered row clears the filter, and the new first card takes focus`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.state.row.onFocused("j1")
        home.state.row.hasFocus = true

        home.state.onBack()

        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertEquals(home.actions.string(R.string.tv_toast_filter_cleared), home.state.toast.message?.text)
        assertEquals(PendingFocus.Card("n1"), home.state.row.pendingFocus)
    }

    @Test
    fun `Back on another card of a filtered row leaves the filter alone`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.state.row.onFocused("j2")
        home.state.row.hasFocus = true

        home.state.onBack()

        assertEquals(ContinueFilter.Service(JELLYFIN), home.state.row.filter)
        assertNull(home.state.toast.message)
    }

    @Test
    fun `from the header, left from the filter card, Back brings focus to the first card`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.onContinueFilterCard()
        home.state.headerHasFocus = true

        home.state.onBack()

        assertEquals(Anchor(AnchorArea.Continue, "j1"), home.state.anchor())
        assertFocusOn(home.state.row.requesterFor("j1"), home)
        assertEquals(ContinueFilter.Service(JELLYFIN), home.state.row.filter)
    }

    @Test
    fun `the filter card is row focus for the hero, which speaks of the filter and stays expanded`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.onContinueFilterCard()

        val hero = requireNotNull(heroContentOf(home.state, permanentlyDenied = false, home.actions))

        val rowTitle = home.actions.string(R.string.tv_continue_row_title)
        assertEquals(home.actions.string(R.string.tv_filter_kicker, rowTitle), hero.kicker)
        assertEquals("Jellyfin", hero.title)
        assertEquals(listOf("${R.plurals.tv_filter_count_continue}/2"), hero.meta)
        assertEquals(3, hero.hints.size)
        assertEquals(false, homeCollapsedOf(home.state, permanentlyDenied = false, home.actions))
    }

    @Test
    fun `a card's hero offers the options a held OK opens`() {
        val home = Home()
        home.state.row.onFocused("n1")

        val hero = requireNotNull(heroContentOf(home.state, permanentlyDenied = false, home.actions))

        assertEquals(
            HeroHint(home.actions.string(R.string.tv_hint_hold_ok), home.actions.string(R.string.tv_options)),
            hero.hints.last(),
        )
    }

    @Test
    fun `holding OK on the filter card only says that OK opens it`() {
        val home = Home()

        home.state.showFilterHint()

        assertEquals(home.actions.string(R.string.tv_toast_filter_hint), home.state.toast.message?.text)
        assertNull(home.state.titleOptions)
    }

    @Test
    fun `the News panel changes the genre live and stores it only once confirmed`() {
        val home = Home()
        home.state.filters.open(FilterRow.News)
        assertEquals(1, home.state.filters.selectedIndex())

        home.state.filters.step(1)

        assertEquals("crime", home.state.newsGenres.applied)
        assertEquals(listOf("c1"), home.state.news.items.map { it.key })
        assertTrue(home.actions.newsFilters.isEmpty())

        home.state.filters.confirm()

        assertEquals(listOf<String?>("crime"), home.actions.newsFilters)
        assertFocusOn(home.state.news.requesterFor("c1"), home)
        assertTrue(home.state.filters.isActive(FilterRow.News))
    }

    @Test
    fun `Back in the News panel brings the genre back and stores nothing`() {
        val home = Home()
        home.state.filters.open(FilterRow.News)
        home.state.filters.step(-1)

        home.state.onBack()

        assertEquals("comedy", home.state.newsGenres.applied)
        assertTrue(home.actions.newsFilters.isEmpty())
        assertFocusOn(home.state.news.filterRequester, home)
    }

    @Test
    fun `Back on the News filter card goes back to the default genre and stores that`() {
        val home = Home()
        home.state.feed.choose("crime")
        home.state.homeArea = HomeArea.News
        home.state.news.onFilterFocused()
        home.state.news.hasFocus = true

        home.state.onBack()

        assertEquals("comedy", home.state.newsGenres.applied)
        assertEquals(listOf<String?>(null), home.actions.newsFilters)
        assertEquals(home.actions.string(R.string.tv_toast_filter_cleared), home.state.toast.message?.text)
        assertFocusOn(home.state.news.requesterFor("w1"), home)
    }

    @Test
    fun `the store's choice reaches the row, except while the panel is changing it`() {
        val home = Home()
        home.state.syncNewsChoice("crime")
        assertEquals("crime", home.state.newsGenres.applied)

        home.state.filters.open(FilterRow.News)
        home.state.syncNewsChoice("drama")

        assertEquals("crime", home.state.newsGenres.applied)
    }

    @Test
    fun `a new default genre from the settings drops the row's own choice`() {
        val home = Home()
        home.state.feed.choose("crime")
        home.state.openSettings(PanelReturn.Settings, SettingsPage.Genre)

        home.state.chooseGenre("drama")

        assertNull(home.state.feed.choice)
        assertFalse(home.state.filters.isActive(FilterRow.News))
    }

    @Test
    fun `Home resets the Continue filter but keeps the News row's choice`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.state.feed.choose("crime")
        home.state.selectPage(TvPage.Apps)

        home.state.onHomePressed()

        assertEquals(TvPage.Home, home.state.page)
        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertEquals("crime", home.state.newsGenres.applied)
        assertFocusOn(home.state.row.requesterFor("n1"), home)
    }

    @Test
    fun `Home with the filter panel open closes it without its change`() {
        val home = Home()
        home.state.filters.open(FilterRow.News)
        home.state.filters.step(1)

        home.state.onHomePressed()

        assertNull(home.state.filters.panel)
        assertEquals("comedy", home.state.newsGenres.applied)
        assertTrue(home.actions.newsFilters.isEmpty())
    }

    @Test
    fun `leaving the screen with the filter panel open undoes its change`() {
        val home = Home()
        home.state.filters.open(FilterRow.Continue)
        home.state.filters.step(1)

        home.state.onStop()

        assertNull(home.state.filters.panel)
        assertEquals(ContinueFilter.All, home.state.row.filter)
    }

    @Test
    fun `only this service from a card's options filters the row, lands on its first card and says so`() {
        val home = Home()
        home.state.showContinueOptions(home.continueCard("j2"))

        home.chooseTitle(TitleOption.OnlyService)

        assertEquals(ContinueFilter.Service(JELLYFIN), home.state.row.filter)
        assertFocusOn(home.state.row.requesterFor("j1"), home)
        val toast = home.actions.string(R.string.tv_toast_filter_service, "Jellyfin")
        assertEquals(toast, home.state.toast.message?.text)
    }

    @Test
    fun `hiding a Continue card stores its key, leaves it out and hands focus to the card at its place`() {
        val home = Home()
        home.state.row.onFocused("j1")
        home.state.showContinueOptions(home.continueCard("j1"))

        home.chooseTitle(TitleOption.HideContinue)

        assertEquals(listOf("j1"), home.actions.hiddenContinue)
        assertEquals(listOf("n1", "n2", "j2"), home.state.row.cardKeys)
        assertEquals(PendingFocus.Card("n2"), home.state.row.pendingFocus)
        assertEquals(3, home.state.row.filterOptions.first().count)
        assertEquals(home.actions.string(R.string.tv_toast_hidden_continue), home.state.toast.message?.text)
    }

    @Test
    fun `hiding a news title stores it and leaves it out of the row, the counts and Discover`() {
        val home = Home()
        home.state.homeArea = HomeArea.News
        home.state.news.onFocused("w1")
        home.state.showNewsOptions(home.news("w1"), discoverRow = null)

        home.chooseTitle(TitleOption.HideTitle)

        assertEquals(listOf("w1"), home.actions.hiddenNews)
        assertEquals(listOf("w2"), home.state.news.items.map { it.key })
        assertEquals(PendingFocus.Card("w2"), home.state.news.pendingFocus)
        assertEquals(1, home.state.newsGenres.choices.first { it.id == "comedy" }.count)
        assertFalse(home.state.discover.rowState(DISCOVER_ALL).items.any { it.key == "w1" })
        assertEquals(home.actions.string(R.string.tv_toast_hidden_title), home.state.toast.message?.text)
    }

    @Test
    fun `hiding the only title of a Discover row hands focus to the row now at its place`() {
        val home = Home()
        home.state.selectPage(TvPage.Discover)
        home.state.discover.onRowFocused("crime")
        home.state.discover.rowState("crime").onFocused("c1")
        home.state.showNewsOptions(home.news("c1"), discoverRow = "crime")

        home.chooseTitle(TitleOption.HideTitle)

        assertFalse(home.state.discover.rows.any { it.id == "crime" })
        assertEquals(PendingFocus.Card("drama"), home.state.discover.pendingFocus)
    }

    @Test
    fun `the genre filter in a news card's options opens the News row's panel`() {
        val home = Home()
        home.state.showNewsOptions(home.news("w1"), discoverRow = null)

        home.chooseTitle(TitleOption.GenreFilter)

        assertNull(home.state.titleOptions)
        assertEquals(FilterPanel.News(null), home.state.filters.panel)
    }

    @Test
    fun `resume, the service's app and opening a news title keep focus on the title`() {
        val home = Home()
        home.state.showContinueOptions(home.continueCard("n2"))
        home.chooseTitle(TitleOption.OpenApp)
        assertEquals(listOf(NETFLIX), home.actions.launched)
        assertFocusOn(home.state.row.requesterFor("n2"), home)

        home.state.showContinueOptions(home.continueCard("n2"))
        home.chooseTitle(TitleOption.Resume)
        assertEquals(listOf("n2"), home.actions.resumed)

        home.state.showNewsOptions(home.news("w2"), discoverRow = null)
        home.chooseTitle(TitleOption.OpenIn)
        assertEquals(listOf("w2"), home.actions.openedNews)
        assertFocusOn(home.state.news.requesterFor("w2"), home)
    }

    @Test
    fun `Back closes a title's options and returns focus to the title`() {
        val home = Home()
        home.state.showNewsOptions(home.news("c1"), discoverRow = "crime")

        home.state.onBack()

        assertNull(home.state.titleOptions)
        assertFocusOn(home.state.discover.rowState("crime").requesterFor("c1"), home)
    }

    @Test
    fun `hiding a title a refresh already took away drops the row's claim and sends focus to its neighbour`() {
        val home = Home()
        home.state.row.onFocused("j1")
        home.state.showContinueOptions(home.continueCard("j1"))
        home.refreshContinue(home.titles.filter { it.key != "j1" })

        home.chooseTitle(TitleOption.HideContinue)

        assertNull(home.state.row.pendingFocus)
        assertFalse(home.state.row.hasFocus)
        assertFocusOn(home.state.row.requesterFor("n2"), home)
        home.refreshContinue(home.titles.filter { it.key != "j1" && it.key != "n2" })
        assertNull(home.state.row.pendingFocus)
    }

    @Test
    fun `hiding a title from a row a refresh already emptied sends focus to the dock`() {
        val home = Home()
        home.state.row.onFocused("j1")
        home.state.showContinueOptions(home.continueCard("j1"))
        home.refreshContinue(emptyList())

        home.chooseTitle(TitleOption.HideContinue)

        assertFalse(home.state.row.hasFocus)
        assertFocusOn(home.state.dock.requesterFor(NETFLIX), home)
    }

    @Test
    fun `hiding the last Continue title, the only one of the filtered service, sends focus to the dock`() {
        val home = Home()
        home.refreshContinue(listOf(home.continueCard("n1"), home.continueCard("j2")))
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.refreshContinue(listOf(home.continueCard("j2")))
        home.state.row.onFocused("j2")
        home.state.showContinueOptions(home.continueCard("j2"))

        home.chooseTitle(TitleOption.HideContinue)

        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertTrue(home.state.row.cardKeys.isEmpty())
        assertEquals(PendingFocus.Away, home.state.row.pendingFocus)
        assertSame(home.state.dock.requesterFor(NETFLIX), home.state.homeRowAway)
        assertNotSame(home.state.header.entryFor(TvPage.Home), home.state.homeRowAway)
    }

    @Test
    fun `a refresh that takes the chosen service away while the panel is open falls back to all, Back stays there`() {
        val home = Home()
        home.state.filters.open(FilterRow.Continue)
        home.state.filters.step(2)
        assertEquals(ContinueFilter.Service(JELLYFIN), home.state.row.filter)

        home.refreshContinue(home.titles.filter { it.packageName != JELLYFIN })

        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertEquals(FilterPanel.Continue(ContinueFilter.All), home.state.filters.panel)
        assertEquals(0, home.state.filters.selectedIndex())
        assertFalse(home.state.row.filterOptions.any { it.filter == ContinueFilter.Service(JELLYFIN) })
        home.state.onBack()
        assertNull(home.state.filters.panel)
        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertFocusOn(home.state.row.filterRequester, home)
    }

    @Test
    fun `a panel opened on a service that a refresh takes away cannot bring it back, Back leaves all titles`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.state.filters.open(FilterRow.Continue)

        home.refreshContinue(home.titles.filter { it.packageName != JELLYFIN })

        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertEquals(0, home.state.filters.selectedIndex())
        home.state.filters.step(1)
        assertEquals(ContinueFilter.Service(NETFLIX), home.state.row.filter)
        home.state.onBack()
        assertNull(home.state.filters.panel)
        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertEquals(listOf("n1", "n2"), home.state.row.cardKeys)
        assertFocusOn(home.state.row.filterRequester, home)
    }

    @Test
    fun `a MAIN intent reaching the running screen counts as Home, any other is ignored`() {
        val home = Home()
        home.state.row.applyFilter(ContinueFilter.Service(JELLYFIN))
        home.state.selectPage(TvPage.Apps)

        home.state.onNewIntent("android.intent.action.VIEW", atMillis = 0L)
        home.state.onNewIntent(null, atMillis = 1_000L)

        assertEquals(TvPage.Apps, home.state.page)
        assertEquals(ContinueFilter.Service(JELLYFIN), home.state.row.filter)
        home.state.onNewIntent("android.intent.action.MAIN", atMillis = 2_000L)
        assertEquals(TvPage.Home, home.state.page)
        assertEquals(ContinueFilter.All, home.state.row.filter)
        assertFocusOn(home.state.row.requesterFor("n1"), home)
    }

    private fun assertFocusOn(expected: FocusRequester, home: Home) {
        assertSame(expected, home.state.focus.pending?.requester)
    }

    private class Home {
        val apps = mutableStateOf<List<TvApp>?>(listOf(TvApp(NETFLIX, "$NETFLIX.Main", "Netflix", 0L)))
        val stored = mutableStateOf<StoredDock?>(StoredDock(listOf(NETFLIX)))
        val actions = Actions()
        val state =
            TvHomeState(apps, stored, actions, mutableStateOf(TvPage.Home), mutableStateOf(NewsKeyStatus.Usable))
        val titles = listOf(
            continueItem("n1", NETFLIX, "Netflix"),
            continueItem("j1", JELLYFIN, "Jellyfin"),
            continueItem("n2", NETFLIX, "Netflix"),
            continueItem("j2", JELLYFIN, "Jellyfin"),
        )
        val newsItems = listOf(item("w1", "comedy"), item("w2", "comedy", "drama"), item("c1", "crime"))

        init {
            state.grid.accept(apps.value.orEmpty())
            state.syncDock()
            state.row.accept(ContinueState.Items(titles), permanentlyDenied = false)
            state.feed.accept(NewsInput(newsItems))
        }

        fun continueCard(key: String): ContinueItem = titles.first { it.key == key }

        fun news(key: String): NewsItem = newsItems.first { it.key == key }

        // Watch Next read anew while a panel holds focus, so the row believes it has none.
        fun refreshContinue(items: List<ContinueItem>) {
            state.row.accept(ContinueState.Items(items), permanentlyDenied = false)
        }

        fun onContinueFilterCard() {
            state.homeArea = HomeArea.Continue
            state.row.onFilterFocused()
            state.row.hasFocus = true
        }

        fun chooseTitle(option: TitleOption) {
            val request = requireNotNull(state.titleOptions)
            assertTrue(option in request.options)
            state.chooseTitle(request, option)
        }
    }

    private class Actions : HomeActions {
        val launched = mutableListOf<String>()
        val resumed = mutableListOf<String>()
        val openedNews = mutableListOf<String>()
        val hiddenContinue = mutableListOf<String>()
        val hiddenNews = mutableListOf<String>()
        val newsFilters = mutableListOf<String?>()

        override fun launchApp(packageName: String): Relaunch? = startedIf(launched.add(packageName))

        override fun openStoreSearch(): Relaunch? = started()

        override fun editDock(edit: (List<String>) -> List<String>) = Unit

        override fun open(routes: List<SystemRoute>): SystemRoute? = routes.first()

        override fun profile(): ProfileInfo = ProfileInfo(canSwitch = true)

        override fun setAccent(rgb: Int) = Unit

        override fun setNewsKey(key: String, done: (Boolean) -> Unit) = done(true)

        override fun clearNewsKey(done: (Boolean) -> Unit) = done(true)

        override fun setNewsGenre(genre: String?) = Unit

        override fun setNewsCountry(country: String?, refresh: Boolean) = Unit

        override fun setInputsRow(on: Boolean) = Unit

        override fun launchInput(input: TvInput): Relaunch? = null

        override fun openNews(item: NewsItem): Relaunch? = startedIf(openedNews.add(item.key))

        override fun openContinue(item: ContinueItem): Relaunch? = startedIf(resumed.add(item.key))

        override fun hideContinue(item: ContinueItem) {
            hiddenContinue += item.key
        }

        override fun hideNews(showId: String) {
            hiddenNews += showId
        }

        override fun setNewsFilter(choice: String?) {
            newsFilters += choice
        }

        override fun string(id: Int, vararg args: Any): String = "$id${args.joinToString(prefix = ":")}"

        override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
    }
}
