package app.cue.launcher.tv.home

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.home.RowFiltersTest.Companion.JELLYFIN
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.item
import app.cue.launcher.tv.scenes.ManualChoice
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute

// A whole screen for the tests that walk it with the remote: four titles in Continue (Netflix and
// Jellyfin by turns), Netflix and YouTube in the dock and the grid, and two comedies, one also a
// drama, and a crime title in News and Discover. The focus helpers do what the composables' focus
// callbacks would; land() lets the focus the state asked for arrive.
class LauncherHome {
    internal val actions = Actions()
    internal val look = mutableStateOf(HomeLook())
    internal val state = TvHomeState(
        mutableStateOf(listOf(NETFLIX, YOUTUBE).map { TvApp(it, "$it.Main", it, 0L) }),
        mutableStateOf(StoredDock(listOf(NETFLIX, YOUTUBE))),
        actions,
        mutableStateOf(TvPage.Home),
        mutableStateOf(NewsKeyStatus.Usable),
        NoNotifications,
        object : SceneSource {
            override val look: HomeLook get() = this@LauncherHome.look.value

            override fun switchOn(sceneId: String, choice: ManualChoice) = Unit

            override fun switchOff(sceneId: String) = Unit

            override fun delete(sceneId: String) = Unit
        },
    )
    val titles = listOf(
        continueItem("n1", NETFLIX, "Netflix"),
        continueItem("j1", JELLYFIN, "Jellyfin"),
        continueItem("n2", NETFLIX, "Netflix"),
        continueItem("j2", JELLYFIN, "Jellyfin"),
    )
    val newsItems = listOf(item("w1", "comedy"), item("w2", "comedy", "drama"), item("c1", "crime"))

    init {
        state.grid.accept(state.installedApps.orEmpty())
        state.syncDock()
        state.acceptContinue(ContinueState.Items(titles), permanentlyDenied = false, hidden = emptyMap())
        state.feed.accept(NewsInput(newsItems))
    }

    internal fun app(packageName: String): TvApp = state.installed.getValue(packageName)

    fun title(key: String): ContinueItem = titles.first { it.key == key }

    fun news(key: String): NewsItem = newsItems.first { it.key == key }

    fun focusContinue(key: String) {
        state.homeArea = HomeArea.Continue
        state.row.onFocused(key)
        only(state.row)
    }

    fun focusContinueFilter() {
        state.homeArea = HomeArea.Continue
        state.row.onFilterFocused()
        only(state.row)
    }

    fun focusDock(key: String) {
        state.homeArea = HomeArea.Dock
        state.dock.onFocused(key)
        only(dock = true)
    }

    fun focusNews(key: String) {
        state.homeArea = HomeArea.News
        state.news.onFocused(key)
        only(state.news)
    }

    fun focusNewsFilter() {
        state.homeArea = HomeArea.News
        state.news.onFilterFocused()
        only(state.news)
    }

    fun focusInput(key: String) {
        state.homeArea = HomeArea.Inputs
        state.inputs.onFocused(key)
        only(state.inputs)
    }

    fun focusGrid(key: String) {
        state.grid.onFocused(key)
        only(grid = true)
    }

    fun focusDiscover(rowId: String, key: String) {
        state.discover.onRowFocused(rowId)
        state.discover.rowState(rowId).onFocused(key)
        only(discover = true)
    }

    // The focus the state asked for arrives where it was aimed.
    fun land() {
        val pending = state.focus.pending ?: return
        state.focus.done(pending)
        val target = pending.requester
        val discoverCard = state.discover.rows.firstNotNullOfOrNull { row ->
            val rowState = state.discover.rowState(row.id)
            row.items.firstOrNull { rowState.requesterFor(it.key) === target }?.let { row.id to it.key }
        }
        when {
            target === state.row.filterRequester -> focusContinueFilter()
            target === state.news.filterRequester -> focusNewsFilter()
            discoverCard != null && state.page == TvPage.Discover ->
                focusDiscover(discoverCard.first, discoverCard.second)
            else -> landOnHomeOrGrid(target)
        }
    }

    private fun landOnHomeOrGrid(target: FocusRequester) {
        state.row.content.keys.firstOrNull { state.row.requesterFor(it) === target }?.let(::focusContinue)
        state.dock.keys.firstOrNull { state.dock.requesterFor(it) === target }?.let(::focusDock)
        state.news.cardKeys.firstOrNull { state.news.requesterFor(it) === target }?.let(::focusNews)
        state.inputs.cardKeys.firstOrNull { state.inputs.requesterFor(it) === target }?.let(::focusInput)
        state.grid.apps.firstOrNull { state.grid.requesterFor(it.packageName) === target }
            ?.let { focusGrid(it.packageName) }
    }

    // Focus in one place: a Home row (owner), the dock, the grid or Discover.
    private fun only(
        owner: KeyedRowState? = null,
        dock: Boolean = false,
        grid: Boolean = false,
        discover: Boolean = false,
    ) {
        state.headerHasFocus = false
        state.row.hasFocus = owner === state.row
        state.news.hasFocus = owner === state.news
        state.inputs.hasFocus = owner === state.inputs
        state.dock.hasFocus = dock
        state.grid.hasFocus = grid
        state.discover.hasFocus = discover
    }

    // Every launch is recorded; a relaunch succeeds while relaunchWorks.
    internal inner class Actions : HomeActions {
        val launched = mutableListOf<String>()
        val relaunched = mutableListOf<String>()
        var relaunchWorks = true
        var inputLaunchWorks = true
        val countries = mutableListOf<Pair<String?, Boolean>>()
        val inputsRow = mutableListOf<Boolean>()

        private fun start(what: String): Relaunch {
            launched += what
            return Relaunch { relaunchWorks.also { if (it) relaunched += what } }
        }

        override fun launchApp(packageName: String): Relaunch = start(packageName)

        override fun openStoreSearch(): Relaunch = start(STORE)

        override fun editDock(edit: (List<String>) -> List<String>) = Unit

        override fun open(routes: List<SystemRoute>): SystemRoute? = routes.first().also { launched += it.name }

        override fun profile(): ProfileInfo = ProfileInfo(canSwitch = true)

        override fun setAccent(rgb: Int) = Unit

        override fun setNewsKey(key: String, done: (Boolean) -> Unit) = done(true)

        override fun clearNewsKey(done: (Boolean) -> Unit) = done(true)

        override fun setNewsGenre(genre: String?) = Unit

        override fun setNewsCountry(country: String?, refresh: Boolean) {
            countries += country to refresh
        }

        override fun setInputsRow(on: Boolean) {
            inputsRow += on
        }

        override fun launchInput(input: TvInput): Relaunch? = if (inputLaunchWorks) start(input.id) else null

        override fun openNews(item: NewsItem): Relaunch = start(item.key)

        override fun openContinue(item: ContinueItem): Relaunch = start(item.key)

        override fun hideContinue(item: ContinueItem) = Unit

        override fun hideNews(showId: String) = Unit

        override fun setNewsFilter(choice: String?) = Unit

        override fun string(id: Int, vararg args: Any): String = "$id${args.joinToString(prefix = ":")}"

        override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
    }

    companion object {
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val STORE = "store"
    }
}
