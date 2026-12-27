package app.cue.launcher.data.reader.load

import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.db.ArticleEntity
import app.cue.launcher.data.reader.db.FeedStatus
import app.cue.launcher.data.reader.db.JdbcLoadDao
import app.cue.launcher.data.reader.db.JdbcTransactions
import app.cue.launcher.data.reader.db.ReaderLoadDao
import app.cue.launcher.data.reader.db.ReaderSql
import app.cue.launcher.data.reader.db.ReaderSqlite
import app.cue.launcher.data.reader.db.long
import app.cue.launcher.data.reader.feed.FeedFormat
import app.cue.launcher.data.reader.feed.FeedParse
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.ParsedItem
import app.cue.launcher.data.reader.feed.XmlBytes
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.FetchOutcome
import app.cue.launcher.data.reader.testParsers
import app.cue.launcher.data.reader.testSlots
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// The rules of a load against reader.db's real SQL: what ReaderStore writes through ReaderSql on a
// plain SQLite, day by day with the clock in hand.
class ReaderStoreTest {

    private val db = ReaderSqlite()

    private val dao = JdbcLoadDao(db)

    private val store = ReaderStore(dao, JdbcTransactions(db))

    private var now = Instant.parse("2026-12-01T09:00:00Z").toEpochMilli()

    @AfterEach
    fun close() = db.close()

    @Test
    fun `a new feed's first load shows its 20 newest and only remembers the rest`() = runBlocking {
        val feed = feed("https://a.example/rss")
        // Newest first, as the parser gives them.
        val items = (1..25).map { item("a$it", at = now - it * HOUR) }

        val result = load(feed, fresh(items))

        assertEquals(20, result.addedArticles.size)
        assertEquals(25, entries(feed).size)
        assertEquals((1..20).map { "a$it" }.toSet(), articleTitles())
        val second = load(feed, fresh(listOf(item("a26", at = now)) + items))
        assertEquals(1, second.addedArticles.size)
        assertEquals(21, articleTitles().size)
    }

