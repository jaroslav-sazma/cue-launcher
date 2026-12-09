package app.cue.launcher.tv.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.invalidateFocusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.moveSpec
import app.cue.launcher.tv.continuewatching.ContinueItem

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ContinueRow(
    state: ContinueRowState,
    headerEntry: FocusRequester,
    belowEntry: () -> FocusRequester,
    onOpen: (ContinueItem) -> Unit,
    onAllowAccess: () -> Unit,
    onOptions: (ContinueItem) -> Unit,
    modifier: Modifier = Modifier,
    ghostKey: String? = null,
    dimmed: Boolean = false,
    filter: RowFilterCard? = null,
) {
    val content = state.content
    Column(modifier = modifier.rowAlpha(rememberRowAlpha(dimmed)).fillMaxWidth()) {
        Box(
            modifier = Modifier
                .padding(horizontal = TvTokens.Layout.Safe.horizontal)
                .height(TvTokens.ContinueRow.titleHeight),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = stringResource(R.string.tv_continue_row_title),
                style = TvTokens.Type.titleRow.spec.toTextStyle(TvTokens.Colors.textPrimary),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(TvTokens.ContinueRow.cardsTop))
        if (content is ContinueRowContent.Items && content.items.isEmpty() && content.access == null) {
            EmptyRow()
        } else {
            val actions = CardActions(onOpen, onOptions, onAllowAccess)
            CardRow(state, RowEntries({ headerEntry }, belowEntry), ghostKey, filter, actions)
        }
    }
    RowPendingFocusEffect(state, away = belowEntry)
}

// Data classes, so a row that recomposes with the same lambdas hands its cards equal ones and they
// skip.
private data class CardActions(
    val onOpen: (ContinueItem) -> Unit,
    val onOptions: (ContinueItem) -> Unit,
    val onAllowAccess: () -> Unit,
)

// Only a row of titles has a filter card; the access card stands alone.
@Composable
private fun CardRow(
    state: ContinueRowState,
    entries: RowEntries,
    ghostKey: String?,
    filter: RowFilterCard?,
    actions: CardActions,
) {
    val content = state.content
    val card = filter?.takeIf { state.hasCards }
    PinnedRow(
        state,
        height = TvTokens.Size.CardContinue.h,
        gap = TvTokens.Size.CardContinue.gap,
        filter = card,
        filterShape = continueCardShape,
    ) {
        when (content) {
            is ContinueRowContent.Permission -> accessItem(state, entries, ghostKey, actions, first = true)
            is ContinueRowContent.Items -> {
                itemsIndexed(
                    items = content.items,
                    key = { _, item -> item.key },
                    contentType = { _, _ -> ROW_CARD },
                ) { index, item ->
                    ContinueCard(
                        item = item,
                        onClick = { actions.onOpen(item) },
                        onLongClick = { actions.onOptions(item) },
                        onFocused = { state.onFocused(item.key) },
                        ghost = ghostKey == item.key,
                        modifier = Modifier
                            .focusRequester(state.requesterFor(item.key))
                            .rowEdges(
                                entries.header,
                                entries.below,
                                first = index == 0,
                                last = index == content.items.lastIndex && content.access == null,
                                beforeFirst = if (card?.shown == true) state.filterRequester else FocusRequester.Cancel,
                            ),
                    )
                }
                if (content.access != null) {
                    accessItem(state, entries, ghostKey, actions, first = content.items.isEmpty())
                }
            }
            ContinueRowContent.Loading -> Unit
        }
    }
}

private fun LazyListScope.accessItem(
    state: ContinueRowState,
    entries: RowEntries,
    ghostKey: String?,
    actions: CardActions,
    first: Boolean,
) {
    item(key = ContinueRowContent.PERMISSION_KEY, contentType = ContinueRowContent.PERMISSION_KEY) {
        AccessCard(
            onClick = actions.onAllowAccess,
            onFocused = { state.onFocused(ContinueRowContent.PERMISSION_KEY) },
            ghost = ghostKey == ContinueRowContent.PERMISSION_KEY,
            modifier = Modifier
                .focusRequester(state.requesterFor(ContinueRowContent.PERMISSION_KEY))
                .rowEdges(entries.header, entries.below, first = first, last = true),
        )
    }
}

