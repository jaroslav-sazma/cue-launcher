package app.cue.launcher.tv.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.continuewatching.keptKey
import app.cue.launcher.tv.news.DiscoverRowData
import app.cue.launcher.tv.news.NewsItem
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

// The News row's memory, like the Continue row's; the show id is the key (01-UX-CHOVANI.md §12).
@Stable
class NewsRowState : KeyedRowState() {

    var items: List<NewsItem> by mutableStateOf(emptyList())
        private set

    // The keys of items, taken once per list: a row may hold the whole cache.
    override var cardKeys: List<String> = emptyList()
        private set

    val rememberedItem: NewsItem?
        get() = rememberedKey?.let { key -> items.firstOrNull { it.key == key } }

    // Where focus enters the row: the remembered card while it exists, otherwise the first one.
    val entryKey: String?
        get() = rememberedKey?.takeIf { key -> items.any { it.key == key } } ?: items.firstOrNull()?.key

    private var filter: String? = null

    // A refresh keeps the remembered card; another genre is another row (see refilter).
    fun accept(next: List<NewsItem>, genre: String? = filter) {
        val oldKeys = cardKeys
        val newKeys = next.map { it.key }
        items = next
        cardKeys = newKeys
        if (genre != filter) {
            filter = genre
            refilter(oldKeys, newKeys)
        } else {
            moveKeys(oldKeys, newKeys)
        }
    }
}

// Discover's rows, one memory each, and the row the detail is about. The active row survives a
// refresh while it exists; one that vanished under focus hands it to the row now at its place.
@Stable
class DiscoverState {
    var rows: List<DiscoverRowData> by mutableStateOf(emptyList())
        private set

    var activeRowId: String? by mutableStateOf(null)
        private set

    var pendingFocus: PendingFocus? by mutableStateOf(null)
        private set

    var hasFocus: Boolean = false

    private val states = HashMap<String, NewsRowState>()

    val activeIndex: Int get() = rows.indexOfFirst { it.id == activeRowId }.coerceAtLeast(0)

    val activeItem: NewsItem? get() = activeRowId?.let(::rowState)?.rememberedItem

    fun rowState(id: String): NewsRowState = states.getOrPut(id) { NewsRowState() }

    fun onRowFocused(id: String) {
        activeRowId = id
    }

    // The card focus enters a row on; null for a row that is not there.
    fun entryRequester(id: String): FocusRequester? = rowState(id).entryKey?.let(rowState(id)::requesterFor)

    fun accept(next: List<DiscoverRowData>) {
        val oldIds = rows.map { it.id }
        rows = next
        next.forEach { row -> rowState(row.id).accept(row.items) }
        val newIds = next.map { it.id }
        states.keys.retainAll(newIds.toSet())
        val previous = activeRowId
        val kept = keptKey(oldIds, newIds, previous)
        activeRowId = kept
        if (hasFocus && kept != previous) {
            pendingFocus = if (kept == null) PendingFocus.Away else PendingFocus.Card(kept)
        }
        if (kept == null) hasFocus = false
    }

    // The first row's first card, where the Discover tab lands (01-UX-CHOVANI.md §4).
    fun rewind(): FocusRequester? {
        val first = rows.firstOrNull() ?: return null
        activeRowId = first.id
        return rowState(first.id).rewind()
    }

    fun onPendingFocusHandled() {
        pendingFocus = null
    }

    fun forget() {
        rows.forEach { rowState(it.id).forget() }
        activeRowId = rows.firstOrNull()?.id
    }

    // See KeyedRowState.reclaimFocus: a title hidden from one of the rows hands focus on in it, or,
    // when the row goes with it, to the row now at its place.
    fun reclaimFocus(rowId: String) {
        hasFocus = true
        rowState(rowId).reclaimFocus()
    }
}

