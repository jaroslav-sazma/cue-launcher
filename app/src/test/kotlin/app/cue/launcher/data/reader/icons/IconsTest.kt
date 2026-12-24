package app.cue.launcher.data.reader.icons

import app.cue.launcher.data.reader.FakeClock
import app.cue.launcher.data.reader.FakeServer
import app.cue.launcher.data.reader.Reply
import app.cue.launcher.data.reader.SiteData
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.IconEntity
import app.cue.launcher.data.reader.db.JdbcLoadDao
import app.cue.launcher.data.reader.db.ReaderSql
import app.cue.launcher.data.reader.db.ReaderSqlite
import app.cue.launcher.data.reader.net.ReaderCalls
import app.cue.launcher.data.reader.net.readerHttpClient
import app.cue.launcher.data.reader.page
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IconsTest {

    private val now = 10_000_000_000L

    @Test
    fun `an icon is read again a week after it was, a day after a failure, at once when there is none`() {
        assertTrue(IconRules.due(null, null, now))
        assertFalse(IconRules.due(now - 6 * DAY, null, now))
        assertTrue(IconRules.due(now - 7 * DAY, null, now))
        assertFalse(IconRules.due(now - 30 * DAY, now - 23 * HOUR, now))
        assertTrue(IconRules.due(now - 30 * DAY, now - 25 * HOUR, now))
        assertFalse(IconRules.due(null, now - HOUR, now))
    }

    @Test
    fun `the first candidate that decodes is stored, after the page's head was read`() = runBlocking {
        val server = FakeServer(
            mapOf(
                "https://www.site.example/" to page("page-feeds.html"),
                "https://www.site.example/apple-180.png" to Reply(code = 404),
                "https://www.site.example/apple-default.png" to Reply(body = byteArrayOf(9), contentType = "image/png"),
                "https://www.site.example/icon-64.png" to Reply(body = byteArrayOf(1, 2, 3), contentType = "image/png"),
            ),
        )
        val store = FakeIconStore("https://www.site.example/")
        val fetcher = fetcher(server, store)

        fetcher.refresh(IconOwner.Tab(1))

        val saved = store.saved.single()
        assertArrayEquals(byteArrayOf(3, 2, 1), saved.png)
        assertEquals("https://www.site.example/icon-64.png", saved.sourceUrl)
        assertEquals(now, saved.fetchedAt)
        assertEquals("Example Site – Home", store.title)
        assertEquals(listOf("https://www.site.example/", "https://www.site.example/"), store.pages)
        assertEquals(
            listOf("/", "/apple-180.png", "/apple-default.png", "/icon-64.png"),
            server.requests.map { it.url.encodedPath },
        )
    }

    @Test
    fun `a failure keeps the old icon and waits a day, a fresh one is not asked for at all`() = runBlocking {
        val old = IconEntity(
            id = 5,
            tabId = 1,
            png = byteArrayOf(7),
            sourceUrl = "https://www.site.example/favicon.ico",
            fetchedAt = now - 8 * DAY,
        )
        val store = FakeIconStore("https://www.site.example/", old)
        val server = FakeServer(emptyMap())

        fetcher(server, store).refresh(IconOwner.Tab(1))
        val failed = store.saved.single()
        assertArrayEquals(byteArrayOf(7), failed.png)
        assertEquals(now, failed.failedAt)
        assertEquals(5, failed.id)

        val fresh = FakeIconStore("https://www.site.example/", IconEntity(tabId = 1, fetchedAt = now - DAY))
        fetcher(server, fresh).refresh(IconOwner.Tab(1))
        assertTrue(fresh.saved.isEmpty())
        assertNull(fresh.title)
    }

    @Test
    fun `a stored icon is asked for with its validators and a 304 keeps it`() = runBlocking {
        val old = IconEntity(
            id = 2,
            feedId = 3,
            png = byteArrayOf(4),
            sourceUrl = "https://feed.example/favicon.ico",
            etag = "\"i1\"",
            fetchedAt = now - 8 * DAY,
        )
        val server = FakeServer(
            mapOf(
                "https://feed.example/" to Reply(code = 404),
                "https://feed.example/favicon.ico" to Reply(code = 304),
            ),
        )
        val store = FakeIconStore("https://feed.example/", old)

        fetcher(server, store).refresh(IconOwner.Feed(3))

        assertEquals("\"i1\"", server.requests.last().header("If-None-Match"))
        assertArrayEquals(byteArrayOf(4), store.saved.single().png)
        assertEquals(now, store.saved.single().fetchedAt)
    }

    @Test
    fun `an icon whose owner went on the way is saved nowhere, and nothing fails`() = runBlocking {
        val db = ReaderSqlite()
        val dao = JdbcLoadDao(db)
        val feed = dao.insertFeed(FeedEntity(url = "https://feed.example/rss", addedAt = now))
        val png = byteArrayOf(1, 2)
        fun save(feedId: Long) = db.execute(
            ReaderSql.SAVE_ICON,
            mapOf(
                "id" to 0L, "feedId" to feedId, "tabId" to null, "png" to png, "sourceUrl" to null, "etag" to null,
                "lastModified" to null, "fetchedAt" to now, "failedAt" to null, "tabUrl" to null,
            ),
        )

        assertEquals(0, save(feedId = 99))
        assertEquals(1, save(feed))
        dao.deleteFeed(feed)
        assertEquals(0, save(feed))
        assertEquals(0, db.query("SELECT COUNT(*) FROM icon") { it.getInt(1) }.single())
        db.close()
    }

    @Test
    fun `an icon and a name read from a tab's old address are saved nowhere once the address changed`() {
        val db = ReaderSqlite()
        val tab = db.insert("INSERT INTO tab (url, position) VALUES (?,?)", listOf("https://new.example/", 0))
        fun save(page: String) = db.execute(
            ReaderSql.SAVE_ICON,
            mapOf(
                "id" to 0L, "feedId" to null, "tabId" to tab, "png" to byteArrayOf(1), "sourceUrl" to null,
                "etag" to null, "lastModified" to null, "fetchedAt" to now, "failedAt" to null, "tabUrl" to page,
            ),
        )
        fun retitle(page: String) =
            db.execute(ReaderSql.RETITLE_TAB, mapOf("id" to tab, "url" to page, "title" to "Old"))

        assertEquals(0, save("https://old.example/"))
        assertEquals(0, retitle("https://old.example/"))
        assertNull(db.query("SELECT title FROM tab") { it.getString(1) }.single())
        assertEquals(1, save("https://new.example/"))
        assertEquals(1, retitle("https://new.example/"))
        db.close()
    }

    @Test
    fun `a failing store is logged, never thrown into the process`() = runBlocking {
        val server = FakeServer(mapOf("https://feed.example/favicon.ico" to Reply(body = byteArrayOf(1, 2))))
        val failing = object : IconStore by FakeIconStore("https://feed.example/") {
            override suspend fun save(owner: IconOwner, icon: IconEntity, page: String) =
                error("database or disk is full")
        }
        val uncaught = ArrayList<Throwable>()
        val logged = ArrayList<Throwable>()
        val scope = CoroutineScope(Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> uncaught.add(e) })
        val client = readerHttpClient("Cue/test", transport = server)
        val icons = IconFetcher(
            ReaderCalls { client },
            failing,
            { it },
            FakeClock(now),
            scope,
        ) { _, error -> logged.add(error) }

        icons.request(IconOwner.Feed(3))
        withTimeout(5_000) { while (logged.isEmpty() && uncaught.isEmpty()) delay(10) }

        assertTrue(uncaught.isEmpty()) { "$uncaught" }
        assertEquals("database or disk is full", logged.single().message)
    }

    @Test
    fun `a site's data goes only when no other tab is on its registrable domain`() {
        val domains = mapOf(
            "www.example.cz" to "example.cz",
            "m.example.cz" to "example.cz",
            "news.example.co.uk" to "example.co.uk",
        )
        val registrable = { url: HttpUrl -> domains[url.host] }

        assertFalse(SiteData.clearsSite("https://www.example.cz/", listOf("https://m.example.cz/"), registrable))
        assertTrue(SiteData.clearsSite("https://www.example.cz/", listOf("https://news.example.co.uk/"), registrable))
        assertTrue(SiteData.clearsSite("https://192.168.1.1/", listOf("https://192.168.1.2/"), registrable))
        assertFalse(SiteData.clearsSite("https://other.example/a", listOf("https://other.example/b"), registrable))
    }

    private fun fetcher(server: FakeServer, store: IconStore): IconFetcher {
        val client = readerHttpClient("Cue/test", transport = server)
        val reversing = IconDecoder { bytes -> bytes.takeIf { it.size > 1 }?.reversedArray() }
        val scope = CoroutineScope(Dispatchers.Unconfined)
        return IconFetcher(ReaderCalls { client }, store, reversing, FakeClock(now), scope)
    }

    private class FakeIconStore(private val page: String, private val icon: IconEntity? = null) : IconStore {

        val saved = ArrayList<IconEntity>()

        var title: String? = null

        override suspend fun pageOf(owner: IconOwner): String = page

        override suspend fun iconOf(owner: IconOwner): IconEntity? = icon

        val pages = ArrayList<String>()

        override suspend fun save(owner: IconOwner, icon: IconEntity, page: String) {
            saved.add(icon)
            pages.add(page)
        }

        override suspend fun retitle(owner: IconOwner, title: String?, page: String) {
            this.title = title
            pages.add(page)
        }
    }

    private companion object {

        const val HOUR = 60L * 60 * 1000

        const val DAY = 24 * HOUR
    }
}
