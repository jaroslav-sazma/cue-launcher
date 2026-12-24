package app.cue.launcher.data.reader.net

import app.cue.launcher.data.reader.FakeServer
import app.cue.launcher.data.reader.Reply
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.fixture
import app.cue.launcher.data.reader.moved
import app.cue.launcher.data.reader.page
import app.cue.launcher.data.reader.testParsers
import app.cue.launcher.data.reader.testSlots
import kotlinx.coroutines.runBlocking
import okhttp3.ConnectionSpec
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class ReaderNetTest {

    private val feed = fixture("rss2.xml").readBytes()

    @Test
    fun `the client is TLS only, follows no redirect itself and keeps to six requests, two per host`() {
        val client = readerHttpClient("Cue/test")

        assertEquals(listOf(ConnectionSpec.MODERN_TLS), client.connectionSpecs)
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertEquals(6, client.dispatcher.maxRequests)
        assertEquals(2, client.dispatcher.maxRequestsPerHost)
        assertEquals(5_000, client.connectTimeoutMillis)
        assertEquals(10_000, client.readTimeoutMillis)
        assertEquals(30_000, client.callTimeoutMillis)
        assertTrue(client.dns is PublicDns)
    }

    @Test
    fun `a feed is asked for conditionally and named by the reader's agent`() {
        val server = FakeServer(mapOf(FEED to Reply(code = 304)))

        val outcome = fetch(server, FeedRequest(FEED, etag = "\"v1\"", lastModified = "Mon, 21 Dec 2026 10:00:00 GMT"))

        assertEquals(FetchOutcome.Unchanged(null), outcome)
        val request = server.requests.single()
        assertEquals("\"v1\"", request.header("If-None-Match"))
        assertEquals("Mon, 21 Dec 2026 10:00:00 GMT", request.header("If-Modified-Since"))
        assertEquals("Cue/test", request.header("User-Agent"))
    }

    @Test
    fun `a body equal to the byte to the last complete one counts as unchanged`() {
        val server = FakeServer(mapOf(FEED to Reply(body = feed, headers = mapOf("ETag" to "\"v2\""))))

        val first = fetch(server, FeedRequest(FEED)) as FetchOutcome.Fresh
        val again = fetch(server, FeedRequest(FEED, fingerprint = first.fingerprint))

        assertEquals(64, first.fingerprint?.length)
        assertEquals("\"v2\"", first.etag)
        assertTrue(first.feed.complete)
        assertEquals(FetchOutcome.Unchanged(null), again)
    }

    @Test
    fun `the address moves only when every redirect on the way was permanent`() {
        val permanent = FakeServer(
            mapOf(
                FEED to moved(301, "https://feeds.example/step"),
                "https://feeds.example/step" to moved(308, "https://feeds.example/final.xml"),
                "https://feeds.example/final.xml" to Reply(body = feed),
            ),
        )
        val mixed = FakeServer(
            mapOf(
                FEED to moved(301, "https://feeds.example/step"),
                "https://feeds.example/step" to moved(302, "https://feeds.example/final.xml"),
                "https://feeds.example/final.xml" to Reply(body = feed),
            ),
        )
        val temporary = FakeServer(
            mapOf(FEED to moved(302, "/final.xml"), "https://news.example/final.xml" to Reply(code = 304)),
        )

        val permanentMove = fetch(permanent, FeedRequest(FEED)) as FetchOutcome.Fresh
        assertEquals("https://feeds.example/final.xml", permanentMove.movedTo)
        assertNull((fetch(mixed, FeedRequest(FEED)) as FetchOutcome.Fresh).movedTo)
        assertEquals(FetchOutcome.Unchanged(null), fetch(temporary, FeedRequest(FEED)))
    }

    @Test
    fun `410 is gone, 429 and 503 with Retry-After wait, and a wait is never longer than a day`() {
        val now = NOW
        val replies = mapOf(
            "https://a.example/" to Reply(code = 410),
            "https://b.example/" to Reply(code = 429, headers = mapOf("Retry-After" to "120")),
            "https://c.example/" to Reply(503, headers = mapOf("Retry-After" to "Wed, 23 Dec 2026 13:00:00 GMT")),
            "https://d.example/" to Reply(code = 503),
            "https://e.example/" to Reply(code = 429, headers = mapOf("Retry-After" to "99999999")),
            "https://f.example/" to Reply(code = 403),
        )
        val server = FakeServer(replies)

        assertEquals(FetchOutcome.Gone, fetch(server, FeedRequest("https://a.example/"), now))
        assertEquals(FetchOutcome.RetryLater(429, now + 120_000), fetch(server, FeedRequest("https://b.example/"), now))
        assertEquals(
            FetchOutcome.RetryLater(503, Instant.parse("2026-12-23T13:00:00Z").toEpochMilli()),
            fetch(server, FeedRequest("https://c.example/"), now),
        )
        assertEquals(FetchOutcome.Failed(FetchError.HTTP, 503), fetch(server, FeedRequest("https://d.example/"), now))
        assertEquals(
            FetchOutcome.RetryLater(429, now + FeedFetcher.MAX_RETRY_AFTER_MILLIS),
            fetch(server, FeedRequest("https://e.example/"), now),
        )
        assertEquals(FetchOutcome.Failed(FetchError.HTTP, 403), fetch(server, FeedRequest("https://f.example/"), now))
    }

    @Test
    fun `more than five redirects, a redirect to http and one out of http are refused`() {
        val chain = (0..6).associate { "https://loop.example/$it" to moved(301, "https://loop.example/${it + 1}") }
        val server = FakeServer(
            chain + mapOf(
                "https://down.example/" to moved(301, "http://down.example/feed"),
                "https://out.example/" to moved(302, "ftp://out.example/feed"),
            ),
        )

        assertEquals(FetchOutcome.Failed(FetchError.REDIRECTS), fetch(server, FeedRequest("https://loop.example/0")))
        assertEquals(6, server.requests.count { it.url.host == "loop.example" })
        assertEquals(FetchOutcome.Failed(FetchError.INSECURE), fetch(server, FeedRequest("https://down.example/")))
        assertEquals(FetchOutcome.Failed(FetchError.INSECURE), fetch(server, FeedRequest("https://out.example/")))
        assertTrue(server.requests.none { !it.url.isHttps })
    }

    @Test
    fun `an address literal that is not public is refused first and after a redirect, before any request`() {
        val server = FakeServer(
            mapOf(
                "https://public.example/" to moved(301, "https://10.0.0.1/feed"),
                "https://six.example/" to moved(307, "https://[::1]/feed"),
                "https://number.example/" to moved(302, "https://2130706433/feed"),
            ),
        )

        val refused = FetchOutcome.Failed(FetchError.PRIVATE_ADDRESS)

        assertEquals(refused, fetch(server, FeedRequest("https://192.168.1.1/feed")))
        assertEquals(refused, fetch(server, FeedRequest("https://public.example/")))
        assertEquals(refused, fetch(server, FeedRequest("https://six.example/")))
        assertEquals(refused, fetch(server, FeedRequest("https://number.example/")))
        assertEquals(listOf("public.example", "six.example", "number.example"), server.requests.map { it.url.host })
    }

    @Test
    fun `a page is no feed, an unknown charset is passed over, a body over 5 MB is read in part`() {
        val item = "<item><guid>%d</guid><title>Item %d</title><description>${"x".repeat(4000)}</description></item>"
        val huge = ("<rss version=\"2.0\"><channel><title>Huge</title>" +
            (0 until 1500).joinToString("") { item.format(it, it) } + "</channel></rss>").toByteArray()
        val server = FakeServer(
            mapOf(
                "https://page.example/" to page("page-feeds.html"),
                "https://charset.example/" to Reply(body = feed, contentType = "application/xml; charset=x-unknown"),
                "https://huge.example/" to Reply(body = huge),
            ),
        )

        assertEquals(
            FetchOutcome.Failed(FetchError.NOT_A_FEED, 200),
            fetch(server, FeedRequest("https://page.example/")),
        )
        assertTrue((fetch(server, FeedRequest("https://charset.example/")) as FetchOutcome.Fresh).feed.complete)
        val partial = fetch(server, FeedRequest("https://huge.example/")) as FetchOutcome.Fresh
        assertTrue(huge.size > FeedFetcher.MAX_BODY_BYTES)
        assertFalse(partial.feed.complete)
        assertNull(partial.fingerprint)
    }

    private fun fetch(server: FakeServer, request: FeedRequest, now: Long = NOW): FetchOutcome = runBlocking {
        val client = readerHttpClient("Cue/test", transport = server)
        FeedFetcher(ReaderCalls { client }, FeedParser(testParsers, testSlots)).fetch(request, now)
    }

    private companion object {

        const val FEED = "https://news.example/feed.xml"

        val NOW = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()
    }
}
