package app.cue.launcher.tv.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.apps.ArtKind
import app.cue.launcher.tv.apps.DockMove
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.apps.TvAppsSource
import app.cue.launcher.tv.continuewatching.keptKey

const val DOCK_ALL_APPS_KEY = "all-apps"

// The dock's memory — the key focus last stood on, which the hero describes — and its move mode. Like
// the Apps grid it takes new data through accept() while the old tiles are still composed, so it
// still knows whether one of them holds focus: a tile that vanished hands its memory, and focus if it
// held it, to whatever now stands at its index (01-UX-CHOVANI.md §12).
@Stable
class DockState {
    var apps: List<TvApp> by mutableStateOf(emptyList())
        private set

    var rememberedKey: String? by mutableStateOf(null)
        private set

    var move: DockMove? by mutableStateOf(null)
        private set

    var pendingFocus: String? by mutableStateOf(null)
        private set

    var hasFocus: Boolean = false

    internal val confirm = ConfirmKey()

    val scroll = ScrollState(0)

    private val requesters = HashMap<String, FocusRequester>()

    // In move mode the order being edited, otherwise the dock.
    val shownApps: List<TvApp>
        get() = move?.current?.mapNotNull { key -> apps.firstOrNull { it.packageName == key } } ?: apps

    // Every tile as shown, the All apps tile last; never empty.
    val keys: List<String> get() = shownApps.map { it.packageName } + DOCK_ALL_APPS_KEY

