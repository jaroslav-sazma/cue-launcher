package app.cue.launcher.feature.reader

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

// Each new list is placed (ListPlacement) in the frame that first shows it. The only wait is here: while
// a finger or a fling moves the list, or a card is held, a list of other articles waits for the rest.
// A process that died starts where the saved card is, once a list that holds it is there; until then
// only the header shows.
@Composable
internal fun rememberPlacedList(
    model: ArticleListModel,
    listState: LazyListState,
    saved: SavedAnchor,
    loads: State<LoadState>,
    notices: ReaderNotices,
    held: HeldCards,
): ArticleListUi {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Trap: back from a website tab, an empty first frame would reset the hoisted list to its top and
    // show the bare bar, so it starts with what the model last held.
    var shown by remember { mutableStateOf(if (saved.pending) ArticleListUi.EMPTY else model.ui.value) }
    val placement = remember(model, listState, saved, loads, notices, held) {
        ListPlacement(model, listState, saved, loads, notices, held)
    }
    LaunchedEffect(placement) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.ui.collectLatest { next ->
                if (ListMove.waits(shown, next) && placement.busy) {
                    shown = shown.withCards(next)
                    snapshotFlow { placement.busy }.first { !it }
                }
                shown = placement.place(shown, next)
            }
        }
    }
    LaunchedEffect(placement) {
        snapshotFlow { shown.layout to placement.visibleArticles() }
            .distinctUntilChanged()
            .collect { (_, ids) -> placement.readAround(ids) }
    }
    LaunchedEffect(placement) {
        snapshotFlow { shown to listState.layoutInfo }.collect { (list, _) -> placement.measured(list) }
    }
    LaunchedEffect(placement) {
        snapshotFlow { loads.value.generation.takeIf { placement.busy } }
            .collect { load -> if (load != null) notices.touchedLoad = load }
    }
    // Leaving the list for Sources or a website tab is a touch as well: the way back is not an opening.
    LifecycleStartEffect(placement) {
        onStopOrDispose { notices.touchedLoad = loads.value.generation }
    }
    return shown
}

private class ListPlacement(
    private val model: ArticleListModel,
    private val state: LazyListState,
    private val saved: SavedAnchor,
    private val loads: State<LoadState>,
    private val notices: ReaderNotices,
    private val held: HeldCards,
) {
    // Trap: a new list and a requested scroll reach layoutInfo only with the next measure; until then
    // it shows the list as it was before them.
    private var stale: LazyListLayoutInfo? = null

    val busy: Boolean get() = state.isScrollInProgress || held.any

    private val atTop: Boolean get() = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0

    // The list to show now. While the cards where the next one starts are still being read, that is the
    // one before it.
    @Suppress("ReturnCount")
    fun place(before: ArticleListUi, next: ArticleListUi): ArticleListUi {
        if (!next.loaded) return before
        val meanwhile = if (before.loaded) before.withCards(next) else next.headerOnly()
        if (!saved.restorableFrom(next)) return meanwhile
        measured(before)
        val opensWithNew = notices.opensWithNew(loads.value, next.layout)
        val to = when (ListMove.of(before, next, saved.pending, atTop, opensWithNew)) {
            ListMove.STAY -> null
            ListMove.TOP -> TOP
            ListMove.KEEP -> kept(before, next)
        }
        val article = to?.let { next.layout.articleFrom(it.item) }
        if (article != null && next.ids.getOrNull(article)?.let { it in next.cards } == false) {
            model.show(article, article)
            return meanwhile
        }
        if (!before.ids.contentEquals(next.ids)) stale = state.layoutInfo
        if (to != null) scrollTo(to)
        if (to == TOP) saved.forget()
        saved.pending = false
        seen(next)
        return next
    }

    // Null when the lazy list keeps the place by itself, which also keeps its cards' animations.
    private fun kept(before: ArticleListUi, next: ArticleListUi): ListPlace? {
        val place = saved.place?.takeIf { saved.list == next.key }
        val article = place?.let { ListAnchor.restoredArticle(next.layout, it, next.newestFirst) }
        if (place == null || article == null) return TOP
        val item = next.layout.itemOf(article)
        val was = before.layout.indexOf(place.id).takeIf { it >= 0 }?.let(before.layout::itemOf)
        return ListPlace(item, place.offset).takeIf { saved.pending || item != was }
    }

    @Suppress("ReturnCount")
    fun measured(list: ArticleListUi) {
        val info = state.layoutInfo
        if (saved.pending || !list.loaded || info === stale) return
        seen(list)
        val visible = state.visibleItems()
        val anchor = ListAnchor.anchorOf(visible) ?: return
        val article = list.layout.indexOf(anchor.id ?: return)
        if (article < 0) return
        val width = info.viewportSize.width
        val resized = saved.place?.takeIf { saved.width != 0 && saved.width != width }
        saved.width = width
        if (resized != null) {
            val header = visible.firstOrNull { it.header && it.offset <= 0 }?.size ?: 0
            ListAnchor.resizedPlace(list.layout, resized, header)?.let(::scrollTo)
        } else {
            saved.keep(list.key, SavedPlace(list.ids[article], list.layout.timeOf(article), -anchor.offset))
        }
    }

    // The pill counts from here: the newest article there was when the end the new ones come to was last
    // in sight, the list's very top or its last article, or when the list first came.
    private fun seen(list: ArticleListUi) {
        val newInSight = if (list.newestFirst) atTop else visibleArticles()?.second == list.ids.lastOrNull()
        if (list.complete && (newInSight || notices.seenUpTo == null)) notices.seen(list.layout.newestId)
    }

    // The first and the last one in sight, or null while layoutInfo is stale.
    fun visibleArticles(): Pair<Long, Long>? {
        val info = state.layoutInfo.takeIf { it !== stale } ?: return null
        val ids = info.visibleItemsInfo.mapNotNull { it.key as? Long }
        return if (ids.isEmpty()) null else ids.first() to ids.last()
    }

    // Looked up in the model's own list, which may be a newer one that still waits here.
    fun readAround(ids: Pair<Long, Long>?) {
        val layout = model.ui.value.layout
        val articles = listOfNotNull(ids?.first, ids?.second).map(layout::indexOf).filter { it >= 0 }
        if (articles.isNotEmpty()) model.show(articles.min(), articles.max())
    }

    private fun scrollTo(to: ListPlace) {
        stale = state.layoutInfo
        state.requestScrollToItem(to.item, to.offset)
    }

    private companion object {
        val TOP = ListPlace(0, 0)
    }
}

