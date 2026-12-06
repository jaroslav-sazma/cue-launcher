package app.cue.launcher.tv.home

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.R
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TvHomeStateTest {

    @Test
    fun `Open from the grid panel launches the app and keeps focus on its tile`() {
        val home = Home()
        home.state.showGridOptions(home.app(DISNEY))

        home.state.choose(home.request(), AppOption.Launch)

        assertNull(home.state.options)
        assertEquals(listOf(DISNEY), home.actions.launched)
        assertFocusOn(home.state.grid.requesterFor(DISNEY), home)
    }

    @Test
    fun `Move from the dock panel starts move mode on the same tile`() {
        val home = Home()
        home.state.showDockOptions(home.app(YOUTUBE))

        home.state.choose(home.request(), AppOption.Move)

        assertEquals(YOUTUBE, home.state.dock.move?.packageName)
        assertFocusOn(home.state.dock.requesterFor(YOUTUBE), home)
    }

    @Test
    fun `Add to the dock appends the app to the stored dock and says so`() {
        val home = Home()
        home.state.showGridOptions(home.app(DISNEY))

        home.state.choose(home.request(), AppOption.AddToDock)
        home.actions.flush()

        assertEquals(listOf(NETFLIX, YOUTUBE, DISNEY), home.stored.value?.packages)
        assertEquals(home.actions.string(R.string.tv_toast_dock_added, DISNEY), home.state.toast.message?.text)
        assertFocusOn(home.state.grid.requesterFor(DISNEY), home)
    }

    @Test
    fun `Remove from the dock in its panel hands focus to the neighbour`() {
        val home = Home()
        home.state.showDockOptions(home.app(NETFLIX))

        home.state.choose(home.request(), AppOption.RemoveFromDock)
        home.actions.flush()

        assertEquals(listOf(YOUTUBE), home.stored.value?.packages)
        assertEquals(home.actions.string(R.string.tv_toast_dock_removed, NETFLIX), home.state.toast.message?.text)
        assertFocusOn(home.state.dock.requesterFor(YOUTUBE), home)
    }

    @Test
    fun `Remove from the dock in the grid panel keeps focus on the grid tile`() {
        val home = Home()
        home.state.showGridOptions(home.app(YOUTUBE))

        home.state.choose(home.request(), AppOption.RemoveFromDock)
        home.actions.flush()

        assertEquals(listOf(NETFLIX), home.stored.value?.packages)
        assertFocusOn(home.state.grid.requesterFor(YOUTUBE), home)
    }

    @Test
    fun `Add an app opens the Apps grid at its first app`() {
        val home = Home()
        home.state.showDockOptions(home.app(YOUTUBE))

        home.state.choose(home.request(), AppOption.AddApp)

        assertEquals(TvPage.Apps, home.state.page)
        assertFocusOn(home.state.grid.requesterFor(DISNEY), home)
    }

    @Test
    fun `Cancel closes the panel, changes nothing and keeps focus on the tile`() {
        val home = Home()
        home.state.showDockOptions(home.app(YOUTUBE))

        home.state.choose(home.request(), AppOption.Cancel)
        home.actions.flush()

        assertNull(home.state.options)
        assertEquals(listOf(NETFLIX, YOUTUBE), home.stored.value?.packages)
        assertNull(home.state.dock.move)
        assertFocusOn(home.state.dock.requesterFor(YOUTUBE), home)
    }

    @Test
    fun `two dock edits in a row both land, and an uninstalled entry is dropped with them`() {
        val home = Home(stored = listOf(NETFLIX, "uninstalled.app", YOUTUBE))
        home.state.showGridOptions(home.app(NETFLIX))
        home.state.choose(home.request(), AppOption.RemoveFromDock)
        home.state.showGridOptions(home.app(DISNEY))
        home.state.choose(home.request(), AppOption.AddToDock)

        home.actions.flush()

        assertEquals(listOf(YOUTUBE, DISNEY), home.stored.value?.packages)
    }

    @Test
    fun `Back closes an open panel and returns focus to its tile`() {
        val home = Home()
        home.state.showGridOptions(home.app(DISNEY))

        home.state.onBack()

        assertNull(home.state.options)
        assertFocusOn(home.state.grid.requesterFor(DISNEY), home)
    }

    @Test
    fun `Back in move mode cancels the move and stores nothing`() {
        val home = Home()
        home.state.dock.startMove(NETFLIX)
        home.state.dock.step(1)

        home.state.onBack()
        home.actions.flush()

        assertNull(home.state.dock.move)
        assertEquals(listOf(NETFLIX, YOUTUBE), home.stored.value?.packages)
        assertEquals(home.actions.string(R.string.tv_toast_move_cancelled), home.state.toast.message?.text)
    }

    @Test
    fun `Back from the header on Apps returns to the grid's remembered app`() {
        val home = Home()
        home.state.selectPage(TvPage.Apps)
        home.state.grid.onFocused(YOUTUBE)
        home.state.headerHasFocus = true

        home.state.onBack()

        assertEquals(TvPage.Apps, home.state.page)
        assertFocusOn(home.state.grid.requesterFor(YOUTUBE), home)
    }

    @Test
    fun `Back from the header on Apps never aims at an app that is gone`() {
        val home = Home()
        home.state.selectPage(TvPage.Apps)
        home.state.grid.onFocused(YOUTUBE)
        home.state.headerHasFocus = true
        home.uninstall(YOUTUBE)

        home.state.onBack()

        assertEquals(NETFLIX, home.state.grid.entryKey())
        assertFocusOn(home.state.grid.requesterFor(NETFLIX), home)
    }

    @Test
    fun `Back on another page goes Home`() {
        val home = Home()
        home.state.selectPage(TvPage.Apps)

        home.state.onBack()

        assertEquals(TvPage.Home, home.state.page)
        assertFocusOn(home.state.dock.requesterFor(NETFLIX), home)
    }

    @Test
    fun `Back from the header on Home returns to the dock's remembered tile`() {
        val home = Home()
        home.state.homeArea = HomeArea.Dock
        home.state.dock.onFocused(YOUTUBE)
        home.state.headerHasFocus = true

        home.state.onBack()

        assertFocusOn(home.state.dock.requesterFor(YOUTUBE), home)
    }

    @Test
    fun `an app removed from the dock in the Apps grid leaves the dock reachable from Home`() {
        val home = Home()
        home.state.homeArea = HomeArea.Dock
        home.state.dock.onFocused(YOUTUBE)
        home.state.selectPage(TvPage.Apps)
        home.state.showGridOptions(home.app(YOUTUBE))
        home.state.choose(home.request(), AppOption.RemoveFromDock)
        home.actions.flush()
        home.state.onBack()
        home.state.headerHasFocus = true

        home.state.onBack()

        val entry = home.state.dock.entryKey()
        assertTrue(entry in home.state.dock.keys)
        assertEquals(DOCK_ALL_APPS_KEY, entry)
        assertFocusOn(home.state.dock.requesterFor(entry), home)
    }

    @Test
    fun `leaving the screen with a panel open closes it and returns focus to its tile`() {
        val home = Home()
        home.state.showDockOptions(home.app(YOUTUBE))

        home.state.onStop()

        assertNull(home.state.options)
        assertFocusOn(home.state.dock.requesterFor(YOUTUBE), home)
    }

    @Test
    fun `leaving the screen in move mode cancels the move`() {
        val home = Home()
        home.state.dock.startMove(NETFLIX)
        home.state.dock.step(1)

        home.state.onStop()
        home.actions.flush()

        assertNull(home.state.dock.move)
        assertEquals(listOf(NETFLIX, YOUTUBE), home.stored.value?.packages)
    }

    @Test
    fun `leaving the screen with nothing open moves no focus`() {
        val home = Home()

        home.state.onStop()

        assertNull(home.state.focus.pending)
    }

    @Test
    fun `OK in move mode stores the new order and says so`() {
        val home = Home()
        home.state.dock.startMove(NETFLIX)
        home.state.dock.step(1)

        home.state.saveMove()
        home.actions.flush()

        assertNull(home.state.dock.move)
        assertEquals(listOf(YOUTUBE, NETFLIX), home.stored.value?.packages)
        assertEquals(home.actions.string(R.string.tv_toast_dock_saved), home.state.toast.message?.text)
    }

    @Test
    fun `the page a configuration change saved is the one the screen comes back to`() {
        val home = Home(page = TvPage.Apps)

        assertEquals(TvPage.Apps, home.state.page)
        assertSame(home.state.grid.requesterFor(DISNEY), home.state.initialTarget())
    }

    @Test
    fun `the hero says nothing while focus is in the dock, except in move mode`() {
        val home = Home()
        home.state.homeArea = HomeArea.Dock

        listOf(NETFLIX, DOCK_ALL_APPS_KEY).forEach { key ->
            home.state.dock.onFocused(key)
            assertNull(heroContentOf(home.state, permanentlyDenied = false, home.actions)) { key }
        }

        home.state.dock.startMove(NETFLIX)
        assertEquals(
            home.actions.string(R.string.tv_dock_move_kicker),
            heroContentOf(home.state, permanentlyDenied = false, home.actions)?.kicker,
        )
    }

    @Test
    fun `the Apps page keeps its hero`() {
        val home = Home(page = TvPage.Apps)

        home.state.grid.onFocused(DISNEY)

        assertEquals(DISNEY, heroContentOf(home.state, permanentlyDenied = false, home.actions)?.title)
    }

    @Test
    fun `Home's layout collapses exactly when its hero has nothing to say`() {
        val home = Home()
        home.state.row.accept(ContinueState.Items(listOf(continueItem(CARD))), permanentlyDenied = false)
        home.state.row.onFocused(CARD)

        assertEquals(false, home.collapsed())

        home.state.homeArea = HomeArea.Dock
        assertEquals(true, home.collapsed())

        home.state.dock.startMove(NETFLIX)
        assertEquals(false, home.collapsed())
    }

    @Test
    fun `Home's layout stays put while the row is loading and whatever page is shown`() {
        val home = Home()
        home.state.homeArea = HomeArea.Dock

        assertNull(home.collapsed())

        home.state.row.accept(ContinueState.Items(emptyList()), permanentlyDenied = false)
        home.state.selectPage(TvPage.Apps)
        assertEquals(true, home.collapsed())
    }

    @Test
    fun `going Home sets the area focus is about to land in`() {
        val home = Home()
        home.state.row.accept(ContinueState.Items(listOf(continueItem(CARD))), permanentlyDenied = false)
        home.state.homeArea = HomeArea.Dock
        home.state.selectPage(TvPage.Apps)

        home.state.selectPage(TvPage.Home)

        assertEquals(HomeArea.Continue, home.state.homeArea)
        assertFocusOn(home.state.row.requesterFor(CARD), home)
    }

    @Test
    fun `up from the content lands on the active tab on every page`() {
        val header = Home().state.header

        TvPage.entries.forEach { page -> assertSame(header.tab(page), header.entryFor(page)) { page.name } }
    }

    private fun assertFocusOn(expected: FocusRequester, home: Home) {
        assertSame(expected, home.state.focus.pending?.requester)
    }

    private class Home(stored: List<String> = listOf(NETFLIX, YOUTUBE), page: TvPage = TvPage.Home) {
        val apps = mutableStateOf<List<TvApp>?>(listOf(DISNEY, NETFLIX, YOUTUBE).map(::tvApp))
        val stored = mutableStateOf<StoredDock?>(StoredDock(stored))
        val actions = FakeActions(this.stored)
        val state = TvHomeState(apps, this.stored, actions, mutableStateOf(page))

        init {
            sync()
        }

        fun app(packageName: String): TvApp = apps.value.orEmpty().first { it.packageName == packageName }

        fun request(): OptionsRequest = requireNotNull(state.options)

        fun collapsed(): Boolean? = homeCollapsedOf(state, permanentlyDenied = false, actions)

        fun uninstall(packageName: String) {
            apps.value = apps.value.orEmpty().filterNot { it.packageName == packageName }
            sync()
        }

        // What the screen's effects do once a frame has passed.
        fun sync() {
            state.grid.accept(apps.value.orEmpty())
            state.syncDock()
        }

        // The store applies the queued edits one after another, each to what the previous one wrote.
        inner class FakeActions(private val store: MutableState<StoredDock?>) : HomeActions {
            val launched = mutableListOf<String>()
            private val edits = mutableListOf<(List<String>) -> List<String>>()

            override fun launchApp(packageName: String): Relaunch? = startedIf(launched.add(packageName))

            override fun openStoreSearch(): Relaunch? = started()

            override fun editDock(edit: (List<String>) -> List<String>) {
                edits += edit
            }

            override fun open(routes: List<SystemRoute>): SystemRoute? = routes.first()

            override fun profile(): ProfileInfo = ProfileInfo(canSwitch = true)

            override fun setAccent(rgb: Int) = Unit

            override fun setNewsKey(key: String, done: (Boolean) -> Unit) = done(true)

            override fun clearNewsKey(done: (Boolean) -> Unit) = done(true)

            override fun setNewsGenre(genre: String?) = Unit

            override fun setNewsCountry(country: String?, refresh: Boolean) = Unit

            override fun setInputsRow(on: Boolean) = Unit

            override fun launchInput(input: TvInput): Relaunch? = null

            override fun openNews(item: NewsItem): Relaunch? = started()

            override fun openContinue(item: ContinueItem): Relaunch? = started()

            override fun hideContinue(item: ContinueItem) = Unit

            override fun hideNews(showId: String) = Unit

            override fun setNewsFilter(choice: String?) = Unit

            fun flush() {
                edits.forEach { edit -> store.value = StoredDock(edit(store.value?.packages.orEmpty())) }
                edits.clear()
                sync()
            }

            override fun string(id: Int, vararg args: Any): String = "$id${args.joinToString(prefix = ":")}"

            override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
        }
    }

    private companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val DISNEY = "com.disney.disneyplus"
        const val CARD = "card"

        fun tvApp(packageName: String) = TvApp(packageName, "$packageName.Main", packageName, 0L)

        fun continueItem(key: String) = ContinueItem(
            key = key,
            packageName = NETFLIX,
            serviceLabel = null,
            title = key,
            seasonNumber = null,
            episodeNumber = null,
            imageUri = null,
            intentUri = null,
            positionMillis = null,
            durationMillis = null,
            lastEngagementMillis = 0L,
        )
    }
}