    fun requesterFor(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun onFocused(key: String) {
        rememberedKey = key
    }

    // Where focus enters the dock: the remembered tile while it exists, otherwise the first one.
    fun entryKey(): String {
        val keys = keys
        return rememberedKey?.takeIf { it in keys } ?: keys.first()
    }

    fun accept(next: List<TvApp>) {
        val oldKeys = keys
        apps = next
        if (move != null) {
            move = move?.over(next.map { it.packageName })
            if (move == null) confirm.reset()
        }
        val newKeys = keys
        if (oldKeys == newKeys) return
        val previous = rememberedKey ?: return
        val kept = keptKey(oldKeys, newKeys, previous) ?: DOCK_ALL_APPS_KEY
        rememberedKey = kept
        if (hasFocus && kept != previous) pendingFocus = kept
    }

    fun onPendingFocusHandled() {
        pendingFocus = null
    }

    fun forget() {
        rememberedKey = null
        scroll.dispatchRawDelta(-scroll.value.toFloat())
    }

    fun startMove(packageName: String) {
        val order = apps.map { it.packageName }
        if (packageName in order) move = DockMove(packageName, order)
    }

    fun step(by: Int) {
        move = move?.by(by)
    }

    // A confirm held when the move ends belongs to the move, not to whatever is focused next.
    fun endMove(): DockMove? = move.also {
        move = null
        confirm.reset()
    }
}

@Composable
internal fun Dock(
    state: DockState,
    source: TvAppsSource,
    upEntry: () -> FocusRequester,
    downEntry: () -> FocusRequester,
    onLaunch: (TvApp) -> Unit,
    onOptions: (TvApp) -> Unit,
    onAllApps: () -> Unit,
    onAllAppsOptions: () -> Unit,
    onMoveDone: () -> Unit,
    modifier: Modifier = Modifier,
    ghostKey: String? = null,
    dimmed: Boolean = false,
) {
    val move = state.move
    val apps = state.shownApps
    val allAppsLabel = stringResource(R.string.tv_all_apps_title)
    GlassBox(
        look = LocalTvAppearance.current.glass.thinLook(dockTrayShape),
        reach = GlassReach.Backdrop,
        modifier = modifier
            .rowAlpha(rememberRowAlpha(dimmed))
            .padding(start = TvTokens.Dock.trayStart, end = TvTokens.Layout.Safe.horizontal)
            .dockTrayShadow(),
    ) {
        Row(
            modifier = Modifier
                .onFocusChanged { state.hasFocus = it.hasFocus }
                .onPreviewKeyEvent { event -> state.move != null && onMoveKey(state, event, onMoveDone) }
                .horizontalScroll(state.scroll)
                .padding(
                    horizontal = TvTokens.Size.DockTray.paddingH,
                    vertical = TvTokens.Size.DockTray.paddingV,
                ),
            horizontalArrangement = Arrangement.spacedBy(TvTokens.Size.DockIcon.gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The ends do not wrap (01-UX-CHOVANI.md §12); ↑ goes to the Continue row's remembered
            // card, ↓ to the News row's, or nowhere without one.
            apps.forEachIndexed { index, app ->
                key(app.packageName) {
                    val moving = move?.packageName == app.packageName
                    DockTile(
                        onClick = { onLaunch(app) },
                        onLongClick = { onOptions(app) },
                        modifier = Modifier
                            .focusRequester(state.requesterFor(app.packageName))
                            .onFocusChanged { if (it.isFocused) state.onFocused(app.packageName) }
                            .rowEdges(upEntry, downEntry, first = index == 0, last = false)
                            .semantics { contentDescription = app.label },
                        moveMarks = if (moving) MoveMarks(left = index > 0, right = index < apps.lastIndex) else null,
                        ghost = ghostKey == app.packageName,
                    ) {
                        AppIcon(source, app)
                    }
                }
            }
            AllAppsTile(
                onClick = onAllApps,
                onLongClick = onAllAppsOptions,
                ghost = ghostKey == DOCK_ALL_APPS_KEY,
                modifier = Modifier
                    .focusRequester(state.requesterFor(DOCK_ALL_APPS_KEY))
                    .onFocusChanged { if (it.isFocused) state.onFocused(DOCK_ALL_APPS_KEY) }
                    .rowEdges(upEntry, downEntry, first = apps.isEmpty(), last = true)
                    .semantics { contentDescription = allAppsLabel },
            )
        }
    }
    // Keyed nodes keep their focus as they swap places; this only repairs a node that was recreated.
    val moved = move?.packageName
    LaunchedEffect(move?.current) { moved?.let { state.requesterFor(it).requestFocus() } }
    DockPendingFocusEffect(state)
}

// A tile that vanished under focus hands it on once the new tiles are composed.
@Composable
private fun DockPendingFocusEffect(state: DockState) {
    val pending = state.pendingFocus
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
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

private val dockTrayShape = RoundedCornerShape(TvTokens.Size.DockTray.radius)

private fun Modifier.dockTrayShadow(): Modifier {
    val shadow = TvTokens.Material.Thin.shadow
    return dropShadow(dockTrayShape) {
        radius = shadow.blurRadius.toPx()
        offset = Offset(0f, shadow.offsetY.toPx())
        alpha = shadow.alpha
    }
}

@Composable
private fun AllAppsTile(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    ghost: Boolean,
    modifier: Modifier = Modifier,
) {
    DockTile(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        ghost = ghost,
        fill = Color.Transparent,
        edge = LocalTvAppearance.current.glass.thickEdge,
    ) {
        GlyphIcon(
            name = GLYPH_ALL_APPS,
            modifier = Modifier.align(Alignment.Center),
            size = TvTokens.Dock.allAppsGlyph,
            tint = TvTokens.Colors.textSecondary,
        )
    }
}

// In move mode the dock keeps every key: ←→ move the app, OK stores the order, ↑↓ go nowhere; Back
// reaches the screen's handler, which cancels.
private fun onMoveKey(state: DockState, event: KeyEvent, onDone: () -> Unit): Boolean =
    when {
        event.key == Key.DirectionLeft -> {
            if (event.isDown) state.step(-1)
            true
        }
        event.key == Key.DirectionRight -> {
            if (event.isDown) state.step(1)
            true
        }
        event.key == Key.DirectionUp || event.key == Key.DirectionDown -> true
        event.isConfirm -> {
            if (state.confirm.completes(event)) onDone()
            true
        }
        else -> false
    }

@Composable
private fun DockTile(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = LocalTvAppearance.current.glass.thick,
    edge: Color = LocalTvAppearance.current.glass.thickEdge,
    moveMarks: MoveMarks? = null,
    ghost: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Box {
        FocusTile(
            onClick = onClick,
            onLongClick = onLongClick,
            shape = RoundedCornerShape(TvTokens.Size.DockIcon.radius),
            fill = fill,
            edge = edge,
            edgeWidth = TvTokens.Material.Thick.edgeWidth,
            modifier = modifier.size(TvTokens.Size.DockIcon.size),
            ring = moveMarks == null,
            ghost = ghost,
            content = content,
        )
        if (moveMarks != null) MoveMarks(moveMarks)
    }
}

internal data class MoveMarks(val left: Boolean, val right: Boolean)

@Composable
private fun BoxScope.AppIcon(source: TvAppsSource, app: TvApp) {
    val size = TvTokens.Size.DockIcon.size
    val art = rememberAppArt(source, app, ArtKind.Icon, size, size)
    val bitmap = art?.bitmap
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    } else if (art != null) {
        Text(
            text = app.label.take(1).uppercase(LocalConfiguration.current.locales[0]),
            modifier = Modifier.align(Alignment.Center),
            style = TvTokens.Dock.fallbackLetter.spec.toTextStyle(TvTokens.Colors.textPrimary),
            maxLines = 1,
        )
    }
}

// The anchor ghost's dashed stroke around the focus-scaled icon, with ‹ › on the sides it can still
// move to (02-DESIGN-TOKENY.md §7).
@Composable
private fun BoxScope.MoveMarks(marks: MoveMarks) {
    val outset = TvTokens.Dock.moveRingOutset
    val radius = TvTokens.Size.DockIcon.radius + outset
    val color = TvTokens.Focus.AnchorGhost.color
    Box(
        Modifier
            .matchParentSize()
            .drawBehind {
                val o = outset.toPx()
                drawRoundRect(
                    color = color,
                    topLeft = Offset(-o, -o),
                    size = Size(size.width + 2 * o, size.height + 2 * o),
                    cornerRadius = CornerRadius(radius.toPx()),
                    style = Stroke(
                        width = TvTokens.Focus.AnchorGhost.dash.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(TvTokens.Dock.moveDash.toPx(), TvTokens.Dock.moveGap.toPx()),
                        ),
                    ),
                )
            },
    )
    // Each arrow sits in the middle of the gap beside the icon, on a plate of the ground that breaks
    // the dashed line under it.
    val shift = TvTokens.Size.DockIcon.gap
    if (marks.left) MoveArrow(GLYPH_LEFT, Alignment.CenterStart, -shift)
    if (marks.right) MoveArrow(GLYPH_RIGHT, Alignment.CenterEnd, shift)
}

@Composable
private fun BoxScope.MoveArrow(glyph: String, alignment: Alignment, shift: Dp) {
    Box(
        modifier = Modifier
            .align(alignment)
            .offset(x = shift)
            .size(TvTokens.Size.DockIcon.gap)
            .background(TvTokens.Colors.bg, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(
            name = glyph,
            modifier = Modifier.wrapContentSize(unbounded = true),
            size = TvTokens.Dock.moveArrow,
            tint = TvTokens.Colors.focusRing,
        )
    }
}

private const val GLYPH_LEFT = "chevron-left"
private const val GLYPH_RIGHT = "chevron-right"
private const val GLYPH_ALL_APPS = "apps"
