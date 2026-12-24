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
    val ui = rememberPlacedList(graph.articles, listState, saved)
    // Fully drawn once cards are shown: the first screen, or on a restore the list with the saved card.
    ReportDrawnWhen { ui.loaded }
    val load by graph.loader.state.collectAsStateWithLifecycle()
    val sources by graph.sourceItems.items.collectAsStateWithLifecycle()
    val counts by graph.unreadCounts.counts.collectAsStateWithLifecycle()
    val prefs = ui.prefs
    val filters = remember(controller, prefs) { filterActions(controller, prefs, onSources, onClearSiteData) }
    val back = ArticlesView.of(prefs).back
    BackHandler(enabled = ui.hasSources && back != null) { back?.let(controller::setView) }
    val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(header.bar)
    var pulling by remember { mutableStateOf(false) }
    LaunchedEffect(load.generation) { pulling = false }
    val refreshing = rememberRefreshing(load) || pulling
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
                onRefresh = {
                    pulling = true
                    if (!controller.refresh()) pulling = false
                },
                actions = controller,
                onMarkAll = filters.onMarkAll,
                onMarkDay = { day -> controller.markDay(prefs.sourceFeedId, day) },
                empty = empty,
                barScroll = bar.nestedScrollConnection.takeIf { ui.hasSources && !compact },
            )
            NewArticlesHost(
                ui = ui,
                load = load,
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
// there in the same frame. A process that died, or a return from Read today, starts where the saved
// card is, once a list that holds it is there; until then only the header shows.
@Composable
private fun rememberPlacedList(
    model: ArticleListModel,
    listState: LazyListState,
    saved: SavedAnchor,
): ArticleListUi {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Trap: back from a website tab, an empty first frame would reset the hoisted list to its top and
    // show the bare bar, so it starts with what the model last held.
    var shown by remember { mutableStateOf(if (saved.pending) ArticleListUi.EMPTY else model.ui.value) }
    val requested = remember(listState) { RequestedPlace() }
    LaunchedEffect(model, listState) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.ui.collect { next -> shown = placed(shown, next, listState, saved, requested) }
        }
    }
    // While a scroll waits for its measure, the window goes where it leads, so its cards come with it.
    LaunchedEffect(model, listState) {
        snapshotFlow {
            val layout = shown.layout
            requested.pending(listState)?.let { layout.articleFrom(it.item) }?.let { it to it }
                ?: ListWindow.of(layout, listState.visibleItems())
        }.filterNotNull().distinctUntilChanged().collect { (first, last) -> model.show(first, last) }
    }
    LaunchedEffect(listState) { followPlace(listState, requested, saved) { shown } }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo to listState.isScrollInProgress }.collect { (info, scrolling) ->
            if (scrolling) requested.measured(info) else requested.settled(listState)
        }
    }
    return shown
}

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
            saved.place = layout.articleAt(place.item)?.let { article ->
                SavedPlace(layout.ids[article], layout.publishedAt(article), place.offset)
            }
        }
}

private fun placed(
    before: ArticleListUi,
    next: ArticleListUi,
    listState: LazyListState,
    saved: SavedAnchor,
    requested: RequestedPlace,
): ArticleListUi {
    if (next.loaded && before.loaded && before.prefs != next.prefs) saved.listChanged(before.prefs, next.prefs)
    return when {
        !next.loaded -> before
        !saved.restorableFrom(next) -> if (before.loaded) before else next.headerOnly()
        else -> next.also { requested.follow(before, it, listState, saved) }
    }
}

// Trap: a requested scroll reaches layoutInfo only with the next measure, and the next list can come
// before it, so until then the place asked for is where the list is. So too a list left to the lazy
// list is laid out only with the next measure, and until then layoutInfo shows the one before it.
private class RequestedPlace {
    private var place: ListPlace? = null
    private var measured: LazyListLayoutInfo? = null
    private var base: ArticleLayout? = null
    private var baseInfo: LazyListLayoutInfo? = null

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
        val switched = before.loaded && before.prefs != next.prefs
        val target = when (ListFollow.of(saved.pending, switched, state.isScrollInProgress)) {
            ListFollow.RESTORE -> saved.restore(next).also { forgetDrift() }
            ListFollow.TOP -> ListPlace(0, 0).also { forgetDrift() }
            ListFollow.NONE -> current(state)?.let { place -> whileScrolling(from, next.layout, place, state) }
            ListFollow.ANCHOR -> current(state)?.let { place ->
                ListAnchor.itemAfter(from, next.layout, place)?.let { ListPlace(it, place.offset) }
                    ?: place.takeIf { saved.pinsRestored(next, shownKeys(state)) }
            }
        }
        if (target != null) {
            scroll(state, target)
        } else {
            base = from
            baseInfo = state.layoutInfo
        }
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
internal class SavedAnchor(var place: SavedPlace? = null, var pending: Boolean = false) {
    var width = 0

    private var left: Pair<PrefsEntity, SavedPlace>? = null

    // The unread list keeps its place while Read today is open, and Back to the same list restores it
    // as a process that died would; any other switch starts the list at its top.
    fun listChanged(from: PrefsEntity, to: PrefsEntity) {
        settling = null
        val back = left?.takeIf { it.first == to }
        val leaving = ArticlesView.of(from) == ArticlesView.UNREAD && ArticlesView.of(to).isArchive
        left = place?.takeIf { leaving }?.let { from to it }
        if (back != null) {
            place = back.second
            pending = true
        }
    }

    // The first screen will do when the saved card is in it.
    fun restorableFrom(list: ArticleListUi): Boolean =
        !pending || list.complete || place?.let { it.id in list.layout } == true

    var settling: Long? = null

    fun restore(next: ArticleListUi): ListPlace? {
        pending = false
        val newestFirst = next.prefs.sortOrder == SortOrder.NEWEST_FIRST
        return place?.let { saved ->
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
            save = { anchor -> anchor.place?.let { listOf(it.id, it.publishedAt, it.offset.toLong()) }.orEmpty() },
            restore = { values ->
                val place = values.takeIf { it.size == SAVED_SIZE }?.let { SavedPlace(it[0], it[1], it[2].toInt()) }
                SavedAnchor(place, pending = place != null)
            },
        )

        private const val SAVED_SIZE = 3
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
