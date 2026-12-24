package app.cue.launcher.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.cue.launcher.R
import app.cue.launcher.designsystem.FlashHost
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.designsystem.GLYPH_BACK
import app.cue.launcher.designsystem.GLYPH_DELETE
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens

@Immutable
data class SourceRowUi(val feedId: Long, val label: SourceLabel, val url: String, val status: SourceStatus)

@Immutable
internal class SourcesActions(
    val onBack: () -> Unit,
    val onAdd: () -> Unit,
    val onImport: () -> Unit,
    val onExport: () -> Unit,
    val onRename: (SourceRowUi) -> Unit,
    val onRemove: (SourceRowUi) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SourcesScreen(
    rows: List<SourceRowUi>?,
    actions: SourcesActions,
    flash: FlashState?,
    modifier: Modifier = Modifier,
    bar: TopAppBarState = rememberLargeBarState(),
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(bar)
    Scaffold(
        modifier = modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                LargeFlexibleTopAppBar(
                    title = { EmphasizedTitle(stringResource(R.string.reader_sources)) },
                    subtitle = {
                        Text(
                            text = rows
                                ?.let { pluralStringResource(R.plurals.reader_source_count, it.size, it.size) }
                                .orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = actions.onBack, shapes = IconButtonDefaults.shapes()) {
                            GlyphIcon(
                                name = GLYPH_BACK,
                                size = Tokens.Reader.glyph,
                                tint = LocalContentColor.current,
                                contentDescription = stringResource(R.string.reader_back),
                            )
                        }
                    },
                    actions = { SourcesMenuButton(actions) },
                    modifier = Modifier.padding(horizontal = sidePadding(maxWidth) - Tokens.Reader.listPadding),
                    expandedHeight = largeBarExpandedHeight(),
                    colors = headerColors(),
                    scrollBehavior = scroll,
                )
            }
        },
        containerColor = readerScreen,
        floatingActionButton = {
            val addLabel = stringResource(R.string.reader_add_source)
            // Trap: the button's label is missing from the accessibility tree (seen in uiautomator dumps),
            // so a screen reader would announce an unlabelled button.
            SmallExtendedFloatingActionButton(
                onClick = actions.onAdd,
                modifier = Modifier.semantics { contentDescription = addLabel },
                icon = { GlyphIcon(name = GLYPH_ADD, size = Tokens.Reader.glyph, tint = LocalContentColor.current) },
                text = { Text(addLabel) },
            )
        },
        snackbarHost = { flash?.let { FlashHost(it) } },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when {
                rows == null -> Unit
                rows.isEmpty() -> NoSources()
                else -> SourceList(rows, actions)
            }
        }
    }
}

@Composable
private fun NoSources() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        EmptyState(
            glyph = GLYPH_ALL_SOURCES,
            title = stringResource(R.string.reader_no_sources_title),
            body = stringResource(R.string.reader_sources_empty_body),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .fillMaxWidth()
                .heightIn(min = maxHeight)
                .padding(bottom = Tokens.Reader.fabReserve),
            hero = true,
        )
    }
}

@Composable
private fun SourceList(rows: List<SourceRowUi>, actions: SourcesActions) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val side = sidePadding(maxWidth)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = side,
                end = side,
                top = Tokens.Reader.listTop,
                bottom = Tokens.Reader.fabReserve,
            ),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(rows, key = { _, row -> row.feedId }) { index, row ->
                SourceRow(row = row, index = index, count = rows.size, actions = actions)
            }
        }
    }
}

// The whole row opens its menu; the dots only show that it has one, so a screen reader meets one target.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SourceRow(row: SourceRowUi, index: Int, count: Int, actions: SourcesActions) {
    var menu by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val menuLabel = stringResource(R.string.reader_card_menu)
    Box {
        SegmentedListItem(
            onClick = { menu = true },
            shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
            modifier = Modifier.semantics {
                onClick(label = menuLabel) {
                    menu = true
                    true
                }
            },
            verticalAlignment = Alignment.CenterVertically,
            colors = ListItemDefaults.segmentedColors(containerColor = readerCard),
            leadingContent = { SiteIcon(row.feedId, row.label.monogram, Tokens.Reader.sourceIcon) },
            trailingContent = {
                GlyphIcon(
                    name = GLYPH_MORE,
                    size = Tokens.Reader.glyph,
                    tint = LocalContentColor.current,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Reader.cardTextGap)) {
                    Text(text = SourceAddress.shown(row.url), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = sourceStatusText(row.status),
                        color = if (row.status.isError) scheme.error else scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        ) {
            Text(text = row.label.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.align(Alignment.TopEnd)) {
            DropdownMenuPopup(expanded = menu, onDismissRequest = { menu = false }) {
                ReaderMenuGroup(
                    index = 0,
                    count = 1,
                    entries = listOf(
                        MenuEntry(stringResource(R.string.reader_rename), GLYPH_RENAME) { actions.onRename(row) },
                        MenuEntry(stringResource(R.string.reader_remove), GLYPH_DELETE) { actions.onRemove(row) },
                    ),
                    onDismiss = { menu = false },
                    label = row.label.name,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SourcesMenuButton(actions: SourcesActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, shapes = IconButtonDefaults.shapes()) {
            GlyphIcon(
                name = GLYPH_MORE,
                size = Tokens.Reader.glyph,
                tint = LocalContentColor.current,
                contentDescription = stringResource(R.string.reader_more),
            )
        }
        DropdownMenuPopup(expanded = open, onDismissRequest = { open = false }) {
            ReaderMenuGroup(
                index = 0,
                count = 1,
                entries = listOf(
                    MenuEntry(stringResource(R.string.reader_import_opml), GLYPH_IMPORT, actions.onImport),
                    MenuEntry(stringResource(R.string.reader_export_opml), GLYPH_EXPORT, actions.onExport),
                ),
                onDismiss = { open = false },
            )
        }
    }
}

internal const val GLYPH_ADD = "plus"

private const val GLYPH_RENAME = "pencil-outline"

private const val GLYPH_IMPORT = "tray-arrow-down"

private const val GLYPH_EXPORT = "tray-arrow-up"
