package app.cue.launcher.data.reader.db

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderDatabaseSqlTest {

    private val db = ReaderSqlite()

    @AfterEach
    fun close() = db.close()

    @Test
    fun `Room generated an automatic migration for every version step`() {
        (1 until READER_DATABASE_VERSION).forEach { from ->
            Class.forName("app.cue.launcher.data.reader.db.ReaderDatabase_AutoMigration_${from}_${from + 1}_Impl")
        }
    }

    @Test
    fun `the unread list runs on its index in both directions, with or without a source, and sorts nothing itself`() {
        val keyQueries = setOf(ReaderSql.UNREAD_KEYS_OLDEST, ReaderSql.UNREAD_KEYS_NEWEST)
        val queries = listOf(
            ReaderSql.UNREAD_KEYS_OLDEST,
            ReaderSql.UNREAD_KEYS_NEWEST,
            ReaderSql.UNREAD_FIRST_OLDEST,
            ReaderSql.UNREAD_FIRST_NEWEST,
        )
        queries.forEach { sql ->
            listOf(null, 7L).forEach { feedId ->
                val plan = db.plan(sql, mapOf("feedId" to feedId, "upTo" to ALL, "limit" to 20))
                println("$sql [feedId=$feedId]\n  ${plan.joinToString("\n  ")}")

                assertTrue(plan.any { "INDEX $LIST_INDEX (sweptAt=?)" in it }) { "$plan" }
                // The keys follow every write, so they are read from the index alone, never the rows.
                if (sql in keyQueries) assertTrue(plan.any { "COVERING INDEX $LIST_INDEX" in it }) { "$plan" }
                assertTrue(plan.none { "TEMP B-TREE" in it }) { "$plan" }
                val entryReads = plan.filter { it.contains(" e ") || it.endsWith(" e") }
                assertTrue(entryReads.all { "index_entry_articleId_feedId" in it }) { "$plan" }
            }
        }
    }

    @Test
    fun `a window of the list, the read list, the counts and the cap read through indexes`() {
        val plans = mapOf(
            ReaderSql.ARTICLE_ROWS to mapOf("ids" to listOf(1L, 2L, 3L)),
            ReaderSql.READ_KEYS to mapOf("feedId" to null, "from" to 0L, "to" to 1L, "upTo" to ALL),
            ReaderSql.UNREAD_COUNTS to mapOf("upTo" to ALL),
            ReaderSql.OVER_CAP_ARTICLES to mapOf("feedId" to 1L, "cap" to 200),
            ReaderSql.ARTICLES_BY_URL_KEY to mapOf("urlKeys" to listOf("a", "b")),
            ReaderSql.KEY_ONLY_URL_KEYS to mapOf("urlKeys" to listOf("a", "b")),
            ReaderSql.ENTRIES_OF to mapOf("feedId" to 1L),
            ReaderSql.UNDO_MARK to mapOf("at" to 1L),
        ).mapValues { (sql, args) -> db.plan(sql, args) }
        plans.forEach { (sql, plan) -> println("$sql\n  ${plan.joinToString("\n  ")}") }

        assertTrue(plans.getValue(ReaderSql.ARTICLE_ROWS).any { "INTEGER PRIMARY KEY" in it })
        assertTrue(plans.getValue(ReaderSql.READ_KEYS).any { "index_article_readAt" in it })
        assertTrue(plans.getValue(ReaderSql.ARTICLES_BY_URL_KEY).any { "index_article_urlKey" in it })
        assertTrue(plans.getValue(ReaderSql.KEY_ONLY_URL_KEYS).any { "index_entry_urlKey" in it })
        assertTrue(plans.getValue(ReaderSql.ENTRIES_OF).any { "sqlite_autoindex_entry_1" in it })
        assertTrue(plans.getValue(ReaderSql.UNDO_MARK).any { "index_article_readAt" in it })
        plans.values.flatten().filter { it.startsWith("SCAN") }.forEach { scan ->
            assertTrue("SCAN e" in scan || "USING" in scan) { "a full scan: $scan" }
        }
    }

    @Test
    fun `the unread list keeps what was read until the sweep, the read list holds today, a source filters both`() {
        val a = feed("https://a.example/")
        val b = feed("https://b.example/")
        val old = article("old", published = 10, readAt = null)
        val read = article("read", published = 20, readAt = TODAY + 5)
        val archived = article("archived", published = 30, readAt = TODAY + 6, sweptAt = TODAY + 7)
        val yesterday = article("yesterday", published = 40, readAt = TODAY - 5, sweptAt = TODAY - 4)
        val other = article("other", published = 5, readAt = null)
        listOf(old, read, archived, yesterday).forEach { entry(a, it) }
        entry(b, other)
        entry(b, old)

        assertEquals(listOf(other, old, read), keys(ReaderSql.UNREAD_KEYS_OLDEST, null))
        assertEquals(listOf(read, old, other), keys(ReaderSql.UNREAD_KEYS_NEWEST, null))
        assertEquals(listOf(other, old), keys(ReaderSql.UNREAD_KEYS_OLDEST, b))
        // What was read last comes first.
        assertEquals(listOf(archived, read), keys(ReaderSql.READ_KEYS, null, TODAY, TODAY + DAY))
        assertEquals(emptyList<Long>(), keys(ReaderSql.READ_KEYS, b, TODAY, TODAY + DAY))
    }

    @Test
    fun `what a load holds back is in no list and no count, and no mark reaches it`() {
        val a = feed("https://a.example/")
        val shown = article("shown", published = TODAY + 2, readAt = null)
        val held = article("held", published = TODAY + 1, readAt = null)
        listOf(shown, held).forEach { entry(a, it) }
        val upTo = mapOf("feedId" to null, "upTo" to shown)

        assertEquals(listOf(shown), keys(ReaderSql.UNREAD_KEYS_OLDEST, null, upTo = shown))
        assertEquals(listOf(held, shown), keys(ReaderSql.UNREAD_KEYS_OLDEST, null))
        assertEquals(mapOf(a to 1, null to 1), counts(upTo = shown))
        assertEquals(mapOf(a to 2, null to 2), counts())

        val day = mapOf("from" to TODAY, "to" to TODAY + DAY)
        assertEquals(1, db.execute(ReaderSql.MARK_DAY_READ, upTo + day + ("at" to TODAY + 100)))
        db.execute(ReaderSql.UNDO_MARK, mapOf("at" to TODAY + 100))
        assertEquals(1, db.execute(ReaderSql.MARK_ALL_READ, upTo + ("at" to TODAY + 101)))
        assertEquals(mapOf(shown to TODAY + 101, held to null), readAts())
        assertEquals(listOf(0), db.query(ReaderSql.HAS_UNREAD, upTo) { it.getInt(1) })
    }

    @Test
    fun `a card names the first added of the feeds that list it, and the counts are per feed`() {
        val a = feed("https://a.example/")
        val b = feed("https://b.example/")
        val shared = article("shared", published = 1, readAt = null)
        val done = article("done", published = 2, readAt = TODAY)
        val own = article("own", published = 3, readAt = null)
        entry(b, shared)
        entry(a, shared)
        entry(a, done)
        entry(a, own)
        // The same article under a second key of the same feed, as a feed that lists it twice leaves it.
        db.insert("INSERT INTO entry (feedId, itemKey, articleId) VALUES (?, ?, ?)", listOf(a, "again", own))

        val row = db.query(ReaderSql.ARTICLE_ROWS, mapOf("ids" to listOf(shared))) { it.getLong("feedId") }.single()

        assertEquals(a, row)
        // All counts each unread article once, though two sources list one of them: 2, not 3.
        assertEquals(mapOf(a to 2, b to 1, null to 2), counts())
    }

    @Test
    fun `mark all marks what the source filter shows, and its undo exactly that batch`() {
        val a = feed("https://a.example/")
        val b = feed("https://b.example/")
        val one = article("one", published = 1, readAt = null)
        val two = article("two", published = 2, readAt = null)
        val earlier = article("earlier", published = 3, readAt = TODAY)
        entry(a, one)
        entry(b, two)
        entry(a, earlier)

        val marked = db.execute(ReaderSql.MARK_ALL_READ, mapOf("feedId" to a, "upTo" to ALL, "at" to TODAY + 100))
        db.execute(ReaderSql.SET_STATE, mapOf("id" to two, "readAt" to TODAY + 101, "sweptAt" to null))
        db.execute(ReaderSql.UNDO_MARK, mapOf("at" to TODAY + 100))

        assertEquals(1, marked)
        assertEquals(mapOf(one to null, two to TODAY + 101, earlier to TODAY), readAts())
    }

    @Test
    fun `mark day marks the day's unread the source filter shows, loaded or not, and its undo that batch whole`() {
        val a = feed("https://a.example/")
        val b = feed("https://b.example/")
        val before = article("before", published = TODAY - 1, readAt = null)
        val first = article("first", published = TODAY, readAt = null)
        val last = article("last", published = TODAY + DAY - 1, readAt = null)
        val other = article("other", published = TODAY + 10, readAt = null)
        val earlier = article("earlier", published = TODAY + 20, readAt = TODAY + 5)
        val archived = article("archived", published = TODAY + 30, readAt = TODAY + 6, sweptAt = TODAY + 7)
        val after = article("after", published = TODAY + DAY, readAt = null)
        listOf(before, first, last, earlier, archived, after).forEach { entry(a, it) }
        entry(b, other)
        fun markDay(feedId: Long?, at: Long) = db.execute(
            ReaderSql.MARK_DAY_READ,
            mapOf("feedId" to feedId, "from" to TODAY, "to" to TODAY + DAY, "upTo" to ALL, "at" to at),
        )

        assertEquals(2, markDay(a, TODAY + 100))
        assertEquals(1, markDay(null, TODAY + 101))
        db.execute(ReaderSql.SET_STATE, mapOf("id" to before, "readAt" to TODAY + 102, "sweptAt" to null))
        db.execute(ReaderSql.UNDO_MARK, mapOf("at" to TODAY + 100))

        assertEquals(
            mapOf(
                before to TODAY + 102, first to null, last to null, other to TODAY + 101,
                earlier to TODAY + 5, archived to TODAY + 6, after to null,
            ),
            readAts(),
        )
        val plan = db.plan(
            ReaderSql.MARK_DAY_READ,
            mapOf("feedId" to a, "from" to 0L, "to" to 1L, "upTo" to ALL, "at" to 2L),
        )
        println("${ReaderSql.MARK_DAY_READ}\n  ${plan.joinToString("\n  ")}")
        assertTrue(plan.any { LIST_INDEX in it }) { "$plan" }
    }

    @Test
    fun `the list's keys say which articles are read, have a picture and may carry the big card`() {
        val a = feed("https://a.example/")
        val unread = article("unread", published = 1, readAt = null, image = "https://a.example/1.jpg")
        val read = article("read", published = 2, readAt = TODAY)
        val big = article("big", published = 3, readAt = null, image = "https://a.example/3.jpg")
        db.execute("UPDATE article SET bigImage = 1 WHERE id = :id", mapOf("id" to big))
        listOf(unread, read, big).forEach { entry(a, it) }

        val keys = db.query(ReaderSql.UNREAD_KEYS_OLDEST, mapOf("feedId" to null, "upTo" to ALL)) {
            listOf(it.getLong("id"), it.getLong("read"), it.getLong("hasImage"), it.getLong("bigImage"))
        }

        assertEquals(listOf(listOf(unread, 0L, 1L, 0L), listOf(read, 1L, 0L, 0L), listOf(big, 0L, 1L, 1L)), keys)
    }

    @Test
    fun `a card still to be measured is an unswept one with a thumbnail, no declared big picture and no size`() {
        val a = feed("https://a.example/")
        val waiting = article("waiting", published = 1, readAt = null, image = "https://a.example/1.jpg")
        val measured = article("measured", published = 2, readAt = null, image = "https://a.example/2.jpg")
        val declared = article("declared", published = 3, readAt = null, image = "https://a.example/3.jpg")
        val bare = article("bare", published = 4, readAt = null)
        val swept = article("swept", 5, readAt = TODAY, sweptAt = TODAY + 1, image = "https://a.example/5.jpg")
        db.execute("UPDATE article SET imageWidth = 240 WHERE id = :id", mapOf("id" to measured))
        db.execute(
            "UPDATE article SET bigImageUrl = :url WHERE id = :id",
            mapOf("id" to declared, "url" to "https://a.example/3-l.jpg"),
        )
        val all = listOf(waiting, measured, declared, bare, swept)
        all.forEach { entry(a, it) }

        val measure = db.query(ReaderSql.ARTICLE_ROWS, mapOf("ids" to all)) {
            it.getLong("id") to (it.getInt("measure") == 1)
        }.toMap()

        assertEquals(all.associateWith { it == waiting }, measure)
    }

    @Test
    fun `there is something to mark as read exactly while mark all would mark it, found through an index`() {
        val a = feed("https://a.example/")
        val b = feed("https://b.example/")
        val one = article("one", published = 1, readAt = null)
        val archived = article("archived", published = 2, readAt = TODAY, sweptAt = TODAY + 1)
        entry(a, one)
        entry(b, archived)
        fun hasUnread(feedId: Long?) =
            db.query(ReaderSql.HAS_UNREAD, mapOf("feedId" to feedId, "upTo" to ALL)) { it.getInt(1) == 1 }.single()

        assertTrue(hasUnread(null))
        assertTrue(hasUnread(a))
        assertEquals(false, hasUnread(b))
        db.execute(ReaderSql.MARK_ALL_READ, mapOf("feedId" to null, "upTo" to ALL, "at" to TODAY + 100))
        assertEquals(false, hasUnread(null))
        listOf(null, a).forEach { feedId ->
            val plan = db.plan(ReaderSql.HAS_UNREAD, mapOf("feedId" to feedId, "upTo" to ALL))
            println("${ReaderSql.HAS_UNREAD} [feedId=$feedId]\n  ${plan.joinToString("\n  ")}")
            assertTrue(plan.any { it.startsWith("SEARCH a USING") }) { "$plan" }
        }
    }

    @Test
    fun `a removed source sets the source filter back to all sources`() {
        val a = feed("https://a.example/")
        db.execute(
            "INSERT INTO prefs (id, sortOrder, statusFilter, sourceFeedId) VALUES (0, 'NEWEST_FIRST', 'READ', :a)",
            mapOf("a" to a),
        )

        db.execute(ReaderSql.DELETE_FEED, mapOf("id" to a))

        assertEquals(listOf<Long?>(null), db.query(ReaderSql.PREFS) { it.long("sourceFeedId") })
    }

    private fun feed(url: String): Long = db.insert(
        "INSERT INTO feed (url, status, gone, addedAt) VALUES (?, 'NEW', 0, 0)",
        listOf(url),
    )

    private fun article(
        title: String,
        published: Long,
        readAt: Long?,
        sweptAt: Long? = null,
        image: String? = null,
    ): Long = db.insert(
        "INSERT INTO article (title, imageUrl, publishedAt, firstSeenAt, readAt, sweptAt) VALUES (?, ?, ?, 0, ?, ?)",
        listOf(title, image, published, readAt, sweptAt),
    )

    private fun entry(feed: Long, article: Long) {
        db.insert("INSERT INTO entry (feedId, itemKey, articleId) VALUES (?, ?, ?)", listOf(feed, "k$article", article))
    }

    private fun keys(sql: String, feedId: Long?, from: Long = 0, to: Long = 0, upTo: Long = ALL): List<Long> =
        db.query(sql, mapOf("feedId" to feedId, "from" to from, "to" to to, "upTo" to upTo)) { it.getLong("id") }

    private fun counts(upTo: Long = ALL): Map<Long?, Int> =
        db.query(ReaderSql.UNREAD_COUNTS, mapOf("upTo" to upTo)) { it.long("feedId") to it.getInt("count") }.toMap()

    private fun readAts(): Map<Long, Long?> =
        db.query("SELECT id, readAt FROM article") { it.getLong(1) to it.long("readAt") }.toMap()

    private companion object {

        const val LIST_INDEX = "index_article_sweptAt_publishedAt_id_readAt_imageUrl_bigImage"

        // No load holds anything back.
        const val ALL = Long.MAX_VALUE

        const val TODAY = 1_000_000L

        const val DAY = 86_400_000L
    }
}
