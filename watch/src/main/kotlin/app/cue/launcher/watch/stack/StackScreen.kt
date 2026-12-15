package app.cue.launcher.watch.stack

import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.R
import app.cue.launcher.watch.glyph.GlyphVectors
import app.cue.launcher.wearcontract.WatchLayout
import kotlinx.coroutines.flow.distinctUntilChanged

// The stack in queue order, the widget's card at the top, where every opening starts. Before its
// cards are known (null) it is the skeleton of the stored stack's templates, in the same column, so
// the cards replace it in place. lastKnown marks a stack the phone has not confirmed since the
// start, and onRetry keeps the search for the phone a button away. Without the phone (offline) it
// holds only the remembered places that open here, and says the phone is not connected under them.
// onVisible hears which cards are on screen, by scenario, as the list scrolls.
@Suppress("LongParameterList")
@Composable
fun StackScreen(
    cards: List<StackCard>?,
    request: StackRequest,
    onTap: (StackCard, StackButton) -> Unit,
    skeleton: List<WatchLayout> = emptyList(),
    lastKnown: Boolean = false,
    offline: Boolean = false,
    onRetry: (() -> Unit)? = null,
    onVisible: (Set<String>) -> Unit = {},
) {
    // Trap: the column keeps the item at its centre where it was, and the skeleton's go when the cards
    // come, so the cards would land scrolled to wherever that item stood; they start from the top.
    val columnState = key(cards == null) { rememberTransformingLazyColumnState() }
    LaunchedEffect(request, columnState) { columnState.scrollToItem(0) }
    val visible by rememberUpdatedState(onVisible)
    LaunchedEffect(columnState) {
        snapshotFlow { columnState.layoutInfo.visibleItems.mapNotNullTo(HashSet()) { it.key as? String } }
            .distinctUntilChanged()
            .collect { visible(it) }
    }
    val stack = StackItems(cards, skeleton, lastKnown, offline)
    if (onRetry == null) {
        ScreenScaffold(scrollState = columnState) { contentPadding ->
            StackColumn(columnState, contentPadding, stack, onTap)
        }
        return
    }
    ScreenScaffold(
        scrollState = columnState,
        edgeButton = {
            EdgeButton(
                onClick = onRetry,
                modifier = Modifier.scrollable(
                    columnState,
                    orientation = Orientation.Vertical,
                    reverseDirection = true,
                    overscrollEffect = rememberOverscrollEffect(),
                ),
            ) {
                Text(text = stringResource(R.string.action_retry))
            }
        },
    ) { contentPadding -> StackColumn(columnState, contentPadding, stack, onTap) }
}

private class StackItems(
    val cards: List<StackCard>?,
    val skeleton: List<WatchLayout>,
    val lastKnown: Boolean,
    val offline: Boolean,
)