// The lazy row every pinned-left row is: its cards slide under a still focus (PinnedLeftSpec), and
// focus coming back into it lands on the card it remembers. A Home row's filter card stands in front
// of its cards (03-IMPLEMENTACE.md §5) only while it shows: the cards then pin in the column after it,
// otherwise at the row's start, and the row moves between the two as the card comes and goes.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PinnedRow(
    state: KeyedRowState,
    height: Dp,
    gap: Dp,
    modifier: Modifier = Modifier,
    filter: RowFilterCard? = null,
    filterShape: Shape = RectangleShape,
    content: LazyListScope.() -> Unit,
) {
    val leading = TvTokens.Layout.Safe.horizontal
    val span = TvTokens.Size.FilterCard.w + gap
    val density = LocalDensity.current
    val shown = filter?.shown == true
    val shift = remember { Animatable(if (shown) 1f else 0f) }
    // One lambda for good: a new one would be a new padding and a new spec for the row.
    val progress = remember(shift) { { shift.value } }
    val leadPadding = remember(leading, gap, span, progress) { LeadPadding(leading - gap, span, leading, progress) }
    if (filter != null) {
        LeadShiftEffect(shift, shown, state.listState) { with(density) { leadPadding.startAt(it).roundToPx() } }
    }
    val glide = TvTokens.Motion.rowScroll.moveSpec<Float>(currentReducedMotion)
    val pace = remember { StepPace() }
    val pinnedLeft = remember(density, filter != null, span, glide) {
        val spanPx = with(density) { span.toPx() }
        val lead: () -> Float = if (filter != null) ({ progress() * spanPx }) else ({ 0f })
        PinnedLeftSpec(with(density) { leading.toPx() }, glide, pace, lead)
    }
    val lead = remember(density, filter != null, gap) {
        if (filter != null) RowLead(1, with(density) { gap.roundToPx() }) else RowLead.None
    }
    SideEffect { state.lead = lead }
    val startward = if (LocalLayoutDirection.current == LayoutDirection.Ltr) Key.DirectionLeft else Key.DirectionRight
    CompositionLocalProvider(LocalBringIntoViewSpec provides pinnedLeft) {
        LazyRow(
            state = state.listState,
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .onFocusChanged { state.hasFocus = it.hasFocus }
                .stepPace(pace)
                .stepBack(state, pace, startward)
                .rowMemory(state),
            contentPadding = if (filter != null) leadPadding else PaddingValues(horizontal = leading),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (filter != null) filterCardItem(filter, state, height, filterShape, progress)
            content()
        }
    }
}

// Moves the filter card in, 0 hidden to 1 shown, which the start padding follows. A row scrolled to
// its end keeps its end where it is as the padding grows, so its last card never runs past the end
// padding; at its start, and anywhere between, the cards move right with the padding. Shrinking, the
// list closes the room at its end on its own. Traps: a list that cannot scroll forward refuses
// dispatchRawDelta, so the end is held by a requested position, read with the padding in the same
// measure; and that request would cancel a scroll, so a step the user takes meanwhile ends it.
@Composable
private fun LeadShiftEffect(
    shift: Animatable<Float, AnimationVector1D>,
    shown: Boolean,
    list: LazyListState,
    startPx: (Float) -> Int,
) {
    val spec by rememberUpdatedState(TvTokens.Motion.filterCardShift.moveSpec<Float>(currentReducedMotion))
    val paddingPx by rememberUpdatedState(startPx)
    LaunchedEffect(shown) {
        var last = paddingPx(shift.value)
        shift.animateTo(if (shown) 1f else 0f, spec) {
            val now = paddingPx(value)
            val grown = now - last
            last = now
            val atEnd = !list.canScrollForward && list.canScrollBackward
            if (grown > 0 && atEnd && !list.isScrollInProgress) {
                list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset + grown)
            }
        }
    }
}

// The start padding that moves the cards aside, read at measure so the shift relayouts the row
// without recomposing it. start is where the empty filter item stands with the card hidden, so the
// gap after it brings the first card to the row's start.
private class LeadPadding(
    private val start: Dp,
    private val span: Dp,
    private val end: Dp,
    private val shift: () -> Float,
) : PaddingValues {
    fun startAt(progress: Float): Dp = (start + span * progress).coerceAtLeast(0.dp)

    private fun lead(): Dp = startAt(shift())

    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        if (layoutDirection == LayoutDirection.Ltr) lead() else end

    override fun calculateTopPadding(): Dp = 0.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        if (layoutDirection == LayoutDirection.Ltr) end else lead()

    override fun calculateBottomPadding(): Dp = 0.dp
}

