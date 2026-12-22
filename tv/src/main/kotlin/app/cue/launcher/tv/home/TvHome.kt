package app.cue.launcher.tv.home

import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.apps.TvAppsSource
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.spec
import dev.chrisbanes.haze.rememberHazeState

@Composable
fun TvHome(services: TvHomeServices, look: State<HomeLook>, modifier: Modifier = Modifier) {
    val settings = services.settings
    val context = LocalContext.current
    val resources = LocalResources.current
    // Kept: the texts key the screen's derived state, and a new instance would recompose all of it.
    val text = remember(resources) { ResourceText(resources) }
    val scope = rememberCoroutineScope()
    // The package receiver behind the app list is registered only while the screen is started.
    val apps = remember(services.apps) { services.apps.apps() }.collectAsStateWithLifecycle(null)
    val storedDock = settings.dock.collectAsStateWithLifecycle(null)
    val features = remember(context, services) { screenFeaturesOf(context, scope, services) }
    val state = rememberHomeState(services, look, apps, storedDock, scope, features)
    NewsEffects(state, services, apps.value)
    InputsEffects(state, services)
    FeatureEffects(state, services, features)
    val access = rememberWatchNextAccess()
    val settingsMissing = stringResource(R.string.tv_toast_settings_missing)
    val allowAccess = rememberAllowAccess(access, settings) { state.toast.show(settingsMissing) }
    val homeFocus = remember { HomeFocus() }

    ContinueEffects(state, services.continueWatching, services.hiddenContinue, access)
    HomeIntentEffect(state)
    FirstDockEffect(apps.value, storedDock.value, settings)
    LaunchedEffect(apps.value) { apps.value?.let(state.grid::accept) }
    SyncEffects(state)
    StartedEffects(services)
    BackHandler { state.onBack() }

    val haze = rememberHazeState()
    val glass = haze.takeIf { LocalTvAppearance.current.glass.blurs }
    Box(
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                homeFocus.userMoved = true
                onPlayKey(event, state)
            }
            .background(TvTokens.Colors.bg),
    ) {
        CompositionLocalProvider(LocalGlassState provides glass, LocalTvManage provides services.manage) {
            Screen(state, services.apps, allowAccess, access.permanentlyDenied, text)
        }
    }

    FocusMoverEffect(state.focus)
    DiscoverFallbackEffect(state)
    InitialFocus(
        ready = state.row.content != ContinueRowContent.Loading && apps.value != null,
        target = state::initialTarget,
        isFocusTaken = { homeFocus.userMoved },
    )
    // The cold start's end as the system's Fully drawn line reports it, see CONTRIBUTING's TV
    // performance notes.
    ReportDrawnWhen { state.row.content != ContinueRowContent.Loading && apps.value != null }
}

