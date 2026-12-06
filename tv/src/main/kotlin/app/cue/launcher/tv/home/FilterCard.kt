package app.cue.launcher.tv.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.spec

// What a Home row's filter card shows and where its keys lead (01-UX-CHOVANI.md §5.3): ← nowhere,
// → to the first card, ↑↓ to the rows around. OK opens the panel; holding OK only says so. It shows
// no text, only the glyph and, while a non-default filter is active, the count under it; the hero
// names the choice. Data classes, so the row that gets an equal card again skips. A card not shown
// (see TvHomeState.filterCardShown) takes no focus, and the row's cards close up over its place
// (PinnedRow).
@Immutable
internal data class RowFilterCard(
    val count: Int?,
    val description: String,
    val tinted: Boolean,
    val shown: Boolean,
    val edges: FilterCardEdges,
    val actions: FilterCardActions,
)

// The card shows only while focus is in its row, its panel or a panel one of its cards opened. Focus
// leaving the card for the header takes the anchor to the first card (KeyedRowState.leaveFilterCard),
// so the anchor never stands on a hidden card, which takes no focus.
internal fun TvHomeState.filterCardShown(target: FilterRow): Boolean {
    if (filters.panel?.row == target) return true
    val area = if (target == FilterRow.Continue) HomeArea.Continue else HomeArea.News
    return page == TvPage.Home && homeArea == area && !inHeader
}

@Immutable
internal data class FilterCardEdges(val up: () -> FocusRequester, val down: () -> FocusRequester)

@Immutable
internal data class FilterCardActions(val onOpen: () -> Unit, val onHold: () -> Unit)

// The card as the row's first item, so it leaves with the row when it scrolls and comes back at its
// start; it never becomes the row's memory. The item itself is empty and the card hangs left of it,
// so the gap after it is the card's own and the row's start padding alone moves the cards aside
// (PinnedRow). reveal is the shift's progress, which fades the card in as it slides in.
internal fun LazyListScope.filterCardItem(
    card: RowFilterCard,
    state: KeyedRowState,
    height: Dp,
    shape: Shape,
    reveal: () -> Float,
) {
    item(key = FILTER_KEY, contentType = FILTER_KEY) {
        FilterCard(
            card = card,
            shape = shape,
            reveal = reveal,
            modifier = Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(
                        Constraints.fixed(TvTokens.Size.FilterCard.w.roundToPx(), height.roundToPx()),
                    )
                    layout(0, placeable.height) { placeable.place(-placeable.width, 0) }
                }
                .focusRequester(state.filterRequester)
                .onFocusChanged { if (it.isFocused) state.onFilterFocused() }
                .focusProperties {
                    left = FocusRequester.Cancel
                    right = state.cardKeys.firstOrNull()?.let(state::requesterFor) ?: FocusRequester.Cancel
                    up = card.edges.up()
                    down = card.edges.down()
                },
        )
    }
}

@Composable
private fun FilterCard(card: RowFilterCard, shape: Shape, reveal: () -> Float, modifier: Modifier = Modifier) {
    val accent = LocalAccentRoles.current
    FocusTile(
        onClick = card.actions.onOpen,
        onLongClick = card.actions.onHold,
        shape = shape,
        fill = if (card.tinted) accent.container else TvTokens.FilterCard.tone,
        edge = if (card.tinted) accent.containerOutline else TvTokens.FilterCard.edge,
        edgeWidth = TvTokens.ContinueCard.edgeWidth,
        focusable = card.shown,
        modifier = modifier
            .graphicsLayer {
                alpha = reveal().coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .then(
                if (card.shown) {
                    Modifier.semantics { contentDescription = card.description }
                } else {
                    Modifier.clearAndSetSemantics {}
                },
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = TvTokens.FilterCard.paddingV),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(TvTokens.FilterCard.gap, Alignment.CenterVertically),
        ) {
            GlyphIcon(name = GLYPH_FILTER, size = TvTokens.FilterCard.glyph, tint = accent.eyebrow)
            card.count?.let { count ->
                Text(
                    text = count.toString(),
                    style = TvTokens.Type.label.spec.toTextStyle(accent.onContainer),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private const val GLYPH_FILTER = "filter-variant"
