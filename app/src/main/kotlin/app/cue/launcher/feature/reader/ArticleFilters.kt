package app.cue.launcher.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import app.cue.launcher.R
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.designsystem.GLYPH_BACK
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens

// The bar and the chips are one header on the screen's own colour, so the bar keeps it when the list
// scrolls under it rather than taking the scrolled tint the chips below it would not share.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArticlesHeader(
    prefs: PrefsEntity,
    sources: List<SourceItem>?,
    counts: UnreadCounts?,
    hasTabs: Boolean,
    scroll: TopAppBarScrollBehavior?,
    actions: FilterActions,
    modifier: Modifier = Modifier,
    chips: SourceChipsState = rememberSourceChipsState(),
) {
    val view = ArticlesView.of(prefs)
    val subtitle = HeaderSubtitle.of(view, counts, prefs.sourceFeedId)
    val shownSources = sources?.takeIf { view.isArchive || counts != null }
    val shownCounts = counts.takeUnless { view.isArchive }
    val chipRow: @Composable (Modifier, Dp) -> Unit = { rowModifier, padding ->
        SourceChipRow(
            sources = shownSources,
            selected = prefs.sourceFeedId,
            counts = shownCounts,
            state = chips,
            onSelect = actions.onSource,
            sidePadding = padding,
            modifier = rowModifier,
        )
    }
    SourcePickerHost(shownSources, prefs.sourceFeedId, shownCounts, chips, actions.onSource)
    BoxWithConstraints(modifier = modifier.fillMaxWidth().background(readerScreen)) {
        val wide = sidePadding(maxWidth) - Tokens.Reader.listPadding
        if (isCompactHeight()) {
            ArticlesCompactBar(
                view = view,
                subtitle = subtitle,
                sort = prefs.sortOrder,
                hasTabs = hasTabs,
                actions = actions,
                modifier = Modifier.padding(horizontal = wide),
                chips = { chipRow(it, Tokens.Reader.listPadding) },
            )
            return@BoxWithConstraints
        }
        Column {
            ArticlesTopBar(
                view = view,
                subtitle = subtitle,
                sort = prefs.sortOrder,
                hasTabs = hasTabs,
                scroll = scroll,
                actions = actions,
                modifier = Modifier.padding(horizontal = wide),
            )
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                BoxWithConstraints { chipRow(Modifier, sidePadding(maxWidth)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArticlesTopBar(
    view: ArticlesView,
    subtitle: HeaderSubtitle,
    sort: SortOrder,
    hasTabs: Boolean,
    scroll: TopAppBarScrollBehavior?,
    actions: FilterActions,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(if (view.isArchive) R.string.reader_read_title else R.string.reader_tab_articles)
    LargeFlexibleTopAppBar(
        title = { EmphasizedTitle(title) },
        subtitle = { Text(text = subtitleText(subtitle), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { BackButton(view, actions) },
        actions = { BarActions(view, sort, hasTabs, actions) },
        modifier = modifier,
        expandedHeight = largeBarExpandedHeight(),
        colors = headerColors(),
        windowInsets = WindowInsets.safeDrawing.only(TOP_AND_SIDES),
        scrollBehavior = scroll,
    )
}

// A phone on its side keeps the list's height: the chips sit in the one row of a small bar, between the
// title and the actions, rather than in a row of their own under the bar.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArticlesCompactBar(
    view: ArticlesView,
    subtitle: HeaderSubtitle,
    sort: SortOrder,
    hasTabs: Boolean,
    actions: FilterActions,
    modifier: Modifier,
    chips: @Composable (Modifier) -> Unit,
) {
    val colors = headerColors()
    val title = stringResource(if (view.isArchive) R.string.reader_read_title else R.string.reader_tab_articles)
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    EmphasizedTitle(title)
                    Text(
                        text = subtitleText(subtitle),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtitleContentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                chips(Modifier.weight(1f))
            }
        },
        navigationIcon = { BackButton(view, actions) },
        actions = { BarActions(view, sort, hasTabs, actions) },
        modifier = modifier,
        colors = colors,
        windowInsets = WindowInsets.safeDrawing.only(TOP_AND_SIDES),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackButton(view: ArticlesView, actions: FilterActions) {
    val back = view.back ?: return
    IconButton(onClick = { actions.onView(back) }, shapes = IconButtonDefaults.shapes()) {
        GlyphIcon(
            name = GLYPH_BACK,
            size = Tokens.Reader.glyph,
            tint = LocalContentColor.current,
            contentDescription = stringResource(R.string.reader_back),
        )
    }
}

@Composable
private fun BarActions(view: ArticlesView, sort: SortOrder, hasTabs: Boolean, actions: FilterActions) {
    if (!view.isArchive) ReadTodayButton(onClick = { actions.onView(ArticlesView.READ_TODAY) })
    MoreButton(view = view, sort = sort, hasTabs = hasTabs, actions = actions)
}

@Composable
private fun subtitleText(subtitle: HeaderSubtitle): String = when (subtitle) {
    is HeaderSubtitle.Unread -> pluralStringResource(R.plurals.reader_unread_count, subtitle.count, subtitle.count)
    HeaderSubtitle.NothingUnread -> stringResource(R.string.reader_nothing_unread)
    HeaderSubtitle.GoneAtMidnight -> stringResource(R.string.reader_read_subtitle)
    HeaderSubtitle.Pending -> ""
}

// On the card's colour, like the chips: it opens a view of the list, as a chip does.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReadTodayButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors = IconButtonDefaults.iconButtonColors(containerColor = readerCard),
    ) {
        GlyphIcon(
            name = GLYPH_READ_LIST,
            size = Tokens.Reader.glyph,
            tint = LocalContentColor.current,
            contentDescription = stringResource(R.string.reader_read_today),
        )
    }
}

// Without sources there is nothing to filter, but the websites of the tabs may still hold data to
// clear, so the bar keeps only its menu.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArticlesBareBar(hasTabs: Boolean, actions: FilterActions, modifier: Modifier = Modifier) {
    if (!hasTabs) {
        Spacer(modifier.windowInsetsTopHeight(WindowInsets.safeDrawing))
        return
    }
    TopAppBar(
        title = {},
        actions = { MoreButton(view = null, sort = SortOrder.OLDEST_FIRST, hasTabs = true, actions = actions) },
        modifier = modifier,
        colors = headerColors(),
        windowInsets = WindowInsets.safeDrawing.only(TOP_AND_SIDES),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MoreButton(view: ArticlesView?, sort: SortOrder, hasTabs: Boolean, actions: FilterActions) {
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
            ArticlesMoreGroups(view, sort, hasTabs, actions, onDismiss = { open = false })
        }
    }
}

@Composable
internal fun ArticlesMoreGroups(
    view: ArticlesView?,
    sort: SortOrder,
    hasTabs: Boolean,
    actions: FilterActions,
    onDismiss: () -> Unit,
) {
    val oldest = sort == SortOrder.OLDEST_FIRST
    val sorting = listOfNotNull(
        MenuEntry(
            label = stringResource(if (oldest) R.string.reader_sort_show_newest else R.string.reader_sort_show_oldest),
            glyph = if (oldest) GLYPH_NEWEST_FIRST else GLYPH_OLDEST_FIRST,
            onClick = actions.onSort,
        ).takeIf { view == ArticlesView.UNREAD },
    )
    val list = listOfNotNull(
        MenuEntry(stringResource(R.string.reader_mark_all_read), GLYPH_MARK_ALL, actions.onMarkAll)
            .takeIf { view == ArticlesView.UNREAD },
        MenuEntry(stringResource(R.string.reader_sources), GLYPH_SOURCES, actions.onSources),
    )
    val sites = listOfNotNull(
        MenuEntry(stringResource(R.string.reader_clear_site_data), GLYPH_CLEAR_SITES, actions.onClearSiteData)
            .takeIf { hasTabs },
    )
    ReaderMenuGroups(listOf(sorting, list, sites), onDismiss)
}

internal val TOP_AND_SIDES = WindowInsetsSides.Top + WindowInsetsSides.Horizontal

internal const val GLYPH_MORE = "dots-vertical"

internal const val GLYPH_MARK_ALL = "check-all"

internal const val GLYPH_READ_LIST = "text-box-check-outline"

private const val GLYPH_OLDEST_FIRST = "sort-clock-ascending-outline"

private const val GLYPH_NEWEST_FIRST = "sort-clock-descending-outline"

private const val GLYPH_SOURCES = "rss-box"

private const val GLYPH_CLEAR_SITES = "cookie-remove-outline"