private fun LazyListState.visibleItems(): List<VisibleItem> = layoutInfo.visibleItemsInfo.map {
    VisibleItem(it.offset, it.size, header = it.contentType == DAY_HEADER, id = it.key as? Long)
}

// Saved above the page switch: a process that died on the Sources page still comes back to the card.
// The width is the list's at the place, so a rotation on another page is caught on the way back too.
// A place is the list's it was saved in: a switch of lists forgets it, and no other list restores it.
internal class SavedAnchor(var place: SavedPlace? = null, var pending: Boolean = false, var list: ListKey? = null) {
    var width = 0

    fun keep(list: ListKey, place: SavedPlace?) {
        this.list = list
        this.place = place
    }

    fun forget() {
        place = null
        list = null
        pending = false
    }

    // The first screen will do when the saved card is in it.
    fun restorableFrom(list: ArticleListUi): Boolean =
        !pending || list.complete || list.key != this.list || place?.let { it.id in list.layout } == true

    companion object {
        val SAVER = listSaver<SavedAnchor, Long>(
            save = { anchor ->
                val place = anchor.place
                val list = anchor.list
                if (place == null || list == null) {
                    emptyList()
                } else {
                    listOf(place.id, place.time, place.offset.toLong()) + savedList(list)
                }
            },
            restore = { values ->
                val list = values.takeIf { it.size == SAVED_SIZE }?.let { restoredList(it.drop(PLACE_SIZE)) }
                val place = list?.let { SavedPlace(values[0], values[1], values[2].toInt()) }
                SavedAnchor(place, pending = place != null, list = list)
            },
        )

        private fun savedList(list: ListKey): List<Long> = listOf(
            list.sortOrder.ordinal.toLong(),
            list.statusFilter.ordinal.toLong(),
            list.sourceFeedId ?: ALL_SOURCES,
        )

        private fun restoredList(values: List<Long>): ListKey? {
            val sort = SortOrder.entries.getOrNull(values[0].toInt())
            val status = StatusFilter.entries.getOrNull(values[1].toInt())
            if (sort == null || status == null) return null
            val source = values[2].takeIf { it != ALL_SOURCES }
            return ListKey(sort, status, source)
        }

        private const val PLACE_SIZE = 3

        private const val SAVED_SIZE = 6

        private const val ALL_SOURCES = Long.MIN_VALUE
    }
}

@Composable
internal fun rememberSavedAnchor(): SavedAnchor = rememberSaveable(saver = SavedAnchor.SAVER) { SavedAnchor() }
