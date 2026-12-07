package app.cue.launcher.tv.home

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.settings.LicenseNotice
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute
import app.cue.launcher.tv.system.manageProfilesRoutes
import app.cue.launcher.tv.system.switchProfileRoutes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HeaderNavigationTest {

    // Anchor, ghost and dimming (01-UX-CHOVANI.md §4, §12)

    @Test
    fun `entering the header from a card makes that card the ghost`() {
        val home = Home(cards = listOf(CARD, OTHER_CARD))
        home.state.row.onFocused(OTHER_CARD)
        assertNull(home.state.ghost)

        home.state.headerHasFocus = true

        assertEquals(Anchor(AnchorArea.Continue, OTHER_CARD), home.state.ghost)
    }

    @Test
    fun `entering the header from the dock makes the dock tile the ghost`() {
        val home = Home(cards = emptyList())
        home.state.homeArea = HomeArea.Dock
        home.state.dock.onFocused(YOUTUBE)

        home.state.headerHasFocus = true

        assertEquals(Anchor(AnchorArea.Dock, YOUTUBE), home.state.ghost)
    }

    @Test
    fun `a row that emptied under focus leaves the dock as the anchor`() {
        val home = Home(cards = listOf(CARD))
        home.state.row.onFocused(CARD)
        home.state.row.accept(ContinueState.Items(emptyList()), permanentlyDenied = false)

        home.state.headerHasFocus = true

        assertEquals(Anchor(AnchorArea.Dock, NETFLIX), home.state.ghost)
    }

    @Test
    fun `a card that vanishes under the header hands the anchor to its neighbour`() {
        val home = Home(cards = listOf(CARD, OTHER_CARD))
        home.state.row.onFocused(CARD)
        home.state.headerHasFocus = true

        home.state.row.accept(ContinueState.Items(listOf(continueItem(OTHER_CARD))), permanentlyDenied = false)

        assertEquals(Anchor(AnchorArea.Continue, OTHER_CARD), home.state.ghost)
        home.state.onHeaderDown()
        assertFocusOn(home.state.row.requesterFor(OTHER_CARD), home)
    }

    @Test
    fun `a dock tile that vanishes under the header hands the anchor to All apps`() {
        val home = Home(cards = emptyList())
        home.state.homeArea = HomeArea.Dock
        home.state.dock.onFocused(YOUTUBE)
        home.state.headerHasFocus = true

        home.uninstall(YOUTUBE)

        assertEquals(Anchor(AnchorArea.Dock, DOCK_ALL_APPS_KEY), home.state.ghost)
        home.state.onBack()
        assertFocusOn(home.state.dock.requesterFor(DOCK_ALL_APPS_KEY), home)
    }

    @Test
    fun `a grid app that vanishes under the header hands the anchor to its neighbour`() {
        val home = Home()
        home.state.selectPage(TvPage.Apps)
        home.state.grid.onFocused(YOUTUBE)
        home.state.headerHasFocus = true

        home.uninstall(YOUTUBE)

        assertEquals(Anchor(AnchorArea.Grid, NETFLIX), home.state.ghost)
        home.state.onHeaderDown()
        assertFocusOn(home.state.grid.requesterFor(NETFLIX), home)
    }

    @Test
    fun `Discover's tab waits for a usable key`() {
        val home = Home()

        home.keyStatus.value = null
        assertEquals(TvPage.entries, home.state.pages)

        home.keyStatus.value = NewsKeyStatus.Unset
        assertEquals(listOf(TvPage.Home, TvPage.Apps), home.state.pages)

        home.keyStatus.value = NewsKeyStatus.Usable
        assertEquals(TvPage.entries, home.state.pages)
    }

    @Test
    fun `without an anchor Back in the header goes Home and down stays put`() {
        val discover = Home(newsKey = true)
        discover.state.selectPage(TvPage.Discover)
        val empty = Home(installed = emptyList())
        empty.state.selectPage(TvPage.Apps)

        listOf(discover, empty).forEach { home ->
            home.state.headerHasFocus = true
            assertNull(home.state.anchor()) { home.state.page.name }
            val before = home.state.focus.pending

            home.state.onHeaderDown()
            assertSame(before, home.state.focus.pending) { home.state.page.name }

            home.state.onBack()
            assertEquals(TvPage.Home, home.state.page)
        }
    }

    @Test
    fun `the Apps grid's remembered tile is the anchor there`() {
        val home = Home()
        home.state.selectPage(TvPage.Apps)
        home.state.grid.onFocused(YOUTUBE)

        home.state.headerHasFocus = true

        assertEquals(Anchor(AnchorArea.Grid, YOUTUBE), home.state.ghost)
    }

    @Test
    fun `a panel the header opened keeps the ghost, and so does the way back`() {
        val home = Home(cards = listOf(CARD))
        home.state.row.onFocused(CARD)
        home.state.headerHasFocus = true

        home.state.onHeaderOk(HeaderItem.Profile)
        home.state.headerHasFocus = false
        assertEquals(Anchor(AnchorArea.Continue, CARD), home.state.ghost)

        home.state.onBack()
        assertNull(home.state.panel)
        assertSame(home.state.header.profile, home.state.focus.pending?.requester)
        assertEquals(Anchor(AnchorArea.Continue, CARD), home.state.ghost)
    }

    @Test
    fun `down in the header goes back exactly to the anchor`() {
        val home = Home(cards = listOf(CARD, OTHER_CARD))
        home.state.row.onFocused(OTHER_CARD)
        home.state.headerHasFocus = true

        home.state.onHeaderDown()

        assertFocusOn(home.state.row.requesterFor(OTHER_CARD), home)
    }

    @Test
    fun `Back in the header goes back exactly to the anchor`() {
        val home = Home(cards = listOf(CARD, OTHER_CARD))
        home.state.row.onFocused(OTHER_CARD)
        home.state.headerHasFocus = true

        home.state.onBack()

        assertEquals(TvPage.Home, home.state.page)
        assertFocusOn(home.state.row.requesterFor(OTHER_CARD), home)
    }

    @Test
    fun `in the header the hero keeps its item and only its hints speak of the header`() {
        val home = Home(cards = listOf(CARD))
        home.state.row.onFocused(CARD)
        val before = home.hero()

        home.state.headerHasFocus = true
        home.state.header.item = HeaderItem.Tab(TvPage.Discover)
        val inHeader = home.hero()

        assertEquals(before?.copy(hints = emptyList()), inHeader?.copy(hints = emptyList()))
        val text = home.actions
        assertEquals(
            listOf(
                HeroHint(
                    text.string(R.string.tv_hint_ok),
                    text.string(R.string.tv_header_hint_switch, text.string(R.string.tv_header_discover)),
                ),
                HeroHint(text.string(R.string.tv_hint_down), text.string(R.string.tv_header_hint_anchor)),
            ),
            inHeader?.hints,
        )
    }

    @Test
    fun `under a panel the header opened the hero offers no hints`() {
        val home = Home(cards = listOf(CARD))
        home.state.row.onFocused(CARD)
        home.state.headerHasFocus = true
        home.state.header.item = HeaderItem.Settings

        home.state.onHeaderOk(HeaderItem.Settings)
        home.state.headerHasFocus = false

        assertEquals(emptyList<HeroHint>(), home.hero()?.hints)
        home.state.closePanel()
        assertEquals(headerHintsOf(HeaderItem.Settings, TvPage.Home, home.actions), home.hero()?.hints)
    }

    @Test
    fun `the active tab's hint offers the way to the top`() {
        val text = Home().actions

        assertEquals(
            text.string(R.string.tv_header_hint_top),
            headerHintsOf(HeaderItem.Tab(TvPage.Apps), TvPage.Apps, text).first().label,
        )
    }

    @Test
    fun `the header never brings back a hero the dock collapsed`() {
        val home = Home(cards = listOf(CARD))
        home.state.homeArea = HomeArea.Dock
        home.state.dock.onFocused(YOUTUBE)
        assertEquals(true, home.collapsed())

        home.state.headerHasFocus = true
        home.state.header.item = HeaderItem.Search

        assertEquals(true, home.collapsed())
        assertNull(home.hero())
    }

    // OK in the header (01-UX-CHOVANI.md §4)

    @Test
    fun `OK on Profile opens Who's watching with the system chooser when the TV has it`() {
        val home = Home()

        home.state.onHeaderOk(HeaderItem.Profile)

        val panel = home.state.panel as HeaderPanel.Profiles
        assertEquals(
            listOf(ProfileEntry.Current, ProfileEntry.Switch, ProfileEntry.Manage, ProfileEntry.Cancel),
            panel.entries,
        )
    }

    @Test
    fun `without the chooser the panel offers the current profile and its settings`() {
        assertEquals(
            listOf(ProfileEntry.Current, ProfileEntry.Manage, ProfileEntry.Cancel),
            profileEntries(ProfileInfo(canSwitch = false)),
        )
    }

    @Test
    fun `OK on Search opens the search of Google Play, the one under the Apps grid`() {
        val home = Home()

        home.state.onHeaderOk(HeaderItem.Search)

        assertEquals(1, home.actions.storeSearches)
        assertEquals(LaunchKind.StoreSearch, home.state.launches.last?.kind)
        assertNull(home.state.toast.message)
    }

    @Test
    fun `OK on Search says when Google Play cannot be opened`() {
        val home = Home()
        home.actions.storeOpens = false

        home.state.onHeaderOk(HeaderItem.Search)

        assertEquals(home.actions.string(R.string.tv_toast_store_failed), home.state.toast.message?.text)
    }

    @Test
    fun `OK on the active Home tab jumps to the first card`() {
        val home = Home(cards = listOf(CARD, OTHER_CARD))
        home.state.row.onFocused(OTHER_CARD)

        home.state.onHeaderOk(HeaderItem.Tab(TvPage.Home))

        assertEquals(HomeArea.Continue, home.state.homeArea)
        assertFocusOn(home.state.row.requesterFor(CARD), home)
    }

    @Test
    fun `OK on the active Apps tab jumps to the first app`() {
        val home = Home()
        home.state.selectPage(TvPage.Apps)
        home.state.grid.onFocused(YOUTUBE)

        home.state.onHeaderOk(HeaderItem.Tab(TvPage.Apps))

        assertFocusOn(home.state.grid.requesterFor(DISNEY), home)
    }

    @Test
    fun `Discover without a key lands on the way to the key`() {
        val home = Home(newsKey = false)

        home.state.onHeaderOk(HeaderItem.Tab(TvPage.Discover))

        assertEquals(TvPage.Discover, home.state.page)
        assertFocusOn(home.state.discoverEntry, home)
        assertEquals(home.actions.string(R.string.tv_discover_no_key_title), home.hero()?.title)
    }

    @Test
    fun `Discover with a key and nothing cached says so and takes no focus`() {
        val home = Home(newsKey = true)

        home.state.onHeaderOk(HeaderItem.Tab(TvPage.Discover))

        assertEquals(TvPage.Discover, home.state.page)
        assertNull(home.state.focus.pending)
        assertEquals(home.actions.string(R.string.tv_discover_empty_title), home.hero()?.title)
        home.state.headerHasFocus = true
        assertNull(home.state.ghost)
    }

    @Test
    fun `OK on Settings opens the settings`() {
        val home = Home()

        home.state.onHeaderOk(HeaderItem.Settings)

        assertEquals(HeaderPanel.Settings(PanelReturn.Settings, SettingsPage.Main), home.state.panel)
    }

    // Who's watching? (01-UX-CHOVANI.md §8)

    @Test
    fun `the current profile closes the panel and says so`() {
        val home = Home()
        home.state.onHeaderOk(HeaderItem.Profile)

        home.state.chooseProfile(ProfileEntry.Current)

        assertNull(home.state.panel)
        assertEquals(home.actions.string(R.string.tv_toast_profile_current), home.state.toast.message?.text)
        assertFocusOn(home.state.header.profile, home)
    }

    @Test
    fun `switching and managing go to the system, and a failure says so`() {
        val home = Home()
        home.state.onHeaderOk(HeaderItem.Profile)
        home.state.chooseProfile(ProfileEntry.Switch)
        home.actions.opens = null
        home.state.onHeaderOk(HeaderItem.Profile)
        home.state.chooseProfile(ProfileEntry.Manage)

        assertEquals(listOf(switchProfileRoutes, manageProfilesRoutes), home.actions.opened)
        assertEquals(home.actions.string(R.string.tv_toast_profiles_failed), home.state.toast.message?.text)
    }

    @Test
    fun `Cancel closes the panel onto its button and does nothing else`() {
        val home = Home()
        home.state.onHeaderOk(HeaderItem.Profile)

        home.state.chooseProfile(ProfileEntry.Cancel)

        assertNull(home.state.panel)
        assertTrue(home.actions.opened.isEmpty())
        assertNull(home.state.toast.message)
        assertFocusOn(home.state.header.profile, home)
    }

    // Settings (01-UX-CHOVANI.md §8)

    @Test
    fun `a key is stored trimmed and the settings come back`() {
        val home = Home()
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.saveNewsKey("  abc123  ")

        assertEquals(listOf("abc123"), home.actions.storedKeys)
        assertEquals(
            HeaderPanel.Settings(PanelReturn.Settings, SettingsPage.Main, cameFrom = SettingsPage.NewsKey),
            home.state.panel,
        )
        assertEquals(home.actions.string(R.string.tv_toast_news_key_saved), home.state.toast.message?.text)
    }

    @Test
    fun `a second save while the first is under way stores nothing more, and one after it does`() {
        val home = Home()
        home.actions.holdSaves = true
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.saveNewsKey("abc123")
        home.state.saveNewsKey("abc123")
        assertEquals(listOf("abc123"), home.actions.storedKeys)

        requireNotNull(home.actions.held).invoke()
        home.state.saveNewsKey("abc123")
        assertEquals(listOf("abc123", "abc123"), home.actions.storedKeys)
    }

    @Test
    fun `a blank key is not stored`() {
        val home = Home()
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.saveNewsKey("   ")

        assertTrue(home.actions.storedKeys.isEmpty())
        assertEquals(SettingsPage.NewsKey, (home.state.panel as HeaderPanel.Settings).page)
        assertEquals(home.actions.string(R.string.tv_toast_news_key_empty), home.state.toast.message?.text)
    }

    @Test
    fun `a key with a space inside is refused for what it is`() {
        val home = Home()
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.saveNewsKey(" abc 123 ")

        assertTrue(home.actions.storedKeys.isEmpty())
        assertEquals(SettingsPage.NewsKey, (home.state.panel as HeaderPanel.Settings).page)
        assertEquals(home.actions.string(R.string.tv_toast_news_key_invalid), home.state.toast.message?.text)
    }

    @Test
    fun `a key the Keystore cannot seal keeps the page open and says so`() {
        val home = Home()
        home.actions.sealWorks = false
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.saveNewsKey("abc123")

        assertEquals(SettingsPage.NewsKey, (home.state.panel as HeaderPanel.Settings).page)
        assertEquals(home.actions.string(R.string.tv_toast_news_key_failed), home.state.toast.message?.text)
    }

    @Test
    fun `removing the key clears it and returns to the settings`() {
        val home = Home(newsKey = true)
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.removeNewsKey()

        assertEquals(1, home.actions.clears)
        assertEquals(SettingsPage.Main, (home.state.panel as HeaderPanel.Settings).page)
        assertEquals(home.actions.string(R.string.tv_toast_news_key_removed), home.state.toast.message?.text)
    }

    @Test
    fun `a key the store cannot remove keeps the page and never claims it is gone`() {
        val home = Home(newsKey = true)
        home.actions.clearWorks = false
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.removeNewsKey()

        assertEquals(SettingsPage.NewsKey, (home.state.panel as HeaderPanel.Settings).page)
        assertEquals(home.actions.string(R.string.tv_toast_news_key_remove_failed), home.state.toast.message?.text)
    }

    @Test
    fun `Back steps from the key page to the settings, then closes them onto their button`() {
        val home = Home()
        home.state.openSettings(PanelReturn.Settings, SettingsPage.NewsKey)

        home.state.onBack()
        assertEquals(SettingsPage.Main, (home.state.panel as HeaderPanel.Settings).page)

        home.state.onBack()
        assertNull(home.state.panel)
        assertFocusOn(home.state.header.settings, home)
    }

    @Test
    fun `Back steps from a license to its row in the list, then to the settings' row, then out`() {
        val home = Home()
        home.state.onHeaderOk(HeaderItem.Settings)
        home.state.showSettingsPage(SettingsPage.Licenses)
        assertEquals(LicensesView(), settings(home).licenses)

        home.state.showSettingsPage(SettingsPage.Licenses, reading = LicenseNotice.MPL)
        assertEquals(LicensesView(LicenseNotice.MPL, reading = true), settings(home).licenses)
        assertEquals(TvTokens.Licenses.readingW, settings(home).width)

        home.state.onBack()
        assertEquals(SettingsPage.Licenses, settings(home).page)
        assertEquals(LicensesView(LicenseNotice.MPL, reading = false), settings(home).licenses)
        assertEquals(TvTokens.Size.SidePanel.w, settings(home).width)

        home.state.onBack()
        assertEquals(SettingsPage.Main, settings(home).page)
        assertEquals(SettingsPage.Licenses, settings(home).cameFrom)
        assertEquals(LicensesView(), settings(home).licenses)

        home.state.onBack()
        assertNull(home.state.panel)
        assertFocusOn(home.state.header.settings, home)
    }

    @Test
    fun `the Back row under a license returns to its row, and the list opened afresh starts at the top`() {
        val home = Home()
        home.state.onHeaderOk(HeaderItem.Settings)
        home.state.showSettingsPage(SettingsPage.Licenses)
        home.state.showSettingsPage(SettingsPage.Licenses, reading = LicenseNotice.GPL)

        home.state.showSettingsPage(SettingsPage.Licenses)
        assertEquals(SettingsPage.Licenses, settings(home).page)
        assertEquals(LicensesView(LicenseNotice.GPL, reading = false), settings(home).licenses)

        home.state.showSettingsPage(SettingsPage.Main)
        home.state.showSettingsPage(SettingsPage.Licenses)
        assertEquals(LicensesView(), settings(home).licenses)
    }

    @Test
    fun `the settings page remembers which sub-page it came back from, and a fresh one none`() {
        val home = Home(newsKey = true)
        home.state.onHeaderOk(HeaderItem.Settings)
        assertNull((home.state.panel as HeaderPanel.Settings).cameFrom)

        home.state.showSettingsPage(SettingsPage.Genre)
        assertNull((home.state.panel as HeaderPanel.Settings).cameFrom)
        home.state.onBack()
        assertEquals(SettingsPage.Genre, (home.state.panel as HeaderPanel.Settings).cameFrom)

        home.state.showSettingsPage(SettingsPage.NewsKey)
        home.state.removeNewsKey()
        assertEquals(SettingsPage.NewsKey, (home.state.panel as HeaderPanel.Settings).cameFrom)

        home.state.onBack()
        home.state.onHeaderOk(HeaderItem.Settings)
        assertNull((home.state.panel as HeaderPanel.Settings).cameFrom)
    }

    @Test
    fun `a key saved from Discover closes the panel onto Discover's tab`() {
        val home = Home(newsKey = false)
        home.state.selectPage(TvPage.Discover)
        home.state.openSettings(PanelReturn.Discover, SettingsPage.NewsKey)

        home.state.saveNewsKey("abc123")

        assertEquals(listOf("abc123"), home.actions.storedKeys)
        assertNull(home.state.panel)
        assertFocusOn(home.state.header.tab(TvPage.Discover), home)
    }

    @Test
    fun `Back from the key page Discover opened goes straight back to its button`() {
        val home = Home(newsKey = false)
        home.state.selectPage(TvPage.Discover)
        home.state.openSettings(PanelReturn.Discover, SettingsPage.NewsKey)

        home.state.onBack()

        assertNull(home.state.panel)
        assertFocusOn(home.state.discoverEntry, home)
    }

    @Test
    fun `settings from Discover fall back to its tab once a key took the button away`() {
        val home = Home(newsKey = false)
        home.state.selectPage(TvPage.Discover)
        home.state.openSettings(PanelReturn.Discover, SettingsPage.Main)
        home.keyStatus.value = NewsKeyStatus.Usable

        home.state.closePanel()

        assertFocusOn(home.state.header.tab(TvPage.Discover), home)
    }

    @Test
    fun `a panel from the Discover page puts nothing in the header's state`() {
        val home = Home(newsKey = false)
        home.state.selectPage(TvPage.Discover)

        home.state.openSettings(PanelReturn.Discover, SettingsPage.NewsKey)

        assertNull(home.state.ghost)
    }

    @Test
    fun `a swatch applies its accent`() {
        val home = Home()

        home.state.chooseAccent(TvTokens.Accent.DESIGN)

        assertEquals(listOf(TvTokens.Accent.DESIGN), home.actions.accents)
    }

    @Test
    fun `every swatch has a name and none repeats`() {
        assertEquals(TvTokens.Accent.PALETTE.size, accentChoices.size)
        assertEquals(accentChoices.size, accentChoices.map { it.rgb }.toSet().size)
        assertTrue(TvTokens.Accent.DEFAULT in TvTokens.Accent.PALETTE)
        assertTrue(TvTokens.Accent.DESIGN in TvTokens.Accent.PALETTE)
    }

    @Test
    fun `leaving the screen closes a header panel onto its button`() {
        val home = Home()
        home.state.onHeaderOk(HeaderItem.Settings)

        home.state.onStop()

        assertNull(home.state.panel)
        assertFocusOn(home.state.header.settings, home)
    }

    private fun assertFocusOn(expected: FocusRequester, home: Home) {
        assertSame(expected, home.state.focus.pending?.requester)
    }

    private fun settings(home: Home): HeaderPanel.Settings = home.state.panel as HeaderPanel.Settings

    private class Home(
        cards: List<String> = emptyList(),
        newsKey: Boolean = false,
        installed: List<String> = listOf(DISNEY, NETFLIX, YOUTUBE),
    ) {
        val apps = mutableStateOf<List<TvApp>?>(installed.map(::tvApp))
        val stored = mutableStateOf<StoredDock?>(StoredDock(listOf(NETFLIX, YOUTUBE)))
        val keyStatus = mutableStateOf<NewsKeyStatus?>(if (newsKey) NewsKeyStatus.Usable else NewsKeyStatus.Unset)
        val actions = FakeActions()
        val state = TvHomeState(apps, stored, actions, mutableStateOf(TvPage.Home), keyStatus)

        init {
            state.grid.accept(apps.value.orEmpty())
            state.syncDock()
            state.row.accept(ContinueState.Items(cards.map(::continueItem)), permanentlyDenied = false)
            state.homeArea = if (cards.isEmpty()) HomeArea.Dock else HomeArea.Continue
        }

        fun uninstall(packageName: String) {
            apps.value = apps.value.orEmpty().filterNot { it.packageName == packageName }
            state.grid.accept(apps.value.orEmpty())
            state.syncDock()
        }

        fun hero(): HeroContent? = heroContentOf(state, permanentlyDenied = false, actions)

        fun collapsed(): Boolean? = homeCollapsedOf(state, permanentlyDenied = false, actions)
    }

    private class FakeActions : HomeActions {
        var opens: SystemRoute? = SystemRoute.Settings
        var sealWorks = true
        var clearWorks = true
        var storeOpens = true
        var storeSearches = 0
        val opened = mutableListOf<List<SystemRoute>>()
        val storedKeys = mutableListOf<String>()
        val accents = mutableListOf<Int>()
        var clears = 0

        override fun launchApp(packageName: String): Relaunch? = started()

        override fun openStoreSearch(): Relaunch? {
            storeSearches++
            return if (storeOpens) started() else null
        }

        override fun editDock(edit: (List<String>) -> List<String>) = Unit

        override fun open(routes: List<SystemRoute>): SystemRoute? {
            opened += routes
            return opens
        }

        override fun profile(): ProfileInfo = ProfileInfo(canSwitch = true)

        override fun setAccent(rgb: Int) {
            accents += rgb
        }

        override fun setNewsKey(key: String, done: (Boolean) -> Unit) {
            if (sealWorks) storedKeys += key
            if (holdSaves) held = { done(sealWorks) } else done(sealWorks)
        }

        var holdSaves = false
        var held: (() -> Unit)? = null

        override fun clearNewsKey(done: (Boolean) -> Unit) {
            if (clearWorks) clears++
            done(clearWorks)
        }

        override fun setNewsGenre(genre: String?) = Unit

        override fun setNewsCountry(country: String?, refresh: Boolean) = Unit

        override fun setInputsRow(on: Boolean) = Unit

        override fun launchInput(input: TvInput): Relaunch? = null

        override fun openNews(item: NewsItem): Relaunch? = started()

        override fun openContinue(item: ContinueItem): Relaunch? = started()

        override fun hideContinue(item: ContinueItem) = Unit

        override fun hideNews(showId: String) = Unit

        override fun setNewsFilter(choice: String?) = Unit

        override fun string(id: Int, vararg args: Any): String = "$id${args.joinToString(prefix = ":")}"

        override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
    }

    private companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val DISNEY = "com.disney.disneyplus"
        const val CARD = "card"
        const val OTHER_CARD = "other-card"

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
