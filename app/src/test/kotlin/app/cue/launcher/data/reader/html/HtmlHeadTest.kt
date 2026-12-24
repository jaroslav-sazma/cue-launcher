package app.cue.launcher.data.reader.html

import app.cue.launcher.data.reader.fixture
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HtmlHeadTest {

    private val page = "https://www.site.example/".toHttpUrl()

    @Test
    fun `the feeds a page lists, resolved against its base, each once, none from comments, scripts or the body`() {
        val head = HtmlHeadReader.read(fixture("page-feeds.html").inputStream(), page, null)

        assertEquals(
            listOf(
                FeedLink("https://www.site.example/news/feed.xml", "All news"),
                FeedLink("https://www.site.example/comments.atom", "Comments & replies"),
            ),
            head.feeds,
        )
        assertEquals("https://www.site.example/news/", head.base)
        assertEquals("Example Site – Home", head.title)
    }

    @Test
    fun `icons come in the fixed order, largest first, without SVG and http, with the favicon last`() {
        val head = HtmlHeadReader.read(fixture("page-feeds.html").inputStream(), page, null)

        assertEquals(
            listOf(
                "https://www.site.example/apple-180.png",
                "https://www.site.example/apple-default.png",
                "https://www.site.example/icon-64.png",
                "https://www.site.example/icon-16.png",
                "https://www.site.example/favicon.ico",
            ),
            head.icons.map { it.url },
        )
        assertEquals(IconRel.FAVICON, head.icons.last().rel)
    }

    @Test
    fun `a page that lists no feed gives none, its title in its own charset`() {
        val head = HtmlHeadReader.read(fixture("page-nofeed.html").inputStream(), page, null)

        assertTrue(head.feeds.isEmpty())
        assertEquals("Kocourkov – Sport", head.title)
        assertEquals(listOf("https://www.site.example/favicon.ico"), head.icons.map { it.url })
    }

    @Test
    fun `an http feed link is moved to https, a relative one without a base reads against the page`() {
        val head = HtmlHeadReader.parse(
            "<html><head><link rel=alternate type=application/rss+xml href=http://feeds.example/rss>" +
                "<link rel='alternate' type='application/atom+xml' href='/atom'></head></html>",
            "https://blog.example/post/1".toHttpUrl(),
        )

        assertEquals(listOf("https://feeds.example/rss", "https://blog.example/atom"), head.feeds.map { it.url })
        assertEquals("https://blog.example/favicon.ico", head.icons.single().url)
    }

    @Test
    fun `reading stops at the end of the head and never past 256 kB`() {
        val filler = "<meta name=x content=y>".repeat(20_000)
        val text = "<html><head>$filler<title>Too far</title></head></html>"

        val head = HtmlHeadReader.read(text.byteInputStream(), page, "utf-8")

        assertTrue(text.length > HtmlHeadReader.MAX_BYTES)
        assertEquals(null, head.title)
    }
}
