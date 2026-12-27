package app.cue.launcher.data.reader.load

import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.db.ArticleEntity
import app.cue.launcher.data.reader.db.EntryEntity
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.FeedStatus
import app.cue.launcher.data.reader.db.ReaderLoadDao
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.net.FeedFetcher
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.FetchOutcome
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

interface ReaderTransactions {
    suspend fun <T> run(block: suspend () -> T): T
}

data class RecordResult(val addedArticles: List<Long>, val removedImages: List<String>) {
    companion object {
        val NONE = RecordResult(emptyList(), emptyList())
    }
}

// Inside a transaction the caller holds: the source, and the articles no other source lists. The
// images of those articles are returned, to leave the cache with them. A source that shared some of the
// removed one's articles is read whole at its next load, as they may be its own now (UPDATE_TEXT).
suspend fun ReaderLoadDao.removeFeed(feedId: Long): List<String> {
    val articles = articleIdsOf(feedId).distinct()
    deleteFeed(feedId)
    val images = articles.chunked(ReaderStore.CHUNK).flatMap { orphanImages(it) }.flatMap { it.urls }
    articles.chunked(ReaderStore.CHUNK).forEach {
        deleteOrphans(it)
        readAfresh(it)
    }
    return images
}

data class NewSource(val url: String, val title: String?, val siteUrl: String?)

sealed interface AddResult {

    data class Added(val feedId: Long) : AddResult

    data class Known(val feedId: Long) : AddResult

    data object Full : AddResult
}

