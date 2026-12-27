package app.cue.launcher.data.reader.sources

import app.cue.launcher.data.reader.FakeClock
import app.cue.launcher.data.reader.FakeServer
import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.Reply
import app.cue.launcher.data.reader.db.JdbcLoadDao
import app.cue.launcher.data.reader.db.JdbcTransactions
import app.cue.launcher.data.reader.db.ReaderSqlite
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.fixture
import app.cue.launcher.data.reader.html.FeedLink
import app.cue.launcher.data.reader.load.AddResult
import app.cue.launcher.data.reader.load.ReaderStore
import app.cue.launcher.data.reader.net.FeedFetcher
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.ReaderCalls
import app.cue.launcher.data.reader.net.ScreenBoundClient
import app.cue.launcher.data.reader.net.readerHttpClient
import app.cue.launcher.data.reader.page
import app.cue.launcher.data.reader.testParsers
import app.cue.launcher.data.reader.testSlots
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.Request
import java.io.IOException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SourceFinderTest {

    private val db = ReaderSqlite()

    private val dao = JdbcLoadDao(db)

    private val server = FakeServer(
        mapOf(
            "https://news.example/feed.xml" to Reply(body = fixture("rss2.xml").readBytes()),
            "https://www.site.example/" to page("page-feeds.html"),
            "https://plain.example/" to page("page-nofeed.html"),
            "https://data.example/" to Reply(body = "{\"a\": 1}".toByteArray(), contentType = "application/json"),
            "https://xml.example/" to Reply(body = fixture("atom.xml").readBytes(), contentType = "text/html"),
        ),
    )

    private val finder = run {
        val client = readerHttpClient("Cue/test", transport = server)
        val calls = ReaderCalls { client }
        val fetcher = FeedFetcher(calls, FeedParser(testParsers, testSlots))
        SourceFinder(calls, fetcher, dao, ReaderStore(dao, JdbcTransactions(db)), FakeClock(NOW))
    }

    @AfterEach
    fun close() = db.close()

    @Test
    fun `a feed's address gives its preview, and adding it stores the fetch as the first load`() = runBlocking {
        val probe = finder.probe("http://news.example/feed.xml") as SourceProbe.Feed

        assertEquals("https://news.example/feed.xml", probe.url)
        assertEquals("Example News & Views", probe.title)
        assertEquals(3, probe.latestTitles.size)
        assertEquals("Fourth with a time in the future", probe.latestTitles.first())
        val added = finder.add(probe) as AddResult.Added
        assertEquals(5, db.query("SELECT COUNT(*) FROM article") { it.getInt(1) }.single())
        assertEquals(SourceProbe.Known(added.feedId), finder.probe("news.example/feed.xml"))
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `a page gives the feeds it lists, one without feeds none, and nothing else is tried`() = runBlocking {
        val page = finder.probe("www.site.example") as SourceProbe.Page
        val plain = finder.probe("plain.example") as SourceProbe.Page
        val data = finder.probe("data.example") as SourceProbe.Page

        assertEquals(
            listOf("https://www.site.example/news/feed.xml", "https://www.site.example/comments.atom"),
            page.feeds.map(FeedLink::url),
        )
        assertTrue(plain.feeds.isEmpty())
        assertEquals("Kocourkov – Sport", plain.title)
        assertTrue(data.feeds.isEmpty())
        assertEquals(listOf("/", "/", "/"), server.requests.map { it.url.encodedPath })
    }

    @Test
    fun `a feed is told by its first element, whatever its Content-Type says`() = runBlocking {
        assertTrue(finder.probe("https://xml.example/") is SourceProbe.Feed)
    }

    @Test
    fun `an address the rule refuses is never fetched, a failure says what failed`() = runBlocking {
        assertEquals(SourceProbe.Invalid(ReaderAddressProblem.SCHEME), finder.probe("ftp://news.example/"))
        assertEquals(SourceProbe.Invalid(ReaderAddressProblem.CREDENTIALS), finder.probe("https://me:pw@news.example/"))
        assertEquals(SourceProbe.Failed(FetchError.HTTP, 404), finder.probe("https://missing.example/"))
        assertEquals(SourceProbe.Failed(FetchError.PRIVATE_ADDRESS), finder.probe("https://192.168.0.1/"))
        assertEquals(listOf("missing.example"), server.requests.map { it.url.host })
    }

    @Test
    fun `the screen's stop cancels a source being added, like every other call on the client`() = runBlocking {
        val reached = CompletableDeferred<Unit>()
        val hanging = Interceptor { chain ->
            reached.complete(Unit)
            while (!chain.call().isCanceled()) Thread.sleep(5)
            throw IOException("Canceled")
        }
        val screen = ScreenBoundClient()
        val client = readerHttpClient("Cue/test", transport = hanging).also(screen::watch)
        val calls = ReaderCalls { client }
        val slow = SourceFinder(
            calls,
            FeedFetcher(calls, FeedParser(testParsers, testSlots)),
            dao,
            ReaderStore(dao, JdbcTransactions(db)),
            FakeClock(NOW),
        )
        screen.start()

        val probe = async(Dispatchers.Default) { slow.probe("https://slow.example/feed") }
        withTimeout(TIMEOUT) { reached.await() }
        screen.stop()

        assertTrue(withTimeout(TIMEOUT) { probe.await() } is SourceProbe.Failed)
        withTimeout(TIMEOUT) { while (client.dispatcher.runningCallsCount() > 0) delay(5) }
    }

    @Test
    fun `a handler that throws hands its failure to the caller, never to the dispatcher's thread`() = runBlocking {
        val calls = ReaderCalls { readerHttpClient("Cue/test", transport = server) }
        val request = Request.Builder().url("https://news.example/feed.xml").build()

        val failure = withTimeout(TIMEOUT) { runCatching { calls.execute(request) { error("a bug") } } }

        assertEquals("a bug", failure.exceptionOrNull()?.message)
    }

    @Test
    fun `the root sniffer reads past a BOM, the declaration, comments and a DOCTYPE`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

        val declared = bom + "\n<?xml version=\"1.0\"?><!-- x --><rss>".toByteArray()

        assertEquals(RootSniffer.Kind.FEED, RootSniffer.kind(declared, null))
        assertEquals(RootSniffer.Kind.FEED, RootSniffer.kind("<rdf:RDF xmlns:rdf=\"x\">".toByteArray(), "text/plain"))
        assertEquals(RootSniffer.Kind.HTML, RootSniffer.kind("<!DOCTYPE html><html>".toByteArray(), "application/xml"))
        assertEquals(RootSniffer.Kind.HTML, RootSniffer.kind("<!-- never closed".toByteArray(), "text/html"))
        val bare = "<!doctype html><meta charset=utf-8><title>News</title>".toByteArray()
        assertEquals(RootSniffer.Kind.HTML, RootSniffer.kind(bare, "text/html; charset=utf-8"))
        assertEquals(RootSniffer.Kind.FEED, RootSniffer.kind("<rss>".toByteArray(), "text/html"))
        assertEquals(RootSniffer.Kind.OTHER, RootSniffer.kind("{}".toByteArray(), "application/json"))
    }

    private companion object {
        // 2026-12-23T12:00:00Z, the day after the fixture's items.
        const val NOW = 1_798_027_200_000L

        const val TIMEOUT = 5_000L
    }
}