    @Test
    fun `a read article goes to the archive on the next load, its content the next day, its key stays`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("x"))))
        val article = articleIdOf("x")
        read(article)

        store.sweep(now, ZONE)
        assertNotNull(sweptAt(article))
        now += DAY
        store.sweep(now, ZONE)

        assertTrue(articleTitles().isEmpty())
        assertEquals(listOf("x" to null), entries(feed).map { it.first to it.second })
        load(feed, fresh(listOf(item("x", title = "x again"))))
        assertTrue(articleTitles().isEmpty()) { "a read article came back: ${articleTitles()}" }
    }

    @Test
    fun `304 and an equal fingerprint never forget keys, even after a month`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("kept"))))
        read(articleIdOf("kept"))
        // A 304 and a body equal to its fingerprint reach the store alike (ReaderNetTest holds that).
        repeat(40) {
            now += DAY
            store.sweep(now, ZONE)
            load(feed, FetchOutcome.Unchanged(null))
        }

        assertEquals(listOf("kept"), entries(feed).map { it.first })
        load(feed, fresh(listOf(item("kept"), item("new"))))
        assertEquals(setOf("new"), articleTitles())
    }

    @Test
    fun `only a complete 200 marks an item absent, and a key goes 14 days after that`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("gone"), item("stays"))))
        read(articleIdOf("gone"))
        store.sweep(now, ZONE)
        now += DAY
        store.sweep(now, ZONE)
        load(feed, fresh(listOf(item("stays")), complete = false))
        assertNull(absentSince(feed, "gone"))
        load(feed, FetchOutcome.Failed(FetchError.TIMEOUT))
        assertNull(absentSince(feed, "gone"))

        load(feed, fresh(listOf(item("stays"))))
        val since = absentSince(feed, "gone")
        assertEquals(now, since)
        now += 13 * DAY
        store.sweep(now, ZONE)
        assertTrue("gone" in entries(feed).map { it.first })
        now += 2 * DAY
        store.sweep(now, ZONE)
        assertEquals(listOf("stays"), entries(feed).map { it.first })
    }

    @Test
    fun `a partial load that lists an item clears its absence, so a run of them never forgets its key`() =
        runBlocking {
            val feed = feed("https://a.example/rss")
            load(feed, fresh(listOf(item("back"), item("stays"))))
            read(articleIdOf("back"))
            store.sweep(now, ZONE)
            now += DAY
            store.sweep(now, ZONE)
            load(feed, fresh(listOf(item("stays"))))
            assertEquals(now, absentSince(feed, "back"))

            repeat(20) {
                now += DAY
                store.sweep(now, ZONE)
                load(feed, fresh(listOf(item("back"), item("stays")), complete = false))
            }

            assertNull(absentSince(feed, "back"))
            load(feed, fresh(listOf(item("back"), item("stays"))))
            assertEquals(setOf("stays"), articleTitles())
        }

    @Test
    fun `a partial first load is no first load done, so the next complete one still brings only the newest`() =
        runBlocking {
            val feed = feed("https://a.example/rss")
            val items = (1..200).map { item("p$it", at = now - it * HOUR) }

            load(feed, fresh(items.take(25), complete = false))
            assertEquals(20, articleTitles().size)
            assertNull(dao.feed(feed)!!.completedAt)
            load(feed, fresh(items))
            assertEquals((1..20).map { "p$it" }.toSet(), articleTitles())
            assertEquals(now, dao.feed(feed)!!.completedAt)

            load(feed, fresh(listOf(item("new", at = now)) + items))
            assertEquals(21, articleTitles().size)
        }

    @Test
    fun `a write that fails throws nothing and marks the source`() = runBlocking {
        val full = object : ReaderLoadDao by dao {
            override suspend fun insertArticles(articles: List<ArticleEntity>): List<Long> =
                error("database or disk is full")
        }
        val feed = feed("https://a.example/rss")

        val result = ReaderStore(full, JdbcTransactions(db)).record(feed, fresh(listOf(item("x"))), now)

        assertEquals(RecordResult.NONE, result)
        assertTrue(articleTitles().isEmpty())
        assertTrue(entries(feed).isEmpty())
        val stored = dao.feed(feed)!!
        assertEquals(FeedStatus.ERROR, stored.status)
        assertEquals(FetchError.STORAGE, stored.error)
    }

    @Test
    fun `an unread article the feed stopped listing keeps its entry, and one that comes back is present again`() =
        runBlocking {
            val feed = feed("https://a.example/rss")
            load(feed, fresh(listOf(item("u"))))
            load(feed, fresh(listOf(item("v"))))
            now += 20 * DAY
            store.sweep(now, ZONE)

            assertEquals(setOf("u", "v"), articleTitles())
            load(feed, fresh(listOf(item("u"), item("v"))))
            assertNull(absentSince(feed, "u"))
        }

    @Test
    fun `an article follows the feed's text, never its time, and a read one stays read`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("t", title = "Old", at = now - HOUR), item("r", title = "Read"))))
        read(articleIdOf("Read"))

        load(feed, fresh(listOf(item("t", title = "New", at = now + DAY), item("r", title = "Read changed"))))

        assertEquals(setOf("New", "Read changed"), articleTitles())
        assertEquals(now - HOUR, publishedAt(articleIdOf("New")))
        assertNotNull(readAt(articleIdOf("Read changed")))
    }

    @Test
    fun `a document that lists its unread items unchanged writes none of them`() = runBlocking {
        val feed = feed("https://a.example/rss")
        val items = listOf(item("a", image = "https://img.example/a.jpg"), item("b"))
        load(feed, fresh(items))
        db.execute("CREATE TEMP TABLE touched (id INTEGER)")
        db.execute("CREATE TEMP TRIGGER counted AFTER UPDATE ON article BEGIN INSERT INTO touched VALUES (NEW.id); END")

        load(feed, fresh(items))
        assertEquals(emptyList<Long>(), db.query("SELECT id FROM touched") { it.getLong(1) })

        load(feed, fresh(listOf(items[0], item("b", title = "B again"))))
        assertEquals(listOf(articleIdOf("B again")), db.query("SELECT id FROM touched") { it.getLong(1) })
    }

    @Test
    fun `a time in the future is clipped to the moment the article is first seen`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("f", at = now + 365 * DAY), item("none", at = null))))

        assertEquals(now, publishedAt(articleIdOf("f")))
        assertEquals(now, publishedAt(articleIdOf("none")))
    }

    @Test
    fun `the same address in two feeds is one article, listed by both, whole from the first, and stays read`() =
        runBlocking {
            val first = feed("https://a.example/rss")
            val second = feed("https://b.example/rss")
            val fromB = listOf(item("b-9", title = "From B", url = "$STORY#top", image = "https://img.example/b.jpg"))
            load(first, fresh(listOf(item("a-1", title = "From A", url = "$STORY?utm_source=a"))))
            load(second, fresh(fromB))

            val article = articleIdOf("From A")
            assertEquals(listOf(first, second), feedsOf(article))
            assertEquals(Triple("From A", "$STORY?utm_source=a", null), shown(article))
            load(first, fresh(listOf(item("a-1", title = "From A again", url = STORY))))
            load(second, fresh(fromB))
            assertEquals(Triple("From A again", STORY, null), shown(article))
            read(article)
            load(first, fresh(listOf(item("a-1", title = "From A at last", url = STORY))))
            assertNotNull(readAt(article))
            assertEquals(setOf("From A at last"), articleTitles())
        }

    @Test
    fun `an article the source added first lists later than another is whole from it, a read one too`() = runBlocking {
        val first = feed("https://a.example/rss")
        val second = feed("https://b.example/rss")
        val old = "https://site.example/old"
        val fromB = listOf(item("b-1", title = "From B", url = "$STORY#b"), item("b-2", title = "B", url = old))
        load(second, fresh(fromB))
        val article = articleIdOf("From B")
        val readOne = articleIdOf("B")
        read(readOne)

        load(first, fresh(listOf(item("a-1", title = "From A", url = "$STORY#a"), item("a-2", title = "A", url = old))))

        assertEquals(Triple("From A", "$STORY#a", null), shown(article))
        assertEquals(Triple("A", old, null), shown(readOne))
        assertNotNull(readAt(readOne))
    }

    @Test
    fun `removing the source an article is from hands it whole to the next one, whose document is read again`() =
        runBlocking {
            val first = feed("https://a.example/rss")
            val second = feed("https://b.example/rss")
            val other = feed("https://c.example/rss")
            val old = "https://site.example/old"
            val fromA = listOf(item("a-1", title = "From A", url = STORY), item("a-2", title = "A", url = old))
            val fromB = listOf(item("b-1", title = "From B", url = "$STORY#b"), item("b-2", title = "B", url = old))
            load(first, fresh(fromA))
            load(second, fresh(fromB, etag = "b", fingerprint = "b"))
            load(other, fresh(listOf(item("c-1")), etag = "c", fingerprint = "c"))
            val readOne = articleIdOf("A")
            read(readOne)

            store.remove(first)

            val feed = dao.feed(second)!!
            assertEquals(null to null, feed.etag to feed.fingerprint)
            assertEquals("c", dao.feed(other)!!.etag)
            load(second, fresh(fromB))
            assertEquals(Triple("From B", "$STORY#b", null), shown(articleIdOf("From B")))
            assertEquals(Triple("B", old, null), shown(readOne))
            assertNotNull(readAt(readOne))
        }

    @Test
    fun `an item past a new feed's first 20 is shown by another feed that lists it among its own`() = runBlocking {
        val all = feed("https://a.example/rss")
        val topic = feed("https://b.example/rss")
        val items = (1..30).map { item("i$it", at = now - it * HOUR) }
        load(all, fresh(items))

        load(topic, fresh(listOf(items[4], items[24])))

        assertEquals((1..20).map { "i$it" }.toSet() + "i25", articleTitles())
        assertEquals(listOf(topic), feedsOf(articleIdOf("i25")))
        load(all, fresh(items))
        assertEquals(21, articleTitles().size)
    }

    @Test
    fun `items of one time are listed as the document has them, and the last of them go over the limit`() =
        runBlocking {
            val feed = feed("https://a.example/rss")
            load(feed, fresh(listOf(item("first", at = now - DAY))))
            val items = (1..201).map { item("n$it", at = null) }

            val added = load(feed, fresh(items)).addedArticles

            val listed = db.query(ReaderSql.UNREAD_KEYS_NEWEST, mapOf("feedId" to null, "upTo" to Long.MAX_VALUE)) {
                it.getLong("id")
            }
            assertEquals((1..200).map { articleIdOf("n$it") }, listed)
            assertEquals(listed, added)
        }

    @Test
    fun `an address that went with a read article is not new in another feed`() = runBlocking {
        val first = feed("https://a.example/rss")
        val second = feed("https://b.example/rss")
        load(first, fresh(listOf(item("a-1", url = "https://site.example/story"))))
        read(articleIdOf("a-1"))
        store.sweep(now, ZONE)
        now += DAY
        store.sweep(now, ZONE)

        load(second, fresh(listOf(item("b-1", url = "https://site.example/story"))))

        assertTrue(articleTitles().isEmpty())
        assertEquals(listOf("b-1" to null), entries(second).map { it.first to it.second })
    }

    @Test
    fun `an address a document repeats under other titles merges with nothing`() = runBlocking {
        val first = feed("https://a.example/rss")
        val second = feed("https://b.example/rss")
        load(first, fresh(listOf(item("home", url = "https://site.example/"))))
        // The parser gives no urlKey to an address its document shares among items of other titles.
        load(second, fresh(listOf(item("one", url = "https://site.example/").copy(urlKey = null))))

        assertEquals(setOf("home", "one"), articleTitles())
    }

    @Test
    fun `a story the parsed document lists twice is one article with both entries`() = runBlocking {
        val feed = feed("https://a.example/rss")
        val at = rfc822(now - HOUR)
        val twins = listOf("s#0", "s#2").map { rssItem(it, "Story", "https://site.example/s", at) }

        load(feed, parsed(*twins.toTypedArray()))

        assertEquals(1, db.query("SELECT id FROM article") { it.getLong(1) }.size)
        val article = articleIdOf("Story")
        assertEquals(listOf("s#0" to article, "s#2" to article), entries(feed))
    }

    @Test
    fun `a daily item under one address and title shows each day, though the last one was read`() = runBlocking {
        val feed = feed("https://a.example/rss")
        val yesterday = rssItem("d1", "Weather", "https://site.example/weather", rfc822(now - DAY))
        load(feed, parsed(yesterday))
        read(articleIdOf("Weather"))

        load(feed, parsed(rssItem("d2", "Weather", "https://site.example/weather", rfc822(now - HOUR)), yesterday))

        val unread = db.query("SELECT id FROM article WHERE readAt IS NULL") { it.getLong(1) }
        assertEquals(1, unread.size)
        assertEquals(unread.single(), entries(feed).toMap()["d2"])
    }

    @Test
    fun `removing a source keeps the articles another source lists and returns the images of the rest`() = runBlocking {
        val first = feed("https://a.example/rss")
        val second = feed("https://b.example/rss")
        val own = item("own", image = "https://img.example/own.jpg")
        load(first, fresh(listOf(item("shared", url = "https://site.example/s"), own)))
        load(second, fresh(listOf(item("b-shared", title = "shared", url = "https://site.example/s"))))

        val images = store.remove(first)

        assertEquals(listOf("https://img.example/own.jpg"), images)
        assertEquals(setOf("shared"), articleTitles())
        assertEquals(listOf(second), feedsOf(articleIdOf("shared")))
    }

    @Test
    fun `a declared big picture counts as the article is stored, a measured one only from the next load`() =
        runBlocking {
            val feed = feed("https://a.example/rss")
            load(
                feed,
                fresh(
                    listOf(
                        pictured("declared", "https://img.example/d-s.jpg", "https://img.example/d-l.jpg"),
                        item("wide", image = "https://img.example/wide.jpg"),
                        item("narrow", image = "https://img.example/narrow.jpg"),
                        item("moved", image = "https://img.example/moved.jpg"),
                    ),
                ),
            )
            assertEquals(setOf("declared"), bigTitles())
            measured("wide", "https://img.example/wide.jpg", 670)
            measured("narrow", "https://img.example/narrow.jpg", 240)
            // Measured from a thumbnail the article no longer has by the time the load comes.
            measured("moved", "https://img.example/old.jpg", 1600)

            // The list on screen keeps its cards until a load changes it anyway.
            assertEquals(setOf("declared"), bigTitles())
            store.sweep(now, ZONE)

            assertEquals(setOf("declared", "wide"), bigTitles())
            assertEquals(670L, column(articleIdOf("wide"), "imageWidth"))
            assertEquals(240L, column(articleIdOf("narrow"), "imageWidth"))
            assertNull(column(articleIdOf("moved"), "imageWidth"))
            assertEquals(listOf(0L), db.query("SELECT COUNT(*) FROM image_size") { it.getLong(1) })
        }

    @Test
    fun `a new thumbnail drops the old one's measured size, and the big card goes with it`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("x", image = "https://img.example/x.jpg"))))
        measured("x", "https://img.example/x.jpg", 900)
        store.sweep(now, ZONE)
        load(feed, fresh(listOf(item("x", image = "https://img.example/x.jpg"))))
        assertEquals(setOf("x"), bigTitles())

        load(feed, fresh(listOf(item("x", image = "https://img.example/x-new.jpg"))))

        assertEquals(emptySet<String>(), bigTitles())
        assertNull(column(articleIdOf("x"), "imageWidth"))
    }

    @Test
    fun `both pictures leave with their article, over the cap, expired and with their source`() = runBlocking {
        fun pictures(key: String, at: Long = now - HOUR) =
            pictured(key, "https://img.example/$key-s.jpg", "https://img.example/$key-l.jpg", at)
        fun both(key: String) = listOf("https://img.example/$key-s.jpg", "https://img.example/$key-l.jpg")
        val expiring = feed("https://a.example/rss")
        load(expiring, fresh(listOf(pictures("old"))))
        read(articleIdOf("old"))
        store.sweep(now, ZONE)
        now += DAY

        assertEquals(both("old"), store.sweep(now, ZONE))
        val capped = feed("https://b.example/rss")
        val oldest = pictures("capped", at = now - 1000 * HOUR)
        load(capped, fresh(listOf(oldest)))
        val over = load(capped, fresh((1..200).map { item("n$it", at = now - it * HOUR) } + oldest))
        assertEquals(both("capped"), over.removedImages)
        val removed = feed("https://c.example/rss")
        load(removed, fresh(listOf(pictures("own"))))
        assertEquals(both("own"), store.remove(removed))
    }

    @Test
    fun `a feed holds at most 200 unread, the oldest over it go and their keys stay`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("first", at = now - 1000 * HOUR))))
        val items = (1..205).map { item("n$it", at = now - it * HOUR) }

        val result = load(feed, fresh(items + item("first", at = now - 1000 * HOUR)))

        assertEquals(ReaderRules.UNREAD_CAP, articleTitles().size)
        assertTrue("first" !in articleTitles() && "n205" !in articleTitles())
        assertEquals(200, result.addedArticles.size)
        assertEquals(206, entries(feed).size)
    }

    @Test
    fun `a partial load keeps the validators and the fingerprint, a complete one replaces them`() = runBlocking {
        val feed = feed("https://a.example/rss")
        load(feed, fresh(listOf(item("a")), etag = "e1", fingerprint = "f1"))
        load(feed, fresh(listOf(item("b")), complete = false, etag = "e2", fingerprint = null))

        val stored = dao.feed(feed)!!
        assertEquals(FeedStatus.PARTIAL, stored.status)
        assertEquals("e1", stored.etag)
        assertEquals("f1", stored.fingerprint)
        assertEquals(setOf("a", "b"), articleTitles())
    }

    @Test
    fun `gone, a wait and a permanent move are written to the source, a move onto another source is not`() =
        runBlocking {
            val feed = feed("https://a.example/rss")
            val other = feed("https://b.example/rss")
            load(feed, FetchOutcome.Gone)
            assertTrue(dao.feed(feed)!!.gone)
            load(feed, FetchOutcome.RetryLater(429, now + HOUR))
            assertEquals(now + HOUR, dao.feed(feed)!!.retryNotBefore)
            load(feed, FetchOutcome.Unchanged("https://b.example/rss"))
            assertEquals("https://a.example/rss", dao.feed(feed)!!.url)
            load(feed, FetchOutcome.Unchanged("https://a.example/feed"))

            val moved = dao.feed(feed)!!
            assertEquals("https://a.example/feed", moved.url)
            assertTrue(!moved.gone && moved.retryNotBefore == null && moved.status == FeedStatus.OK)
            assertEquals("https://b.example/rss", dao.feed(other)!!.url)
        }

    @Test
    fun `sources are added once each, up to 500`() = runBlocking {
        assertTrue(store.add(NewSource("https://a.example/rss", "A", null), now) is AddResult.Added)
        assertTrue(store.add(NewSource("https://a.example/rss", "A", null), now) is AddResult.Known)
        val added = store.addAll((1..600).map { NewSource("https://s$it.example/rss", null, null) }, now)

        assertEquals(499, added.size)
        assertEquals(AddResult.Full, store.add(NewSource("https://late.example/rss", null, null), now))
    }

    @Test
    fun `a source moves among the others, kept within them, and a new one goes last`() = runBlocking {
        val a = feed("https://a.example/rss")
        val b = feed("https://b.example/rss")
        val c = feed("https://c.example/rss")
        assertEquals(listOf(a, b, c), order())

        store.move(c, 0)
        assertEquals(listOf(c, a, b), order())
        store.move(c, 99)
        assertEquals(listOf(a, b, c), order())
        store.move(b, -1)
        assertEquals(listOf(b, a, c), order())
        store.move(feedId = 999, to = 0)
        assertEquals(listOf(b, a, c), order())

        store.remove(a)
        val d = feed("https://d.example/rss")
        assertEquals(listOf(b, c, d), order())
        store.move(d, 1)
        assertEquals(listOf(b, d, c), order())
        assertEquals(listOf(0, 1, 2), dao.feeds().map { it.position })
    }

    @Test
    fun `sources from before they had an order keep the one they were added in, and move from there`() = runBlocking {
        val ids = listOf("a", "b", "c").map { feed("https://$it.example/rss") }
        ids.forEach { dao.setFeedPosition(it, 0) }
        assertEquals(ids, order())

        store.move(ids[2], 1)
        assertEquals(listOf(ids[0], ids[2], ids[1]), order())
    }

    private suspend fun order(): List<Long> = dao.feeds().map { it.id }

    private suspend fun feed(url: String): Long = (store.add(NewSource(url, null, null), now) as AddResult.Added).feedId

    private suspend fun load(feed: Long, outcome: FetchOutcome): RecordResult = store.record(feed, outcome, now)

    private fun fresh(
        items: List<ParsedItem>,
        complete: Boolean = true,
        etag: String? = null,
        fingerprint: String? = null,
    ) = FetchOutcome.Fresh(
        ParsedFeed(FeedFormat.RSS, "Feed", null, items, items.map { it.key }.toSet(), complete),
        etag = etag,
        lastModified = null,
        fingerprint = fingerprint,
        movedTo = null,
    )

    private fun item(
        key: String,
        title: String = key,
        url: String? = "https://site.example/$key",
        at: Long? = now - HOUR,
        image: String? = null,
    ) = ParsedItem(key, url, url?.let { ReaderUrls.urlKey(it.toHttpUrl()) }, title, null, image, at)

    private fun pictured(key: String, image: String, big: String, at: Long = now - HOUR) =
        item(key, at = at, image = image).copy(bigImageUrl = big)

    private fun parsed(vararg items: String): FetchOutcome.Fresh {
        val document = "<rss version=\"2.0\"><channel>${items.joinToString("")}</channel></rss>"
        val parse = FeedParser(testParsers, testSlots)
            .parse(XmlBytes.of(document.byteInputStream()), "https://a.example/rss".toHttpUrl(), now)
        return FetchOutcome.Fresh((parse as FeedParse.Feed).feed, null, null, null, null)
    }

    private fun rssItem(key: String, title: String, url: String, at: String) =
        "<item><guid>$key</guid><title>$title</title><link>$url</link><pubDate>$at</pubDate></item>"

    private fun rfc822(millis: Long): String =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC))

    private fun read(article: Long) {
        db.execute(ReaderSql.SET_STATE, mapOf("id" to article, "readAt" to now, "sweptAt" to null))
    }

    private fun articleTitles(): Set<String> = db.query("SELECT title FROM article") { it.getString(1) }.toSet()

    // As the list's keys read the flag.
    private fun bigTitles(): Set<String> {
        val big = db.query(ReaderSql.UNREAD_KEYS_OLDEST, mapOf("feedId" to null, "upTo" to Long.MAX_VALUE)) {
            it.getLong("id") to it.getLong("bigImage")
        }
            .filter { it.second == 1L }
            .map { it.first }
            .toSet()
        return db.query("SELECT id, title FROM article") { it.getLong(1) to it.getString(2) }
            .filter { it.first in big }
            .map { it.second }
            .toSet()
    }

    private fun measured(title: String, url: String, width: Int) {
        db.execute(
            ReaderSql.SAVE_IMAGE_SIZE,
            mapOf("articleId" to articleIdOf(title), "url" to url, "width" to width, "height" to width / 2),
        )
    }

    private fun articleIdOf(title: String): Long =
        db.query("SELECT id FROM article WHERE title = :title", mapOf("title" to title)) { it.getLong(1) }.single()

    private fun entries(feed: Long): List<Pair<String, Long?>> =
        db.query("SELECT itemKey, articleId FROM entry WHERE feedId = :feed ORDER BY itemKey", mapOf("feed" to feed)) {
            it.getString(1) to it.long("articleId")
        }

    private fun absentSince(feed: Long, key: String): Long? = db.query(
        "SELECT absentSince FROM entry WHERE feedId = :feed AND itemKey = :key",
        mapOf("feed" to feed, "key" to key),
    ) { it.long("absentSince") }.single()

    private fun feedsOf(article: Long): List<Long> =
        db.query("SELECT feedId FROM entry WHERE articleId = :id ORDER BY feedId", mapOf("id" to article)) {
            it.getLong(1)
        }

    private fun shown(article: Long): Triple<String, String?, String?> =
        db.query("SELECT title, url, imageUrl FROM article WHERE id = :id", mapOf("id" to article)) {
            Triple(it.getString(1), it.getString(2), it.getString(3))
        }.single()

    private fun sweptAt(article: Long): Long? = column(article, "sweptAt")

    private fun readAt(article: Long): Long? = column(article, "readAt")

    private fun publishedAt(article: Long): Long? = column(article, "publishedAt")

    private fun column(article: Long, name: String): Long? =
        db.query("SELECT $name FROM article WHERE id = :id", mapOf("id" to article)) { it.long(name) }.single()

    private companion object {

        const val HOUR = 60L * 60 * 1000

        const val DAY = 24 * HOUR

        const val STORY = "https://site.example/story"

        val ZONE: ZoneId = ZoneId.of("Europe/Prague")
    }
}