@Composable
private fun StackColumn(
    columnState: TransformingLazyColumnState,
    contentPadding: PaddingValues,
    stack: StackItems,
    onTap: (StackCard, StackButton) -> Unit,
) {
    val transformationSpec = rememberTransformationSpec()
    val loading = stringResource(R.string.stack_loading)
    TransformingLazyColumn(
        state = columnState,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(Tokens.Watch.stackCardGap),
    ) {
        item {
            ListHeader(
                modifier = Modifier
                    .fillMaxWidth()
                    .transformedHeight(this, transformationSpec)
                    .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                transformation = SurfaceTransformation(transformationSpec),
            ) {
                Text(text = stringResource(R.string.main_title))
            }
        }
        if (stack.lastKnown) {
            item { NoteText(R.string.stack_last_known, Modifier.transformedHeight(this, transformationSpec)) }
        }
        val cards = stack.cards
        if (cards == null) {
            // Trap: each card's transformation draws it through a layer of its own, which on the
            // first frame costs the RenderThread more than the whole skeleton, inside the launch
            // animation (measured on the emulator, see CONTRIBUTING.md); the skeleton takes it on
            // once the animation is over.
            itemsIndexed(stack.skeleton, key = { index, _ -> "skeleton $index" }) { index, layout ->
                val transformed = LocalShimmer.current
                SkeletonCard(
                    layout = layout,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (transformed) Modifier.transformedHeight(this, transformationSpec) else Modifier)
                        .minimumVerticalContentPadding(listPadding(layout == WatchLayout.ICON_TEXT))
                        .clearAndSetSemantics { if (index == 0) contentDescription = loading },
                    transformation = if (transformed) SurfaceTransformation(transformationSpec) else null,
                )
            }
        } else if (cards.isEmpty()) {
            item { EmptyStack(Modifier.transformedHeight(this, transformationSpec)) }
        }
        items(cards.orEmpty(), key = { it.scenarioId }) { card ->
            StackCardItem(
                card = card,
                onTap = onTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .transformedHeight(this, transformationSpec)
                    .minimumVerticalContentPadding(listPadding(card.loneButton != null)),
                transformation = SurfaceTransformation(transformationSpec),
            )
        }
        if (stack.offline) {
            item { NoteText(R.string.phone_not_connected_title, Modifier.transformedHeight(this, transformationSpec)) }
        }
    }
}

@Composable
private fun listPadding(button: Boolean) =
    if (button) ButtonDefaults.minimumVerticalListContentPadding else CardDefaults.minimumVerticalListContentPadding

@Composable
private fun NoteText(@StringRes text: Int, modifier: Modifier) {
    Text(
        text = stringResource(text),
        modifier = modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// The card shows what the phone's tile shows, so the scenario's name stays off it, and the 1×1
// template is its one button alone.
@Composable
private fun StackCardItem(
    card: StackCard,
    onTap: (StackCard, StackButton) -> Unit,
    modifier: Modifier,
    transformation: SurfaceTransformation,
) {
    card.loneButton?.let { button ->
        ItemButton(card, button, onTap, modifier, transformation)
        return
    }
    val body = card.bodyButton
    if (body == null) {
        Card(modifier = modifier, transformation = transformation) { CardContent(card, onTap) }
    } else {
        Card(
            onClick = { onTap(card, body) },
            modifier = modifier,
            enabled = body.enabled,
            transformation = transformation,
        ) { CardContent(card, onTap) }
    }
}

// Wear's own list button, tonal on the screen like the cards beside it, so an accented state reads in
// the primary colour as it does in a cell.
@Composable
private fun ItemButton(
    card: StackCard,
    button: StackButton,
    onTap: (StackCard, StackButton) -> Unit,
    modifier: Modifier,
    transformation: SurfaceTransformation,
) {
    val glyph by rememberGlyph(button.glyphs, Tokens.Watch.glyph)
    val description = if (button.label == null) card.title else null
    FilledTonalButton(
        onClick = { onTap(card, button) },
        modifier = modifier,
        enabled = button.enabled,
        transformation = transformation,
        secondaryLabel = if (button.state != null || statePending(card, button)) {
            { ItemState(card, button) }
        } else {
            null
        },
        icon = {
            val drawn = glyph
            val pending = drawn is GlyphVectors.Glyph.Pending || glyphPending(card, button)
            when {
                pending -> GlyphPlaceholder(Tokens.Watch.glyph, description)
                drawn is GlyphVectors.Glyph.Ready -> drawn.vector?.let {
                    if (button.unavailable && button.enabled) {
                        Icon(imageVector = it, contentDescription = description, tint = unavailableGlyphTint())
                    } else {
                        Icon(imageVector = it, contentDescription = description)
                    }
                }
            }
        },
    ) {
        button.label?.let { label ->
            Text(
                text = label,
                modifier = if (card.livePending && label.holdsLiveState()) Modifier.loading() else Modifier,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyStack(modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tokens.Watch.rowGap),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_cue_mark),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(Tokens.Watch.mark),
        )
        Text(
            text = stringResource(R.string.stack_empty),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