// A row of posters (01-UX-CHOVANI.md §5.4, §6): title, then the pinned-left cards, after the filter
// card on Home; ↑ and ↓ lead where the caller says. Its RowPendingFocusEffect is the caller's,
// composed outside whatever condition drops an emptied row, or the focus that row lost would go
// nowhere.
@Composable
internal fun PosterRow(
    title: String,
    state: NewsRowState,
    up: () -> FocusRequester,
    down: () -> FocusRequester,
    onOpen: (NewsItem) -> Unit,
    onOptions: (NewsItem) -> Unit,
    modifier: Modifier = Modifier,
    ghostKey: String? = null,
    filter: RowFilterCard? = null,
) {
    val items = state.items
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .padding(horizontal = TvTokens.Layout.Safe.horizontal)
                .height(TvTokens.NewsRow.titleHeight),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = title,
                style = TvTokens.Type.titleRow.spec.toTextStyle(TvTokens.Colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(TvTokens.NewsRow.cardsTop))
        PinnedRow(
            state,
            height = TvTokens.Size.Poster.h,
            gap = TvTokens.Size.Poster.gap,
            filter = filter,
            filterShape = posterShape,
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> item.key },
                contentType = { _, _ -> ROW_CARD },
            ) { index, item ->
                PosterCard(
                    item = item,
                    onClick = { onOpen(item) },
                    onLongClick = { onOptions(item) },
                    ghost = ghostKey == item.key,
                    modifier = Modifier
                        .focusRequester(state.requesterFor(item.key))
                        .onFocusChanged { if (it.isFocused) state.onFocused(item.key) }
                        .rowEdges(
                            up,
                            down,
                            first = index == 0,
                            last = index == items.lastIndex,
                            beforeFirst = if (filter?.shown == true) state.filterRequester else FocusRequester.Cancel,
                        ),
                )
            }
        }
    }
}

private val posterShape = RoundedCornerShape(TvTokens.Size.Poster.radius)

// Key art only (01-UX-CHOVANI.md §5.4): no badge, the service is named in the detail; a missing
// image leaves the tinted card with the title.
@Composable
private fun PosterCard(
    item: NewsItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    ghost: Boolean,
    modifier: Modifier = Modifier,
) {
    var imageFailed by remember(item.posterUrl) { mutableStateOf(item.posterUrl == null) }
    FocusTile(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = posterShape,
        fill = TvTokens.ContinueCard.fallbackTone,
        edge = TvTokens.ContinueCard.edge,
        edgeWidth = TvTokens.ContinueCard.edgeWidth,
        ghost = ghost,
        modifier = modifier
            .size(TvTokens.Size.Poster.w, TvTokens.Size.Poster.h)
            .semantics { contentDescription = item.title },
    ) {
        val url = item.posterUrl
        if (url != null && !imageFailed) PosterImage(url, onError = { imageFailed = true })
        if (imageFailed) PosterKeyArt(item.title)
    }
}

@Composable
private fun PosterImage(url: String, onError: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val request = remember(url, density) {
        with(density) {
            ImageRequest.Builder(context)
                .data(url)
                .size(TvTokens.Size.Poster.w.roundToPx(), TvTokens.Size.Poster.h.roundToPx())
                .crossfade(TvTokens.ContinueCard.IMAGE_FADE_MS)
                .build()
        }
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
        onError = { onError() },
    )
}

@Composable
private fun BoxScope.PosterKeyArt(title: String) {
    val role = TvTokens.PosterCard.keyArt
    Text(
        text = title.uppercase(LocalConfiguration.current.locales[0]),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(
                start = TvTokens.PosterCard.keyArtStart,
                end = TvTokens.PosterCard.keyArtStart,
                bottom = TvTokens.PosterCard.keyArtBottom,
            ),
        style = role.spec.toTextStyle(TvTokens.ContinueCard.keyArtInk),
        maxLines = role.maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// Without a key or without a card there is no row at all, so no empty hole to focus
// (01-UX-CHOVANI.md §13). ↑ goes back to the dock, never to the header, and so does the focus of a
// row that emptied under it; ↓ goes on to the Inputs row where there is one.
@Composable
internal fun HomeNewsRow(
    state: TvHomeState,
    up: () -> FocusRequester,
    down: () -> FocusRequester,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val news = state.news
    RowPendingFocusEffect(news, away = up)
    if (news.items.isEmpty()) return
    val ghost = state.ghost
    PosterRow(
        title = newsRowTitle(state.newsGenres),
        state = news,
        up = up,
        down = down,
        onOpen = state::openNews,
        onOptions = { item -> state.showNewsOptions(item, discoverRow = null) },
        ghostKey = ghost?.takeIf { it.area == AnchorArea.News }?.key,
        filter = rowFilterCard(state, FilterRow.News, up = up, down = down),
        // An offset, not a padding: the row hangs below the screen's edge and keeps its height.
        modifier = modifier
            .offset(y = TvTokens.NewsRow.topCompact)
            .rowAlpha(rememberRowAlpha(dimmed))
            .onFocusChanged { if (it.hasFocus) state.homeArea = HomeArea.News },
    )
}
