package app.cue.launcher.tv.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester

sealed interface HeaderItem {
    data object Profile : HeaderItem

    data object Search : HeaderItem

    data class Tab(val page: TvPage) : HeaderItem

    data object Settings : HeaderItem

    data object Notifications : HeaderItem
}

@Stable
class HeaderFocus {
    val profile = FocusRequester()
    val search = FocusRequester()
    val settings = FocusRequester()
    val notifications = FocusRequester()

    private val tabs = TvPage.entries.associateWith { FocusRequester() }

    // The item focus last stood on in the header; it outlives the focus, so a panel the item opened
    // still knows where it came from.
    var item: HeaderItem? by mutableStateOf(null)

    fun tab(page: TvPage): FocusRequester = tabs.getValue(page)

    fun requesterFor(item: HeaderItem): FocusRequester = when (item) {
        HeaderItem.Profile -> profile
        HeaderItem.Search -> search
        is HeaderItem.Tab -> tab(item.page)
        HeaderItem.Settings -> settings
        HeaderItem.Notifications -> notifications
    }

    fun owns(requester: FocusRequester): Boolean =
        requester === profile || requester === search || requester === settings || requester === notifications ||
            requester in tabs.values

    // ↑ from the content lands on the active tab on every page; the owner overrode 01-UX-CHOVANI.md
    // §4, which sends Home to Search.
    fun entryFor(page: TvPage): FocusRequester = tab(page)
}
