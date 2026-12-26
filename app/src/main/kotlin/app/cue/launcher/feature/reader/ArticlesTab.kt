package app.cue.launcher.feature.reader

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArticlesTab(
    graph: ReaderGraph,
    controller: ArticlesController,
    listState: LazyListState,
    header: ArticlesHeaderState,
    saved: SavedAnchor,
    empty: EmptyActions,
    onSources: () -> Unit,
    hasTabs: Boolean,
    onClearSiteData: () -> Unit,
    flashHeight: () -> Int,
    modifier: Modifier = Modifier,
) {
    val loads = graph.loader.state.collectAsStateWithLifecycle()
    val held = remember { HeldCards() }
    val ui = rememberPlacedList(graph.articles, listState, saved, loads, graph.notices, held)
    // Fully drawn once cards are shown: the first screen, or on a restore the list with the saved card.
    ReportDrawnWhen { ui.loaded }
    val sources by graph.sourceItems.items.collectAsStateWithLifecycle()
    val counts by graph.unreadCounts.counts.collectAsStateWithLifecycle()
    val prefs = ui.prefs
    val filters = remember(controller, prefs) { filterActions(controller, prefs, onSources, onClearSiteData) }
    val back = ArticlesView.of(prefs).back
    BackHandler(enabled = ui.hasSources && back != null) { back?.let(controller::setView) }
    val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(header.bar)
    var pulling by remember { mutableStateOf(false) }
    LaunchedEffect(loads.value.generation) { pulling = false }
    val refreshing = rememberRefreshing(loads.value) || pulling
    val compact = isCompactHeight()
    Column(modifier = modifier) {
        if (ui.hasSources) {
            ArticlesHeader(
                prefs = prefs,
                sources = sources,
                counts = counts,
                hasTabs = hasTabs,
                scroll = bar,
                chips = header.chips,
                actions = filters,
            )
        } else {
            ArticlesBareBar(hasTabs = hasTabs, actions = filters)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            ArticleListPane(
                ui = ui,
                listState = listState,
                refreshing = refreshing,
                onRefresh = { pulling = controller.refresh() },
                actions = controller,
                held = held,
                onMarkAll = filters.onMarkAll,
                onMarkDay = { day -> controller.markDay(prefs.sourceFeedId, day) },
                empty = empty,
                barScroll = bar.nestedScrollConnection.takeIf { ui.hasSources && !compact },
            )
            NewArticlesHost(
                ui = ui,
                load = loads.value,
                listState = listState,
                flashHeight = flashHeight,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

private fun filterActions(
    controller: ArticlesController,
    prefs: PrefsEntity,
    onSources: () -> Unit,
    onClearSiteData: () -> Unit,
) = FilterActions(
    onView = controller::setView,
    onSource = controller::setSource,
    onSort = { controller.toggleSort(prefs.sortOrder) },
    onMarkAll = { controller.markAll(prefs.sourceFeedId) },
    onSources = onSources,
    onClearSiteData = onClearSiteData,
)

// Held above the tabs, like the list's state: the header comes back from a website tab or the Sources
// page as it was left.
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class ArticlesHeaderState(val bar: TopAppBarState, val chips: SourceChipsState)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberArticlesHeaderState(): ArticlesHeaderState {
    val bar = rememberLargeBarState()
    val chips = rememberSourceChipsState()
    return remember(bar, chips) { ArticlesHeaderState(bar, chips) }
}

// Before a new list is shown, the first visible card's index in it is asked for and the list scrolled
// there in the same frame. A process that died starts where the saved card is, once a list that holds
// it is there; until then only the header shows. Another list, and a load's new articles, start the
// list at its top (LoadTop).
@Composable
private fun rememberPlacedList(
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
    val requested = remember(listState, loads, notices, held) { RequestedPlace(LoadTops(loads, notices), held) }
    LaunchedEffect(model, requested) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.ui.collect { next -> shown = placed(shown, next, listState, saved, requested) }
        }
    }
    // While a scroll waits for its measure, the window goes where it leads, so its cards come with it.
    LaunchedEffect(model, requested) {
        snapshotFlow {
            val layout = shown.layout
            requested.pending(listState)?.let { layout.articleFrom(it.item) }?.let { it to it }
                ?: ListWindow.of(layout, listState.visibleItems())
        }.filterNotNull().distinctUntilChanged().collect { (first, last) -> model.show(first, last) }
    }
    LaunchedEffect(requested) { followPlace(listState, requested, saved) { shown } }
    // The list, the load and the held cards are read too: new articles that came during a scroll or
    // while a card was held, or that the load's state named only after their list came, take the list
    // to its top once it rests. One collector, so a drift's correction at the scroll's end cannot come
    // after that.
    LaunchedEffect(requested) {
        snapshotFlow {
            Rest(listState.layoutInfo, listState.isScrollInProgress, held.any, shown, loads.value)
        }.collect { rest ->
            if (rest.scrolling) {
                requested.measured(rest.info)
            } else {
                requested.settled(listState)
                if (!rest.held) requested.rested(listState, rest.list, saved)
            }
        }
    }
    return shown
}

// No equals, so each change of what it reads is passed on.
private class Rest(
    val info: LazyListLayoutInfo,
    val scrolling: Boolean,
    val held: Boolean,
    val list: ArticleListUi,
    val load: LoadState,
)

private suspend fun followPlace(
    listState: LazyListState,
    requested: RequestedPlace,
    saved: SavedAnchor,
    shown: () -> ArticleListUi,
) {
    snapshotFlow { requested.current(listState) to listState.layoutInfo.viewportSize.width }
        .distinctUntilChanged()
        .collect { (place, width) ->
            val list = shown()
            // Not before the saved place is back: the empty first frame would overwrite it.
            if (saved.pending || !list.loaded || place == null) return@collect
            val layout = list.layout
            val before = saved.place
            if (saved.width != 0 && width != saved.width && before != null) {
                saved.width = width
                val stuck = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.contentType == DAY_HEADER && it.offset <= 0 }
                ListAnchor.resizedPlace(layout, before, stuck?.size ?: 0)?.let { requested.scroll(listState, it) }
                return@collect
            }
            saved.width = width
            saved.keep(
                ListKey.of(list.prefs),
                layout.articleAt(place.item)?.let { article ->
                    SavedPlace(layout.ids[article], layout.publishedAt(article), place.offset)
                },
            )
        }
}

private fun placed(
    before: ArticleListUi,
    next: ArticleListUi,
    listState: LazyListState,
    saved: SavedAnchor,
    requested: RequestedPlace,
): ArticleListUi {
    if (next.loaded && before.loaded && before.key != next.key) saved.listChanged()
    return when {
        !next.loaded -> before
        !saved.restorableFrom(next) -> if (before.loaded) before else next.headerOnly()
        else -> next.also { requested.follow(before, it, listState, saved) }
    }
}

private val ArticleListUi.key: ListKey get() = ListKey.of(prefs)

private val LazyListState.first: ListPlace get() = ListPlace(firstVisibleItemIndex, firstVisibleItemScrollOffset)

// Trap: a requested scroll reaches layoutInfo only with the next measure, and the next list can come
// before it, so until then the place asked for is where the list is. So too a list left to the lazy
// list is laid out only with the next measure, and until then layoutInfo shows the one before it.
private class RequestedPlace(private val tops: LoadTops, private val held: HeldCards) {
    private var place: ListPlace? = null
    private var measured: LazyListLayoutInfo? = null
    private var base: ArticleLayout? = null
    private var baseInfo: LazyListLayoutInfo? = null
    private var waiting = false

    // Should the lazy list still lose its key during a scroll, the content is off by the anchor's move
    // from then on, and the scroll's end puts it back.
    private var watched: Watch? = null
    private var drift = 0

    private class Watch(val keys: Set<Long>, val shift: Int, val info: LazyListLayoutInfo)

    fun pending(state: LazyListState): ListPlace? = place?.takeIf { state.layoutInfo === measured }

    fun current(state: LazyListState): ListPlace? = pending(state) ?: ListAnchor.placeOf(state.visibleItems())

    fun scroll(state: LazyListState, to: ListPlace) {
        place = to
        measured = state.layoutInfo
        base = null
        watched = null
        state.requestScrollToItem(to.item, to.offset)
    }

    fun follow(before: ArticleListUi, next: ArticleListUi, state: LazyListState, saved: SavedAnchor) {
        val from = base?.takeIf { state.layoutInfo === baseInfo } ?: before.layout
        val switched = before.loaded && before.key != next.key
        val atTop = ListTop.at(pending(state), state.first)
        val follow = tops.follow(next.layout, atTop) { top ->
            ListFollow.of(saved.pending, switched, state.isScrollInProgress, top, held.any)
        }
        if (follow == ListFollow.WAIT) waiting = true
        val target = when (follow) {
            ListFollow.RESTORE -> saved.restore(next).also { forgetDrift() }
            ListFollow.TOP -> {
                saved.pending = false
                forgetDrift()
                if (switched) ListTop.PLACE else ListTop.scrollTo(from, next.layout, pending(state), state.first)
            }
            ListFollow.NONE -> current(state)?.let { place -> whileScrolling(from, next.layout, place, state) }
            ListFollow.WAIT, ListFollow.ANCHOR -> current(state)?.let { place ->
                ListFollow.anchored(from, next.layout, place) { saved.pinsRestored(next, shownKeys(state)) }
            }
        }
        if (target != null) {
            scroll(state, target)
        } else {
            base = from
            baseInfo = state.layoutInfo
        }
    }

    // A load's new articles that could not take the list to its top when they came, during a scroll or
    // while a card was held, do it here.
    fun rested(state: LazyListState, list: ArticleListUi, saved: SavedAnchor) {
        if (saved.pending || !list.loaded) return
        val brought = tops.brought(list.layout)
        if (!brought && !waiting) return
        waiting = false
        forgetDrift()
        val from = base?.takeIf { state.layoutInfo === baseInfo } ?: list.layout
        ListTop.scrollTo(from, list.layout, pending(state), state.first)?.let { scroll(state, it) }
    }

    fun measured(info: LazyListLayoutInfo) {
        val watch = watched?.takeIf { info !== it.info } ?: return
        watched = null
        if (ListAnchor.lost(watch.keys, info.visibleItemsInfo.mapNotNull { it.key as? Long })) drift += watch.shift
    }

    fun settled(state: LazyListState) {
        measured(state.layoutInfo)
        val by = drift.takeIf { it != 0 } ?: return
        drift = 0
        val last = state.layoutInfo.totalItemsCount - 1
        val item = (state.firstVisibleItemIndex + by).coerceIn(0, last.coerceAtLeast(0))
        scroll(state, ListPlace(item, state.firstVisibleItemScrollOffset))
    }

    // Measured from the layout layoutInfo shows, so a list that comes before the last one was laid out
    // counts the two moves as one.
    private fun whileScrolling(from: ArticleLayout, next: ArticleLayout, place: ListPlace, state: LazyListState) =
        ListFollow.whileScrolling(from, next, place, state.firstVisibleItemIndex, pending(state) != null).also {
            if (it != null) return@also
            val shift = (ListAnchor.itemAfter(from, next, place) ?: place.item) - place.item
            val keys = state.layoutInfo.visibleItemsInfo.mapNotNullTo(HashSet()) { item -> item.key as? Long }
            watched = Watch(keys, shift, state.layoutInfo).takeIf { shift != 0 }
        }

    private fun forgetDrift() {
        watched = null
        drift = 0
    }

    // Null while a requested scroll has not been measured: what is laid out then is not where it leads.
    private fun shownKeys(state: LazyListState): List<Any>? =
        if (pending(state) != null) null else state.layoutInfo.visibleItemsInfo.map { it.key }
}

private fun LazyListState.visibleItems(): List<VisibleItem> = layoutInfo.visibleItemsInfo.map {
    VisibleItem(it.index, it.offset, it.size, header = it.contentType == DAY_HEADER, article = it.key is Long)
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

    fun listChanged() {
        place = null
        list = null
        pending = false
        settling = null
    }

    // The first screen will do when the saved card is in it.
    fun restorableFrom(list: ArticleListUi): Boolean =
        !pending || list.complete || list.key != this.list || place?.let { it.id in list.layout } == true

    var settling: Long? = null

    fun restore(next: ArticleListUi): ListPlace? {
        pending = false
        val newestFirst = next.prefs.sortOrder == SortOrder.NEWEST_FIRST
        return place?.takeIf { next.key == list }?.let { saved ->
            ListAnchor.restoredArticle(next.layout, saved, newestFirst)?.let { article ->
                settling = next.layout.ids[article]
                ListPlace(next.layout.itemOf(article), saved.offset)
            }
        }
    }

    // Trap: the restored card's neighbours are placeholders until its window is read, and one above it
    // that grows into its card would push it down; up to and with the list that brings the card's own
    // window, each list pins it again. A card the user scrolled out of sight is pinned no longer; null
    // keys are not known yet.
    fun pinsRestored(list: ArticleListUi, visibleKeys: Collection<Any>?): Boolean {
        val id = settling ?: return false
        val away = visibleKeys != null && id !in visibleKeys
        if (away || id in list.cards) settling = null
        return !away
    }

    companion object {
        val SAVER = listSaver<SavedAnchor, Long>(
            save = { anchor ->
                val place = anchor.place
                val list = anchor.list
                if (place == null || list == null) {
                    emptyList()
                } else {
                    listOf(place.id, place.publishedAt, place.offset.toLong()) + savedList(list)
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

// The wait runs only while the screen is started.
@Composable
private fun rememberRefreshing(load: LoadState): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var began by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var expired by remember { mutableIntStateOf(-1) }
    LaunchedEffect(load.generation, load.running) {
        if (!load.running) return@LaunchedEffect
        val start = began?.takeIf { it.first == load.generation }?.second
            ?: SystemClock.elapsedRealtime().also { began = load.generation to it }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(RefreshIndicator.remaining(start, SystemClock.elapsedRealtime()))
            expired = load.generation
        }
    }
    return load.running && load.total > 0 && expired != load.generation
}

@Composable
private fun NewArticlesHost(
    ui: ArticleListUi,
    load: LoadState,
    listState: LazyListState,
    flashHeight: () -> Int,
    modifier: Modifier,
) {
    var pill by remember { mutableStateOf(NewArticles()) }
    val current by rememberUpdatedState(ui)
    val added by rememberUpdatedState(load.added)
    LaunchedEffect(load.generation) { pill = pill.onLoad(load.generation, current.layout.minId, load.before) }
    LaunchedEffect(ui.layout) { pill = pill.onList(ui.layout.minId) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }
            .distinctUntilChanged()
            .collect { keys -> pill = pill.onSeen(keys.filterIsInstance<Long>(), added) }
    }
    val layout = ui.layout
    val pending = remember(pill, layout, load.added) { pill.pending(layout::indexOf, load.added) }
    val scope = rememberCoroutineScope()
    val lift by animateIntAsState(flashHeight(), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "pill-lift")
    if (pending.isEmpty()) return
    val target = layout.indexOf(pending.first())
    val place by remember(target, layout) {
        derivedStateOf { NewArticlesPlace.of(target, layout, listState.visibleItems()) }
    }
    NewArticlesPill(
        count = pending.size,
        place = place,
        onClick = {
            pill = pill.dismiss()
            scope.launch {
                val stuck = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.contentType == DAY_HEADER }
                val to = ListAnchor.scrollTargetOf(layout, target, stuck?.size ?: 0)
                listState.animateScrollToItem(to.item, to.offset)
            }
        },
        modifier = modifier.offset { IntOffset(0, -lift) },
    )
}
