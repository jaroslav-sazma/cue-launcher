package app.cue.launcher.tv.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.moveSpec
import app.cue.launcher.tv.apps.ArtKind
import app.cue.launcher.tv.apps.GridStep
import app.cue.launcher.tv.apps.GridTarget
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.apps.TvAppsSource
import app.cue.launcher.tv.apps.gridReturnFromSearch
import app.cue.launcher.tv.apps.gridTarget
import app.cue.launcher.tv.continuewatching.keptKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

const val APPS_SEARCH_KEY = "search"

// The grid's memory: the key focus last stood on (an app or the search field), which the hero
// describes, and the last app, which ↑ from the search field returns to. Like the Continue row it
// takes new data through accept() while the old tiles are still composed, so it still knows whether
// one of them holds focus: a refresh keeps focus on its key, and a tile that vanished hands it to
// the app now at its index (01-UX-CHOVANI.md §12).
@Stable
class AppsGridState {
    val gridState = LazyGridState()

    var apps: List<TvApp> by mutableStateOf(emptyList())
        private set

    var rememberedKey: String? by mutableStateOf(null)
        private set

    var lastApp: String? = null
        private set

    var pendingFocus: String? by mutableStateOf(null)
        private set

    var hasFocus: Boolean = false

    private val requesters = HashMap<String, FocusRequester>()

