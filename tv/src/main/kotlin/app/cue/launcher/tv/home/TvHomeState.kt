package app.cue.launcher.tv.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.R
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.apps.addedToDock
import app.cue.launcher.tv.apps.placedAt
import app.cue.launcher.tv.apps.removedFromDock
import app.cue.launcher.tv.apps.visibleDock
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.GenreChoice
import app.cue.launcher.tv.news.NewsCatalog
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.catalogCountryOf
import app.cue.launcher.tv.news.code
import app.cue.launcher.tv.scenes.HomeRows
import app.cue.launcher.tv.scenes.SceneState
import app.cue.launcher.tv.scenes.homeRowsOf
import app.cue.launcher.tv.scenes.sceneNewsGenre
import app.cue.launcher.tv.scenes.shownDock
import app.cue.launcher.tv.settings.LicenseNotice
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.settings.normalizedNewsKey
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute
import app.cue.launcher.tv.system.manageProfilesRoutes
import app.cue.launcher.tv.system.searchRoutes
import app.cue.launcher.tv.system.switchProfileRoutes

enum class HomeArea { Continue, Dock, News, Inputs }

// What the screen asks of the system, kept behind an interface so the state below holds no context.
// A launch returns what starts it again, or null when nothing started, for the caller to say so.
internal interface HomeActions : TextResources, TitleActions, InputActions {
    fun launchApp(packageName: String): Relaunch?

    fun openStoreSearch(): Relaunch?

    // edit gets the stored dock and returns the one to store, inside a single read-modify-write.
    fun editDock(edit: (List<String>) -> List<String>)

    // The route that opened, or null when none did.
    fun open(routes: List<SystemRoute>): SystemRoute?

    fun profile(): ProfileInfo

    fun setAccent(rgb: Int)

    // done tells whether the key was sealed and stored.
    fun setNewsKey(key: String, done: (Boolean) -> Unit)

    // done tells whether the key was removed from the store.
    fun clearNewsKey(done: (Boolean) -> Unit)

    // A genre id, NEWS_ALL_GENRES, or null for the profile's default.
    fun setNewsGenre(genre: String?)

    // A country code, or null to follow the TV's; refresh when the catalogue that applies changes.
    fun setNewsCountry(country: String?, refresh: Boolean)
}

// What the Inputs row asks of the system and the store.
internal interface InputActions {
    fun setInputsRow(on: Boolean)

    fun launchInput(input: TvInput): Relaunch?
}

// What the titles in the rows ask of the system.
internal interface TitleActions {
    fun openNews(item: NewsItem): Relaunch?

    fun openContinue(item: ContinueItem): Relaunch?

    // Kept in the launcher only: another app's Watch Next rows cannot be deleted.
    fun hideContinue(item: ContinueItem)

    fun hideNews(showId: String)

    // The News row's choice, see NewsFeed.choice.
    fun setNewsFilter(choice: String?)
}

// The genres the cards carry, the default stored in the settings, the genre the News row shows and
// the default it falls back to (null is all genres for both). A scene's genre takes the default's
// place; baseDefault is what the settings' own choice comes to.
@Immutable
data class NewsGenres(
    val choices: List<GenreChoice> = emptyList(),
    val stored: String? = null,
    val applied: String? = null,
    val total: Int = 0,
    val default: String? = null,
    val baseDefault: String? = default,
)

// kicker is the panel's line above the title, the options' own when null.
@Stable
internal class OptionsRequest(
    val origin: OptionsOrigin,
    val options: List<AppOption>,
    val title: String,
    val kicker: String? = null,
)