@Composable
private fun Screen(
    state: TvHomeState,
    appsSource: TvAppsSource,
    allowAccess: () -> Unit,
    permanentlyDenied: Boolean,
    text: TextResources,
) {
    // Trap: the screen reads only what changes the whole of it. The title in focus changes on every
    // step of a row; read here, it would recompose every row and the header with it, so the hero and
    // the details read it in their own scopes, and these derive only what changes less often.
    val dwelled = rememberDwelledBackdrop(state.row)
    val collapsed by remember(state, permanentlyDenied, text) {
        derivedStateOf { homeCollapsedOf(state, permanentlyDenied, text) }
    }
    val onHome = state.page == TvPage.Home
    val returns = state.returns
    val collapse = rememberHeroCollapse(collapsed, onHome, returns)
    // A scene that hides the Continue row gives its room to the rows below, as the hero gives its own.
    val continueGone = rememberHeroCollapse(!state.homeRows.continueShown, onHome, returns)
    val newsLift = rememberHeroCollapse(state.newsMode, onHome, returns, TvTokens.Motion.heroToNewsDetail)
    val inputsLift = rememberHeroCollapse(state.inputsMode, onHome, returns, TvTokens.Motion.heroToNewsDetail)
    val lifts = remember(collapse, continueGone, newsLift, inputsLift) {
        HomeLifts(collapse.lift, continueGone.lift, newsLift.lift, inputsLift.lift)
    }
    val detail = rememberNewsFocus(state)
    val filterShift = rememberFilterShift(state.filters.panel != null)
    val backdrop by remember(state, detail, dwelled) {
        derivedStateOf {
            // Only a title has a backdrop (02-DESIGN-TOKENY.md §4), not the row's filter.
            val continueBackdrop = dwelled.value?.takeIf {
                state.page == TvPage.Home && state.homeArea == HomeArea.Continue && !state.row.filterFocused &&
                    state.filters.panel == null
            }
            detail.backdrop ?: continueBackdrop?.let(BackdropImage::Continue)
        }
    }
    val glass = LocalGlassState.current
    Backdrop(backdrop, Modifier.glassSource(glass, GlassLayer.Backdrop))
    ScreenHeader(
        state,
        Modifier.graphicsLayer { alpha = 1f - (1f - TvTokens.FilterPanel.HEADER_OPACITY) * filterShift() },
    )
    val shifted = Modifier.offset { IntOffset(filterShiftPx(filterShift()), 0) }
    val discoverDetail = remember(detail, text) { DiscoverDetail(detail, text) }
    Box(Modifier.fillMaxSize().glassSource(glass, GlassLayer.Content)) {
        ScreenHero(state, permanentlyDenied, text, collapse, collapsed == true, shifted)
        HomeNewsDetail(state, detail, newsLift.lift, text, shifted)
        Pages(state, appsSource, allowAccess, lifts, discoverDetail, shifted)
    }
    CompositionLocalProvider(LocalOverBackdrop provides (backdrop != null)) {
        Panels(state, text)
    }
    TvToast(state.toast, Modifier.fillMaxSize())
}

@Composable
private fun ScreenHeader(state: TvHomeState, modifier: Modifier = Modifier) {
    HeaderBar(
        page = state.page,
        profileLabel = stringResource(R.string.tv_header_profile),
        focus = state.header,
        onItem = state::onHeaderOk,
        onDown = state::onHeaderDown,
        pages = state.pages,
        badge = state.bell.current.badge,
        enabled = { state.panel == null },
        modifier = modifier.onFocusChanged { state.headerHasFocus = it.hasFocus },
    )
}

// Home keeps its lift while it crossfades out; only another page's hero ignores it. What the hero
// says is read here, so a step in a row recomposes the hero alone.
@Composable
private fun ScreenHero(
    state: TvHomeState,
    permanentlyDenied: Boolean,
    text: TextResources,
    collapse: HeroCollapse,
    collapsing: Boolean,
    modifier: Modifier = Modifier,
) {
    val onHome = state.page == TvPage.Home
    Hero(
        content = collapse.heroOf(heroContentOf(state, permanentlyDenied, text), onHome, collapsing),
        modifier = modifier
            .heroReveal(if (onHome) collapse.lift else noLift)
            .padding(top = TvTokens.Layout.HeroCompact.top),
    )
}

