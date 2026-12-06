package app.cue.launcher.tv.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import app.cue.launcher.tv.R

enum class TvPage(@param:StringRes val label: Int) {
    Home(R.string.tv_header_home),
    Discover(R.string.tv_header_discover),
    Apps(R.string.tv_header_apps),
}

// The key can stop being usable under an open Discover — turned down by a refresh, wiped from the
// phone — and the page would stand under a tab that is no longer there (TvHomeState.pages); it
// goes home instead.
@Composable
internal fun DiscoverFallbackEffect(state: TvHomeState) {
    LaunchedEffect(state) {
        snapshotFlow { state.hasNewsKey == false && state.page == TvPage.Discover }
            .collect { lost -> if (lost) state.selectPage(TvPage.Home) }
    }
}