@Suppress("TooManyFunctions")
class ReaderStore(
    private val dao: ReaderLoadDao,
    private val transactions: ReaderTransactions,
    private val log: ReaderLog = ReaderLog.NONE,
) {

    // Also where the sizes measured since the last load reach their articles: a card grows into the big
    // one only as a load changes the list anyway.
    suspend fun sweep(now: Long, zone: ZoneId): List<String> = transactions.run {
        val today = ReaderRules.startOfDay(now, zone)
        dao.applyImageSizes()
        dao.clearImageSizes()
        dao.sweep(now)
        val images = dao.expiredImages(today).flatMap { it.urls }
        dao.deleteExpired(today)
        dao.forgetKeys(ReaderRules.forgetBefore(now))
        images
    }

    // Never throws but for cancellation: a full disk or a failing database marks the feed's status and
    // is logged, so that one feed's write cannot end the load or the process.
    @Suppress("TooGenericExceptionCaught")
    suspend fun record(feedId: Long, outcome: FetchOutcome, now: Long): RecordResult = try {
        transactions.run {
            val feed = dao.feed(feedId)
            when {
                // Removed while it was being fetched.
                feed == null -> RecordResult.NONE
                outcome is FetchOutcome.Fresh -> fresh(feed, outcome, now)
                else -> {
                    dao.updateFeed(recorded(feed, outcome, now))
                    RecordResult.NONE
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("Saving feed $feedId failed", e)
        markUnsaved(feedId, now)
        RecordResult.NONE
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun markUnsaved(feedId: Long, now: Long) {
        try {
            transactions.run { dao.feed(feedId)?.let { dao.updateFeed(failed(it, FetchError.STORAGE, null, now)) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Marking feed $feedId unsaved failed too", e)
        }
    }

    suspend fun add(source: NewSource, now: Long): AddResult = transactions.run { insert(source, now) }

    suspend fun addAll(sources: List<NewSource>, now: Long): List<Long> = transactions.run {
        sources.mapNotNull { (insert(it, now) as? AddResult.Added)?.feedId }
    }

    suspend fun remove(feedId: Long): List<String> = transactions.run { dao.removeFeed(feedId) }

    suspend fun move(feedId: Long, to: Int) = transactions.run {
        val feeds = dao.feeds().toMutableList()
        val from = feeds.indexOfFirst { it.id == feedId }
        if (from >= 0) {
            feeds.add(to.coerceIn(feeds.indices), feeds.removeAt(from))
            feeds.forEachIndexed { index, feed ->
                if (feed.position != index) dao.setFeedPosition(feed.id, index)
            }
        }
    }

    private suspend fun insert(source: NewSource, now: Long): AddResult {
        val known = dao.feedByUrl(source.url)
        return when {
            known != null -> AddResult.Known(known.id)
            dao.feedCount() >= ReaderRules.MAX_SOURCES -> AddResult.Full
            else -> {
                val feed = FeedEntity(
                    url = source.url,
                    title = source.title,
                    siteUrl = source.siteUrl,
                    addedAt = now,
                    position = dao.nextFeedPosition(),
                )
                AddResult.Added(dao.insertFeed(feed))
            }
        }
    }

    private suspend fun fresh(feed: FeedEntity, outcome: FetchOutcome.Fresh, now: Long): RecordResult {
        val parsed = outcome.feed
        val plan = ReaderRules.plan(snapshotOf(feed, parsed), parsed, now)
        // The document's items are newest first and the lists take the higher id of an equal time for the
        // newer one, so the last item goes in first.
        val ids = plan.newArticles.asReversed().chunked(CHUNK).flatMap { batch ->
            dao.insertArticles(
                batch.map {
                    ArticleEntity(
                        url = it.url,
                        urlKey = it.urlKey,
                        title = it.title,
                        summary = it.summary,
                        imageUrl = it.imageUrl,
                        publishedAt = it.publishedAt,
                        firstSeenAt = now,
                        bigImageUrl = it.bigImageUrl,
                        bigImage = it.bigImageUrl != null,
                    )
                },
            )
        }.asReversed()
        val entries = plan.newEntries.map { entry ->
            val articleId = when (val target = entry.target) {
                is ArticleTarget.New -> ids[target.index]
                is ArticleTarget.Existing -> target.id
                ArticleTarget.KeyOnly -> null
            }
            EntryEntity(feed.id, entry.itemKey, entry.urlKey, articleId)
        }
        entries.chunked(CHUNK).forEach { dao.insertEntries(it) }
        plan.textUpdates.forEach {
            dao.updateText(
                id = it.articleId,
                feedId = feed.id,
                url = it.url,
                urlKey = it.urlKey,
                title = it.title,
                summary = it.summary,
                imageUrl = it.imageUrl,
                bigImageUrl = it.bigImageUrl,
            )
        }
        plan.markAbsent.chunked(CHUNK).forEach { dao.markAbsent(feed.id, it, now) }
        plan.markPresent.chunked(CHUNK).forEach { dao.markPresent(feed.id, it) }
        dao.updateFeed(freshFeed(feed, outcome, now))
        val overCap = dao.overCap(feed.id, ReaderRules.UNREAD_CAP)
        overCap.map { it.id }.chunked(CHUNK).forEach { dao.deleteArticles(it) }
        val dropped = overCap.map { it.id }.toSet()
        return RecordResult(ids.filterNot { it in dropped }, overCap.flatMap { it.urls })
    }

    private suspend fun snapshotOf(feed: FeedEntity, parsed: ParsedFeed): FeedSnapshot {
        val entries = dao.entriesOf(feed.id).associateBy { it.itemKey }
        val urlKeys = parsed.items.filter { it.key !in entries }.mapNotNull { it.urlKey }.distinct()
        val articles = urlKeys.chunked(CHUNK)
            .flatMap { dao.articlesByUrlKey(it) }
            .groupBy { it.urlKey }
            .mapValues { (_, found) -> found.minBy { it.id } }
        val keyOnly = urlKeys.filterNot { it in articles }.chunked(CHUNK).flatMap { dao.keyOnlyUrlKeys(it) }.toSet()
        return FeedSnapshot(feed.completedAt == null, entries, articles, keyOnly)
    }

    // A partial document leaves the validators and the fingerprint as they were: the next request
    // must not be answered with a 304 for content the reader never saw whole.
    private suspend fun freshFeed(feed: FeedEntity, outcome: FetchOutcome.Fresh, now: Long): FeedEntity {
        val complete = outcome.feed.complete
        return succeeded(feed, outcome.movedTo, now).copy(
            title = outcome.feed.title ?: feed.title,
            siteUrl = outcome.feed.siteUrl?.let(ReaderUrls::source)?.toString() ?: feed.siteUrl,
            etag = if (complete) outcome.etag else feed.etag,
            lastModified = if (complete) outcome.lastModified else feed.lastModified,
            fingerprint = if (complete) outcome.fingerprint else feed.fingerprint,
            completedAt = if (complete) now else feed.completedAt,
            status = if (complete) FeedStatus.OK else FeedStatus.PARTIAL,
        )
    }

    private suspend fun recorded(feed: FeedEntity, outcome: FetchOutcome, now: Long): FeedEntity = when (outcome) {
        is FetchOutcome.Unchanged -> succeeded(feed, outcome.movedTo, now)
        FetchOutcome.Gone -> failed(feed, FetchError.HTTP, FeedFetcher.HTTP_GONE, now).copy(gone = true)
        is FetchOutcome.RetryLater ->
            failed(feed, FetchError.HTTP, outcome.code, now).copy(retryNotBefore = outcome.notBefore)
        is FetchOutcome.Failed -> failed(feed, outcome.error, outcome.code, now)
        is FetchOutcome.Fresh -> error("a fresh document is written by fresh()")
    }

    // A permanent move rewrites the address, unless another source has that address already.
    private suspend fun succeeded(feed: FeedEntity, movedTo: String?, now: Long): FeedEntity {
        val moved = movedTo?.takeIf { it != feed.url && dao.feedByUrl(it) == null }
        return feed.copy(
            url = moved ?: feed.url,
            lastAttemptAt = now,
            lastSuccessAt = now,
            status = FeedStatus.OK,
            error = null,
            httpStatus = null,
            retryNotBefore = null,
            gone = false,
        )
    }

    companion object {

        // Well under SQLite's limit of bound variables, whatever the phone's build sets it to.
        const val CHUNK = 500
    }
}

private fun failed(feed: FeedEntity, error: FetchError, code: Int?, now: Long): FeedEntity = feed.copy(
    lastAttemptAt = now,
    status = FeedStatus.ERROR,
    error = error,
    httpStatus = code,
    retryNotBefore = null,
)