// The screen's navigation: the page, which Home row the hero describes, the open panel, and every
// move between them that has to land focus somewhere (01-UX-CHOVANI.md §4, §5.5, §7, §8, §9).
// One entry point per key, panel choice and page switch the screen has; one source per thing it follows.
@Suppress("TooManyFunctions", "LongParameterList", "LargeClass")
@Stable
internal class TvHomeState(
    private val apps: State<List<TvApp>?>,
    private val stored: State<StoredDock?>,
    private val actions: HomeActions,
    pageState: MutableState<TvPage> = mutableStateOf(TvPage.Home),
    private val newsKey: State<NewsKeyStatus?> = mutableStateOf(NewsKeyStatus.Unset),
    notifications: NotificationSource = NoNotifications,
    private val sceneSource: SceneSource = NoScenes,
    featureActions: FeatureActions = NoFeatureActions,
) {
    val row = ContinueRowState()
    val features = FeatureSwitchesState(
        featureActions,
        this::showFeaturePage,
        this::leaveFeaturePage,
        { (panel as? HeaderPanel.Settings)?.page },
    ) {
        toast.show(actions.string(it))
    }
    val dock = DockState()
    val grid = AppsGridState()
    val toast = TvToastState()
    val header = HeaderFocus()
    val focus = FocusMover()
    val discoverEntry = FocusRequester()
    val news = NewsRowState()
    val inputs = InputsRowState()
    val discover = DiscoverState()
    val feed = NewsFeed(news, discover)
    val filters = HomeFilters(row, news, feed, focus, toast, actions)
    val launches = LaunchMemory()
    val bell = NotificationBell(notifications, actions, toast, { panel }, { panel = it }, ::closePanel)
    val sceneMenu = SceneMenu({ sceneSource.look.scenes }, sceneSource, actions, toast, { panel }, { panel = it })

    // Set when the screen stops, cleared when it resumes: a Home that arrives in between brought the
    // screen back, which is never "already at the start". left only when the TV was on at the stop:
    // standby stops the screen too, but the user did not leave it for another app.
    private var away = false
    private var left = false

    private var storedNewsChoice: String? = null

    val newsGenres: NewsGenres get() = feed.genres

    // The time the News cards are judged by, taken when the screen starts.
    var newsNow by mutableLongStateOf(System.currentTimeMillis())

    var page: TvPage by pageState
        private set

    // Counts the returns with Home that found another page shown; each cuts straight to Home, so the
    // page left behind never fades out with its rows already rewound.
    var pageCuts by mutableIntStateOf(0)
        private set

    // Counts every return with Home from another app, whatever page it found; the layout's moves snap
    // to one rather than slide (see HeroCollapse.settle).
    var returns by mutableIntStateOf(0)
        private set

    private var area by mutableStateOf(HomeArea.Continue)

    var homeArea: HomeArea
        get() = area
        set(value) {
            area = value
            if (value != HomeArea.Dock) editingBaseDock = false
        }

    var options by mutableStateOf<OptionsRequest?>(null)
        private set

    var titleOptions by mutableStateOf<TitleOptionsRequest?>(null)
        private set

    private var shownPanel by mutableStateOf<HeaderPanel?>(null)

    // Editing the stored dock ends wherever focus leaves the dock for: another row, the header or a
    // panel the header opens.
    var panel: HeaderPanel?
        get() = shownPanel
        private set(value) {
            shownPanel = value
            if (value != null) editingBaseDock = false
        }

    private var headerFocused by mutableStateOf(false)

    var headerHasFocus: Boolean
        get() = headerFocused
        set(value) {
            headerFocused = value
            if (value) editingBaseDock = false
            if (value) listOf(row, news).forEach(KeyedRowState::leaveFilterCard)
        }

    // Null until the settings are read. Only a usable key counts: a stored key the Keystore cannot
    // open or the API turned down is as good as none.
    val hasNewsKey: Boolean? get() = newsKey.value?.let { it == NewsKeyStatus.Usable }

    // Without a usable key Discover has nothing to show, so its tab stays out of the header; while
    // the settings are still unread every tab shows, so a key user's header never pops in.
    val pages: List<TvPage>
        get() = if (hasNewsKey == false) listOf(TvPage.Home, TvPage.Apps) else TvPage.entries

    val newsKeyStatus: NewsKeyStatus? get() = newsKey.value

    // Null until the settings are read.
    val inputsRowOn: Boolean? get() = inputs.switchedOn

    // The catalogue country as the settings resolve it, null until they are read (see NewsEffects).
    var newsCatalog: NewsCatalog? by mutableStateOf(null)

    // Focus is in the News row on Home; the rows above it make way for the detail (01-UX-CHOVANI.md
    // §5.4).
    val newsMode: Boolean get() = page == TvPage.Home && homeArea == HomeArea.News && news.items.isNotEmpty()

    // Focus is in the Inputs row on Home; the rows above it make way, as for News, and it stands under
    // the hero where Continue does.
    val inputsMode: Boolean get() = page == TvPage.Home && homeArea == HomeArea.Inputs && inputs.items.isNotEmpty()

    // The header holds the screen while focus is in it, under a panel it opened, and while focus is
    // on its way back there from that panel, so the anchor's marks never blink in between.
    val inHeader: Boolean
        get() = headerHasFocus ||
            panel?.returnTo?.inHeader == true ||
            focus.pending?.requester?.let(header::owns) == true

    // The anchor while the header holds the screen: it carries the ghost outline, and every row but
    // its own is dimmed (01-UX-CHOVANI.md §4, §12).
    val ghost: Anchor? get() = if (inHeader) anchor() else null
    val installedApps: List<TvApp>? get() = apps.value

    val installed: Map<String, TvApp> by derivedStateOf { apps.value.orEmpty().associateBy { it.packageName } }

    val scenes: SceneState get() = sceneSource.look.scenes

    // The accent the user chose, which a scene may be overriding.
    val baseAccent: Int get() = sceneSource.look.accent

    val homeRows: HomeRows get() = homeRowsOf(scenes.look)

    // Long-pressing a dock the scene sets can turn the stored one up for editing (see showDockOptions).
    var editingBaseDock by mutableStateOf(false)
        private set

    val dockFromScene: Boolean get() = scenes.look?.dock != null && !editingBaseDock

    // The stored dock, which the Apps grid and every edit work on, whatever a scene shows.
    val baseDockOrder: List<String> get() = visibleDock(stored.value?.packages.orEmpty(), installed.keys)

    val dockOrder: List<String>
        get() = shownDock(stored.value?.packages.orEmpty(), scenes.look, editingBaseDock, installed.keys)

    // What the dock should show; it reaches the dock through syncDock(), see DockState.
    val visibleDockApps: List<TvApp> get() = dockOrder.mapNotNull(installed::get)

    // A move is made on the stored dock and saved into it, so a scene's dock taking its place ends it
    // unsaved rather than carry the scene's positions over.
    fun syncDock() {
        if (dockFromScene) cancelMove()
        dock.accept(visibleDockApps)
    }

    init {
        applyRows()
    }

    // The rows a scene hides are emptied, so focus and the layout follow them the way they follow a
    // row that empties on its own.
    fun applyRows() {
        val rows = homeRows
        row.showOnHome(rows.continueShown)
        feed.showOnHome(rows.newsShown)
        inputs.showOnHome(rows.inputsShown)
    }

    // A scene's genre takes the default's place and puts the row's stored choice aside, in memory
    // only: the row shows the scene's genre, a choice made on the row meanwhile lasts as long as the
    // scene, and the stored one comes back when it ends. A start under the scene comes to the same.
    fun acceptNews(input: NewsInput) {
        val changed = feed.sceneGenre != input.sceneGenre
        feed.accept(input)
        if (changed) feed.choose(if (input.sceneGenre == null) storedNewsChoice else null)
    }

    val sceneNewsGenre: String? get() = sceneNewsGenre(scenes.look)

    fun launch(app: TvApp) {
        openService(app.packageName)
    }

    fun openStoreSearch() {
        if (!launches.record(LaunchKind.StoreSearch, LaunchKind.StoreSearch.name, actions.openStoreSearch())) {
            toast.show(actions.string(R.string.tv_toast_store_failed))
        }
    }

    // Off the filter card at once, or the hero would speak of the filter until the first card lands.
    fun firstHomeTarget(): FocusRequester {
        row.scrollToStart()
        return homeTarget()
    }

    private fun homeTarget(): FocusRequester =
        row.content.keys.firstOrNull()?.let(row::requesterFor) ?: dock.requesterFor(dock.keys.first())

    private fun aimHome() {
        homeArea = if (row.content.keys.isEmpty()) HomeArea.Dock else HomeArea.Continue
        focus.request(homeTarget())
    }

    // The page may be one a configuration change kept, not Home.
    fun initialTarget(): FocusRequester = when (page) {
        TvPage.Home -> row.rememberedKey?.let(row::requesterFor) ?: firstHomeTarget()
        TvPage.Apps -> grid.requesterFor(grid.apps.firstOrNull()?.packageName ?: APPS_SEARCH_KEY)
        TvPage.Discover -> discoverTarget()
    }

    // A page's tab switches to it and lands on its first item; the active tab does the same, which
    // is the quick way back to the top (01-UX-CHOVANI.md §4).
    fun selectPage(target: TvPage) {
        when (target) {
            TvPage.Home -> goHome()
            TvPage.Apps -> openApps()
            TvPage.Discover -> {
                leaveHome(TvPage.Discover)
                val first = discover.rewind()
                when {
                    first != null -> focus.request(first)
                    hasNewsKey == false -> focus.request(discoverEntry)
                }
            }
        }
    }

    fun onHeaderOk(item: HeaderItem) {
        when (item) {
            HeaderItem.Profile -> panel = HeaderPanel.Profiles(profileEntries(actions.profile()))
            HeaderItem.Search -> openSearch()
            is HeaderItem.Tab -> selectPage(item.page)
            HeaderItem.Settings -> openSettings(PanelReturn.Settings, SettingsPage.Main)
            HeaderItem.Notifications -> bell.open()
        }
    }

    // ↓ in the header goes back to the anchor exactly, never wherever is geometrically below.
    fun onHeaderDown() {
        anchorRequester()?.let(focus::request)
    }

    fun anchor(): Anchor? = when (page) {
        TvPage.Home -> homeAnchor()
        TvPage.Apps -> grid.entryKey()?.let { Anchor(AnchorArea.Grid, it) }
        TvPage.Discover -> when {
            hasNewsKey == false -> Anchor(AnchorArea.Discover, DISCOVER_KEY_ENTRY)
            else -> discover.activeRowId?.let { Anchor(AnchorArea.Discover, it) }
        }
    }

    // Where ↓ from Continue and ↑ from News lead, and where focus goes when either row empties under
    // it: the dock, which always has its All apps tile (01-UX-CHOVANI.md §8, §10).
    val homeRowAway: FocusRequester get() = dock.requesterFor(dock.entryKey())

    // Home always has one: a row that emptied under focus sent it to the dock, which is never empty
    // and then stands in.
    private fun homeAnchor(): Anchor {
        val keys = row.content.keys
        val card = row.rememberedKey?.takeIf { it in keys } ?: keys.firstOrNull()
        val poster = news.entryKey
        val input = inputs.entryKey
        return when {
            homeArea == HomeArea.Continue && card != null -> Anchor(AnchorArea.Continue, card)
            homeArea == HomeArea.News && poster != null -> Anchor(AnchorArea.News, poster)
            homeArea == HomeArea.Inputs && input != null -> Anchor(AnchorArea.Inputs, input)
            else -> Anchor(AnchorArea.Dock, dock.entryKey())
        }
    }

    fun chooseProfile(entry: ProfileEntry) {
        if (panel !is HeaderPanel.Profiles) return
        closePanel()
        when (entry) {
            ProfileEntry.Current -> toast.show(actions.string(R.string.tv_toast_profile_current))
            ProfileEntry.Switch -> openProfileScreen(switchProfileRoutes)
            ProfileEntry.Manage -> openProfileScreen(manageProfilesRoutes)
            ProfileEntry.Cancel -> Unit
        }
    }

    fun openSettings(returnTo: PanelReturn, page: SettingsPage) {
        panel = HeaderPanel.Settings(returnTo, page)
    }

    fun openSystemSettings() {
        if (actions.open(listOf(SystemRoute.Settings)) == null) {
            toast.show(actions.string(R.string.tv_toast_system_settings_failed))
        }
    }

    fun showSettingsPage(page: SettingsPage, reading: LicenseNotice? = null) {
        (panel as? HeaderPanel.Settings)?.let { panel = it.showing(page, reading) }
    }

    // IME Done and the button's OK may both arrive for one entry; the second waits for nothing.
    private var savingNewsKey = false

    fun saveNewsKey(input: String) {
        val trimmed = input.trim()
        val key = normalizedNewsKey(trimmed)
        when {
            savingNewsKey -> Unit
            trimmed.isEmpty() -> toast.show(actions.string(R.string.tv_toast_news_key_empty))
            key == null -> toast.show(actions.string(R.string.tv_toast_news_key_invalid))
            else -> actions.setNewsKey(key.also { savingNewsKey = true }) { saved ->
                savingNewsKey = false
                if (saved) {
                    toast.show(actions.string(R.string.tv_toast_news_key_saved))
                    afterKeySaved()
                } else {
                    toast.show(actions.string(R.string.tv_toast_news_key_failed))
                }
            }
        }
    }

    fun removeNewsKey() {
        actions.clearNewsKey { removed ->
            if (removed) {
                toast.show(actions.string(R.string.tv_toast_news_key_removed))
                showSettingsPage(SettingsPage.Main)
            } else {
                toast.show(actions.string(R.string.tv_toast_news_key_remove_failed))
            }
        }
    }

    // Opened from Discover, the key page is a detour: leaving it goes back there, not to the settings.
    fun leaveKeyPage() {
        val shown = panel as? HeaderPanel.Settings ?: return
        if (shown.returnTo == PanelReturn.Discover) closePanel() else showSettingsPage(SettingsPage.Main)
    }

    // The saved key takes the Discover page's button away before the store reports it, so focus goes
    // straight to the tab rather than to a button about to leave.
    private fun afterKeySaved() {
        val shown = panel as? HeaderPanel.Settings ?: return
        if (shown.returnTo == PanelReturn.Discover) {
            panel = null
            focus.request(header.tab(TvPage.Discover))
        } else {
            showSettingsPage(SettingsPage.Main)
        }
    }

    // The country's page needs the API's list, which comes with the first refresh after a key.
    fun openCountryPage() {
        if (newsCatalog?.supported == null) {
            toast.show(actions.string(R.string.tv_toast_country_loading))
        } else {
            showSettingsPage(SettingsPage.Country)
        }
    }

    // A refresh only when the catalogue that applies changes: choosing the TV's own country, or the
    // one in force, again costs no request.
    fun chooseCountry(country: String?) {
        val shown = newsCatalog ?: return
        val next = catalogCountryOf(country, shown.tvCountry, shown.supported).code
        actions.setNewsCountry(country, refresh = next != null && next != shown.resolution.code)
        showSettingsPage(SettingsPage.Main)
    }

    fun toggleInputsRow() {
        inputsRowOn?.let { actions.setInputsRow(!it) }
    }

    fun openInput(input: TvInput) {
        if (!launches.record(LaunchKind.Input, input.id, actions.launchInput(input))) {
            toast.show(actions.string(R.string.tv_toast_input_failed))
        }
    }

    // Holding OK on an input offers nothing more than OK does, as on All apps.
    fun showInputHint() {
        toast.show(actions.string(R.string.tv_toast_no_options))
    }

    // A new default also drops the row's own choice, so the row shows it; the store does the same.
    fun chooseGenre(genre: String?) {
        actions.setNewsGenre(genre)
        feed.choose(null)
        showSettingsPage(SettingsPage.Main)
    }

    // The store's choice reaches the row unless the panel is changing it right now or a scene's genre
    // has put it aside.
    fun syncNewsChoice(stored: String?) {
        storedNewsChoice = stored
        if (filters.panel !is FilterPanel.News && feed.sceneGenre == null) feed.choose(stored)
    }

    fun openNews(item: NewsItem) {
        if (!launches.record(LaunchKind.News, item.key, actions.openNews(item))) {
            toast.show(actions.string(R.string.tv_toast_open_failed))
        }
    }

    fun openContinue(item: ContinueItem) {
        if (!launches.record(LaunchKind.Continue, item.key, actions.openContinue(item))) {
            toast.show(actions.string(R.string.tv_toast_open_failed))
        }
    }

    // Watch Next as read; a title watched to the end has left it, and 2× Home no longer resumes it.
    // Trap: Home's focus may still be on its way to the row's first card when the reload after the
    // screen's start changes it (see KeyedRowState.atStart): another title first, the access card in
    // place of the titles, or no card at all. Landing on the old one would take the row off its start
    // or find nothing, so it goes where Home would send it now.
    fun acceptContinue(state: ContinueState, permanentlyDenied: Boolean, hidden: Map<String, Long>) {
        val start = row.content.keys.firstOrNull()?.takeIf { row.atStart }?.let(row::requesterFor)
        val aimed = start != null && focus.pending?.requester === start
        row.accept(state, permanentlyDenied, hidden)
        if (state is ContinueState.Items) launches.onWatchNext(state.items)
        if (aimed && homeTarget() !== start) aimHome()
    }

    // Play/Pause on a title opens it as OK does, anywhere else it says where it works
    // (01-UX-CHOVANI.md §11); under a panel or in a dock move it does nothing, as in the prototype.
    fun onPlayPause() {
        if (layerOpen()) return
        val onCard = page == TvPage.Home && homeArea == HomeArea.Continue && !row.filterFocused
        val card = row.rememberedItem.takeIf { onCard }
        val poster = when (page) {
            TvPage.Home -> news.rememberedItem.takeIf { homeArea == HomeArea.News && !news.filterFocused }
            TvPage.Discover -> discover.activeItem
            TvPage.Apps -> null
        }
        when {
            headerHasFocus -> toast.show(actions.string(R.string.tv_toast_play_titles))
            card != null -> openContinue(card)
            poster != null -> openNews(poster)
            else -> toast.show(actions.string(R.string.tv_toast_play_titles))
        }
    }

    // The filter card has no options; OK is all it takes (01-UX-CHOVANI.md §5.3).
    fun showFilterHint() {
        toast.show(actions.string(R.string.tv_toast_filter_hint))
    }

    fun showContinueOptions(item: ContinueItem) {
        showTitleOptions(TitleOrigin.Continue(item), item.title)
    }

    fun showNewsOptions(item: NewsItem, discoverRow: String?) {
        showTitleOptions(TitleOrigin.News(item, discoverRow), item.title)
    }

    // After the panel focus is back on the title, except that a hidden one hands it to the card now
    // at its place, the service filter to the filtered row's first card and the genre filter to its
    // panel (01-UX-CHOVANI.md §8).
    fun chooseTitle(request: TitleOptionsRequest, option: TitleOption) {
        titleOptions = null
        val origin = request.origin
        when (option) {
            TitleOption.OnlyService ->
                (origin as? TitleOrigin.Continue)?.let { filters.onlyService(it.item, it.service) }
            TitleOption.HideContinue -> hideContinue(origin)
            TitleOption.HideTitle -> (origin as? TitleOrigin.News)?.let(::hideNews)
            TitleOption.GenreFilter -> filters.open(FilterRow.News)
            else -> {
                focus.request(titleRequester(origin))
                when (option) {
                    TitleOption.Resume -> (origin as? TitleOrigin.Continue)?.let { openContinue(it.item) }
                    TitleOption.OpenApp -> (origin as? TitleOrigin.Continue)?.let { openService(it.item.packageName) }
                    TitleOption.OpenIn -> (origin as? TitleOrigin.News)?.let { openNews(it.item) }
                    else -> Unit
                }
            }
        }
    }

    // Home pressed at atMillis, elapsedRealtime (01-UX-CHOVANI.md §10, 03-IMPLEMENTACE.md §6): the second press
    // within the window starts the last launch again; any other resets the screen, and says so when
    // it was already at the start. The first press of a pair has reset it already. returning: the
    // Home key's HOME intent, which may bring the screen back from another app — not the launcher's
    // entry in the app list, nor the home service's sent with Cue: in front (IN_CUE_EXTRA).
    fun onHomeIntent(atMillis: Long, returning: Boolean): HomeOutcome {
        val again = launches.press(atMillis)
        if (again != null) {
            relaunch(again)
            return HomeOutcome.Relaunched
        }
        val atStart = !away && isAtStart()
        if (left && returning) forgetPositions()
        onHomePressed()
        if (atStart) toast.show(actions.string(R.string.tv_toast_home_at_start))
        return if (atStart) HomeOutcome.AlreadyAtStart else HomeOutcome.Reset
    }

    // Home's start as Home leaves it: the page, its first item, the Continue filter at all, nothing
    // open and focus not in the header.
    private fun isAtStart(): Boolean =
        page == TvPage.Home && !layerOpen() && !headerHasFocus && row.filter == ContinueFilter.All && atHomeStart()

    fun onResume() {
        away = false
        left = false
    }

    // Back from another app with Home, every row starts afresh at its first item, by the owner's
    // choice over 01-UX-CHOVANI.md §12; the profile's choices, the News genre among them, stay. Before
    // goHome, which sets the page the cut is judged by.
    private fun forgetPositions() {
        if (page != TvPage.Home) pageCuts++
        returns++
        listOf(row, news, inputs).forEach(KeyedRowState::forget)
        dock.forget()
        grid.forget()
        discover.forget()
    }

    private fun relaunch(target: LastLaunch) {
        if (target.relaunch.start()) return
        launches.forget()
        val failed = when (target.kind) {
            LaunchKind.Continue, LaunchKind.News -> R.string.tv_toast_open_failed
            LaunchKind.App -> R.string.tv_toast_app_failed
            LaunchKind.StoreSearch -> R.string.tv_toast_store_failed
            LaunchKind.Search -> R.string.tv_toast_search_failed
            LaunchKind.Input -> R.string.tv_toast_input_failed
        }
        toast.show(actions.string(failed))
    }

    private fun layerOpen(): Boolean =
        filters.panel != null || dock.move != null || titleOptions != null || options != null || panel != null

    // Home from anywhere (01-UX-CHOVANI.md §10): every panel closes without its change, a move is
    // cancelled, the Continue filter goes back to all, and focus to the row's first card. The News
    // row's choice is the profile's and stays.
    fun onHomePressed() {
        editingBaseDock = false
        filters.onHome()
        titleOptions = null
        options = null
        leaveConfirmation()
        panel = null
        dock.endMove()
        goHome()
    }

    fun chooseAccent(rgb: Int) {
        actions.setAccent(rgb)
    }

    fun closePanel() {
        leaveConfirmation()
        dropPanel()
    }

    // The screen's stop closes the panel without leaving a confirmation (FeatureSwitchesState.left).
    private fun dropPanel() {
        val shown = panel ?: return
        panel = null
        focus.request(returnRequester(shown.returnTo))
    }

    private fun leaveConfirmation() {
        (panel as? HeaderPanel.Settings)?.let { features.left(it.page) }
    }

    // A dock the scene sets is not the user's to edit: the panel says whose it is and offers the
    // stored dock instead, which then stands in its place until focus leaves the dock.
    fun showDockOptions(app: TvApp) {
        val origin = OptionsOrigin.Dock(app.packageName)
        options = sceneDockRequest(origin, app.label)
            ?: OptionsRequest(origin, optionsFor(origin, inDock = true), app.label)
    }

    // All apps has no options of its own, but under a scene's dock it offers the stored one too: with
    // the scene's dock empty it is the only tile a long press reaches. False when it has nothing.
    fun showAllAppsOptions(): Boolean {
        val title = actions.string(R.string.tv_all_apps_title)
        options = sceneDockRequest(OptionsOrigin.Dock(DOCK_ALL_APPS_KEY), title) ?: return false
        return true
    }

    private fun sceneDockRequest(origin: OptionsOrigin, title: String): OptionsRequest? {
        val winner = scenes.winner?.takeIf { dockFromScene } ?: return null
        val kicker = actions.string(R.string.tv_dock_scene_kicker, winner.name)
        return OptionsRequest(origin, sceneDockOptions, title, kicker)
    }

    fun showGridOptions(app: TvApp) {
        val origin = OptionsOrigin.Grid(app.packageName)
        options = OptionsRequest(origin, optionsFor(origin, app.packageName in baseDockOrder), app.label)
    }

    fun choose(request: OptionsRequest, option: AppOption) {
        options = null
        val origin = request.origin
        when (val target = focusAfter(option, origin, dock.keys, baseDockOrder + DOCK_ALL_APPS_KEY)) {
            is FocusAfter.DockItem -> focus.request(dock.requesterFor(target.key))
            is FocusAfter.GridItem -> focus.request(grid.requesterFor(target.packageName))
            FocusAfter.FirstApp -> Unit
        }
        when (option) {
            AppOption.Launch -> installed[origin.packageName]?.let(::launch)
            AppOption.Move -> dock.startMove(origin.packageName)
            AppOption.AddToDock -> {
                editDock { it.addedToDock(origin.packageName) }
                toast.show(actions.string(dockToast(R.string.tv_toast_dock_added), request.title))
            }
            AppOption.RemoveFromDock -> {
                editDock { it.removedFromDock(origin.packageName) }
                toast.show(actions.string(dockToast(R.string.tv_toast_dock_removed), request.title))
            }
            AppOption.EditBaseDock -> editingBaseDock = true
            AppOption.AddApp -> openApps()
            AppOption.Cancel -> Unit
        }
    }

    fun saveMove() {
        if (dockFromScene) {
            cancelMove()
            return
        }
        val move = dock.endMove() ?: return
        editDock { it.placedAt(move.packageName, move.position) }
        toast.show(actions.string(R.string.tv_toast_dock_saved))
    }

    private fun cancelMove() {
        if (dock.endMove() != null) toast.show(actions.string(R.string.tv_toast_move_cancelled))
    }

    // The launcher never ends on Back (01-UX-CHOVANI.md §9): each press takes the first step of the
    // rewind that applies (see backStep) and returns it.
    fun onBack(): BackStep = backStep().also { step ->
        when (step) {
            BackStep.RevertFilter -> filters.revert()
            BackStep.CancelMove -> {
                dock.endMove()
                toast.show(actions.string(R.string.tv_toast_move_cancelled))
            }
            BackStep.ClosePanel -> closeLayer()
            BackStep.ToAnchor -> anchorRequester()?.let(focus::request)
            BackStep.ClearCardFilter -> backSpot().filterRow?.let(filters::cardBack)
            BackStep.ToRowStart -> rowStart()?.let(focus::request)
            BackStep.ClearRowFilter -> backSpot().filterRow?.let(filters::clear)
            BackStep.ToSectionStart -> selectPage(page)
            BackStep.ToHome -> goHome()
            BackStep.AtStart -> toast.show(actions.string(R.string.tv_toast_back_at_start))
        }
    }

    // A panel closes and focus goes back to where it was opened from; the settings' inner pages step
    // back to where they were opened from first.
    private fun closeLayer() {
        val titles = titleOptions
        val open = options
        val shown = panel
        when {
            titles != null -> {
                titleOptions = null
                focus.request(titleRequester(titles.origin))
            }
            open != null -> {
                options = null
                focus.request(originRequester(open.origin))
            }
            shown is HeaderPanel.Settings && shown.page != SettingsPage.Main -> settingsPageBack(shown)
            shown is HeaderPanel.Notifications && shown.options != null -> bell.closeOptions()
            shown != null -> closePanel()
        }
    }

    // An inner page of the settings steps back to the main one (a confirmation as its Cancel does), a
    // dialog of the scenes page to its list and a license's text to the list of licenses.
    private fun settingsPageBack(shown: HeaderPanel.Settings) {
        when {
            shown.page == SettingsPage.NewsKey -> leaveKeyPage()
            isConfirmation(shown.page) -> features.cancel(shown.page)
            shown.scenes.dialog != null -> sceneMenu.closeDialog()
            else -> showSettingsPage(if (shown.licenses.reading) SettingsPage.Licenses else SettingsPage.Main)
        }
    }

    // The first item of the row focus is in; the Apps grid has none (§9 step 7).
    private fun rowStart(): FocusRequester? = when (page) {
        TvPage.Home -> when (homeArea) {
            HomeArea.Continue -> row.rewind()
            HomeArea.Dock -> dock.requesterFor(dock.keys.first())
            HomeArea.News -> news.rewind()
            HomeArea.Inputs -> inputs.rewind()
        }
        TvPage.Apps -> null
        TvPage.Discover -> discover.activeRowId?.let { discover.rowState(it).rewind() }
    }

    // Leaving the screen ends what only makes sense on it: an open panel closes and hands focus back
    // to where it came from, a move in progress is cancelled rather than left half done. interactive:
    // the TV was on at the stop, see left.
    fun onStop(interactive: Boolean) {
        away = true
        left = interactive
        editingBaseDock = false
        options?.let { open ->
            options = null
            focus.request(originRequester(open.origin))
        }
        titleOptions?.let { open ->
            titleOptions = null
            focus.request(titleRequester(open.origin))
        }
        filters.revert()
        dropPanel()
        dock.endMove()
    }

    // Every edit starts from the dock as stored, less what is not installed (see visibleDock).
    private fun editDock(edit: (List<String>) -> List<String>) {
        val installedKeys = installed.keys
        actions.editDock { stored -> edit(visibleDock(stored, installedKeys)) }
    }

    // The area is set with the page, not when focus lands frames later, so the hero and the layout
    // under it switch in already settled instead of moving during the crossfade.
    private fun goHome() {
        page = TvPage.Home
        grid.hasFocus = false
        discover.hasFocus = false
        row.scrollToStart()
        aimHome()
    }

    private fun openApps() {
        leaveHome(TvPage.Apps)
        grid.gridState.requestScrollToItem(0)
        focus.request(grid.requesterFor(grid.apps.firstOrNull()?.packageName ?: APPS_SEARCH_KEY))
    }

    // A row that leaves composition while focused never reports it; a stale flag would make its next
    // refresh pull focus back.
    private fun leaveHome(target: TvPage) {
        page = target
        editingBaseDock = false
        row.hasFocus = false
        dock.hasFocus = false
        news.hasFocus = false
        inputs.hasFocus = false
        grid.hasFocus = false
        if (target != TvPage.Discover) discover.hasFocus = false
    }

    private fun anchorRequester(): FocusRequester? = anchor()?.let { anchor ->
        when (anchor.area) {
            AnchorArea.Continue -> row.requesterFor(anchor.key)
            AnchorArea.Dock -> dock.requesterFor(anchor.key)
            AnchorArea.News -> news.requesterFor(anchor.key)
            AnchorArea.Inputs -> inputs.requesterFor(anchor.key)
            AnchorArea.Grid -> grid.requesterFor(anchor.key)
            AnchorArea.Discover ->
                if (anchor.key == DISCOVER_KEY_ENTRY) discoverEntry else discover.entryRequester(anchor.key)
        }
    }

    // Discover's remembered card, or without rows its key button, or failing both its tab.
    private fun discoverTarget(): FocusRequester =
        discover.activeRowId?.let(discover::entryRequester)
            ?: if (hasNewsKey == false) discoverEntry else header.tab(TvPage.Discover)

    // A key saved meanwhile took the Discover page's button away; its tab stands in.
    private fun returnRequester(returnTo: PanelReturn): FocusRequester = when (returnTo) {
        PanelReturn.Profile -> header.profile
        PanelReturn.Settings -> header.settings
        PanelReturn.Notifications -> header.notifications
        PanelReturn.Discover -> discoverTarget()
    }

    private fun openProfileScreen(routes: List<SystemRoute>) {
        if (actions.open(routes) == null) toast.show(actions.string(R.string.tv_toast_profiles_failed))
    }

    private fun originRequester(origin: OptionsOrigin): FocusRequester = when (origin) {
        is OptionsOrigin.Dock -> dock.requesterFor(origin.packageName)
        is OptionsOrigin.Grid -> grid.requesterFor(origin.packageName)
    }

    private fun titleRequester(origin: TitleOrigin): FocusRequester = when (origin) {
        is TitleOrigin.Continue -> row.requesterFor(origin.key)
        is TitleOrigin.News -> origin.discoverRow?.let { discover.rowState(it).requesterFor(origin.key) }
            ?: news.requesterFor(origin.key)
    }

    private fun showTitleOptions(origin: TitleOrigin, title: String) {
        titleOptions = TitleOptionsRequest(origin, titleOptionsFor(origin), title)
    }

    // While a scene sets the dock, an edit says it went to the stored one, which is not what shows.
    private fun dockToast(plain: Int): Int = when {
        scenes.look?.dock == null -> plain
        plain == R.string.tv_toast_dock_added -> R.string.tv_toast_dock_added_base
        else -> R.string.tv_toast_dock_removed_base
    }

    private fun openService(packageName: String) {
        if (!launches.record(LaunchKind.App, packageName, actions.launchApp(packageName))) {
            toast.show(actions.string(R.string.tv_toast_app_failed))
        }
    }

    // The route that opened is the one 2× Home opens again.
    private fun openSearch() {
        val route = actions.open(searchRoutes)
        val relaunch = route?.let { Relaunch { actions.open(listOf(it)) != null } }
        if (!launches.record(LaunchKind.Search, LaunchKind.Search.name, relaunch)) {
            toast.show(actions.string(R.string.tv_toast_search_failed))
        }
    }

    private fun hideContinue(origin: TitleOrigin) {
        val item = (origin as? TitleOrigin.Continue)?.item ?: return
        row.reclaimFocus()
        row.hide(item.key)
        settleClaim(row, homeRowAway)
        actions.hideContinue(item)
        toast.show(actions.string(R.string.tv_toast_hidden_continue))
    }

    private fun hideNews(origin: TitleOrigin.News) {
        val rowId = origin.discoverRow
        if (rowId == null) news.reclaimFocus() else discover.reclaimFocus(rowId)
        feed.hide(origin.key)
        if (rowId == null) {
            settleClaim(news, homeRowAway)
        } else if (discover.pendingFocus == null && discover.rows.any { it.id == rowId }) {
            if (settleClaim(discover.rowState(rowId), header.entryFor(TvPage.Discover))) discover.hasFocus = false
        }
        actions.hideNews(origin.key)
        toast.show(actions.string(R.string.tv_toast_hidden_title))
    }

    // See KeyedRowState.releaseClaim; true when the claim was dropped and focus sent here.
    private fun settleClaim(state: KeyedRowState, away: FocusRequester): Boolean {
        when (val target = state.releaseClaim()) {
            is PendingFocus.Card -> focus.request(state.requesterFor(target.key))
            PendingFocus.Away -> focus.request(away)
            null -> return false
        }
        return true
    }
}

// Focus moves that wait for their target to be composed — a page that is only switching in, a panel
// that is still leaving — are tried on the next frames until one takes.
@Stable
internal class FocusMover {
    var pending: Pending? by mutableStateOf(null)
        private set

    private var count = 0L

    fun request(requester: FocusRequester) {
        pending = Pending(requester, ++count)
    }

    fun done(request: Pending) {
        if (pending == request) pending = null
    }

    data class Pending(val requester: FocusRequester, val id: Long)
}

@Composable
internal fun FocusMoverEffect(mover: FocusMover) {
    val pending = mover.pending
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            if (pending.requester.requestFocus()) {
                mover.done(pending)
                return@LaunchedEffect
            }
        }
        mover.done(pending)
    }
}

// A target is composed by a lazy layout's measure pass, a frame or two after the data or the page
// that brings it.
internal const val FOCUS_ATTEMPT_FRAMES = 5
