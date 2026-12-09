package app.cue.launcher.tv.home

import androidx.compose.runtime.mutableStateOf
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueKind
import app.cue.launcher.tv.home.RowFiltersTest.Companion.JELLYFIN
import app.cue.launcher.tv.home.RowFiltersTest.Companion.NETFLIX
import app.cue.launcher.tv.home.RowFiltersTest.Companion.continueItem
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.item
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.system.ProfileInfo
import app.cue.launcher.tv.system.SystemRoute

// A Home with a short Netflix episode, a long Jellyfin one and an untimed Netflix clip in Continue,
// and two comedies and a crime title in News, for tests that only read what the state derives.
internal object TvHomeStateFixture {
    fun home(features: FeatureActions = NoFeatureActions): TvHomeState {
        val state = TvHomeState(
            mutableStateOf(emptyList()),
            mutableStateOf(StoredDock(emptyList())),
            NoActions,
            mutableStateOf(TvPage.Home),
            mutableStateOf(NewsKeyStatus.Usable),
            featureActions = features,
        )
        state.row.accept(
            allRead(
                listOf(
                    continueItem("n1", NETFLIX, "Netflix", ContinueKind.Series, remainingMinutes = 12),
                    continueItem("j1", JELLYFIN, "Jellyfin", ContinueKind.Series, remainingMinutes = 45),
                    continueItem("n2", NETFLIX, "Netflix", ContinueKind.Other, remainingMinutes = null),
                ),
            ),
            permanentlyDenied = false,
        )
        state.feed.accept(NewsInput(listOf(item("a", "comedy"), item("b", "comedy"), item("c", "crime"))))
        return state
    }

    private object NoActions : HomeActions {
        override fun launchApp(packageName: String): Relaunch? = started()

        override fun openStoreSearch(): Relaunch? = started()

        override fun editDock(edit: (List<String>) -> List<String>) = Unit

        override fun open(routes: List<SystemRoute>): SystemRoute? = null

        override fun profile(): ProfileInfo = ProfileInfo(canSwitch = false)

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

        override fun string(id: Int, vararg args: Any): String = "$id"

        override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
    }
}

// A fake launch that started; starting it again succeeds too.
internal fun started(): Relaunch = Relaunch { true }

internal fun startedIf(ok: Boolean): Relaunch? = if (ok) started() else null