    fun requesterFor(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun onFocused(key: String) {
        rememberedKey = key
        if (key != APPS_SEARCH_KEY) lastApp = key
    }

    // The remembered key follows the data whether or not the grid holds focus (03-IMPLEMENTACE.md
    // §7), so a return from the header never aims at a tile that is gone.
    fun accept(next: List<TvApp>) {
        val oldKeys = apps.map { it.packageName }
        val newKeys = next.map { it.packageName }
        apps = next
        if (oldKeys == newKeys) return
        val remembered = rememberedKey?.takeIf { it != APPS_SEARCH_KEY } ?: return
        val kept = keptKey(oldKeys, newKeys, remembered) ?: APPS_SEARCH_KEY
        rememberedKey = kept
        if (kept != APPS_SEARCH_KEY) lastApp = kept
        if (hasFocus) pendingFocus = kept
    }

    // Where focus returns to the grid: the remembered key while it exists, otherwise the first app or
    // the search field; nothing before the grid has ever held focus.
    fun entryKey(): String? = rememberedKey?.let { key ->
        key.takeIf { it == APPS_SEARCH_KEY || apps.any { app -> app.packageName == it } }
            ?: apps.firstOrNull()?.packageName
            ?: APPS_SEARCH_KEY
    }

    fun onPendingFocusHandled() {
        pendingFocus = null
    }

    fun forget() {
        rememberedKey = null
        lastApp = null
        gridState.requestScrollToItem(0)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppsGrid(
    state: AppsGridState,
    docked: Set<String>,
    source: TvAppsSource,
    headerEntry: FocusRequester,
    onLaunch: (TvApp) -> Unit,
    onOptions: (TvApp) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    ghostKey: String? = null,
    empty: Boolean = false,
) {
    val anchorLine = ghostKey?.let { key -> anchorLineOf(state.apps.indexOfFirst { it.packageName == key }) }
    val scope = rememberCoroutineScope()
    val keys = remember(state, headerEntry, scope) { GridKeys(state, headerEntry, scope) }
    val tile = TvTokens.Size.AppsGrid.Tile
    val room = TvTokens.Apps.focusRoom
    // Pinned like the rows, vertically: the focused row rests at the top of the grid (§12).
    val glide = TvTokens.Motion.rowScroll.moveSpec<Float>(currentReducedMotion)
    val pace = remember { StepPace() }
    val pinnedTop = with(LocalDensity.current) { remember(this, glide) { PinnedLeftSpec(room.toPx(), glide, pace) } }
    Column(modifier = modifier.fillMaxSize()) {
        GridTitle()
        Spacer(Modifier.height(TvTokens.ContinueRow.cardsTop - room))
        CompositionLocalProvider(LocalBringIntoViewSpec provides pinnedTop) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(COLUMNS),
                state = state.gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { state.hasFocus = it.hasFocus }
                    .stepPace(pace, vertical = true),
                contentPadding = PaddingValues(
                    start = TvTokens.Layout.Safe.horizontal,
                    end = TvTokens.Layout.Safe.horizontal,
                    top = room,
                    bottom = TvTokens.Layout.Safe.vertical + room,
                ),
                horizontalArrangement = Arrangement.spacedBy(tile.gap),
                verticalArrangement = Arrangement.spacedBy(tile.gap),
            ) {
                itemsIndexed(state.apps, key = { _, app -> app.packageName }) { index, app ->
                    // Trap: the key handlers' lambdas are new on every call, so a chain built anew
                    // never equals the last one and the tile could never be skipped.
                    val alpha = rememberRowAlpha(anchorLine != null && anchorLine != index / COLUMNS)
                    val cell = remember(keys, index, app.packageName, alpha) {
                        keys.cell(index, app.packageName).rowAlpha(alpha)
                    }
                    AppTile(
                        app = app,
                        source = source,
                        docked = app.packageName in docked,
                        onClick = { onLaunch(app) },
                        onLongClick = { onOptions(app) },
                        ghost = ghostKey == app.packageName,
                        modifier = cell,
                    )
                }
                // Without a single app the field under the grid is all there is to focus; a quiet
                // line says why the grid is missing (01-UX-CHOVANI.md §13).
                if (empty) item(key = APPS_EMPTY_KEY, span = { GridItemSpan(maxLineSpan) }) { EmptyGrid() }
                item(key = APPS_SEARCH_KEY, span = { GridItemSpan(maxLineSpan) }) {
                    val alpha = rememberRowAlpha(anchorLine != null && anchorLine != SEARCH_LINE)
                    val field = remember(keys, alpha) { keys.search().rowAlpha(alpha) }
                    SearchField(
                        onClick = onSearch,
                        ghost = ghostKey == APPS_SEARCH_KEY,
                        modifier = field,
                    )
                }
            }
        }
    }
    PendingFocusEffect(state)
}

@Composable
private fun EmptyGrid() {
    Box(modifier = Modifier.height(TvTokens.Size.AppsGrid.Tile.h), contentAlignment = Alignment.CenterStart) {
        Text(
            text = stringResource(R.string.tv_apps_empty),
            style = TvTokens.Type.metaHero.spec.toTextStyle(TvTokens.Colors.textTertiary),
            maxLines = 1,
        )
    }
}

private const val APPS_EMPTY_KEY = "apps-empty"

// The grid's lines are its rows: the anchor's line stays lit while focus is in the header (§12).
private fun anchorLineOf(index: Int): Int = if (index >= 0) index / COLUMNS else SEARCH_LINE

@Composable
private fun GridTitle() {
    Box(
        modifier = Modifier
            .padding(horizontal = TvTokens.Layout.Safe.horizontal)
            .height(TvTokens.ContinueRow.titleHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = stringResource(R.string.tv_apps_title),
            style = TvTokens.Type.titleRow.spec.toTextStyle(TvTokens.Colors.textPrimary),
            maxLines = 1,
        )
    }
}

// ↑↓ go where gridTarget says, never sideways; ←→ stop at the row's ends, and the search field
// leads only back up.
private class GridKeys(
    private val state: AppsGridState,
    private val headerEntry: FocusRequester,
    private val scope: CoroutineScope,
) {
    fun cell(index: Int, key: String): Modifier = Modifier
        .focusRequester(state.requesterFor(key))
        .onFocusChanged { if (it.isFocused) state.onFocused(key) }
        .focusProperties {
            if (index % COLUMNS == 0) left = FocusRequester.Cancel
            if (index % COLUMNS == COLUMNS - 1 || index == state.apps.lastIndex) right = FocusRequester.Cancel
        }
        .onPreviewKeyEvent { event ->
            val step = when (event.key) {
                Key.DirectionUp -> GridStep.Up
                Key.DirectionDown -> GridStep.Down
                else -> return@onPreviewKeyEvent false
            }
            if (event.isDown) go(gridTarget(index, state.apps.size, COLUMNS, step))
            true
        }

    fun search(): Modifier = Modifier
        .focusRequester(state.requesterFor(APPS_SEARCH_KEY))
        .onFocusChanged { if (it.isFocused) state.onFocused(APPS_SEARCH_KEY) }
        .focusProperties {
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
            down = FocusRequester.Cancel
        }
        .onPreviewKeyEvent { event ->
            if (event.key != Key.DirectionUp) return@onPreviewKeyEvent false
            if (event.isDown) {
                val apps = state.apps
                val remembered = apps.indexOfFirst { it.packageName == state.lastApp }.takeIf { it >= 0 }
                gridReturnFromSearch(remembered, apps.size, COLUMNS)?.let { go(GridTarget.Item(it)) }
                    ?: headerEntry.requestFocus()
            }
            true
        }

    private fun go(target: GridTarget) {
        val apps = state.apps
        when (target) {
            GridTarget.Header -> headerEntry.requestFocus()
            GridTarget.Search -> focusItem(apps.size, state.requesterFor(APPS_SEARCH_KEY))
            is GridTarget.Item -> focusItem(target.index, state.requesterFor(apps[target.index].packageName))
        }
    }

    // The item may lie outside the composed window; it is then scrolled to first and focused once
    // the grid has composed it.
    private fun focusItem(index: Int, requester: FocusRequester) {
        if (requester.requestFocus()) return
        scope.launch {
            state.gridState.scrollToItem(index)
            repeat(FOCUS_ATTEMPT_FRAMES) {
                withFrameNanos {}
                if (requester.requestFocus()) return@launch
            }
        }
    }
}

// A refresh moved the focused app or removed it: the kept key is brought to the top of the grid
// and focused once composed there.
@Composable
private fun PendingFocusEffect(state: AppsGridState) {
    val pending = state.pendingFocus
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        val index = state.apps.indexOfFirst { it.packageName == pending }
        state.gridState.scrollToItem(if (index >= 0) index else state.apps.size)
        val requester = state.requesterFor(pending)
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            if (requester.requestFocus()) {
                state.onPendingFocusHandled()
                return@LaunchedEffect
            }
        }
        state.onPendingFocusHandled()
    }
}