// After stepPace, so a stale repeat is dropped before it can start a step. While a step by index
// is in flight its target is not focused yet, so any arrow would move from the old card and the
// landing focus would then yank it back; the row settles first. Only a rapid pace steps by index:
// a single press keeps the focus search and its glide, and rapid steps snap anyway (GlideOrJump).
private fun Modifier.stepBack(state: KeyedRowState, pace: StepPace, startward: Key): Modifier =
    onPreviewKeyEvent { event ->
        val arrow = event.key == Key.DirectionLeft || event.key == Key.DirectionRight ||
            event.key == Key.DirectionUp || event.key == Key.DirectionDown
        when {
            event.type != KeyEventType.KeyDown || !arrow -> false
            state.pendingFocus != null -> true
            else -> event.key == startward && pace.rapid && state.stepToPrevious()
        }
    }

// Focus coming into the row by a direction lands on the card it remembers. Trap: focusRestorer would
// also run for requestFocus() on any card from outside the row, and send focus back to the child
// focused last — the filter card the panel was opened from, a card a refresh moved — instead of
// the card asked for; an explicit request here goes where it was aimed.
private fun Modifier.rowMemory(state: KeyedRowState): Modifier = focusProperties {
    onEnter = {
        if (requestedFocusDirection != FocusDirection.Enter) {
            state.rememberedKey?.let(state::requesterFor)?.requestFocus()
        }
    }
}

private data class RowEntries(val header: () -> FocusRequester, val below: () -> FocusRequester)

// Each row says where ↑ and ↓ lead — for Continue the Home tab (see HeaderFocus.entryFor) and the
// dock's remembered app; the row's ends do not wrap (01-UX-CHOVANI.md §12), except that ← on the
// first card reaches a Home row's filter card (§5.3). Trap: up and down are asked for when focus
// moves, not when the row composes; read in composition, another row's remembered card would
// recompose this one on every step there. An element that compares equal for the same lambdas, so a
// card handed the same edges again skips.
internal fun Modifier.rowEdges(
    up: () -> FocusRequester,
    down: () -> FocusRequester,
    first: Boolean,
    last: Boolean,
    beforeFirst: FocusRequester = FocusRequester.Cancel,
): Modifier = this then RowEdgesElement(up, down, first, last, beforeFirst)

private data class RowEdgesElement(
    val up: () -> FocusRequester,
    val down: () -> FocusRequester,
    val first: Boolean,
    val last: Boolean,
    val beforeFirst: FocusRequester,
) : ModifierNodeElement<RowEdgesNode>() {
    override fun create(): RowEdgesNode = RowEdgesNode(this)

    override fun update(node: RowEdgesNode) {
        node.edges = this
        node.invalidateFocusProperties()
    }
}

private class RowEdgesNode(var edges: RowEdgesElement) : Modifier.Node(), FocusPropertiesModifierNode {
    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.up = edges.up()
        focusProperties.down = edges.down()
        if (edges.first) focusProperties.left = edges.beforeFirst
        if (edges.last) focusProperties.right = FocusRequester.Cancel
    }
}

// The content type of a lazy row's title cards, apart from its filter card, so the row recycles one
// card's nodes into the next.
internal const val ROW_CARD = "card"

@Composable
private fun EmptyRow() {
    Box(
        modifier = Modifier
            .padding(horizontal = TvTokens.Layout.Safe.horizontal)
            .height(TvTokens.Size.CardContinue.h),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = stringResource(R.string.tv_continue_empty),
            style = TvTokens.Type.metaHero.spec.toTextStyle(TvTokens.Colors.textTertiary),
            maxLines = 1,
        )
    }
}

// A card that vanished under focus hands it on once the new cards are composed; an emptied row,
// which takes no focus, hands it to away — the dock for a Home row (01-UX-CHOVANI.md §8, §10).
@Composable
internal fun RowPendingFocusEffect(state: KeyedRowState, away: () -> FocusRequester) {
    val pending = state.pendingFocus
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        val target = when (pending) {
            is PendingFocus.Card -> state.requesterFor(pending.key)
            PendingFocus.Away -> away()
        }
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            if (target.requestFocus()) {
                state.onPendingFocusHandled()
                return@LaunchedEffect
            }
        }
        state.onPendingFocusMissed(pending)
    }
}
