package app.cue.launcher.watch.stack

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LocalContentColor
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

// The stack in queue order, the widget's card at the top, where every opening starts. Without the
// phone (onRetry) it holds only the remembered places that open here, says the phone is not
// connected under them, and keeps the search for the phone a button away.
@Composable
fun StackScreen(
    cards: List<StackCard>,
    request: StackRequest,
    onTap: (StackCard, StackButton) -> Unit,
    onRetry: (() -> Unit)? = null,
) {
    val columnState = rememberTransformingLazyColumnState()
    LaunchedEffect(request) { columnState.scrollToItem(0) }
    if (onRetry == null) {
        ScreenScaffold(scrollState = columnState) { contentPadding ->
            StackColumn(columnState, contentPadding, cards, onTap, offline = false)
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
    ) { contentPadding -> StackColumn(columnState, contentPadding, cards, onTap, offline = true) }
}

@Composable
private fun StackColumn(
    columnState: TransformingLazyColumnState,
    contentPadding: PaddingValues,
    cards: List<StackCard>,
    onTap: (StackCard, StackButton) -> Unit,
    offline: Boolean,
) {
    val transformationSpec = rememberTransformationSpec()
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
        if (cards.isEmpty()) {
            item { EmptyStack(Modifier.transformedHeight(this, transformationSpec)) }
        }
        items(cards, key = { it.scenarioId }) { card ->
            val padding = if (card.loneButton != null) {
                ButtonDefaults.minimumVerticalListContentPadding
            } else {
                CardDefaults.minimumVerticalListContentPadding
            }
            StackCardItem(
                card = card,
                onTap = onTap,
                modifier = Modifier
                    .fillMaxWidth()
                    .transformedHeight(this, transformationSpec)
                    .minimumVerticalContentPadding(padding),
                transformation = SurfaceTransformation(transformationSpec),
            )
        }
        if (offline) {
            item {
                Text(
                    text = stringResource(R.string.phone_not_connected_title),
                    modifier = Modifier
                        .fillMaxWidth()
                        .transformedHeight(this, transformationSpec),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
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

@Composable
private fun CardContent(card: StackCard, onTap: (StackCard, StackButton) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Watch.rowGap)) {
        card.text?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        card.text2?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        card.bodyButton?.let { body -> body.state?.let { StateText(it, body.active) } }
        card.iconButtons.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Watch.gap)) {
                row.forEach { button -> Cell(card, button, onTap, Modifier.weight(1f)) }
            }
        }
    }
}

// As on the phone's tile: the glyph over its label, so a label keeps the cell's whole width.
@Composable
private fun Cell(card: StackCard, button: StackButton, onTap: (StackCard, StackButton) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val size = if (button.label == null) Tokens.Watch.glyph else Tokens.Watch.glyphSmall
    val glyph = remember(button.glyphs, size) { GlyphVectors.firstOf(context, button.glyphs, size) }
    // A step above the card it sits on, as the lone button stands a step above the screen.
    FilledTonalButton(
        onClick = { onTap(card, button) },
        modifier = modifier.heightIn(min = Tokens.Watch.cellHeight),
        enabled = button.enabled,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        contentPadding = PaddingValues(horizontal = Tokens.Watch.cellPadding),
    ) {
        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            glyph?.let {
                Icon(
                    imageVector = it,
                    contentDescription = if (button.label == null) card.title else null,
                    tint = if (button.enabled) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
            button.label?.let {
                Text(
                    text = it,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            button.state?.let { StateText(it, button.active, Modifier.fillMaxWidth()) }
        }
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
    val context = LocalContext.current
    val glyph = remember(button.glyphs) { GlyphVectors.firstOf(context, button.glyphs) }
    val description = if (button.label == null) card.title else null
    FilledTonalButton(
        onClick = { onTap(card, button) },
        modifier = modifier,
        enabled = button.enabled,
        transformation = transformation,
        secondaryLabel = button.state?.let { state -> { StateText(state, button.active) } },
        icon = { glyph?.let { Icon(imageVector = it, contentDescription = description) } },
    ) {
        button.label?.let { Text(text = it, maxLines = 3, overflow = TextOverflow.Ellipsis) }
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
