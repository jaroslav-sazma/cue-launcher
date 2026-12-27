package app.cue.launcher.feature.reader

import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
    val load = loads.value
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
    LaunchedEffect(load.generation) { pulling = false }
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
                refreshing = (load.waiting && load.total > 0) || pulling,
                onRefresh = { pulling = controller.refresh() },
                modifier = Modifier.nestedScroll(remember(controller) { PullWhileLoading(controller) }),
                actions = controller,
                held = held,
                onMarkAll = filters.onMarkAll,
                onMarkDay = { day -> controller.markDay(prefs.sourceFeedId, day) },
                empty = empty,
                barScroll = bar.nestedScrollConnection.takeIf { ui.hasSources && !compact },
                expecting = rememberExpecting(load),
            )
            NewArticlesHost(
                ui = ui,
                notices = graph.notices,
                flashHeight = flashHeight,
                toNew = { header.toNew(listState, ui) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

// Trap: while its indicator is shown, the pull-to-refresh box reports no pull and lets the drag through.
private class PullWhileLoading(private val controller: ArticlesController) : NestedScrollConnection {

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0) controller.pulledMeanwhile()
        return Offset.Zero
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
internal class ArticlesHeaderState(
    val bar: TopAppBarState,
    val chips: SourceChipsState,
    private val expands: Boolean,
    private val motion: MotionScheme,
) {
    suspend fun toTop(list: LazyListState) = scrollTo(list, item = 0, barOffset = 0f)

    // The new articles come at the list's top, or oldest first at its end.
    suspend fun toNew(list: LazyListState, ui: ArticleListUi) = if (ui.newestFirst) {
        toTop(list)
    } else {
        scrollTo(list, item = ui.layout.itemOf(ui.ids.lastIndex), barOffset = bar.heightOffsetLimit)
    }

    // Trap: a scroll the app makes passes no nested scroll, so the large bar would stay as it was: collapsed
    // over the list's top, or open over its end.
    private suspend fun scrollTo(list: LazyListState, item: Int, barOffset: Float) = coroutineScope {
        if (expands) {
            launch {
                animate(bar.heightOffset, barOffset, animationSpec = motion.defaultSpatialSpec()) { height, _ ->
                    bar.heightOffset = height
                }
            }
        }
        list.animateScrollToItem(item)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberArticlesHeaderState(): ArticlesHeaderState {
    val bar = rememberLargeBarState()
    val chips = rememberSourceChipsState()
    val expands = !isCompactHeight()
    val motion = MaterialTheme.motionScheme
    return remember(bar, chips, expands, motion) { ArticlesHeaderState(bar, chips, expands, motion) }
}

// Until the load's articles are shown, and a moment more for the list that brings them: an empty list
// does not say that everything is read just before new articles come.
@Composable
private fun rememberExpecting(load: LoadState): Boolean {
    val expecting by produceState(initialValue = true, load.waiting) {
        value = true
        if (!load.waiting) {
            delay(EXPECTING_MILLIS)
            value = false
        }
    }
    return expecting
}

@Composable
private fun NewArticlesHost(
    ui: ArticleListUi,
    notices: ReaderNotices,
    flashHeight: () -> Int,
    toNew: suspend () -> Unit,
    modifier: Modifier,
) {
    val seenUpTo = notices.seenUpTo
    val counted = ui.complete && ui.hasUnread && ui.prefs.statusFilter == StatusFilter.UNREAD
    val count = remember(ui.layout, seenUpTo) { NewArticles.count(ui.layout, seenUpTo) }
    val scope = rememberCoroutineScope()
    val lift by animateIntAsState(flashHeight(), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "pill-lift")
    if (count == 0 || !counted) return
    NewArticlesPill(
        count = count,
        atEnd = !ui.newestFirst,
        onClick = {
            notices.seen(ui.layout.newestId)
            scope.launch { toNew() }
        },
        onDismiss = { notices.seen(ui.layout.newestId) },
        modifier = modifier.offset { IntOffset(0, -lift) },
    )
}

private const val EXPECTING_MILLIS = 300L
