package app.cue.launcher.tv.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.ContinueItem

enum class FilterRow { Continue, News }

// The filter panel, with the filter the row had when it opened: Back goes back to it.
sealed interface FilterPanel {
    val row: FilterRow

    data class Continue(val original: ContinueFilter) : FilterPanel {
        override val row: FilterRow get() = FilterRow.Continue
    }

    data class News(val original: String?) : FilterPanel {
        override val row: FilterRow get() = FilterRow.News
    }
}

// The rows' filters on Home (01-UX-CHOVANI.md §5.3, §9 steps 2, 6 and 8): the filter card, the
// panel that changes the filter live, and clearing it. The Continue filter is the session's; the
// News row's choice is the profile's, stored once the panel confirms it or Back clears it — except
// under a scene's genre, where it lasts only as long as the scene (see TvHomeState.acceptNews).
@Suppress("TooManyFunctions") // one entry point per key of the filter card and of its panel
@Stable
internal class HomeFilters(
    private val row: ContinueRowState,
    private val news: NewsRowState,
    private val feed: NewsFeed,
    private val focus: FocusMover,
    private val toast: TvToastState,
    private val actions: HomeActions,
) {
    var panel: FilterPanel? by mutableStateOf(null)
        private set

    fun isActive(target: FilterRow): Boolean = when (target) {
        FilterRow.Continue -> row.filter != ContinueFilter.All
        FilterRow.News -> feed.active
    }

    // The card is tinted while its filter is not the default, and while its panel is open.
    fun isTinted(target: FilterRow): Boolean = isActive(target) || panel?.row == target

    fun open(target: FilterRow) {
        panel = when (target) {
            FilterRow.Continue -> FilterPanel.Continue(row.filter)
            FilterRow.News -> FilterPanel.News(feed.choice)
        }
    }

    // The line of the panel that stands for the row shown.
    fun selectedIndex(): Int = when (panel?.row) {
        FilterRow.Continue -> row.filterOptions.indexOfFirst { it.filter == row.filter }
        FilterRow.News -> feed.options.indexOfFirst { it.shows(feed.genres.applied) }
        null -> -1
    }.coerceAtLeast(0)

    // ↑↓ in the panel: the next line is applied at once, the row refilters behind the panel.
    fun step(delta: Int) {
        val index = selectedIndex() + delta
        when (panel?.row) {
            FilterRow.Continue -> row.filterOptions.getOrNull(index)?.let { row.applyFilter(it.filter) }
            FilterRow.News -> feed.options.getOrNull(index)?.let { feed.choose(it.filter) }
            null -> Unit
        }
    }

    // → or OK: the filter stays and focus goes to the first card of the row it left.
    fun confirm() {
        val shown = panel ?: return
        panel = null
        if (shown is FilterPanel.News && feed.sceneGenre == null) actions.setNewsFilter(feed.choice)
        focus.request(firstCard(shown.row))
    }

    // Back: the filter the panel opened with comes back, and focus to the filter card.
    fun revert() {
        dropPanel()?.let { focus.request(cardOf(it)) }
    }

    // Home closes the panel as Back would and resets the Continue filter; focus is Home's to place.
    fun onHome() {
        dropPanel()
        row.applyFilter(ContinueFilter.All)
    }

    // Back on the filter card clears an active filter, then goes to the first card either way, as the
    // prototype does.
    fun cardBack(target: FilterRow) {
        if (isActive(target)) clear(target)
        focus.request(firstCard(target))
    }

    // Back on a row's first card with an active filter clears it; the refiltered row's first card
    // takes the focus.
    fun clear(target: FilterRow) {
        when (target) {
            FilterRow.Continue -> row.applyFilter(ContinueFilter.All)
            FilterRow.News -> {
                feed.choose(null)
                if (feed.sceneGenre == null) actions.setNewsFilter(null)
            }
        }
        toast.show(actions.string(R.string.tv_toast_filter_cleared))
    }

    // Holding OK on a Continue card offers the quick way to a service filter (§5.3).
    fun onlyService(item: ContinueItem, service: String) {
        row.applyFilter(ContinueFilter.Service(item.packageName))
        focus.request(firstCard(FilterRow.Continue))
        toast.show(actions.string(R.string.tv_toast_filter_service, service))
    }

    private fun dropPanel(): FilterRow? {
        val shown = panel ?: return null
        panel = null
        when (shown) {
            is FilterPanel.Continue -> row.applyFilter(shown.original)
            is FilterPanel.News -> feed.choose(shown.original)
        }
        return shown.row
    }

    private fun cardOf(target: FilterRow): FocusRequester = when (target) {
        FilterRow.Continue -> row.filterRequester
        FilterRow.News -> news.filterRequester
    }

    private fun firstCard(target: FilterRow): FocusRequester {
        val state: KeyedRowState = if (target == FilterRow.Continue) row else news
        return state.cardKeys.firstOrNull()?.let(state::requesterFor) ?: cardOf(target)
    }
}
