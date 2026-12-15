package app.cue.launcher.watch.stack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.glyph.GlyphVectors
import app.cue.launcher.wearcontract.WatchLayout

// A card's inside in its tile's fixed template: the two templates with icons are as tall as their
// cells whatever they say, and only text_only follows its texts.
@Composable
internal fun CardContent(card: StackCard, onTap: (StackCard, StackButton) -> Unit) {
    when (card.layout) {
        WatchLayout.TEXT_TWO_ICONS -> Column(verticalArrangement = Arrangement.spacedBy(Tokens.Watch.gap)) {
            TemplateTexts(card)
            CellRow(card, card.iconButtons, onTap)
        }
        WatchLayout.FOUR_ICONS -> Column(verticalArrangement = Arrangement.spacedBy(Tokens.Watch.gap)) {
            card.iconButtons.chunked(CELLS_PER_ROW).forEach { row -> CellRow(card, row, onTap) }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(Tokens.Watch.rowGap)) {
            card.text?.let { TitleText(it, card.livePending) }
            card.text2?.let { SecondText(it, card.livePending) }
            card.bodyButton?.let { body -> ItemState(card, body) }
        }
    }
}

// The card's top half, as tall as the row of cells under it: what does not fit ends in an ellipsis.
// Trap: at a large font size the lines can still overflow it; centred, the clip would cut the title,
// so the texts are centred only while they fit and otherwise start at the top.
@Composable
private fun TemplateTexts(card: StackCard) {
    Layout(
        content = {
            Column {
                card.text?.let {
                    TitleText(it, card.livePending, maxLines = if (card.text2 == null) TEXT_ALONE_LINES else TEXT_LINES)
                }
                card.text2?.let {
                    SecondText(it, card.livePending, maxLines = if (card.text == null) TEXT_ALONE_LINES else TEXT_LINES)
                }
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Watch.cellHeight)
            .clipToBounds(),
    ) { measurables, constraints ->
        val texts = measurables.single().measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        layout(constraints.maxWidth, constraints.maxHeight) {
            texts.place(0, ((constraints.maxHeight - texts.height) / 2).coerceAtLeast(0))
        }
    }
}

// Until the phone's first answer, a text with a live state's dash is a placeholder of its own size.
@Composable
private fun TitleText(text: String, livePending: Boolean, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text = text,
        modifier = if (livePending && text.holdsLiveState()) Modifier.loading() else Modifier,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SecondText(text: String, livePending: Boolean, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text = text,
        modifier = if (livePending && text.holdsLiveState()) Modifier.loading() else Modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CellRow(card: StackCard, buttons: List<StackButton>, onTap: (StackCard, StackButton) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Watch.gap)) {
        buttons.forEach { button -> Cell(card, button, onTap, Modifier.weight(1f)) }
        repeat(CELLS_PER_ROW - buttons.size) { Spacer(Modifier.weight(1f)) }
    }
}

// As on the phone's tile: the glyph over a line of label, so a label keeps the cell's whole width,
// and under it a line of Home Assistant state, all centred in a cell of fixed height.
@Composable
private fun Cell(card: StackCard, button: StackButton, onTap: (StackCard, StackButton) -> Unit, modifier: Modifier) {
    val size = cellGlyphSize(button)
    val glyph by rememberGlyph(button.glyphs, size)
    // A step above the card it sits on, as the lone button stands a step above the screen. Rounded
    // less than a lone button: its label and state run nearly to its sides, where a stadium's ends
    // would cut into the last line.
    FilledTonalButton(
        onClick = { onTap(card, button) },
        modifier = modifier.height(Tokens.Watch.cellHeight),
        enabled = button.enabled,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        contentPadding = PaddingValues(horizontal = Tokens.Watch.cellPadding),
    ) {
        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val drawn = glyph
            val description = if (button.label == null) card.title else null
            when {
                drawn is GlyphVectors.Glyph.Pending || glyphPending(card, button) ->
                    GlyphPlaceholder(size, description)
                drawn is GlyphVectors.Glyph.Ready -> drawn.vector?.let {
                    Icon(
                        imageVector = it,
                        contentDescription = description,
                        tint = when {
                            !button.enabled -> LocalContentColor.current
                            button.unavailable -> unavailableGlyphTint()
                            else -> MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }
            button.label?.let {
                Text(
                    text = it,
                    modifier = Modifier.fillMaxWidth().then(
                        if (card.livePending && it.holdsLiveState()) Modifier.loading() else Modifier,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ItemState(card, button, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyExtraSmall)
        }
    }
}

private const val CELLS_PER_ROW = 2
private const val TEXT_LINES = 2
private const val TEXT_ALONE_LINES = 3
