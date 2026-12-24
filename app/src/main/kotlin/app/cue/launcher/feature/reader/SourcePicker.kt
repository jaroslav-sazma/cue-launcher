package app.cue.launcher.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.cue.launcher.R
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.ModalSheet
import app.cue.launcher.designsystem.SheetHeader
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberExpandedSheetState
import app.cue.launcher.designsystem.rememberSheetExit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourcePickerSheet(
    sources: List<SourceItem>,
    selected: Long?,
    counts: UnreadCounts?,
    onPick: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberExpandedSheetState()
    val exit = rememberSheetExit(sheet, onDismiss)
    ModalSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        SourcePickerContent(
            sources = sources,
            selected = selected,
            counts = counts,
            onPick = { id -> exit { onPick(id) } },
            onClose = { exit {} },
        )
    }
}

// Lazy, so only the rows on screen ask for their source's icon.
@Composable
internal fun SourcePickerContent(
    sources: List<SourceItem>,
    selected: Long?,
    counts: UnreadCounts?,
    onPick: (Long?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = sources.size + 1
    val list = rememberLazyListState(initialFirstVisibleItemIndex = sources.indexOfFirst { it.feedId == selected } + 1)
    Column(modifier = modifier) {
        SheetHeader(title = stringResource(R.string.reader_choose_source), onClose = onClose)
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(horizontal = Tokens.Reader.listPadding, vertical = Tokens.Reader.sheetGap),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item(key = ALL_KEY) {
                PickerRow(
                    index = 0,
                    count = rows,
                    selected = selected == null,
                    name = stringResource(R.string.reader_all_sources),
                    unread = counts?.all,
                    onClick = { onPick(null) },
                ) {
                    GlyphIcon(name = GLYPH_ALL_SOURCES, size = Tokens.Reader.glyph, tint = LocalContentColor.current)
                }
            }
            itemsIndexed(sources, key = { _, source -> source.feedId }) { index, source ->
                PickerRow(
                    index = index + 1,
                    count = rows,
                    selected = selected == source.feedId,
                    name = source.label.name,
                    unread = counts?.of(source.feedId),
                    onClick = { onPick(source.feedId) },
                ) {
                    SiteIcon(feedId = source.feedId, monogram = source.label.monogram, size = Tokens.Reader.sourceIcon)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PickerRow(
    index: Int,
    count: Int,
    selected: Boolean,
    name: String,
    unread: Int?,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        leadingContent = leading,
        trailingContent = countText(unread)?.let { shown ->
            {
                // A bare number would be read out without saying what it counts.
                val spoken = pluralStringResource(R.plurals.reader_unread_count, unread ?: 0, unread ?: 0)
                Text(text = shown, modifier = Modifier.semantics { contentDescription = spoken }, maxLines = 1)
            }
        },
    ) {
        Text(text = name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private const val ALL_KEY = "all"
