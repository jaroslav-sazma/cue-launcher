package app.cue.launcher.feature.reader

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import app.cue.launcher.R
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens

// Counts are null in Read today, which shows none. Sources are null until both they and the counts are
// known: the row then keeps its height with an invisible All, so the header does not jump.
@Composable
internal fun SourceChipRow(
    sources: List<SourceItem>?,
    selected: Long?,
    counts: UnreadCounts?,
    state: SourceChipsState,
    onSelect: (Long?) -> Unit,
    sidePadding: Dp,
    modifier: Modifier = Modifier,
) {
    if (sources == null) {
        Box(modifier.padding(horizontal = sidePadding).alpha(0f).clearAndSetSemantics {}) {
            AllChip(selected = false, count = null, margin = sidePadding, onSelect = {})
        }
        return
    }
    val ids = remember(sources) { sources.map { it.feedId } }
    val byId = remember(sources) { sources.associateBy { it.feedId } }
    val row = remember(ids, selected, state.pinned) { SourceChipRules.row(ids, selected, state.pinned) }
    Row(
        modifier = modifier
            .horizontalScroll(state.scroll)
            .padding(horizontal = sidePadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.cardGap),
    ) {
        Row(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.cardGap),
        ) {
            AllChip(selected = selected == null, count = counts?.all, margin = sidePadding, onSelect = onSelect)
            row.feedIds.forEach { id ->
                val item = byId[id] ?: return@forEach
                key(id) {
                    SourceChip(
                        item = item,
                        selected = selected == id,
                        count = counts?.of(id),
                        margin = sidePadding,
                        follow = state.leading != id,
                        onSelect = onSelect,
                    )
                }
            }
        }
        if (row.more) MoreChip(onClick = { state.picking = true })
    }
}

@Composable
internal fun SourcePickerHost(
    sources: List<SourceItem>?,
    selected: Long?,
    counts: UnreadCounts?,
    state: SourceChipsState,
    onSelect: (Long?) -> Unit,
) {
    // Outlives the sheet: the row's scroll to its start goes on after the pick closes it.
    val scope = rememberCoroutineScope()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    if (!state.picking || sources == null) return
    SourcePickerSheet(
        sources = sources,
        selected = selected,
        counts = counts,
        onPick = { id ->
            if (id != null) state.pin(sources.map { it.feedId }, id, scope, spatial)
            onSelect(id)
        },
        onDismiss = { state.picking = false },
    )
}

@Composable
private fun AllChip(selected: Boolean, count: Int?, margin: Dp, onSelect: (Long?) -> Unit) {
    val name = stringResource(R.string.reader_all_sources)
    ChipFrame(selected, spokenCount(name, count), margin, follow = true, onSelect = { onSelect(null) }) {
        Text(stringResource(R.string.reader_all_sources_short), maxLines = 1)
        ChipCount(count)
    }
}

@Composable
private fun SourceChip(
    item: SourceItem,
    selected: Boolean,
    count: Int?,
    margin: Dp,
    follow: Boolean,
    onSelect: (Long?) -> Unit,
) {
    val name = item.label.name
    ChipFrame(selected, spokenCount(name, count), margin, follow, onSelect = { onSelect(item.feedId) }) {
        SiteIcon(feedId = item.feedId, monogram = item.label.monogram, size = ToggleButtonDefaults.IconSize)
        ExpandingName(visible = selected, text = name, gap = ToggleButtonDefaults.IconSpacing)
        ChipCount(count)
    }
}

@Composable
private fun ChipCount(count: Int?) {
    countText(count)?.let {
        Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
        Text(it, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun countText(count: Int?): String? = SourceChipRules.shownCount(count)?.let {
    if (it.capped) stringResource(R.string.reader_count_capped, it.value) else it.value.toString()
}

@Composable
private fun spokenCount(name: String, count: Int?): String =
    if (count == null || count <= 0) {
        name
    } else {
        stringResource(
            R.string.reader_source_with_count,
            name,
            pluralStringResource(R.plurals.reader_unread_count, count, count),
        )
    }

// The toggle button's look with a radio button's semantics, as one choice of many: a toggle is
// announced as a checkbox, which a screen reader offers to untick. A tap on the selected chip does
// nothing; All leads back. The resting chip takes the card's colour: the button's own is the light
// screen's, where it would vanish.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChipFrame(
    selected: Boolean,
    description: String,
    margin: Dp,
    follow: Boolean,
    onSelect: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val view = rememberIntoView(selected && follow, margin)
    ToggleButton(
        checked = selected,
        onCheckedChange = { if (it) onSelect() },
        modifier = view.modifier.clearAndSetSemantics {
            role = Role.RadioButton
            this.selected = selected
            contentDescription = description
            onClick {
                if (!selected) onSelect()
                true
            }
        },
        buttonSize = ToggleButtonSize.Small,
        colors = ToggleButtonDefaults.colors(containerColor = readerCard),
        contentPadding = ToggleButtonDefaults.contentPaddingFor(ToggleButtonSize.Small, hasStartIcon = true),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MoreChip(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(
            containerColor = readerCard,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text(stringResource(R.string.reader_more_sources), maxLines = 1)
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        GlyphIcon(name = GLYPH_CHEVRON_DOWN, size = ButtonDefaults.IconSize, tint = LocalContentColor.current)
    }
}

private const val GLYPH_CHEVRON_DOWN = "chevron-down"