@Composable
private fun AppTile(
    app: TvApp,
    source: TvAppsSource,
    docked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    ghost: Boolean,
    modifier: Modifier = Modifier,
) {
    val tile = TvTokens.Size.AppsGrid.Tile
    val art = rememberAppArt(source, app, ArtKind.Banner, tile.w, tile.h)
    FocusTile(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = RoundedCornerShape(tile.radius),
        fill = TvTokens.ContinueCard.fallbackTone,
        edge = TvTokens.ContinueCard.edge,
        edgeWidth = TvTokens.ContinueCard.edgeWidth,
        ghost = ghost,
        modifier = modifier
            .size(tile.w, tile.h)
            .semantics { contentDescription = app.label },
    ) {
        val banner = art?.bitmap
        if (banner != null) {
            Image(
                banner,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else if (art != null) {
            IconFallback(source, app)
        }
        if (docked) {
            ServiceBadge(
                label = stringResource(R.string.tv_apps_dock_badge),
                alignment = Alignment.TopEnd,
                ink = LocalAccentRoles.current.eyebrow,
            )
        }
    }
}

@Composable
private fun IconFallback(source: TvAppsSource, app: TvApp) {
    val size = TvTokens.Size.DockIcon.size
    val icon = rememberAppArt(source, app, ArtKind.Icon, size, size)?.bitmap
    // Icon in the top corner and label along the bottom, so the dock badge in the other corner
    // never covers either.
    Box(modifier = Modifier.fillMaxSize().padding(TvTokens.Size.ServiceBadge.inset)) {
        if (icon != null) {
            Image(
                icon,
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(TvTokens.Apps.fallbackIcon)
                    .clip(RoundedCornerShape(TvTokens.Apps.fallbackIconRadius)),
            )
        }
        val label = TvTokens.Apps.tileLabel
        Text(
            text = app.label,
            modifier = Modifier.align(Alignment.BottomStart),
            style = label.spec.toTextStyle(TvTokens.Colors.textPrimary),
            maxLines = label.maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchField(onClick: () -> Unit, ghost: Boolean, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.tv_apps_search)
    val pageActive = LocalPageActive.current
    Surface(
        onClick = onClick,
        modifier = modifier
            .anchorGhost(rememberGhostAlpha(ghost), TvTokens.Apps.searchShape)
            .focusProperties { canFocus = pageActive() }
            .fillMaxWidth()
            .height(TvTokens.Apps.searchHeight)
            .semantics { contentDescription = label },
        shape = ClickableSurfaceDefaults.shape(TvTokens.Apps.searchShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = LocalTvAppearance.current.glass.regularOnFlatBg,
            contentColor = TvTokens.Colors.textSecondary,
            focusedContainerColor = TvTokens.Focus.Control.fill,
            focusedContentColor = TvTokens.Focus.Control.content,
            pressedContainerColor = TvTokens.Focus.Control.fill,
            pressedContentColor = TvTokens.Focus.Control.content,
        ),
        scale = ClickableSurfaceDefaults.scale(
            focusedScale = TvTokens.Focus.Control.SCALE,
            pressedScale = TvTokens.Focus.Control.SCALE,
        ),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = TvTokens.Apps.searchPaddingH),
            horizontalArrangement = Arrangement.spacedBy(TvTokens.Apps.searchGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIcon(name = GLYPH_SEARCH, size = TvTokens.Apps.searchGlyph, tint = LocalContentColor.current)
            Text(
                text = label,
                style = TvTokens.Apps.searchText.spec.toTextStyle(LocalContentColor.current),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private const val GLYPH_SEARCH = "magnify"
private const val COLUMNS = TvTokens.Size.AppsGrid.COLUMNS
private const val SEARCH_LINE = -1
