package app.cue.launcher.data.reader.backup

import app.cue.launcher.data.reader.FakeClock
import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderTabConfig
import app.cue.launcher.data.reader.SiteData
import app.cue.launcher.data.reader.db.JdbcLoadDao
import app.cue.launcher.data.reader.db.JdbcTransactions
import app.cue.launcher.data.reader.db.ReaderSqlite
import app.cue.launcher.data.reader.feed.FeedFormat
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.ParsedItem
import app.cue.launcher.data.reader.load.AddResult
import app.cue.launcher.data.reader.load.NewSource
import app.cue.launcher.data.reader.load.ReaderStore
import app.cue.launcher.data.reader.net.FetchOutcome
import app.cue.launcher.data.reader.tabs.JdbcTabDao
import app.cue.launcher.data.reader.tabs.ReaderTabs
import app.cue.launcher.data.reader.tabs.TabAdd
import app.cue.launcher.data.scenario.ReaderCheck
import app.cue.launcher.data.scenario.checkReaderConfig
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// A restore's replacing of the sources and tabs, on reader.db's own statements.
class ReaderBackupTest {

    private val db = ReaderSqlite()

    private val transactions = JdbcTransactions(db)

    private val dao = JdbcLoadDao(db)

    private val store = ReaderStore(dao, transactions)

    private val tabs = ReaderTabs(JdbcTabDao(db), transactions)

    private val clock = FakeClock(NOW)

    private val backup = ReaderBackup(dao, JdbcTabDao(db), transactions, clock)

    @AfterEach
    fun close() = db.close()

    @Test
    fun `a source the file names again keeps its articles, the others go with theirs, a new one has none`() =
        runBlocking {
            val kept = source("https://kept.example/feed")
            val gone = source("https://gone.example/feed")
            load(kept, "k1", "k2")
            load(gone, "g1")
            read("k1")

            backup.replace(
                ReaderConfig(
                    enabled = true,
                    feeds = listOf(
                        ReaderFeedConfig("https://new.example/rss", title = "New", siteUrl = "https://new.example/"),
                        ReaderFeedConfig("https://kept.example/feed", name = "Mine"),
                    ),
                ),
            )

            val feeds = dao.feeds()
            // The file's order.
            assertEquals(listOf("https://new.example/rss", "https://kept.example/feed"), feeds.map { it.url })
            assertEquals(kept, feeds.last().id)
            assertEquals("Mine", feeds.last().name)
            assertEquals(setOf("k1", "k2"), titles())
            assertEquals(NOW, readAt("k1"))
            val new = feeds.first()
            assertEquals("New", new.title)
            assertEquals("https://new.example/", new.siteUrl)
            assertNull(new.completedAt)
            assertEquals(0, entriesOf(new.id))
        }

    @Test
    fun `a source named again without its own name loses the rename, and a blank name is none`() = runBlocking {
        val renamed = source("https://a.example/feed")
        db.execute("UPDATE feed SET name = 'Old name', title = 'Feed title' WHERE id = :id", mapOf("id" to renamed))

        backup.replace(ReaderConfig(true, feeds = listOf(ReaderFeedConfig("https://a.example/feed", name = "  "))))

        val feed = dao.feeds().single()
        assertNull(feed.name)
        assertEquals("Feed title", feed.title)
    }

    @Test
    fun `an article another kept source lists stays when its first source goes`() = runBlocking {
        val first = source("https://a.example/feed")
        val second = source("https://b.example/feed")
        load(first, "shared")
        load(second, "shared")

        val replaced = backup.replace(ReaderConfig(true, feeds = listOf(ReaderFeedConfig("https://b.example/feed"))))

        assertEquals(setOf("shared"), titles())
        assertTrue(replaced.removedImages.isEmpty())
    }

