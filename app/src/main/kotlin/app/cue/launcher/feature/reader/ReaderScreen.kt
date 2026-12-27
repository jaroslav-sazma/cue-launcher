package app.cue.launcher.feature.reader

import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.designsystem.Flash
import app.cue.launcher.designsystem.FlashHost
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberFlashState
import kotlinx.coroutines.launch

private enum class ReaderPage { ARTICLES, SOURCES }

@Composable
internal fun ReaderScreen(
    opener: ArticleOpener?,
    own: OwnLaunch?,
    web: WebTabController?,
    modifier: Modifier = Modifier,
) {
    val graph by ReaderGraphs.ready.collectAsStateWithLifecycle()
    Box(modifier = modifier.fillMaxSize().background(readerScreen)) {
        graph?.let { ReaderContent(graph = it, opener = opener, own = own, web = web) }
    }
}

// A fresh open starts on Articles; the selected tab is kept only in the activity's saved state, so a
// rebuilt or restored reader comes back to the tab it showed.
@Suppress("LongMethod")
@Composable
private fun ReaderContent(graph: ReaderGraph, opener: ArticleOpener?, own: OwnLaunch?, web: WebTabController?) {
    val flash = rememberFlashState()
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val context = LocalContext.current.applicationContext
    val controller = remember(graph, opener, flash, scope, resources) {
        ArticlesController(graph, opener, flash, scope, resources)
    }
    val listState = remember { LazyListState() }
    val header = rememberArticlesHeaderState()
    val saved = rememberSavedAnchor()
    var page by rememberSaveable { mutableStateOf(ReaderPage.ARTICLES) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var addingTab by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var removing by rememberSaveable { mutableStateOf<Long?>(null) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    val tabList by graph.tabs.tabs.collectAsStateWithLifecycle<List<TabEntity>?>(initialValue = null)
    val spokenPair = stringResource(R.string.reader_spoken_pair)
    val bar = remember(tabList, selected, spokenPair) { TabBarUi.of(tabList.orEmpty(), selected, spokenPair) }
    val target = bar.tab(bar.selected)?.let { WebTarget(it.id, it.url) }
    val tabsRead = tabList != null
    LaunchedEffect(target, tabsRead) {
        if (tabsRead) web?.select(target)
    }
    // Not `selected` itself, which keeps the id of a tab that is gone, or of one the list does not hold yet.
    val open by rememberUpdatedState(bar.selected)
    val selection = remember(listState, header, scope) {
        object : TabSelection {
            override fun selected(): Long? = open

            override fun select(id: Long) {
                page = ReaderPage.ARTICLES
                selected = id
            }

            override fun articles() {
                if (open == null) scope.launch { header.toTop(listState) }
                selected = null
            }

            override fun adding() {
                addingTab = true
            }

            override fun editing(id: Long) {
                editing = id
            }

            override fun removing(id: Long) {
                removing = id
            }
        }
    }
    val tabs = remember(graph, web, opener, flash, scope, context, selection) {
        TabsController(graph, web, opener, flash, scope, context, selection)
    }
    val opml = rememberOpmlHost(graph.opml, flash, own)
    val stamps by graph.siteIcons.stamps.collectAsStateWithLifecycle(initialValue = emptyMap())
    val starts by graph.session.starts.collectAsStateWithLifecycle()
    val icons = remember(graph, stamps) { IconStamps(graph.siteIcons, stamps) }
    val images = remember(graph, starts) { ArticleImages(graph.images.loader, starts, graph.imageSizes) }
    LoadNoticesHost(graph, flash)
    BackHandler(enabled = page == ReaderPage.SOURCES) { page = ReaderPage.ARTICLES }
    CompositionLocalProvider(
        LocalSiteIcons provides icons,
        LocalArticleImages provides images,
    ) {
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = page,
            // Both pages fill the screen, so there is no size to animate.
            transitionSpec = {
                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.defaultEffectsSpec()) using null
            },
            label = "reader-page",
        ) { shown ->
            when (shown) {
                // A restored website tab waits for the list that holds it, not to flash the articles first.
                ReaderPage.ARTICLES -> if (tabsRead || selected == null) ReaderHome(
                    graph = graph,
                    controller = controller,
                    listState = listState,
                    header = header,
                    saved = saved,
                    flash = flash,
                    empty = remember(opml) { EmptyActions({ adding = true }, opml::import) },
                    bar = bar,
                    tabs = tabs,
                    web = web,
                    pages = HomePages(
                        onSources = { page = ReaderPage.SOURCES },
                        onClearSiteData = { clearing = true },
                    ),
                )
                ReaderPage.SOURCES -> SourcesPage(
                    graph = graph,
                    flash = flash,
                    opml = opml,
                    onBack = { page = ReaderPage.ARTICLES },
                    onAdd = { adding = true },
                )
            }
        }
        if (adding) {
            AddSourceSheet(
                graph = graph,
                flash = flash,
                onAddTab = tabs::add,
                tabs = bar.tabs,
                onDismiss = { adding = false },
            )
        }
        if (addingTab) AddTabSheet(tabs = tabs, onDismiss = { addingTab = false })
        bar.tab(editing)?.let { EditTabSheet(tab = it, tabs = tabs, onDismiss = { editing = null }) }
        bar.tab(removing)?.let { RemoveTabDialog(tab = it, tabs = tabs, onDismiss = { removing = null }) }
        if (clearing) ClearSiteDataDialog(onClear = tabs::clearAll, onDismiss = { clearing = false })
    }
    opml.summary?.let { OpmlSummaryDialog(summary = it, onImport = opml::confirm, onDismiss = opml::dismiss) }
}