// Switching the page crossfades the content while the header stands (02-DESIGN-TOKENY.md §8). Trap:
// even a snap spec would draw the page left behind for a frame, so a cut is a new Crossfade that
// starts on Home (see TvHomeState.pageCuts).
@Composable
private fun Pages(
    state: TvHomeState,
    appsSource: TvAppsSource,
    allowAccess: () -> Unit,
    lifts: HomeLifts,
    discoverDetail: DiscoverDetail,
    homeShift: Modifier,
) = key(state.pageCuts) {
    Crossfade(
        targetState = state.page,
        animationSpec = TvTokens.Motion.pageSwitch.spring.spec<Float>(currentReducedMotion),
        label = "page",
    ) { shown ->
        // The page leaving stays composed for the crossfade; it must not take focus meanwhile, nor
        // may any page while a header panel is open, so a row the panel removes from under focus
        // never hands it to the screen behind. Derived, so a reader in composition hears only of a
        // change of the answer, not of every change of the panel.
        val activeNow = remember(shown) { derivedStateOf { shown == state.page && state.panel == null } }
        val active = remember(activeNow) { { activeNow.value } }
        CompositionLocalProvider(LocalPageActive provides active) {
            when (shown) {
                TvPage.Home -> HomePage(
                    state = state,
                    appsSource = appsSource,
                    onAllowAccess = allowAccess,
                    lifts = lifts,
                    modifier = homeShift.offset {
                        val compact = -homeRowsLift * lifts.hero() - continueRowSpan * lifts.continueGone()
                        val news = lerp(compact, -newsRowsLift, lifts.news())
                        val inputs = -inputsRowsLift(state.news.items.isNotEmpty())
                        IntOffset(0, lerp(news, inputs, lifts.inputs()).roundToPx())
                    },
                )
                TvPage.Apps -> AppsGrid(
                    state = state.grid,
                    docked = state.baseDockOrder.let { order -> remember(order) { order.toSet() } },
                    source = appsSource,
                    headerEntry = state.header.entryFor(TvPage.Apps),
                    onLaunch = state::launch,
                    onOptions = state::showGridOptions,
                    onSearch = state::openStoreSearch,
                    ghostKey = state.ghost?.takeIf { it.area == AnchorArea.Grid }?.key,
                    empty = state.installedApps?.isEmpty() == true,
                    modifier = Modifier.padding(top = TvTokens.Layout.rowsTopCompact),
                )
                TvPage.Discover -> DiscoverPage(state, onOpen = state::openNews) {
                    discoverDetail.focus.item?.let { item ->
                        NewsDetail(
                            content = detailContentOf(state, item, discoverDetail.text, onHome = false),
                            revealed = discoverDetail.focus.revealed,
                            modifier = Modifier.padding(top = TvTokens.Layout.HeroNews.top),
                        )
                    }
                }
            }
        }
    }
}

// One handler for the whole screen (03-IMPLEMENTACE.md §5): the state knows what holds focus. Both
// halves of the key are taken, so none reaches the system's media session.
private fun onPlayKey(event: KeyEvent, state: TvHomeState): Boolean {
    val code = event.key.nativeKeyCode
    if (code != KEYCODE_MEDIA_PLAY_PAUSE && code != KEYCODE_MEDIA_PLAY) return false
    if (event.type == KeyEventType.KeyUp) state.onPlayPause()
    return true
}

// Whether the page a control sits on is the one shown; read lazily by the control's focusProperties,
// so a page crossfading out stops taking focus the moment the switch starts.
internal val LocalPageActive = staticCompositionLocalOf<() -> Boolean> { { true } }

