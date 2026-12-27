package app.cue.launcher.feature.reader

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import app.cue.launcher.R
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.MediumFilledButton
import app.cue.launcher.designsystem.MediumOutlinedButton
import app.cue.launcher.designsystem.Tokens

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ArticleListPane(
    ui: ArticleListUi,
    listState: LazyListState,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    actions: ArticleActions,
    held: HeldCards,
    onMarkAll: () -> Unit,
    onMarkDay: (DayHeader) -> Unit,
    empty: EmptyActions,
    modifier: Modifier = Modifier,
    barScroll: NestedScrollConnection? = null,
    expecting: Boolean = false,
) {
    val pull = rememberPullToRefreshState()
    val refreshLabel = stringResource(R.string.reader_refresh)
    val greyRead = ui.prefs.statusFilter == StatusFilter.UNREAD
    // Read with every redraw of the list, so a changed setting shows by the next one.
    val use24Hour = DateFormat.is24HourFormat(LocalContext.current)
    // A phone on its side has less height for the whole list than the big card's picture takes.
    val bigCards = !isCompactHeight()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        state = pull,
        modifier = modifier.semantics {
            customActions = listOf(
                CustomAccessibilityAction(refreshLabel) {
                    onRefresh()
                    true
                },
            )
        },
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = pull,
                isRefreshing = refreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val side = sidePadding(maxWidth)
            // The bar's connection sits inside the pull's, on the list itself: what a drag leaves over at
            // the list's top reaches the inner one first, so a collapsed bar expands before the list pulls.
            // No top padding: a day's header sticks to the list's very top, which the anchor counts from.
            WithSegmentShapes { segments ->
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(barScroll?.let { Modifier.nestedScroll(it) } ?: Modifier),
                    contentPadding = PaddingValues(start = side, end = side, bottom = Tokens.Reader.listBottom),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    dayItems(ui, DayRow(greyRead, use24Hour, bigCards, segments, actions, held, onMarkDay))
                    when {
                        !ui.loaded -> Unit
                        ui.ids.isEmpty() -> item(key = EMPTY_KEY, contentType = EMPTY_KEY) {
                            val fills = Modifier
                                .fillParentMaxWidth()
                                .heightIn(min = maxHeight - Tokens.Reader.listBottom)
                            if (expecting && ui.hasSources && greyRead) {
                                Spacer(fills)
                            } else {
                                EmptyArticles(ui = ui, actions = empty, modifier = fills)
                            }
                        }
                        greyRead && ui.hasUnread -> item(key = MARK_ALL_KEY, contentType = MARK_ALL_KEY) {
                            MarkAllButton(onMarkAll)
                        }
                    }
                }
            }
        }
    }
}

// Padding rather than a narrower list, so a wide window scrolls the list from its empty sides too.
internal fun sidePadding(width: Dp): Dp =
    maxOf(Tokens.Reader.listPadding, (width - Tokens.Reader.contentMaxWidth) / 2)

@Suppress("LongParameterList")
private class DayRow(
    val greyRead: Boolean,
    val use24Hour: Boolean,
    val bigCards: Boolean,
    val segments: SegmentShapes,
    val actions: ArticleActions,
    val held: HeldCards,
    val onMarkDay: (DayHeader) -> Unit,
) {
    fun kindOf(layout: ArticleLayout, article: Int): CardKind =
        layout.kindOf(article).takeUnless { it == CardKind.BIG && !bigCards } ?: CardKind.IMAGE
}

private fun LazyListScope.dayItems(ui: ArticleListUi, row: DayRow) {
    val layout = ui.layout
    layout.days.forEachIndexed { day, header ->
        stickyHeader(key = header.key, contentType = DAY_HEADER) {
            val mark by rememberUpdatedState(row.onMarkDay)
            DayHeaderRow(header = header, onMark = remember(header) { { mark(header) } })
        }
        val start = layout.dayStart(day)
        val count = layout.dayEnd(day) - start
        items(
            count = count,
            key = { layout.ids[start + it] },
            contentType = { contentTypeOf(ui.cards[layout.ids[start + it]], row.kindOf(layout, start + it)) },
        ) { index ->
            val article = start + index
            val card = ui.cards[layout.ids[article]]
            val segment = layout.segmentOf(article)
            val kind = row.kindOf(layout, article)
            val motion = MaterialTheme.motionScheme
            val moves = Modifier.animateItem(
                fadeInSpec = motion.defaultEffectsSpec(),
                placementSpec = motion.defaultSpatialSpec(),
                fadeOutSpec = motion.defaultEffectsSpec(),
            )
            if (card == null) {
                ArticlePlaceholder(segment, kind, row.segments, moves)
            } else {
                ArticleItem(
                    card = card,
                    greyed = row.greyRead && card.read,
                    segment = segment,
                    big = kind == CardKind.BIG,
                    use24Hour = row.use24Hour,
                    actions = row.actions,
                    segments = row.segments,
                    held = row.held,
                    modifier = moves,
                )
            }
        }
    }
}

