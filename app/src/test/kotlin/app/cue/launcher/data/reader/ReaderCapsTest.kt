package app.cue.launcher.data.reader

import app.cue.launcher.data.reader.feed.BodyTooLargeException
import app.cue.launcher.data.reader.feed.FeedParse
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.XmlBytes
import app.cue.launcher.data.reader.net.ReaderBodyLimit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ReaderCapsTest {

    private val parser = FeedParser(testParsers, testSlots)

    @Test
    fun `a document stops being read at 2000 items and counts as incomplete`() {
        val items = (0..FeedParser.MAX_DOCUMENT_ITEMS).joinToString("") {
            "<item><guid>g$it</guid><title>T$it</title></item>"
        }
        val feed = parse("<rss version=\"2.0\"><channel><title>Many</title>$items</channel></rss>")

        assertEquals(2000, FeedParser.MAX_DOCUMENT_ITEMS)
        assertEquals(FeedParser.MAX_DOCUMENT_ITEMS, feed.presentKeys.size)
        assertFalse("g${FeedParser.MAX_DOCUMENT_ITEMS}" in feed.presentKeys)
        assertEquals(FeedParser.MAX_ITEMS, feed.items.size)
        assertFalse(feed.complete)
    }

    @Test
    fun `a field's raw text is kept up to 32 k characters, and what follows is read past`() {
        val long = "x".repeat(FeedParser.MAX_RAW_TEXT)
        val beyond = parse(
            "<rss version=\"2.0\"><channel><title>Long</title>" +
                "<item><guid>${long}a</guid><title>One</title></item>" +
                "<item><guid>${long}b</guid><title>Two</title></item></channel></rss>",
        )
        val within = parse(
            "<rss version=\"2.0\"><channel><title>Long</title>" +
                "<item><guid>${long.drop(1)}a</guid><title>One</title></item>" +
                "<item><guid>${long.drop(1)}b</guid><title>Two</title></item></channel></rss>",
        )

        assertEquals(32_768, FeedParser.MAX_RAW_TEXT)
        assertEquals(1, beyond.presentKeys.size)
        assertEquals(2, within.presentKeys.size)
    }

    @Test
    fun `a picture is read up to 4 MB and fails past it`() {
        val limit = ReaderBodyLimit.IMAGE_BYTES

        assertEquals(4L * 1024 * 1024, limit)
        assertEquals(limit.toInt(), picture(limit.toInt()).use { it.body.bytes().size })
        assertThrows<BodyTooLargeException> { picture(limit.toInt() + 1).use { it.body.bytes() } }
    }

    private fun parse(text: String): ParsedFeed =
        (parser.parse(XmlBytes.of(text.byteInputStream()), null, NOW) as FeedParse.Feed).feed

    private fun picture(size: Int): Response {
        val server = Interceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(Buffer().write(ByteArray(size)).asResponseBody(contentLength = -1)).build()
        }
        val client = OkHttpClient.Builder().addInterceptor(ReaderBodyLimit(ReaderBodyLimit.IMAGE_BYTES))
            .addInterceptor(server).build()
        return client.newCall(Request.Builder().url("https://img.example/a.jpg").build()).execute()
    }

    private companion object {

        const val NOW = 1_800_000_000_000L
    }
}