@Composable
private fun HomePage(
    state: TvHomeState,
    appsSource: TvAppsSource,
    onAllowAccess: () -> Unit,
    lifts: HomeLifts,
    modifier: Modifier = Modifier,
) {
    val noOptions = stringResource(R.string.tv_toast_no_options)
    val ghost = state.ghost
    val edges = remember(state) { HomeEdges(state) }
    val dimmed = { area: HomeArea -> homeRowDimmed(area, state.homeArea, ghost, state.filters.panel?.row) }
    // The rows the News or the Inputs row rises over leave within the first part of the rise.
    val belowInputs = Modifier.graphicsLayer {
        alpha = fadeOver(lifts.inputs())
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
    val above = Modifier.graphicsLayer {
        alpha = minOf(fadeOver(lifts.news()), fadeOver(lifts.inputs()))
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
    Box(modifier.fillMaxSize()) {
        HomeContinueRow(state, edges, onAllowAccess, dimmed(HomeArea.Continue), modifier = above)
        Dock(
            state = state.dock,
            source = appsSource,
            upEntry = edges.dockUp,
            downEntry = edges.dockDown,
            onLaunch = state::launch,
            onOptions = state::showDockOptions,
            onAllApps = { state.selectPage(TvPage.Apps) },
            onAllAppsOptions = { if (!state.showAllAppsOptions()) state.toast.show(noOptions) },
            onMoveDone = state::saveMove,
            ghostKey = ghost?.takeIf { it.area == AnchorArea.Dock }?.key,
            dimmed = dimmed(HomeArea.Dock),
            modifier = Modifier
                .padding(top = TvTokens.Layout.dockTop)
                .then(above)
                .onFocusChanged { if (it.hasFocus) state.homeArea = HomeArea.Dock },
        )
        HomeNewsRow(
            state,
            up = edges.rowAway,
            down = edges.newsDown,
            dimmed = dimmed(HomeArea.News),
            modifier = belowInputs,
        )
        HomeInputsRow(state, up = edges.inputsUp, dimmed = dimmed(HomeArea.Inputs))
    }
}

// The Continue row, or while a scene hides it, only the hand-over of the focus it held.
@Composable
private fun HomeContinueRow(
    state: TvHomeState,
    edges: HomeEdges,
    onAllowAccess: () -> Unit,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val ghost = state.ghost
    if (state.homeRows.continueShown) {
        ContinueRow(
            state = state.row,
            headerEntry = edges.homeTab,
            belowEntry = edges.rowAway,
            onOpen = state::openContinue,
            onAllowAccess = onAllowAccess,
            onOptions = state::showContinueOptions,
            ghostKey = ghost?.takeIf { it.area == AnchorArea.Continue }?.key,
            dimmed = dimmed,
            filter = rowFilterCard(state, FilterRow.Continue, up = edges.toHomeTab, down = edges.rowAway),
            modifier = modifier
                .padding(top = TvTokens.Layout.rowsTopCompact)
                .onFocusChanged { if (it.hasFocus) state.homeArea = HomeArea.Continue },
        )
    } else {
        // The row is gone, but a card that held focus as it went still hands it on.
        RowPendingFocusEffect(state.row, away = edges.rowAway)
    }
}

// The dock as shown and the rows the scene in force keeps reach their states once composed.
@Composable
private fun SyncEffects(state: TvHomeState) {
    LaunchedEffect(state.visibleDockApps) { state.syncDock() }
    LaunchedEffect(state.homeRows) { state.applyRows() }
}

// Where ↑ and ↓ lead out of Home's rows: they follow the remembered cards, so they are asked for when
// focus moves, and a step in one row does not recompose the others (see rowEdges).
@Stable
private class HomeEdges(state: TvHomeState) {
    val homeTab = state.header.entryFor(TvPage.Home)
    val toHomeTab: () -> FocusRequester = { homeTab }
    val rowAway: () -> FocusRequester = { state.homeRowAway }
    val dockUp: () -> FocusRequester = {
        val row = state.row
        val continueFocusable = (row.content as? ContinueRowContent.Items)?.items?.isNotEmpty() ?: true
        row.rememberedKey?.takeIf { continueFocusable }?.let(row::requesterFor) ?: homeTab
    }
    private val inputsEntry: () -> FocusRequester = {
        state.inputs.entryKey?.let(state.inputs::requesterFor) ?: FocusRequester.Cancel
    }
    val dockDown: () -> FocusRequester = {
        state.news.entryKey?.let(state.news::requesterFor) ?: inputsEntry()
    }
    val newsDown: () -> FocusRequester = inputsEntry
    val inputsUp: () -> FocusRequester = {
        state.news.entryKey?.let(state.news::requesterFor) ?: state.homeRowAway
    }
}

// The filter card of a Home row (01-UX-CHOVANI.md §5.3).
@Composable
internal fun rowFilterCard(
    state: TvHomeState,
    target: FilterRow,
    up: () -> FocusRequester,
    down: () -> FocusRequester,
): RowFilterCard {
    val text = ResourceText(LocalResources.current)
    val filter = rowFilterTextOf(state, target, text)
    return RowFilterCard(
        count = filter.count.takeIf { state.filters.isActive(target) },
        description = stringResource(R.string.tv_filter_card_description, filter.rowTitle, filter.choice),
        tinted = state.filters.isTinted(target),
        shown = state.filterCardShown(target),
        edges = FilterCardEdges(up, down),
        actions = FilterCardActions(onOpen = { state.filters.open(target) }, onHold = state::showFilterHint),
    )
}

internal val noEdge: () -> FocusRequester = { FocusRequester.Cancel }

// How far Home's rows have risen: for the empty hero, for a Continue row a scene hides, for the News
// detail and for the Inputs row; each of the last two ends where it ends whatever the others did.
@Stable
private class HomeLifts(
    val hero: () -> Float,
    val continueGone: () -> Float,
    val news: () -> Float,
    val inputs: () -> Float,
)

private val continueRowSpan = TvTokens.Layout.dockTop - TvTokens.Layout.rowsTopCompact