private fun contentTypeOf(card: ArticleCardUi?, kind: CardKind): String = when {
    card == null -> "placeholder"
    kind == CardKind.BIG && card.bigImageUrl != null -> "card-big"
    card.imageUrl != null -> "card-image"
    else -> "card"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MarkAllButton(onMarkAll: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = onMarkAll, shapes = ButtonDefaults.shapes()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ButtonDefaults.IconSpacing),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphIcon(name = GLYPH_MARK_ALL, size = ButtonDefaults.IconSize, tint = LocalContentColor.current)
                Text(stringResource(R.string.reader_mark_all_read))
            }
        }
    }
}

@Composable
private fun EmptyArticles(ui: ArticleListUi, actions: EmptyActions, modifier: Modifier = Modifier) {
    when {
        !ui.hasSources -> EmptyState(
            glyph = GLYPH_ALL_SOURCES,
            title = stringResource(R.string.reader_no_sources_title),
            body = stringResource(R.string.reader_no_sources_body),
            modifier = modifier,
            hero = true,
        ) { each ->
            MediumFilledButton(
                label = stringResource(R.string.reader_add_source),
                onClick = actions.onAddSource,
                modifier = each,
            )
            MediumOutlinedButton(
                label = stringResource(R.string.reader_import_opml),
                onClick = actions.onImportOpml,
                modifier = each,
            )
        }
        ui.prefs.statusFilter == StatusFilter.UNREAD -> EmptyState(
            glyph = GLYPH_MARK_ALL,
            title = stringResource(R.string.reader_all_read_title),
            body = stringResource(R.string.reader_all_read_body),
            modifier = modifier,
        )
        else -> EmptyState(
            glyph = GLYPH_READ_LIST,
            title = stringResource(R.string.reader_none_read_title),
            body = stringResource(R.string.reader_none_read_body),
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NewArticlesPill(
    count: Int,
    atEnd: Boolean,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spoken = if (atEnd) R.plurals.reader_new_articles_end_spoken else R.plurals.reader_new_articles_spoken
    val description = pluralStringResource(spoken, count, count)
    val dismiss = stringResource(R.string.reader_new_articles_dismiss)
    val elevation = ButtonDefaults.buttonElevation(defaultElevation = Tokens.Reader.pillElevation)
    val height = SplitButtonDefaults.SmallContainerHeight
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.LeadingButton(onClick = onClick, elevation = elevation) {
                Row(
                    modifier = Modifier.clearAndSetSemantics { contentDescription = description },
                    horizontalArrangement = Arrangement.spacedBy(ButtonDefaults.IconSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlyphIcon(
                        name = if (atEnd) GLYPH_TO_END else GLYPH_TO_TOP,
                        size = SplitButtonDefaults.leadingButtonIconSizeFor(height),
                        tint = LocalContentColor.current,
                    )
                    Text(pluralStringResource(R.plurals.reader_new_articles, count, count))
                }
            }
        },
        trailingButton = {
            SplitButtonDefaults.TrailingButton(
                onClick = onDismiss,
                modifier = Modifier.semantics { contentDescription = dismiss },
                elevation = elevation,
            ) {
                GlyphIcon(
                    name = GLYPH_DISMISS,
                    size = SplitButtonDefaults.trailingButtonIconSizeFor(height),
                    tint = LocalContentColor.current,
                )
            }
        },
        modifier = modifier.padding(bottom = Tokens.Reader.pillInset),
    )
}

internal const val DAY_HEADER = "day"

private const val EMPTY_KEY = "empty"

private const val MARK_ALL_KEY = "mark-all"

// An en space between a day's name and its date in the header: two words, not one phrase.
internal const val DAY_NAME_GAP = " "

private const val GLYPH_TO_TOP = "arrow-up"

private const val GLYPH_TO_END = "arrow-down"

private const val GLYPH_DISMISS = "close"
