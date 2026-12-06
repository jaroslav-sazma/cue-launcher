package app.cue.launcher.tv.home

import androidx.compose.runtime.Immutable
import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.TextResources

// A line of the filter panel as drawn: group names the group it opens, mark says it is the default.
@Immutable
data class FilterLine(
    val label: String,
    val count: Int,
    val group: String? = null,
    val glyph: String? = null,
    val mark: String? = null,
)

@Immutable
data class FilterPanelContent(
    val key: FilterPanel,
    val kicker: String,
    val title: String,
    val lines: List<FilterLine>,
    val selected: Int,
)

// What the filter card or the panel stands for: the row's name, the current choice and the count.
@Immutable
data class RowFilterText(val row: FilterRow, val rowTitle: String, val choice: String, val count: Int)

internal fun rowFilterTextOf(state: TvHomeState, target: FilterRow, text: TextResources): RowFilterText =
    when (target) {
        FilterRow.Continue -> RowFilterText(
            target,
            text.string(R.string.tv_continue_row_title),
            continueFilterName(state.row.filter, state.row.unfiltered, text),
            state.row.cardKeys.size,
        )
        FilterRow.News -> RowFilterText(
            target,
            text.string(R.string.tv_news_row_title),
            newsFilterName(state.feed.genres.applied, state.feed.genres, text),
            state.news.items.size,
        )
    }

internal fun filterCountText(filter: RowFilterText, text: TextResources): String = when (filter.row) {
    FilterRow.Continue -> text.plural(R.plurals.tv_filter_count_continue, filter.count, filter.count)
    FilterRow.News -> text.plural(R.plurals.tv_filter_count_news, filter.count, filter.count)
}

// The hero on the filter card (01-UX-CHOVANI.md §5.1); Back is offered only with something to clear.
internal fun filterCardHeroOf(filter: RowFilterText, active: Boolean, text: TextResources): HeroContent = HeroContent(
    kicker = text.string(R.string.tv_filter_kicker, filter.rowTitle),
    title = filter.choice,
    meta = listOf(filterCountText(filter, text)),
    hints = listOfNotNull(
        HeroHint(text.string(R.string.tv_hint_ok), text.string(R.string.tv_filter_hint_open)),
        HeroHint(text.string(R.string.tv_hint_right), text.string(R.string.tv_filter_hint_to_row)),
        if (active) HeroHint(text.string(R.string.tv_hint_back), text.string(R.string.tv_filter_hint_clear)) else null,
    ),
)

// The hero while the panel is open, as design/TVFiltr.dc.html draws it: the choice, how many titles
// it leaves, and that the row behind already shows them.
internal fun filterPanelHeroOf(filter: RowFilterText, text: TextResources): HeroContent = HeroContent(
    kicker = text.string(R.string.tv_filter_live_kicker, filter.choice),
    title = filterCountText(filter, text),
    meta = listOf(text.string(R.string.tv_filter_live_meta)),
    hints = listOf(
        HeroHint(text.string(R.string.tv_hint_up_down), text.string(R.string.tv_filter_hint_choose)),
        HeroHint(text.string(R.string.tv_hint_right_or_ok), text.string(R.string.tv_filter_hint_to_row)),
        HeroHint(text.string(R.string.tv_hint_back), text.string(R.string.tv_filter_hint_undo)),
    ),
)

// The hero of a Home row while its filter card or panel has the focus; null otherwise.
internal fun rowFilterHeroOf(state: TvHomeState, target: FilterRow, text: TextResources): HeroContent? {
    val focusRow = if (target == FilterRow.Continue) state.row else state.news
    return when {
        state.filters.panel?.row == target -> filterPanelHeroOf(rowFilterTextOf(state, target, text), text)
        focusRow.filterFocused ->
            filterCardHeroOf(rowFilterTextOf(state, target, text), state.filters.isActive(target), text)
        else -> null
    }
}

internal fun filterPanelContentOf(state: TvHomeState, text: TextResources): FilterPanelContent? {
    val panel = state.filters.panel ?: return null
    val lines = when (panel.row) {
        FilterRow.Continue -> continueLines(state.row.filterOptions, state.row.unfiltered, text)
        FilterRow.News -> newsLines(state.feed.options, text)
    }
    return FilterPanelContent(
        key = panel,
        kicker = text.string(R.string.tv_filter_panel_kicker),
        title = text.string(rowTitleOf(panel.row)),
        lines = lines,
        selected = state.filters.selectedIndex(),
    )
}

private fun continueLines(
    options: List<FilterOption<ContinueFilter>>,
    items: List<ContinueItem>,
    text: TextResources,
): List<FilterLine> {
    var lastGroup: FilterGroup? = null
    return options.map { option ->
        val group = option.group?.takeIf { it != lastGroup }
        lastGroup = option.group
        FilterLine(
            label = option.label ?: continueFilterName(option.filter, items, text),
            count = option.count,
            group = group?.let {
                text.string(
                    when (it) {
                        FilterGroup.Service -> R.string.tv_filter_group_service
                        FilterGroup.Time -> R.string.tv_filter_group_time
                    },
                )
            },
            glyph = GLYPH_TIME.takeIf { option.filter == ContinueFilter.Short },
        )
    }
}

private fun newsLines(options: List<FilterOption<String>>, text: TextResources): List<FilterLine> =
    options.map { option ->
        FilterLine(
            label = option.label ?: text.string(R.string.tv_settings_genre_all),
            count = option.count,
            mark = if (option.isDefault) text.string(R.string.tv_filter_default) else null,
        )
    }

private fun rowTitleOf(row: FilterRow): Int = when (row) {
    FilterRow.Continue -> R.string.tv_continue_row_title
    FilterRow.News -> R.string.tv_news_row_title
}

private const val GLYPH_TIME = "clock-outline"
