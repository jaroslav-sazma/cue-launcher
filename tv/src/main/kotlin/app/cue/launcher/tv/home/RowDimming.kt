package app.cue.launcher.tv.home

// 01-UX-CHOVANI.md §12: the rows focus is not in sit dimmed. With focus in the header the anchor's row
// stands for it, and with the filter panel open the row it filters does. A panel opened from a row
// leaves that row lit, so nothing flickers as the panel comes and goes.
internal fun homeRowDimmed(row: HomeArea, focused: HomeArea, ghost: Anchor?, filtering: FilterRow?): Boolean = when {
    filtering != null -> row != filtering.homeArea
    ghost != null -> row != ghost.area.homeArea
    else -> row != focused
}

internal fun discoverRowDimmed(rowId: String, index: Int, activeIndex: Int, ghost: Anchor?): Boolean =
    if (ghost != null) ghost.key != rowId else index != activeIndex

private val FilterRow.homeArea: HomeArea
    get() = when (this) {
        FilterRow.Continue -> HomeArea.Continue
        FilterRow.News -> HomeArea.News
    }

private val AnchorArea.homeArea: HomeArea?
    get() = when (this) {
        AnchorArea.Continue -> HomeArea.Continue
        AnchorArea.Dock -> HomeArea.Dock
        AnchorArea.News -> HomeArea.News
        AnchorArea.Inputs -> HomeArea.Inputs
        AnchorArea.Grid, AnchorArea.Discover -> null
    }