    @Test
    fun `the tabs become the file's list in its order, a kept one with its title`() = runBlocking {
        val news = (tabs.add("https://news.example.net/") as TabAdd.Added).id
        val live = (tabs.add("https://www.example.cz/") as TabAdd.Added).id
        db.execute("UPDATE tab SET title = 'Example News' WHERE id = :id", mapOf("id" to news))

        val replaced = backup.replace(
            ReaderConfig(
                enabled = true,
                tabs = listOf("https://example.com/", "https://news.example.net/").map(::ReaderTabConfig),
            ),
        )

        val now = tabs.all()
        assertEquals(listOf("https://example.com/", "https://news.example.net/"), now.map { it.url })
        assertEquals(listOf(0, 1), now.map { it.position })
        assertEquals(news, now.last().id)
        assertEquals("Example News", now.last().title)
        assertEquals(listOf(live), replaced.droppedTabs.map { it.id })
        assertEquals(now, replaced.tabs)
    }

    @Test
    fun `a tab takes the file's name, and one the file names without it loses its own`() = runBlocking {
        val news = (tabs.add("https://news.example.net/") as TabAdd.Added).id
        val live = (tabs.add("https://www.example.cz/") as TabAdd.Added).id
        db.execute("UPDATE tab SET name = 'News', title = 'Example News' WHERE id = :id", mapOf("id" to news))
        db.execute("UPDATE tab SET name = 'Old' WHERE id = :id", mapOf("id" to live))

        backup.replace(
            ReaderConfig(
                enabled = true,
                tabs = listOf(
                    ReaderTabConfig("https://news.example.net/"),
                    ReaderTabConfig("https://www.example.cz/", name = " Scores\n"),
                    ReaderTabConfig("https://example.com/", name = "Example"),
                    ReaderTabConfig("https://blank.example/", name = "   "),
                ),
            ),
        )

        val now = tabs.all()
        assertEquals(listOf(null, "Scores", "Example", null), now.map { it.name })
        assertEquals(listOf(news, live), now.take(2).map { it.id })
        assertEquals("Example News", now.first().title)
    }

