package app.cue.launcher.tv.home

// Back's rewind (01-UX-CHOVANI.md §9) in its order, steps 2 to 11; the first that applies is taken.
// Step 1, the way back from an app the launcher started, is the system's.
enum class BackStep {
    RevertFilter,
    CancelMove,
    ClosePanel,
    ToAnchor,
    ClearCardFilter,
    ToRowStart,
    ClearRowFilter,
    ToSectionStart,
    ToHome,
    AtStart,
}

// Where focus stands in the shown page's content as far as the rewind cares: the Home row whose
// filter it may clear, whether focus is on that row's filter card, which counts as before the row's
// first item, and whether it is at its row's first item and at the section's.
internal data class BackSpot(
    val filterRow: FilterRow?,
    val onFilterCard: Boolean,
    val atRowStart: Boolean,
    val atSectionStart: Boolean,
) {
    companion object {
        // Focus in the header with no anchor to return to: nothing of the content applies.
        val Outside = BackSpot(filterRow = null, onFilterCard = false, atRowStart = true, atSectionStart = true)
    }
}

internal fun TvHomeState.backStep(): BackStep =
    layerStep() ?: contentStep(if (headerHasFocus) BackSpot.Outside else backSpot())

private fun TvHomeState.layerStep(): BackStep? = when {
    filters.panel != null -> BackStep.RevertFilter
    dock.move != null -> BackStep.CancelMove
    titleOptions != null || options != null || panel != null -> BackStep.ClosePanel
    headerHasFocus && anchor() != null -> BackStep.ToAnchor
    else -> null
}

private fun TvHomeState.contentStep(spot: BackSpot): BackStep {
    val filtered = spot.filterRow?.let(filters::isActive) == true
    return when {
        spot.onFilterCard && filtered -> BackStep.ClearCardFilter
        !spot.atRowStart -> BackStep.ToRowStart
        filtered -> BackStep.ClearRowFilter
        !spot.atSectionStart -> BackStep.ToSectionStart
        page != TvPage.Home -> BackStep.ToHome
        else -> BackStep.AtStart
    }
}

// The Apps grid has no row start of its own (§9 step 7); the search field under it is a row of one.
internal fun TvHomeState.backSpot(): BackSpot = when (page) {
    TvPage.Home -> when (homeArea) {
        HomeArea.Continue -> homeRowSpot(row, row.content.keys, FilterRow.Continue)
        HomeArea.Dock -> dock.keys.first().let { first ->
            BackSpot(null, onFilterCard = false, atRowStart = dock.entryKey() == first, atSectionStart = atHomeStart())
        }
        HomeArea.News -> homeRowSpot(news, news.cardKeys, FilterRow.News)
        HomeArea.Inputs -> homeRowSpot(inputs, inputs.cardKeys, filterRow = null)
    }
    TvPage.Apps -> {
        val first = grid.apps.firstOrNull()?.packageName ?: APPS_SEARCH_KEY
        BackSpot(null, onFilterCard = false, atRowStart = true, atSectionStart = (grid.entryKey() ?: first) == first)
    }
    TvPage.Discover -> discoverSpot()
}

// Home's first item (§10): the Continue row's first card, or without one the dock's first tile.
internal fun TvHomeState.atHomeStart(): Boolean {
    val first = row.content.keys.firstOrNull()
    return if (first != null) {
        homeArea == HomeArea.Continue && !row.filterFocused && (row.rememberedKey ?: first) == first
    } else {
        homeArea == HomeArea.Dock && dock.entryKey() == dock.keys.first()
    }
}

// keys are the row's items; only a row of cards has a filter card in front of them, and the Inputs
// row has none at all.
private fun TvHomeState.homeRowSpot(state: KeyedRowState, keys: List<String>, filterRow: FilterRow?): BackSpot {
    val first = keys.firstOrNull()
    val hasCards = state.cardKeys.isNotEmpty()
    val onFilterCard = hasCards && state.filterFocused
    val atRowStart = !onFilterCard && (state.rememberedKey ?: first) == first
    return BackSpot(filterRow?.takeIf { hasCards }, onFilterCard, atRowStart, atHomeStart())
}

// Without rows only the key button, or nothing, stands on the page.
private fun TvHomeState.discoverSpot(): BackSpot {
    val firstRow = discover.rows.firstOrNull()?.id ?: return BackSpot.Outside
    val rowId = discover.activeRowId ?: firstRow
    val state = discover.rowState(rowId)
    val first = state.cardKeys.firstOrNull()
    val atRowStart = (state.rememberedKey ?: first) == first
    return BackSpot(null, onFilterCard = false, atRowStart, atSectionStart = atRowStart && rowId == firstRow)
}
