package app.cue.launcher.tv.home

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.TvTokens

// The row filter's panel (01-UX-CHOVANI.md §5.3, design/TVFiltr.dc.html): glass from the left, with
// no scrim, since the row it filters stays in view beside it. ↑↓ change the filter at once, → and OK
// go back to the row, Back is the screen's (it undoes the change). Like the options panel it holds
// focus itself and only draws the selection, which the screen's state decides.
@Composable
internal fun FilterPanel(
    content: FilterPanelContent?,
    onStep: (Int) -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SidePanelLayer(content, modifier, side = PanelSide.Start, scrim = false) { shown, active ->
        FilterPanelBody(shown, active, onStep, onConfirm)
    }
}

@Composable
private fun FilterPanelBody(
    content: FilterPanelContent,
    active: Boolean,
    onStep: (Int) -> Unit,
    onConfirm: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val confirm = remember(content.key) { ConfirmKey() }
    val list = rememberLazyListState()
    LaunchedEffect(content.key, active) {
        if (!active) return@LaunchedEffect
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            if (focus.requestFocus()) return@LaunchedEffect
        }
    }
    val rows = remember(content.lines) { listRowsOf(content.lines) }
    val clear = with(LocalDensity.current) { (TvTokens.Panel.listFade - TvTokens.Panel.listRoom).roundToPx() }
    LaunchedEffect(content.selected, rows) { list.reveal(rows, content.selected, clear) }
    Column(
        modifier = Modifier
            .sidePanelBounds(PanelSide.Start)
            .onPreviewKeyEvent { event -> active && onKey(event, confirm, onStep, onConfirm) }
            .focusRequester(focus)
            .focusable()
            .sidePanelSurface(),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
    ) {
        PanelHeader(content.kicker, content.title)
        LazyColumn(
            state = list,
            modifier = Modifier.panelListRoom(list),
            contentPadding = panelListPadding,
            verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
        ) {
            rows.forEach { row ->
                when (row) {
                    is ListRow.Group -> item(key = "group:${row.line}") { GroupLabel(row.label) }
                    is ListRow.Line -> item(key = row.line) {
                        FilterLineItem(content.lines[row.line], selected = row.line == content.selected)
                    }
                }
            }
        }
    }
}

private fun onKey(event: KeyEvent, confirm: ConfirmKey, onStep: (Int) -> Unit, onConfirm: () -> Unit): Boolean =
    when {
        event.key == Key.DirectionUp -> {
            if (event.isDown) onStep(-1)
            true
        }
        event.key == Key.DirectionDown -> {
            if (event.isDown) onStep(1)
            true
        }
        event.key == Key.DirectionRight -> {
            if (event.isDown) onConfirm()
            true
        }
        event.key == Key.DirectionLeft -> true
        event.isConfirm -> {
            if (confirm.completes(event)) onConfirm()
            true
        }
        else -> false
    }

private sealed interface ListRow {
    val line: Int

    data class Group(override val line: Int, val label: String) : ListRow

    data class Line(override val line: Int) : ListRow
}

private fun listRowsOf(lines: List<FilterLine>): List<ListRow> = lines.flatMapIndexed { index, line ->
    listOfNotNull(line.group?.let { ListRow.Group(index, it) }, ListRow.Line(index))
}

// Scrolls only as far as the selected line needs, its group's name with it when it opens one, and
// keeps it as far from either end as PanelList keeps the focused row, clear of the fade: clear is
// what that adds to the content padding.
private suspend fun LazyListState.reveal(rows: List<ListRow>, selected: Int, clear: Int) {
    val bottom = rows.indexOfFirst { it is ListRow.Line && it.line == selected }
    if (bottom < 0) return
    val top = rows.indexOfFirst { it.line == selected }
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull { it.index == top }
    val last = info.visibleItemsInfo.firstOrNull { it.index == bottom }
    val end = info.viewportEndOffset - info.afterContentPadding - clear
    when {
        first == null || last == null -> animateScrollToItem(top)
        first.offset < clear -> animateScrollBy((first.offset - clear).toFloat())
        last.offset + last.size > end -> animateScrollBy((last.offset + last.size - end).toFloat())
    }
}

@Composable
private fun GroupLabel(label: String) {
    val eyebrow = TvTokens.Type.eyebrow
    val locale = LocalConfiguration.current.locales[0]
    Text(
        text = if (eyebrow.uppercase) label.uppercase(locale) else label,
        modifier = Modifier.padding(
            start = TvTokens.Panel.itemPaddingH,
            end = TvTokens.Panel.itemPaddingH,
            top = TvTokens.FilterPanel.groupPaddingTop,
            bottom = TvTokens.FilterPanel.groupPaddingBottom,
        ),
        style = eyebrow.spec.toTextStyle(LocalAccentRoles.current.eyebrow),
        maxLines = 1,
    )
}

@Composable
private fun FilterLineItem(line: FilterLine, selected: Boolean) {
    val secondary = if (selected) TvTokens.FilterPanel.countOnFill else TvTokens.Colors.textTertiary
    PanelItemFrame(selected) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                line.glyph?.let { glyph ->
                    GlyphIcon(
                        name = glyph,
                        modifier = Modifier.padding(end = TvTokens.FilterPanel.glyphGap),
                        size = TvTokens.FilterPanel.glyph,
                        tint = if (selected) TvTokens.Focus.Control.content else TvTokens.Colors.textSecondary,
                    )
                }
                PanelItemLabel(line.label, selected, Modifier.weight(1f, fill = false))
                line.mark?.let { mark ->
                    Text(
                        text = mark,
                        modifier = Modifier.padding(start = TvTokens.FilterPanel.markGap),
                        style = TvTokens.Type.label.spec.toTextStyle(secondary),
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = line.count.toString(),
                modifier = Modifier.padding(start = TvTokens.FilterPanel.markGap),
                style = TvTokens.Type.label.spec.toTextStyle(secondary),
                maxLines = 1,
            )
        }
    }
}
