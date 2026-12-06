package app.cue.launcher.tv.home

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.TvPayload
import app.cue.launcher.tv.R
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.item
import app.cue.launcher.tv.scenes.HomeRows
import app.cue.launcher.tv.scenes.ManualChoice
import app.cue.launcher.tv.scenes.SceneState
import app.cue.launcher.tv.scenes.SceneStatus
import app.cue.launcher.tv.scenes.accentOf
import app.cue.launcher.tv.scenes.homeRowsOf
import app.cue.launcher.tv.scenes.sceneNewsGenre
import app.cue.launcher.tv.scenes.shownDock
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class SceneHomeTest {

    @Nested
    inner class Derivations {

        @Test
        fun `rows a scene does not list are hidden, and without rows nothing is`() {
            assertEquals(HomeRows(), homeRowsOf(null))
            assertEquals(HomeRows(), homeRowsOf(TvPayload(accent = "#FFFFFF")))
            assertEquals(
                HomeRows(continueShown = false, inputsShown = false),
                homeRowsOf(TvPayload(rows = listOf("news"))),
            )
            assertEquals(
                HomeRows(continueShown = true, newsShown = true, inputsShown = false),
                homeRowsOf(TvPayload(rows = listOf("news", "continue"))),
            )
            assertEquals(HomeRows(false, false, true), homeRowsOf(TvPayload(rows = listOf("inputs"))))
            assertEquals(HomeRows(false, false, false), homeRowsOf(TvPayload(rows = emptyList())))
        }

        @Test
        fun `the dock is the scene's while it sets one, installed apps only`() {
            val installed = setOf(NETFLIX, YOUTUBE, DISNEY)
            val look = TvPayload(dock = listOf(DISNEY, "not.installed", NETFLIX))

            assertEquals(listOf(DISNEY, NETFLIX), shownDock(listOf(YOUTUBE), look, editingBase = false, installed))
            assertEquals(listOf(YOUTUBE), shownDock(listOf(YOUTUBE), look, editingBase = true, installed))
            assertEquals(listOf(YOUTUBE), shownDock(listOf(YOUTUBE), TvPayload(), editingBase = false, installed))
            val empty = TvPayload(dock = emptyList())
            assertEquals(emptyList<String>(), shownDock(listOf(YOUTUBE), empty, editingBase = false, installed))
        }

        @Test
        fun `the accent and the genre are the scene's while it sets them`() {
            assertEquals(0x123456, accentOf(0xABCDEF, TvPayload(accent = "#123456")))
            assertEquals(0xABCDEF, accentOf(0xABCDEF, TvPayload(accent = "nonsense")))
            assertEquals(0xABCDEF, accentOf(0xABCDEF, null))
            assertEquals("comedy", sceneNewsGenre(TvPayload(newsGenre = "comedy")))
            assertEquals(NEWS_ALL_GENRES, sceneNewsGenre(TvPayload(newsGenre = "all")))
            assertNull(sceneNewsGenre(TvPayload()))
        }
    }

    @Nested
    inner class Dock {

        @Test
        fun `the dock shows the scene's apps and the grid still edits the stored ones`() {
            val home = Home(look = TvPayload(dock = listOf(DISNEY)))

            assertEquals(listOf(DISNEY), home.state.dockOrder)
            assertEquals(listOf(NETFLIX, YOUTUBE), home.state.baseDockOrder)
            assertEquals(listOf(DISNEY), home.state.dock.apps.map(TvApp::packageName))

            home.state.showGridOptions(home.app(DISNEY))
            assertEquals(listOf(AppOption.Launch, AppOption.AddToDock, AppOption.Cancel), home.request().options)
            home.state.choose(home.request(), AppOption.AddToDock)
            assertEquals(home.actions.string(R.string.tv_toast_dock_added_base, DISNEY), home.state.toast.message?.text)
        }

        @Test
        fun `a long press on a scene's dock offers the stored dock, which then stands in until focus leaves`() {
            val home = Home(look = TvPayload(dock = listOf(DISNEY, YOUTUBE)))
            home.state.homeArea = HomeArea.Dock

            home.state.showDockOptions(home.app(YOUTUBE))
            val request = home.request()
            assertEquals(listOf(AppOption.EditBaseDock, AppOption.Cancel), request.options)
            assertEquals(home.actions.string(R.string.tv_dock_scene_kicker, "Evening"), request.kicker)

            home.state.choose(request, AppOption.EditBaseDock)
            home.sync()
            assertTrue(home.state.editingBaseDock)
            assertEquals(listOf(NETFLIX, YOUTUBE), home.state.dock.apps.map(TvApp::packageName))
            assertSame(home.state.dock.requesterFor(YOUTUBE), home.state.focus.pending?.requester)

            home.state.showDockOptions(home.app(NETFLIX))
            assertEquals(optionsFor(OptionsOrigin.Dock(NETFLIX), inDock = true), home.request().options)
            home.state.choose(home.request(), AppOption.Cancel)

            home.state.homeArea = HomeArea.News
            home.sync()
            assertFalse(home.state.editingBaseDock)
            assertEquals(listOf(DISNEY, YOUTUBE), home.state.dock.apps.map(TvApp::packageName))
        }

        @Test
        fun `an app the stored dock lacks hands focus to its first tile`() {
            val home = Home(look = TvPayload(dock = listOf(DISNEY)))

            home.state.showDockOptions(home.app(DISNEY))
            home.state.choose(home.request(), AppOption.EditBaseDock)

            assertSame(home.state.dock.requesterFor(NETFLIX), home.state.focus.pending?.requester)
        }

        @Test
        fun `focus going to the header or a panel it opens ends the editing of the stored dock`() {
            val home = Home(look = TvPayload(dock = listOf(DISNEY)))
            home.state.homeArea = HomeArea.Dock

            home.state.showDockOptions(home.app(DISNEY))
            home.state.choose(home.request(), AppOption.EditBaseDock)
            home.state.headerHasFocus = true
            assertFalse(home.state.editingBaseDock)

            home.state.headerHasFocus = false
            home.state.showDockOptions(home.app(DISNEY))
            home.state.choose(home.request(), AppOption.EditBaseDock)
            home.state.openSettings(PanelReturn.Settings, SettingsPage.Main)
            assertFalse(home.state.editingBaseDock)
        }

        @Test
        fun `a scene's dock taking the place of the stored one ends a move unsaved`() {
            val home = Home()
            home.state.homeArea = HomeArea.Dock
            home.state.showDockOptions(home.app(NETFLIX))
            home.state.choose(home.request(), AppOption.Move)
            home.state.dock.step(1)

            home.look(TvPayload(dock = listOf(DISNEY, NETFLIX, YOUTUBE)))
            home.state.saveMove()

            assertNull(home.state.dock.move)
            assertEquals(listOf(NETFLIX, YOUTUBE), home.stored.value?.packages)
            assertEquals(home.actions.string(R.string.tv_toast_move_cancelled), home.state.toast.message?.text)
        }

        @Test
        fun `under an empty scene dock All apps offers the stored dock`() {
            assertFalse(Home().state.showAllAppsOptions())
            val home = Home(look = TvPayload(dock = emptyList()))

            assertTrue(home.state.showAllAppsOptions())
            assertEquals(sceneDockOptions, home.request().options)
            home.state.choose(home.request(), AppOption.EditBaseDock)
            home.sync()

            assertTrue(home.state.editingBaseDock)
            assertEquals(listOf(NETFLIX, YOUTUBE), home.state.dock.apps.map(TvApp::packageName))
            assertSame(home.state.dock.requesterFor(DOCK_ALL_APPS_KEY), home.state.focus.pending?.requester)
        }

        @Test
        fun `Home ends the editing of the stored dock`() {
            val home = Home(look = TvPayload(dock = listOf(DISNEY)))
            home.state.showDockOptions(home.app(DISNEY))
            home.state.choose(home.request(), AppOption.EditBaseDock)

            home.state.onHomePressed()

            assertFalse(home.state.editingBaseDock)
            assertTrue(home.state.dockFromScene)
        }
    }

    @Nested
    inner class Rows {

        @Test
        fun `a scene that hides Continue empties the row and hands its focus to the dock`() {
            val home = Home()
            home.state.row.onFocused("c1")
            home.state.row.hasFocus = true

            home.look(TvPayload(rows = listOf("news")))

            assertEquals(ContinueRowContent.Items(emptyList()), home.state.row.content)
            assertEquals(PendingFocus.Away, home.state.row.pendingFocus)

            home.look(null)
            assertEquals(listOf("c1"), home.state.row.content.keys)
        }

        @Test
        fun `with Continue hidden Home starts at the dock`() {
            val home = Home(look = TvPayload(rows = listOf("news")))

            home.state.onHomePressed()

            assertEquals(HomeArea.Dock, home.state.homeArea)
        }

        @Test
        fun `a scene that hides News empties Home's row and leaves Discover its titles`() {
            val home = Home()

            home.look(TvPayload(rows = listOf("continue")))

            assertTrue(home.state.news.items.isEmpty())
            assertEquals(3, home.state.feed.visible.size)
        }
    }

    @Nested
    inner class Genre {

        @Test
        fun `the scene's genre stands in for the default, and the settings keep their own`() {
            val home = Home()
            home.news(sceneGenre = "crime")

            assertEquals("crime", home.state.newsGenres.applied)
            assertEquals("crime", home.state.newsGenres.default)
            assertEquals("comedy", home.state.newsGenres.baseDefault)
            assertEquals(listOf("c"), home.state.news.items.map(NewsItem::key))
        }

        @Test
        fun `the scene's genre puts the stored choice aside without touching it, and its end brings it back`() {
            val home = Home()
            home.state.syncNewsChoice("crime")
            assertEquals("crime", home.state.newsGenres.applied)

            home.news(sceneGenre = "comedy")
            assertEquals("comedy", home.state.newsGenres.applied)
            home.state.syncNewsChoice("crime")
            assertEquals("comedy", home.state.newsGenres.applied)

            home.news(sceneGenre = null)
            assertEquals("crime", home.state.newsGenres.applied)
            assertTrue(home.actions.filters.isEmpty())
        }

        @Test
        fun `a start under the scene comes to what a flip while running does`() {
            val storeFirst = Home(newsAccepted = false)
            storeFirst.state.syncNewsChoice("crime")
            storeFirst.news(sceneGenre = "comedy")
            val newsFirst = Home(newsAccepted = false)
            newsFirst.news(sceneGenre = "comedy")
            newsFirst.state.syncNewsChoice("crime")
            val flipped = Home()
            flipped.state.syncNewsChoice("crime")
            flipped.news(sceneGenre = "comedy")

            listOf(storeFirst, newsFirst, flipped).forEach { home ->
                assertEquals("comedy", home.state.newsGenres.applied)
                home.news(sceneGenre = null)
                assertEquals("crime", home.state.newsGenres.applied)
                assertTrue(home.actions.filters.isEmpty())
            }
        }

        @Test
        fun `a choice made on the row under the scene lasts as long as the scene and is not stored`() {
            val home = Home()
            home.state.syncNewsChoice("crime")
            home.news(sceneGenre = "comedy")

            home.state.filters.open(FilterRow.News)
            home.state.feed.choose(NEWS_ALL_GENRES)
            home.state.filters.confirm()
            assertNull(home.state.newsGenres.applied)
            home.state.filters.clear(FilterRow.News)
            assertEquals("comedy", home.state.newsGenres.applied)
            home.state.feed.choose(NEWS_ALL_GENRES)

            home.news(sceneGenre = null)
            assertEquals("crime", home.state.newsGenres.applied)
            assertTrue(home.actions.filters.isEmpty())
        }
    }

    @Nested
    inner class ScenesPage {

        @Test
        fun `OK on a manual scene asks how long, and the choice switches it on`() {
            val home = Home(statuses = listOf(status(MOVIE, manual = true)))
            home.openScenes()

            home.state.sceneMenu.onOk("movie")
            assertEquals(SceneDialog.Duration("movie"), home.view().dialog)

            home.state.sceneMenu.choose(SceneOption.ThreeHours)
            assertEquals(listOf("on movie ThreeHours"), home.sceneActions.calls)
            assertEquals(ScenesView(focusId = "movie", focusIndex = 0), home.view())
            assertEquals(home.actions.string(R.string.tv_toast_scene_on, "Movie"), home.state.toast.message?.text)
        }

        @Test
        fun `OK on a scene on by hand switches it off`() {
            val home = Home(statuses = listOf(status(MOVIE, manual = true, manualOn = true)))
            home.openScenes()

            home.state.sceneMenu.onOk("movie")

            assertEquals(listOf("off movie"), home.sceneActions.calls)
            assertNull(home.view().dialog)
        }

        @Test
        fun `OK on a scene without the switch, or one that cannot take it now, only says so`() {
            val timed = status(EVENING, manual = false)
            val gated = status(MOVIE, manual = true, switchable = false)
            val base = status(Scene(id = "base", name = "Base", tv = TvPayload()), manual = false)
            val home = Home(statuses = listOf(timed, gated, base))
            home.openScenes()

            home.state.sceneMenu.onOk("evening")
            assertEquals(home.actions.string(R.string.tv_toast_scene_automatic), home.state.toast.message?.text)
            home.state.sceneMenu.onOk("base")
            assertEquals(home.actions.string(R.string.tv_toast_scene_fallback), home.state.toast.message?.text)
            home.state.sceneMenu.onOk("movie")
            assertEquals(home.actions.string(R.string.tv_toast_scene_not_now), home.state.toast.message?.text)
            assertNull(home.view().dialog)
            assertTrue(home.sceneActions.calls.isEmpty())
        }

        @Test
        fun `a hold asks before deleting, and focus goes to the row now in its place`() {
            val home = Home(statuses = listOf(status(EVENING, manual = false), status(MOVIE, manual = true)))
            home.openScenes()

            home.state.sceneMenu.onHold("movie")
            assertEquals(listOf(SceneOption.Delete, SceneOption.Cancel), sceneOptionsFor(home.view().dialog!!))
            home.state.sceneMenu.choose(SceneOption.Delete)

            assertEquals(listOf("delete movie"), home.sceneActions.calls)
            assertEquals(ScenesView(focusIndex = 1), home.view())
        }

        @Test
        fun `Back closes a dialog onto its scene, then leaves the page for the main one`() {
            val home = Home(statuses = listOf(status(MOVIE, manual = true)))
            home.openScenes()
            home.state.sceneMenu.onHold("movie")

            home.state.onBack()
            assertEquals(ScenesView(focusId = "movie"), home.view())

            home.state.onBack()
            val panel = home.state.panel as HeaderPanel.Settings
            assertEquals(SettingsPage.Main, panel.page)
            assertEquals(SettingsPage.Scenes, panel.cameFrom)
        }

        @Test
        fun `a dialog whose scene went away closes`() {
            val home = Home(statuses = listOf(status(MOVIE, manual = true)))
            home.openScenes()
            home.state.sceneMenu.onOk("movie")

            home.statuses(emptyList())
            home.state.sceneMenu.choose(SceneOption.OneHour)

            assertNull(home.view().dialog)
            assertTrue(home.sceneActions.calls.isEmpty())
        }
    }

    private class Home(
        look: TvPayload? = null,
        statuses: List<SceneStatus> = emptyList(),
        newsAccepted: Boolean = true,
    ) {
        val apps = mutableStateOf<List<TvApp>?>(listOf(DISNEY, NETFLIX, YOUTUBE).map(::tvApp))
        val stored = mutableStateOf<StoredDock?>(StoredDock(listOf(NETFLIX, YOUTUBE)))
        val actions = Actions()
        private val lookState: MutableState<HomeLook> = mutableStateOf(lookOf(look, statuses))
        val sceneActions = RecordingScenes(lookState)
        val state = TvHomeState(
            apps,
            stored,
            actions,
            mutableStateOf(TvPage.Home),
            mutableStateOf(NewsKeyStatus.Usable),
            NoNotifications,
            sceneActions,
        )

        init {
            state.row.accept(ContinueState.Items(listOf(continueItem("c1", NETFLIX))), permanentlyDenied = false)
            if (newsAccepted) state.acceptNews(NewsInput(TITLES))
            sync()
        }

        fun app(packageName: String): TvApp = apps.value.orEmpty().first { it.packageName == packageName }

        fun request(): OptionsRequest = requireNotNull(state.options)

        fun sync() {
            state.grid.accept(apps.value.orEmpty())
            state.syncDock()
        }

        fun look(look: TvPayload?) {
            lookState.value = lookOf(look, lookState.value.scenes.scenes)
            state.applyRows()
            sync()
        }

        fun statuses(statuses: List<SceneStatus>) {
            lookState.value = lookState.value.copy(scenes = lookState.value.scenes.copy(scenes = statuses))
        }

        fun news(sceneGenre: String?) = state.acceptNews(NewsInput(TITLES, sceneGenre = sceneGenre))

        fun openScenes() {
            state.openSettings(PanelReturn.Settings, SettingsPage.Main)
            state.showSettingsPage(SettingsPage.Scenes)
        }

        fun view(): ScenesView = (state.panel as HeaderPanel.Settings).scenes

        inner class Actions : HomeActions {
            val filters = mutableListOf<String?>()

            override fun launchApp(packageName: String): Relaunch? = started()

            override fun openStoreSearch(): Relaunch? = started()

            override fun editDock(edit: (List<String>) -> List<String>) {
                stored.value = StoredDock(edit(stored.value?.packages.orEmpty()))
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

            override fun setNewsFilter(choice: String?) {
                filters += choice
            }

            override fun string(id: Int, vararg args: Any): String = "$id${args.joinToString(prefix = ":")}"

            override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
        }
    }

    private class RecordingScenes(private val state: MutableState<HomeLook>) : SceneSource {
        val calls = mutableListOf<String>()

        override val look: HomeLook get() = state.value

        override fun switchOn(sceneId: String, choice: ManualChoice) {
            calls += "on $sceneId $choice"
        }

        override fun switchOff(sceneId: String) {
            calls += "off $sceneId"
        }

        override fun delete(sceneId: String) {
            calls += "delete $sceneId"
        }
    }

    private companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val YOUTUBE = "com.google.android.youtube.tv"
        const val DISNEY = "com.disney.disneyplus"

        val TITLES = listOf(item("a", "comedy"), item("b", "comedy"), item("c", "crime"))
        val MOVIE = Scene(id = "movie", name = "Movie", conditions = listOf(Condition.Manual), tv = TvPayload())
        val EVENING = Scene(
            id = "evening",
            name = "Evening",
            conditions = listOf(Condition.TimeWindow(from = "18:00", to = "23:00")),
            tv = TvPayload(),
        )

        fun tvApp(packageName: String) = TvApp(packageName, "$packageName.Main", packageName, 0L)

        // A look comes with the scene that wears it, named Evening.
        fun lookOf(look: TvPayload?, statuses: List<SceneStatus>) = HomeLook(
            accent = 0xABCDEF,
            scenes = SceneState(statuses, winner = look?.let { EVENING.copy(tv = it) }),
        )

        fun status(scene: Scene, manual: Boolean, manualOn: Boolean = false, switchable: Boolean = manual) =
            SceneStatus(scene, active = manualOn, manual = manual, manualOn = manualOn, switchable = switchable)
    }
}
