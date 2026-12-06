package app.cue.launcher.tv.home

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.R
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.DISCOVER_ALL
import app.cue.launcher.tv.news.DiscoverRowData
import app.cue.launcher.tv.news.NewsGenre
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.item
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NewsStateTest {

    @Test
    fun `the detail reveals its description and backdrop only after the dwell on the same card`() {
        val dwell = NewsDwell()

        dwell.follow("a")
        assertFalse(dwell.revealedFor("a"))
        dwell.elapsed("a")
        assertTrue(dwell.revealedFor("a"))
    }

    @Test
    fun `moving on before the dwell ends shows nothing, and a late dwell of the old card changes nothing`() {
        val dwell = NewsDwell()
        dwell.follow("a")

        dwell.follow("b")
        dwell.elapsed("a")

        assertFalse(dwell.revealedFor("a"))
        assertFalse(dwell.revealedFor("b"))
    }

    @Test
    fun `leaving the news drops the reveal, and coming back starts the dwell anew`() {
        val dwell = NewsDwell()
        dwell.follow("a")
        dwell.elapsed("a")

        dwell.follow(null)
        assertFalse(dwell.revealedFor(null))
        dwell.follow("a")

        assertFalse(dwell.revealedFor("a"))
    }

    @Test
    fun `a card the dwell revealed is not revealed for the next one before its own dwell`() {
        val dwell = NewsDwell()
        dwell.follow("a")
        dwell.elapsed("a")

        assertFalse(dwell.revealedFor("b"))
    }

    @Test
    fun `a refresh that adds a card in front keeps focus on the same title`() {
        val row = NewsRowState()
        row.accept(items("a", "b", "c"))
        row.onFocused("b")
        row.hasFocus = true

        row.accept(items("new", "a", "b", "c"))

        assertEquals("b", row.rememberedKey)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `a focused title that dropped out hands focus to its neighbour, an emptied row back up`() {
        val row = NewsRowState()
        row.accept(items("a", "b", "c"))
        row.onFocused("b")
        row.hasFocus = true

        row.accept(items("a", "c"))
        assertEquals(PendingFocus.Card("c"), row.pendingFocus)
        row.onPendingFocusHandled()

        row.accept(emptyList())
        assertEquals(PendingFocus.Away, row.pendingFocus)
        assertFalse(row.hasFocus)
    }

    @Test
    fun `another genre starts the row at its first card, a refresh in the same genre does not`() {
        val row = NewsRowState()
        row.accept(items("a", "b", "c"), genre = "comedy")
        row.onFocused("c")

        row.accept(items("x", "a", "b", "c"), genre = "comedy")
        assertEquals("c", row.rememberedKey)

        row.accept(items("d", "c"), genre = "drama")
        assertEquals("d", row.rememberedKey)
    }

    @Test
    fun `another genre with focus in the row moves focus to its first card`() {
        val row = NewsRowState()
        row.accept(items("a", "b", "c"), genre = "comedy")
        row.onFocused("b")
        row.hasFocus = true

        row.accept(items("d", "b"), genre = "drama")

        assertEquals("d", row.rememberedKey)
        assertEquals(PendingFocus.Card("d"), row.pendingFocus)
        assertTrue(row.hasFocus)
    }

    @Test
    fun `another genre that leaves the same cards still starts the row anew`() {
        val row = NewsRowState()
        row.accept(items("a", "b", "c"), genre = "comedy")
        row.onFocused("c")
        row.hasFocus = true

        row.accept(items("a", "b", "c"), genre = "drama")

        assertEquals("a", row.rememberedKey)
        assertEquals(PendingFocus.Card("a"), row.pendingFocus)
    }

    @Test
    fun `another genre without focus in the row moves no focus`() {
        val row = NewsRowState()
        row.accept(items("a", "b"), genre = "comedy")
        row.onFocused("b")

        row.accept(items("c", "b"), genre = "drama")

        assertEquals("c", row.rememberedKey)
        assertNull(row.pendingFocus)
    }

    @Test
    fun `a News row emptied under focus by a turned-down key sends focus to the dock, not into the void`() {
        val home = Home(usable = true)
        home.news(items("a", "b"))
        home.state.homeArea = HomeArea.News
        home.state.news.onFocused("b")
        home.state.news.hasFocus = true

        home.state.news.accept(emptyList())

        // The row is gone from Home, so the hand-off must outlive it until HomePage carries it out.
        assertFalse(home.state.newsMode)
        assertEquals(PendingFocus.Away, home.state.news.pendingFocus)
        assertEquals(Anchor(AnchorArea.Dock, YOUTUBE), home.state.anchor())
        home.state.news.accept(emptyList())
        assertEquals(PendingFocus.Away, home.state.news.pendingFocus)
    }

    @Test
    fun `Discover emptied under focus hands focus out to the header`() {
        val discover = DiscoverState()
        discover.accept(listOf(rowData(DISCOVER_ALL), rowData("comedy")))
        discover.onRowFocused("comedy")
        discover.hasFocus = true

        discover.accept(emptyList())

        assertNull(discover.activeRowId)
        assertEquals(PendingFocus.Away, discover.pendingFocus)
        assertFalse(discover.hasFocus)
    }

    @Test
    fun `Discover forgets a row that vanished, so its return starts at the first card`() {
        val discover = DiscoverState()
        discover.accept(listOf(rowData(DISCOVER_ALL), rowData("comedy")))
        discover.rowState("comedy").onFocused("b")

        discover.accept(listOf(rowData(DISCOVER_ALL)))
        discover.accept(listOf(rowData(DISCOVER_ALL), rowData("comedy")))

        assertEquals("a", discover.rowState("comedy").rememberedKey)
    }

    @Test
    fun `Discover keeps the active row across a refresh and hands a vanished one to the row at its place`() {
        val discover = DiscoverState()
        discover.accept(listOf(rowData(DISCOVER_ALL), rowData("comedy"), rowData("drama")))
        discover.onRowFocused("comedy")
        discover.hasFocus = true

        discover.accept(listOf(rowData("crime"), rowData(DISCOVER_ALL), rowData("comedy"), rowData("drama")))
        assertEquals("comedy", discover.activeRowId)
        assertNull(discover.pendingFocus)

        discover.accept(listOf(rowData(DISCOVER_ALL), rowData("drama")))
        assertEquals("drama", discover.activeRowId)
        assertEquals(PendingFocus.Card("drama"), discover.pendingFocus)
    }

    @Test
    fun `the Discover tab lands on the first row's first card`() {
        val home = Home(usable = true)
        home.news(items("a", "b"))
        home.state.discover.rowState(DISCOVER_ALL).onFocused("b")

        home.state.selectPage(TvPage.Discover)

        assertEquals(TvPage.Discover, home.state.page)
        assertEquals(DISCOVER_ALL, home.state.discover.activeRowId)
        assertFocusOn(home.state.discover.rowState(DISCOVER_ALL).requesterFor("a"), home)
    }

    @Test
    fun `back from the header on Discover returns to the active row's card`() {
        val home = Home(usable = true)
        home.news(items("a", "b"))
        home.state.selectPage(TvPage.Discover)
        home.state.discover.onRowFocused("comedy")
        home.state.discover.rowState("comedy").onFocused("b")
        home.state.headerHasFocus = true

        assertEquals(Anchor(AnchorArea.Discover, "comedy"), home.state.ghost)
        home.state.onBack()

        assertFocusOn(home.state.discover.rowState("comedy").requesterFor("b"), home)
    }

    @Test
    fun `News mode holds only on Home, in the News row, while it has cards`() {
        val home = Home(usable = true)
        home.news(items("a"))
        home.state.homeArea = HomeArea.News

        assertTrue(home.state.newsMode)
        assertNull(homeCollapsedOf(home.state, permanentlyDenied = false, home.actions))
        assertNull(heroContentOf(home.state, permanentlyDenied = false, home.actions))

        home.state.news.accept(emptyList())
        assertFalse(home.state.newsMode)
    }

    @Test
    fun `the News row's anchor is its remembered card`() {
        val home = Home(usable = true)
        home.news(items("a", "b"))
        home.state.news.onFocused("b")
        home.state.homeArea = HomeArea.News

        assertEquals(Anchor(AnchorArea.News, "b"), home.state.anchor())
    }

    @Test
    fun `a rejected key counts as none, and Discover says it must be entered again`() {
        val home = Home(usable = false, status = NewsKeyStatus.Rejected)
        home.state.selectPage(TvPage.Discover)

        assertEquals(false, home.state.hasNewsKey)
        assertFocusOn(home.state.discoverEntry, home)
        val hero = requireNotNull(heroContentOf(home.state, permanentlyDenied = false, home.actions))
        assertEquals(home.actions.string(R.string.tv_discover_key_rejected_title), hero.title)
    }

    @Test
    fun `with a key and nothing cached Discover says nothing new yet, without a button to focus`() {
        val home = Home(usable = true)
        home.state.selectPage(TvPage.Discover)

        val hero = requireNotNull(heroContentOf(home.state, permanentlyDenied = false, home.actions))
        assertEquals(home.actions.string(R.string.tv_discover_empty_title), hero.title)
        assertNull(home.state.focus.pending)
    }

    @Test
    fun `OK on a title that cannot be opened says so`() {
        val home = Home(usable = true)
        home.actions.opens = false

        home.state.openNews(item("a"))

        assertEquals(home.actions.string(R.string.tv_toast_open_failed), home.state.toast.message?.text)
    }

    @Test
    fun `choosing a genre stores it and goes back to the settings`() {
        val home = Home(usable = true)
        home.state.openSettings(PanelReturn.Settings, SettingsPage.Genre)

        home.state.chooseGenre("drama")

        assertEquals(listOf<String?>("drama"), home.actions.genres)
        assertEquals(SettingsPage.Main, (home.state.panel as HeaderPanel.Settings).page)
    }

    @Test
    fun `Back on the genre page goes back to the settings`() {
        val home = Home(usable = true)
        home.state.openSettings(PanelReturn.Settings, SettingsPage.Genre)

        home.state.onBack()

        assertEquals(SettingsPage.Main, (home.state.panel as HeaderPanel.Settings).page)
    }

    private fun assertFocusOn(expected: FocusRequester, home: Home) {
        assertSame(expected, home.state.focus.pending?.requester)
    }

    private fun items(vararg keys: String): List<NewsItem> = keys.map { item(it, "comedy") }

    private fun rowData(id: String, keys: List<String> = listOf("a", "b")) = DiscoverRowData(
        id = id,
        genre = if (id == DISCOVER_ALL) null else NewsGenre(id, id),
        items = keys.map { item(it, id) },
    )

    private class Home(
        usable: Boolean,
        status: NewsKeyStatus = if (usable) NewsKeyStatus.Usable else NewsKeyStatus.Unset,
    ) {
        val apps = mutableStateOf<List<TvApp>?>(listOf(TvApp(YOUTUBE, "$YOUTUBE.Main", "YouTube", 0L)))
        val stored = mutableStateOf<StoredDock?>(StoredDock(listOf(YOUTUBE)))
        val actions = Actions()
        val state = TvHomeState(apps, stored, actions, mutableStateOf(TvPage.Home), mutableStateOf(status))

        init {
            state.grid.accept(apps.value.orEmpty())
            state.syncDock()
            state.row.accept(ContinueState.Items(listOf(continueItem("c1"))), permanentlyDenied = false)
        }

        fun news(items: List<NewsItem>) {
            state.news.accept(items)
            state.discover.accept(
                listOf(
                    DiscoverRowData(DISCOVER_ALL, null, items),
                    DiscoverRowData("comedy", NewsGenre("comedy", "Komedie"), items),
                ),
            )
        }
    }

    private class Actions : HomeActions {
        var opens = true
        val genres = mutableListOf<String?>()

        override fun launchApp(packageName: String): Relaunch? = started()

        override fun openStoreSearch(): Relaunch? = started()

        override fun editDock(edit: (List<String>) -> List<String>) = Unit

        override fun open(routes: List<SystemRoute>): SystemRoute? = routes.first()

        override fun profile(): ProfileInfo = ProfileInfo(canSwitch = true)

        override fun setAccent(rgb: Int) = Unit

        override fun setNewsKey(key: String, done: (Boolean) -> Unit) = done(true)

        override fun clearNewsKey(done: (Boolean) -> Unit) = done(true)

        override fun setNewsGenre(genre: String?) {
            genres += genre
        }

        override fun setNewsCountry(country: String?, refresh: Boolean) = Unit

        override fun setInputsRow(on: Boolean) = Unit

        override fun launchInput(input: TvInput): Relaunch? = null

        override fun openNews(item: NewsItem): Relaunch? = startedIf(opens)

        override fun openContinue(item: ContinueItem): Relaunch? = started()

        override fun hideContinue(item: ContinueItem) = Unit

        override fun hideNews(showId: String) = Unit

        override fun setNewsFilter(choice: String?) = Unit

        override fun string(id: Int, vararg args: Any): String = "$id${args.joinToString(prefix = ":")}"

        override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
    }

    private companion object {
        const val YOUTUBE = "com.google.android.youtube.tv"

        fun continueItem(key: String) = ContinueItem(
            key = key,
            packageName = YOUTUBE,
            serviceLabel = null,
            title = key,
            seasonNumber = null,
            episodeNumber = null,
            imageUri = null,
            intentUri = null,
            positionMillis = null,
            durationMillis = null,
            lastEngagementMillis = 0,
        )
    }
}
