package app.cue.launcher.tv.apps

sealed interface GridTarget {
    data class Item(val index: Int) : GridTarget

    data object Header : GridTarget

    data object Search : GridTarget
}

enum class GridStep { Up, Down }

// ↑↓ hold the column (01-UX-CHOVANI.md §7, §12): never a step sideways, except into a shorter last
// row, which takes its nearest item. Above the first row is the header, below the last the search
// field.
fun gridTarget(index: Int, count: Int, columns: Int, step: GridStep): GridTarget {
    require(columns > 0) { "A grid has at least one column" }
    require(index in 0 until count) { "Index $index is outside a grid of $count" }
    val row = index / columns
    val lastRow = (count - 1) / columns
    return when (step) {
        GridStep.Up -> if (row == 0) GridTarget.Header else GridTarget.Item(index - columns)
        GridStep.Down -> when {
            row == lastRow -> GridTarget.Search
            else -> GridTarget.Item(minOf(index + columns, count - 1))
        }
    }
}

// ↑ from the search field returns to the item it was entered from when that one is still in the
// last row, and to the last row's item in the same column otherwise.
fun gridReturnFromSearch(remembered: Int?, count: Int, columns: Int): Int? {
    if (count == 0) return null
    val lastRowStart = (count - 1) / columns * columns
    return when {
        remembered == null -> lastRowStart
        remembered >= lastRowStart && remembered < count -> remembered
        else -> minOf(lastRowStart + remembered % columns, count - 1)
    }
}
