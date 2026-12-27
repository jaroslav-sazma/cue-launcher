package app.cue.launcher.data.reader

import app.cue.launcher.data.reader.db.ArticleKey
import app.cue.launcher.data.reader.db.ArticleRow
import app.cue.launcher.data.reader.db.ArticleState
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.ReaderDao
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.db.UnreadCount
import app.cue.launcher.data.reader.load.ImageEviction
import app.cue.launcher.data.reader.load.LoadState
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.load.ReaderRules
import app.cue.launcher.data.reader.load.ReaderStore
import app.cue.launcher.data.reader.text.ownName
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

data class ReadToggle(val articleId: Long, val before: ArticleState)

// "Mark all as read" or a day of it as one batch: its time stamp is its identity.
data class ReadBatch(val at: Long, val count: Int)

// What the article list reads: the light list of ids and sort keys, which follows every write, and the
// cards' content by windows around what is on screen.
interface ArticleSource {

    val prefs: Flow<PrefsEntity>

    fun keys(prefs: PrefsEntity): Flow<List<ArticleKey>>

    suspend fun firstScreen(prefs: PrefsEntity, limit: Int): List<ArticleRow>

    suspend fun rows(ids: List<Long>): List<ArticleRow>

    suspend fun hasUnread(feedId: Long?): Boolean
}

@Suppress("TooManyFunctions")
class ReaderRepository(
    private val dao: ReaderDao,
    private val store: ReaderStore,
    private val clock: ReaderClock,
    private val images: ImageEviction,
    private val loads: StateFlow<LoadState>,
) : ArticleSource {

    private var lastStamp = 0L

    private val upTo: Long get() = loads.value.shownUpTo

    override val prefs: Flow<PrefsEntity> = dao.observePrefs().map { it ?: PrefsEntity() }

    val feeds: Flow<List<FeedEntity>> = dao.observeFeeds()

    suspend fun setSortOrder(order: SortOrder) = update { it.copy(sortOrder = order) }

    suspend fun setStatusFilter(filter: StatusFilter) = update { it.copy(statusFilter = filter) }

    suspend fun setSourceFilter(feedId: Long?) = update { it.copy(sourceFeedId = feedId) }

    // The day of the read list is fixed when the list is asked for; past midnight it is asked again.
    override fun keys(prefs: PrefsEntity): Flow<List<ArticleKey>> {
        val feedId = prefs.sourceFeedId
        val now = clock.now()
        val from = ReaderRules.startOfDay(now, clock.zone())
        val to = ReaderRules.startOfNextDay(now, clock.zone())
        return shown { upTo ->
            when (prefs.statusFilter to prefs.sortOrder) {
                StatusFilter.UNREAD to SortOrder.OLDEST_FIRST -> dao.unreadOldest(feedId, upTo)
                StatusFilter.UNREAD to SortOrder.NEWEST_FIRST -> dao.unreadNewest(feedId, upTo)
                StatusFilter.READ to SortOrder.OLDEST_FIRST -> dao.readOldest(feedId, from, to, upTo)
                else -> dao.readNewest(feedId, from, to, upTo)
            }
        }
    }

    override suspend fun firstScreen(prefs: PrefsEntity, limit: Int): List<ArticleRow> {
        val feedId = prefs.sourceFeedId
        val now = clock.now()
        val from = ReaderRules.startOfDay(now, clock.zone())
        val to = ReaderRules.startOfNextDay(now, clock.zone())
        return when (prefs.statusFilter to prefs.sortOrder) {
            StatusFilter.UNREAD to SortOrder.OLDEST_FIRST -> dao.unreadFirstOldest(feedId, upTo, limit)
            StatusFilter.UNREAD to SortOrder.NEWEST_FIRST -> dao.unreadFirstNewest(feedId, upTo, limit)
            StatusFilter.READ to SortOrder.OLDEST_FIRST -> dao.readFirstOldest(feedId, from, to, upTo, limit)
            else -> dao.readFirstNewest(feedId, from, to, upTo, limit)
        }
    }

    override suspend fun rows(ids: List<Long>): List<ArticleRow> =
        ids.chunked(ReaderStore.CHUNK).flatMap { dao.articleRows(it) }

    override suspend fun hasUnread(feedId: Long?): Boolean = dao.hasUnread(feedId, upTo)

    val unreadCounts: Flow<List<UnreadCount>> = shown(dao::observeUnreadCounts)

    suspend fun markRead(articleId: Long) {
        val before = dao.articleState(articleId) ?: return
        if (before.readAt == null) dao.setState(articleId, stamp(), null)
    }

    suspend fun toggleRead(articleId: Long): ReadToggle? {
        val before = dao.articleState(articleId) ?: return null
        if (before.readAt == null) dao.setState(articleId, stamp(), null) else dao.setState(articleId, null, null)
        return ReadToggle(articleId, before)
    }

    suspend fun undo(toggle: ReadToggle) = dao.setState(toggle.articleId, toggle.before.readAt, toggle.before.sweptAt)

    suspend fun markAllRead(feedId: Long?): ReadBatch {
        val at = stamp()
        return ReadBatch(at, dao.markAllRead(feedId, upTo, at))
    }

    suspend fun markDayRead(feedId: Long?, from: Long, to: Long): ReadBatch {
        val at = stamp()
        return ReadBatch(at, dao.markDayRead(feedId, from, to, upTo, at))
    }

    suspend fun undo(batch: ReadBatch) {
        dao.undoMark(batch.at)
    }

    suspend fun rename(feedId: Long, name: String?) {
        dao.rename(feedId, ownName(name))
    }

    suspend fun remove(feedId: Long) {
        images.evict(store.remove(feedId))
    }

    // Room asks again after every write, three hundred times in a load of three hundred feeds, and only
    // an answer that changed goes on. What a load brought goes on with each step of shownUpTo, a changed
    // title of an article already listed included.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> shown(query: (Long) -> Flow<T>): Flow<T> = loads.map { it.shownUpTo }
        .distinctUntilChanged()
        .flatMapLatest { query(it).distinctUntilChanged() }

    private suspend fun update(change: (PrefsEntity) -> PrefsEntity) {
        dao.savePrefs(change(dao.prefs() ?: PrefsEntity()))
    }

    // Unique per batch and rising, so two marks in one millisecond still undo apart.
    @Synchronized
    private fun stamp(): Long {
        lastStamp = maxOf(clock.now(), lastStamp + 1)
        return lastStamp
    }
}