internal class HomePages(val onSources: () -> Unit, val onClearSiteData: () -> Unit)

@Suppress("LongParameterList")
@Composable
private fun ReaderHome(
    graph: ReaderGraph,
    controller: ArticlesController,
    listState: LazyListState,
    header: ArticlesHeaderState,
    saved: SavedAnchor,
    flash: FlashState,
    empty: EmptyActions,
    bar: TabBarUi,
    tabs: TabsController,
    web: WebTabController?,
    pages: HomePages,
) {
    var flashHeight by remember { mutableIntStateOf(0) }
    Scaffold(
        bottomBar = { ReaderTabBar(bar = bar, actions = tabs) },
        snackbarHost = { FlashHost(flash, Modifier.onSizeChanged { flashHeight = it.height }) },
        containerColor = readerScreen,
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        if (bar.selected != null && web != null) {
            ReportDrawn()
            val ui by web.ui.collectAsStateWithLifecycle()
            DownloadOffer(download = ui.download, web = web, tabs = tabs, flash = flash)
            // Before the pane, whose own handlers, for the page's history and a full screen, go first.
            BackHandler(onBack = tabs::onArticles)
            WebTabPane(
                web = web,
                ui = ui,
                modifier = Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(TOP_AND_SIDES))
                    .imePadding(),
            )
        } else {
            ArticlesTab(
                graph = graph,
                controller = controller,
                listState = listState,
                header = header,
                saved = saved,
                empty = empty,
                onSources = pages.onSources,
                hasTabs = bar.tabs.isNotEmpty(),
                onClearSiteData = pages.onClearSiteData,
                flashHeight = { flashHeight },
                modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
            )
        }
    }
}

// A page cannot open the browser by itself: only the snackbar's action does.
@Composable
private fun DownloadOffer(download: String?, web: WebTabController, tabs: TabsController, flash: FlashState) {
    val message = stringResource(R.string.reader_download_in_browser)
    val action = stringResource(R.string.reader_open_in_browser)
    LaunchedEffect(download) {
        val url = download ?: return@LaunchedEffect
        web.downloadTold()
        flash.show(Flash(message, action = action)) { acted -> if (acted) tabs.openInBrowser(url) }
    }
}

// What was told is kept per process, so a rebuilt activity does not tell it again.
@Composable
private fun LoadNoticesHost(graph: ReaderGraph, flash: FlashState) {
    val load by graph.loader.state.collectAsStateWithLifecycle()
    val offline by graph.session.offline.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val notices = graph.notices
    LaunchedEffect(load) {
        if (load.running || load.generation <= notices.toldLoad) return@LaunchedEffect
        val notice = LoadNotices.after(load, notices.toldLoad)
        notices.toldLoad = load.generation
        when (notice) {
            LoadNotice.Offline -> flash.show(R.string.reader_offline)
            is LoadNotice.Failed -> {
                val message = resources.getQuantityString(R.plurals.reader_sources_failed, notice.count, notice.count)
                flash.show(Flash(message))
            }
            LoadNotice.NothingNew -> flash.show(R.string.reader_nothing_new)
            null -> Unit
        }
    }
    LaunchedEffect(offline) {
        if (offline > notices.toldOffline) {
            notices.toldOffline = offline
            flash.show(R.string.reader_offline)
        }
    }
}

@Composable
internal fun isCompactHeight(): Boolean {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return height < Tokens.Reader.compactWindowHeight
}