    @Test
    fun `a tab's own name goes there and back, and a tab without one writes none`() = runBlocking {
        val config = ReaderConfig(
            tabs = listOf(ReaderTabConfig("https://z.example/", name = "Zed"), ReaderTabConfig("https://y.example/")),
        )
        backup.replace(config)

        val exported = backup.export()

        assertEquals(config, exported)
        assertNull(exported.tabs.last().name)
        assertTrue(ReaderTransfer.encode(exported).contains(""""name":"Zed""""))
        assertEquals(1, Regex(""""name"""").findAll(ReaderTransfer.encode(exported)).count())
    }

    @Test
    fun `names and titles that look like references come back as written, however often they go round`() =
        runBlocking {
            val config = ReaderConfig(
                feeds = listOf(ReaderFeedConfig("https://a.example/feed", title = "R&amp;D news", name = "Q&amp;A")),
                tabs = listOf(ReaderTabConfig("https://z.example/", name = "Tom &lt;3")),
            )
            backup.replace(config)
            val first = backup.export()
            backup.replace(ReaderTransfer.decode(ReaderTransfer.encode(first))!!)
            val second = backup.export()

            assertEquals(config, first)
            assertEquals(first, second)
            assertEquals("Q&amp;A", dao.feeds().single().name)
            assertEquals("Tom &lt;3", tabs.all().single().name)
        }

    @Test
    fun `a dropped tab's website is cleared only when no kept tab is on it`() = runBlocking {
        tabs.add("https://www.example.cz/")
        tabs.add("https://m.example.cz/zpravy")
        tabs.add("https://news.example.net/")
        tabs.add("https://www.example.co.uk/")
        tabs.add("https://news.example.co.uk/")

        val replaced = backup.replace(ReaderConfig(true, tabs = listOf(ReaderTabConfig("https://example.cz/"))))
        val cleared = SiteData.clearedByRestore(
            replaced.droppedTabs.map { it.url },
            replaced.tabs.map { it.url },
            registrable,
        )

        assertEquals(listOf("https://news.example.net/", "https://www.example.co.uk/"), cleared)
    }

    @Test
    fun `an empty reader part empties the reader`() = runBlocking {
        load(source("https://a.example/feed"), "a1")
        tabs.add("https://example.com/")

        val replaced = backup.replace(ReaderConfig(enabled = false))

        assertTrue(dao.feeds().isEmpty())
        assertTrue(titles().isEmpty())
        assertTrue(tabs.all().isEmpty())
        assertEquals(1, replaced.droppedTabs.size)
    }

    @Test
    fun `the export gives back what a replace took, in the reader's order`() = runBlocking {
        val config = ReaderConfig(
            feeds = listOf(
                ReaderFeedConfig("https://a.example/feed", title = "A", name = "Mine", siteUrl = "https://a.example/"),
                ReaderFeedConfig("https://b.example/feed"),
            ),
            tabs = listOf(ReaderTabConfig("https://z.example/"), ReaderTabConfig("https://y.example/")),
        )
        backup.replace(config)

        assertEquals(config, backup.export())
        store.move(dao.feeds().last().id, 0)
        assertEquals(config.feeds.reversed(), backup.export().feeds)
    }

    // The preview counts what the check let through, so the restore has to store exactly that.
    @Test
    fun `what the launcher's check lets through is stored one for one, in its form`() = runBlocking {
        val file = ReaderConfig(
            enabled = true,
            feeds = listOf(
                "https://a.example",
                "https://a.example/x",
                "https://a.example/x/",
                "https://A.example:8443/x",
                "https://a.example/%7Ex",
                "https://a.example/~x",
                "https://a.example/žluť?q=é",
                "https://[2001:DB8::0:1]/feed",
                "https://Příklad.CZ/feed",
            ).map(::ReaderFeedConfig),
            tabs = listOf("https://b.example", "https://b.example/?", "https://b.example/#top").map(::ReaderTabConfig),
        )
        val checked = (checkReaderConfig(file) as ReaderCheck.Valid).reader

        backup.replace(checked)

        assertEquals(checked.feeds.map { it.url }, dao.feeds().map { it.url })
        assertEquals(checked.tabs.map { it.url }, tabs.all().map { it.url })
    }

    @Test
    fun `the export leaves out what the launcher's import would refuse`() = runBlocking {
        val feed = source("https://a.example/feed")
        db.execute(
            "UPDATE feed SET siteUrl = 'http://a.example/', title = :title WHERE id = :id",
            mapOf("id" to feed, "title" to "t".repeat(300)),
        )

        val exported = backup.export().feeds.single()

        assertNull(exported.siteUrl)
        assertTrue(exported.title!!.length <= 200)
    }

    private suspend fun source(url: String): Long =
        (store.add(NewSource(url, null, null), NOW) as AddResult.Added).feedId

    private suspend fun load(feed: Long, vararg keys: String) {
        val items = keys.map { ParsedItem(it, null, null, it, null, null, NOW - HOUR) }
        val parsed = ParsedFeed(FeedFormat.RSS, "Feed", null, items, keys.toSet(), true)
        val outcome = FetchOutcome.Fresh(parsed, etag = null, lastModified = null, fingerprint = null, movedTo = null)
        store.record(feed, outcome, NOW)
    }

    private fun read(title: String) {
        db.execute("UPDATE article SET readAt = :at WHERE title = :title", mapOf("at" to NOW, "title" to title))
    }

    private fun readAt(title: String): Long? =
        db.query("SELECT readAt FROM article WHERE title = :title", mapOf("title" to title)) {
            it.getObject(1)?.let { value -> (value as Number).toLong() }
        }.single()

    private fun titles(): Set<String> = db.query("SELECT title FROM article") { it.getString(1) }.toSet()

    private fun entriesOf(feed: Long): Int =
        db.query("SELECT COUNT(*) FROM entry WHERE feedId = :id", mapOf("id" to feed)) { it.getInt(1) }.single()

    private companion object {

        const val NOW = 1_766_000_000_000L

        const val HOUR = 60L * 60 * 1000

        val DOMAINS = mapOf(
            "www.example.cz" to "example.cz",
            "m.example.cz" to "example.cz",
            "example.cz" to "example.cz",
            "news.example.net" to "example.net",
            "www.example.co.uk" to "example.co.uk",
            "news.example.co.uk" to "example.co.uk",
        )

        val registrable = { url: HttpUrl -> DOMAINS[url.host] }
    }
}
