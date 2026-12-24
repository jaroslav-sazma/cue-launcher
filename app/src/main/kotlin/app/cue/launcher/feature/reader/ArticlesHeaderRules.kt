package app.cue.launcher.feature.reader

import androidx.compose.runtime.Immutable
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.db.UnreadCount
import app.cue.launcher.data.reader.load.LoadState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// The view is the stored status filter, so the reader remembers it as it did the filter. Read today is
// the day's archive: no counts, no day to mark and no big card.
enum class ArticlesView(val status: StatusFilter) {
    UNREAD(StatusFilter.UNREAD),
    READ_TODAY(StatusFilter.READ),
    ;

    val isArchive: Boolean get() = this == READ_TODAY

    // Where Back leads, or null when Back leaves the reader.
    val back: ArticlesView? get() = if (this == READ_TODAY) UNREAD else null

    companion object {
        fun of(prefs: PrefsEntity): ArticlesView =
            if (prefs.statusFilter == StatusFilter.READ) READ_TODAY else UNREAD
    }
}

@Immutable
data class UnreadCounts(val all: Int, val byFeed: Map<Long, Int>) {

    fun of(feedId: Long?): Int = if (feedId == null) all else byFeed[feedId] ?: 0

    companion object {

        val NONE = UnreadCounts(0, emptyMap())

        fun of(rows: List<UnreadCount>): UnreadCounts = UnreadCounts(
            all = rows.firstOrNull { it.feedId == null }?.count ?: 0,
            byFeed = rows.mapNotNull { row -> row.feedId?.let { it to row.count } }.toMap(),
        )
    }
}

// Batched like the list's keys: a load of three hundred feeds writes three hundred times. Null until
// the first answer, and kept in the graph, so a header back from a website tab starts with what it
// showed rather than with nothing unread.
class UnreadCountsModel(
    rows: Flow<List<UnreadCount>>,
    loads: StateFlow<LoadState>,
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val counts: StateFlow<UnreadCounts?> = rows
        .batchedWhile(loads, { it.running }, ArticleListModel.BATCH_MILLIS)
        .map(UnreadCounts::of)
        .distinctUntilChanged()
        .flowOn(dispatcher)
        .stateIn(scope, SharingStarted.WhileSubscribed(), null)
}

// The header's chips and the list's cards share it. A load writes every feed's row as it goes, so the
// addresses are parsed only when what a label is made of changes. Null until the first answer.
class SourceItemsModel(
    feeds: Flow<List<FeedEntity>>,
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val labelOf: (LabelParts) -> SourceLabel = SourceLabel::of,
) {
    val items: StateFlow<List<SourceItem>?> = feeds
        .map { list -> list.map(::LabelParts) }
        .distinctUntilChanged()
        .map { list -> list.map { SourceItem(it.id, labelOf(it), it.siteUrl) } }
        .flowOn(dispatcher)
        .stateIn(scope, SharingStarted.WhileSubscribed(), null)
}

data class LabelParts(val id: Long, val name: String?, val title: String?, val siteUrl: String?, val url: String) {
    constructor(feed: FeedEntity) : this(feed.id, feed.name, feed.title, feed.siteUrl, feed.url)
}

sealed interface HeaderSubtitle {

    data class Unread(val count: Int) : HeaderSubtitle

    data object NothingUnread : HeaderSubtitle

    data object GoneAtMidnight : HeaderSubtitle

    data object Pending : HeaderSubtitle

    companion object {
        fun of(view: ArticlesView, counts: UnreadCounts?, selected: Long?): HeaderSubtitle = when {
            view.isArchive -> GoneAtMidnight
            counts == null -> Pending
            counts.of(selected) > 0 -> Unread(counts.of(selected))
            else -> NothingUnread
        }
    }
}

@Immutable
data class SourceItem(val feedId: Long, val label: SourceLabel, val siteUrl: String? = null)

@Immutable
data class ChipRow(val feedIds: List<Long>, val more: Boolean)

data class ShownCount(val value: Int, val capped: Boolean)

object SourceChipRules {

    const val MAX_SOURCE_CHIPS = 12

    const val MAX_SHOWN_COUNT = 999

    // Sources keep their order in Sources; past the cap, a source chosen from the full list that the row
    // lacks comes right after All, in place of the last one.
    fun row(sources: List<Long>, selected: Long?, pinned: Long?): ChipRow {
        if (sources.size <= MAX_SOURCE_CHIPS) return ChipRow(sources, more = false)
        val first = sources.take(MAX_SOURCE_CHIPS)
        val extra = listOfNotNull(selected, pinned).firstOrNull { it in sources && it !in first }
        val ids = if (extra == null) first else listOf(extra) + first.take(MAX_SOURCE_CHIPS - 1)
        return ChipRow(ids, more = true)
    }

    // A pick from the full list that lands right after All, where the row has to show its start.
    fun leadsAfterPick(sources: List<Long>, picked: Long): Boolean =
        row(sources, selected = picked, pinned = picked).feedIds.firstOrNull() == picked

    fun shownCount(count: Int?): ShownCount? = when {
        count == null || count <= 0 -> null
        count > MAX_SHOWN_COUNT -> ShownCount(MAX_SHOWN_COUNT, capped = true)
        else -> ShownCount(count, capped = false)
    }
}
