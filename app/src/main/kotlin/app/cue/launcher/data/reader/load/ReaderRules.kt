package app.cue.launcher.data.reader.load

import app.cue.launcher.data.reader.ReaderLimits
import app.cue.launcher.data.reader.db.EntryState
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.UrlKeyArticle
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.ParsedItem
import java.time.Instant
import java.time.ZoneId

interface ReaderClock {

    fun now(): Long

    fun zone(): ZoneId

    companion object {
        val SYSTEM = object : ReaderClock {
            override fun now(): Long = System.currentTimeMillis()

            override fun zone(): ZoneId = ZoneId.systemDefault()
        }
    }
}

enum class LoadKind { OPEN, PULL, IMPORT }

sealed interface ArticleTarget {

    data class New(val index: Int) : ArticleTarget

    data class Existing(val id: Long) : ArticleTarget

    // Known only by its key: an item past a new feed's first twenty, or one whose article was read
    // and is gone.
    data object KeyOnly : ArticleTarget
}

data class NewArticle(
    val url: String?,
    val urlKey: String?,
    val title: String,
    val summary: String?,
    val imageUrl: String?,
    val bigImageUrl: String?,
    val publishedAt: Long,
)

data class NewEntry(val itemKey: String, val urlKey: String?, val target: ArticleTarget)

data class TextUpdate(
    val articleId: Long,
    val url: String?,
    val urlKey: String?,
    val title: String,
    val summary: String?,
    val imageUrl: String?,
    val bigImageUrl: String?,
)

data class FeedSnapshot(
    // No complete load yet, partial ones aside: only the document's newest items become articles.
    val firstLoad: Boolean,
    val entries: Map<String, EntryState>,
    // For the urlKeys of the document's new items: the article each names, the oldest when several do.
    val articlesByUrlKey: Map<String, UrlKeyArticle>,
    // Those of the same urlKeys that only a key-only entry knows: an article that was here and is gone.
    val keyOnlyUrlKeys: Set<String>,
)

data class WritePlan(
    val newArticles: List<NewArticle>,
    val newEntries: List<NewEntry>,
    val textUpdates: List<TextUpdate>,
    val markAbsent: List<String>,
    val markPresent: List<String>,
)

object ReaderRules {

    const val MAX_SOURCES = ReaderLimits.MAX_SOURCES

    const val FIRST_LOAD_ARTICLES = 20

    const val UNREAD_CAP = 200

    const val FORGET_AFTER_MILLIS = 14L * 24 * 60 * 60 * 1000

    const val OPEN_SKIP_MILLIS = 5L * 60 * 1000

    const val PULL_GUARD_MILLIS = 30L * 1000

    // How long a load may hold its articles back to show them at once: one slow server would
    // otherwise keep every other source's waiting.
    const val REVEAL_MILLIS = 5L * 1000

    // The archive holds what was read today, by the phone's local time, decided when it is asked.
    fun startOfDay(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

    fun startOfNextDay(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun forgetBefore(now: Long): Long = now - FORGET_AFTER_MILLIS

    // Which feeds a load fetches and in which order: the one that has waited longest first, so a load
    // cut short reaches every feed in turn. A Retry-After still running is honoured by every kind, a
    // pull included; a feed that answered 410 is fetched only by a pull.
    fun due(feeds: List<FeedEntity>, kind: LoadKind, now: Long): List<FeedEntity> {
        val skip = if (kind == LoadKind.PULL) PULL_GUARD_MILLIS else OPEN_SKIP_MILLIS
        return feeds
            .filter { feed ->
                val waiting = feed.retryNotBefore?.let { it > now } == true
                val recent = feed.lastAttemptAt?.let { now - it in 0 until skip } == true
                !waiting && !recent && (!feed.gone || kind == LoadKind.PULL)
            }
            .sortedWith(compareBy<FeedEntity, Long?>(nullsFirst()) { it.lastAttemptAt }.thenBy { it.id })
    }

    // Seeing an item is evidence whatever the document's state, so any document clears absentSince of
    // what it lists; only a complete one may set it for what it does not. Otherwise an item read and
    // missing once would lose its key over a run of partial loads and come back unread.
    fun plan(snapshot: FeedSnapshot, feed: ParsedFeed, now: Long): WritePlan {
        val newArticles = ArrayList<NewArticle>()
        val newEntries = ArrayList<NewEntry>()
        val updates = LinkedHashMap<Long, TextUpdate>()
        // A story the document lists twice under one address is one new article.
        val newByUrlKey = HashMap<String, Int>()
        feed.items.forEachIndexed { position, item ->
            val existing = snapshot.entries[item.key]
            if (existing != null) {
                if (existing.articleId != null) {
                    updates.putIfAbsent(existing.articleId, textOf(existing.articleId, item))
                }
                return@forEachIndexed
            }
            val match = item.urlKey?.let(snapshot.articlesByUrlKey::get)
            if (match != null) updates.putIfAbsent(match.id, textOf(match.id, item))
            val target = match?.let { ArticleTarget.Existing(it.id) }
                ?: knownTarget(snapshot, item, position, newByUrlKey)
                ?: ArticleTarget.New(newArticles.size).also {
                    item.urlKey?.let { key -> newByUrlKey[key] = newArticles.size }
                    newArticles.add(articleOf(item, now))
                }
            // An item past the first twenty was never shown, so its address must not say it is gone: another
            // source may list it among its own newest.
            val shown = target != ArticleTarget.KeyOnly || item.urlKey in snapshot.keyOnlyUrlKeys
            newEntries.add(NewEntry(item.key, item.urlKey.takeIf { shown }, target))
        }
        val known = snapshot.entries.values
        val absent = if (feed.complete) {
            known.filter { it.itemKey !in feed.presentKeys && it.absentSince == null }.map { it.itemKey }
        } else {
            emptyList()
        }
        val present = known.filter { it.itemKey in feed.presentKeys && it.absentSince != null }.map { it.itemKey }
        return WritePlan(newArticles, newEntries, updates.values.toList(), absent, present)
    }

    // A time in the future is clipped once, to the moment the article is first seen, and never moves
    // again; no time at all is that moment too.
    fun publishedAt(item: ParsedItem, now: Long): Long = minOf(item.publishedAt ?: now, now)

    // A new item that makes no article of its own: one whose read article is gone, the twin of a story
    // this document lists twice, or one past a new feed's first twenty.
    private fun knownTarget(
        snapshot: FeedSnapshot,
        item: ParsedItem,
        position: Int,
        newByUrlKey: Map<String, Int>,
    ): ArticleTarget? {
        val twin = item.urlKey?.let(newByUrlKey::get)
        return when {
            item.urlKey != null && item.urlKey in snapshot.keyOnlyUrlKeys -> ArticleTarget.KeyOnly
            twin != null -> ArticleTarget.New(twin)
            snapshot.firstLoad && position >= FIRST_LOAD_ARTICLES -> ArticleTarget.KeyOnly
            else -> null
        }
    }

    private fun articleOf(item: ParsedItem, now: Long) = NewArticle(
        url = item.url,
        urlKey = item.urlKey,
        title = item.title,
        summary = item.summary,
        imageUrl = item.imageUrl,
        bigImageUrl = item.bigImageUrl,
        publishedAt = publishedAt(item, now),
    )

    private fun textOf(id: Long, item: ParsedItem) =
        TextUpdate(id, item.url, item.urlKey, item.title, item.summary, item.imageUrl, item.bigImageUrl)
}
