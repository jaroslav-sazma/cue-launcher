package app.cue.launcher.watch.stack

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.wearcontract.WatchLayout

// A card of the stack before anything of it is known: its template's container, and placeholders
// where its texts, glyphs and cells will be. Nothing in it can be tapped.
@Composable
internal fun SkeletonCard(layout: WatchLayout, modifier: Modifier, transformation: SurfaceTransformation?) {
    when (layout) {
        WatchLayout.ICON_TEXT -> Card(
            modifier = modifier.height(ButtonDefaults.Height),
            shape = ButtonDefaults.shape,
            contentPadding = ButtonDefaults.ContentPadding,
            transformation = transformation,
        ) {
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Tokens.Watch.rowGap),
            ) {
                GlyphPlaceholder(Tokens.Watch.glyph)
                LinePlaceholder(MaterialTheme.typography.labelMedium, Modifier.weight(1f))
            }
        }
        WatchLayout.TEXT_ONLY -> Card(modifier = modifier, transformation = transformation) {
            Column(verticalArrangement = Arrangement.spacedBy(Tokens.Watch.rowGap)) { TextPlaceholders() }
        }
        WatchLayout.TEXT_TWO_ICONS -> Card(modifier = modifier, transformation = transformation) {
            Column(verticalArrangement = Arrangement.spacedBy(Tokens.Watch.gap)) {
                Column(
                    modifier = Modifier.fillMaxWidth().height(Tokens.Watch.cellHeight),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Watch.gap, Alignment.CenterVertically),
                ) { TextPlaceholders() }
                CellsPlaceholder()
            }
        }
        WatchLayout.FOUR_ICONS -> Card(modifier = modifier, transformation = transformation) {
            Column(verticalArrangement = Arrangement.spacedBy(Tokens.Watch.gap)) {
                CellsPlaceholder()
                CellsPlaceholder()
            }
        }
    }
}

@Composable
private fun TextPlaceholders() {
    LinePlaceholder(MaterialTheme.typography.titleSmall, Modifier.fillMaxWidth())
    LinePlaceholder(MaterialTheme.typography.bodySmall, Modifier.fillMaxWidth())
}

// An empty text is one line of its style tall.
@Composable
private fun LinePlaceholder(style: TextStyle, modifier: Modifier) {
    Text(text = "", modifier = modifier.loading(), style = style, maxLines = 1)
}

@Composable
private fun CellsPlaceholder() {
    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Watch.gap)) {
        repeat(CELLS_IN_ROW) {
            Box(Modifier.weight(1f).height(Tokens.Watch.cellHeight).loading(MaterialTheme.shapes.medium))
        }
    }
}

private const val CELLS_IN_ROW = 2
