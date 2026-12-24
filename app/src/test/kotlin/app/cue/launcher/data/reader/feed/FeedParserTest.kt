package app.cue.launcher.data.reader.feed

import app.cue.launcher.data.reader.fixture
import app.cue.launcher.data.reader.testParsers
import app.cue.launcher.data.reader.testSlots
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.time.Duration
import java.time.Instant

class FeedParserTest {

    private val parser = FeedParser(testParsers, testSlots)

    @Test
    fun `RSS 2_0 gives titles without markup, resolved links, keys and summaries`() {
        val feed = parse("rss2.xml", "https://news.example/feed.xml")
        val first = feed.items.single { it.key == "news-0001" }
        val second = feed.items.single { it.key == "https://news.example/2026/12/second" }

        assertEquals(FeedFormat.RSS, feed.format)
        assertTrue(feed.complete)
        assertEquals("Example News & Views", feed.title)
        assertEquals("https://news.example/", feed.siteUrl)
        assertEquals("First bold story", first.title)
        assertEquals("The opening paragraph, with a link & an entity.", first.summary)
        assertEquals("https://news.example/2026/12/first?utm_source=rss&utm_medium=feed&id=7", first.url)
        assertEquals("https://news.example/2026/12/first?id=7", first.urlKey)
        assertEquals(Instant.parse("2026-12-22T07:30:00Z").toEpochMilli(), first.publishedAt)
        assertEquals("https://news.example/2026/12/second", second.url)
        assertEquals("Plain text description – with a dash", second.summary)
        assertEquals(Instant.parse("2026-12-22T07:00:00Z").toEpochMilli(), second.publishedAt)
    }

    @Test
    fun `an item without a guid is known by its address, an unreadable time is no time`() {
        val feed = parse("rss2.xml", "https://news.example/feed.xml")

        val third = feed.items.single { it.title == "Third story without a guid" }
        val fifth = feed.items.single { it.title == "Fifth with an unreadable time" }
        assertEquals("https://news.example/2026/12/third", third.key)
        assertEquals("Body text of the third story.", third.summary)
        assertNull(fifth.publishedAt)
        // A description that only repeats the title is no summary.
        assertNull(fifth.summary)
    }

    @Test
    fun `a time in the future is kept as the feed gives it and orders as now, as does no time`() {
        val feed = parse("rss2.xml", "https://news.example/feed.xml")

        assertEquals(
            listOf("Fourth with a time in the future", "Fifth with an unreadable time"),
            feed.items.take(2).map { it.title },
        )
        assertEquals(Instant.parse("2100-01-01T00:00:00Z").toEpochMilli(), feed.items.first().publishedAt)
    }

    @Test
    fun `the picture is the smallest that fills the slot, past counting pixels and http`() {
        val rss = parse("rss2.xml", "https://news.example/feed.xml").items
        val images = parse("images.xml", "https://images.example/feed").items.associate { it.key to it.imageUrl }

        assertEquals("https://cdn.news.example/first-large.jpg", rss.single { it.key == "news-0001" }.imageUrl)
        assertEquals("https://cdn.news.example/second.jpg", rss.single { it.title == "Second story" }.imageUrl)
        assertEquals("https://cdn.news.example/third.jpg", rss.single { it.title.startsWith("Third") }.imageUrl)
        assertEquals("https://images.example/1-400.jpg", images["i-1"])
        assertEquals("https://images.example/2-120.jpg", images["i-2"])
        assertEquals("https://images.example/3-content.jpg", images["i-3"])
        assertEquals("https://images.example/4-inline.jpg", images["i-4"])
        assertNull(images["i-5"])
    }

    @Test
    fun `Atom reads its types, xml_base, alternate links, enclosures and xhtml content`() {
        val feed = parse("atom.xml", "https://blog.example/atom.xml")
        val one = feed.items.single { it.key == "tag:blog.example,2026:one" }
        val two = feed.items.single { it.key == "tag:blog.example,2026:two" }

        assertEquals(FeedFormat.ATOM, feed.format)
        assertEquals("Example <Blog>", feed.title)
        assertEquals("https://blog.example/", feed.siteUrl)
        assertEquals("A <literal> title", one.title)
        assertEquals("https://blog.example/posts/one.html", one.url)
        assertEquals("Summary in html", one.summary)
        assertEquals("https://img.blog.example/one.png", one.imageUrl)
        assertEquals(Instant.parse("2026-12-22T08:00:00Z").toEpochMilli(), one.publishedAt)
        assertEquals("Xhtml content here.", two.summary)
        // The thumbnail is too small for the slot and the content's own picture declares its width.
        assertEquals("https://img.blog.example/two.jpg", two.imageUrl)
        assertEquals(Instant.parse("2026-12-21T09:00:00Z").toEpochMilli(), two.publishedAt)
    }

    @Test
    fun `RSS 1_0 takes its keys from rdf_about`() {
        val feed = parse("rdf.xml", "https://old.example/rss")

        assertEquals(FeedFormat.RDF, feed.format)
        assertEquals("Old Example", feed.title)
        assertEquals(listOf("https://old.example/b", "https://old.example/a"), feed.items.map { it.key })
        assertEquals("About A", feed.items.last().summary)
    }

    @Test
    fun `Czech charsets are read from the declaration, from the HTTP header, and a BOM beats a wrong declaration`() {
        val expected = "Příliš žluťoučký kůň úpěl ďábelské ódy"

        assertEquals(expected, parse("windows-1250.xml", URL).items.single().title)
        assertEquals(expected, parse("iso-8859-2.xml", URL).items.single().title)
        assertEquals(expected, parse("bom-wrong-declaration.xml", URL).items.single().title)
        assertEquals(expected, parse("windows-1250-undeclared.xml", URL, "windows-1250").items.single().title)
        assertEquals("Zprávy z Kocourkova", parse("windows-1250.xml", URL).title)
    }

    @Test
    fun `Apache's default ISO-8859-1 header gives way to a declared charset, and only that header does`() {
        val expected = "Příliš žluťoučký kůň úpěl ďábelské ódy"
        val utf8 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss version=\"2.0\"><channel><title>U</title>" +
            "<item><guid>u-1</guid><title>$expected</title></item></channel></rss>"
        fun titleOf(bytes: ByteArray, header: String?) =
            (parser.parse(XmlBytes.of(bytes.inputStream(), header), URL.toHttpUrl(), NOW) as FeedParse.Feed)
                .feed.items.single().title

        assertEquals(expected, titleOf(utf8.toByteArray(Charsets.UTF_8), "ISO-8859-1"))
        assertEquals(expected, titleOf(utf8.toByteArray(Charsets.UTF_8), "latin1"))
        assertEquals(expected, parse("windows-1250.xml", URL, httpCharset = "iso-8859-1").items.single().title)
        // Another header still wins over the declaration, and without a declaration ISO-8859-1 stands.
        assertEquals(expected, parse("windows-1250-undeclared.xml", URL, "windows-1250").items.single().title)
        assertEquals(expected, parse("iso-8859-2.xml", URL, httpCharset = "ISO-8859-2").items.single().title)
        val undeclared = utf8.substringAfter("?>").toByteArray(Charsets.UTF_8)
        assertTrue(titleOf(undeclared, "ISO-8859-1").startsWith("PÅ"))
    }

    @Test
    fun `the header wins over the declaration, but a declaration wins over ISO-8859-1`() {
        val latin1 = Charsets.ISO_8859_1
        val utf8 = Charsets.UTF_8
        val cp1250 = charset("windows-1250")

        assertEquals(utf8, XmlBytes.chosen(latin1, utf8))
        assertEquals(cp1250, XmlBytes.chosen(latin1, cp1250))
        assertEquals(latin1, XmlBytes.chosen(latin1, null))
        assertEquals(cp1250, XmlBytes.chosen(cp1250, utf8))
        assertEquals(utf8, XmlBytes.chosen(null, utf8))
        assertNull(XmlBytes.chosen(null, null))
    }

    @Test
    fun `a UTF-16 or UTF-32 declaration without a BOM is false and counts as none`() {
        val expected = "Příliš žluťoučký kůň úpěl ďábelské ódy"
        fun document(encoding: String) = "<?xml version=\"1.0\" encoding=\"$encoding\"?><rss version=\"2.0\">" +
            "<channel><title>W</title><item><guid>w-1</guid><title>$expected</title></item></channel></rss>"
        fun read(text: String, header: String? = null) =
            XmlBytes.of(text.toByteArray(Charsets.UTF_8).inputStream(), header)

        listOf("UTF-16", "utf-16le", "UTF-16BE", "UTF-32", "UTF-32LE").forEach { declared ->
            val plain = read(document(declared))
            assertEquals(Charsets.UTF_8, plain.charset, declared)
            val title = (parser.parse(plain, URL.toHttpUrl(), NOW) as FeedParse.Feed).feed.items.single().title
            assertEquals(expected, title, declared)
            assertEquals(Charsets.ISO_8859_1, read(document(declared), "ISO-8859-1").charset, declared)
        }
        // A BOM still decides, whatever the declaration says.
        val bom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + document("UTF-16").toByteArray(Charsets.UTF_16BE)
        assertEquals(Charsets.UTF_16BE, XmlBytes.of(bom.inputStream()).charset)
        assertEquals(charset("windows-1250"), read(document("windows-1250"), "ISO-8859-1").charset)
    }

    @Test
    fun `an unknown charset in the HTTP header is passed over, not fatal`() {
        val feed = parse("windows-1250.xml", URL, httpCharset = "x-no-such-charset")

        assertEquals("Šťastný Ťuk a čtvrtečník Řehoř", feed.items.single().summary)
    }

    @Test
    fun `a DOCTYPE's entities are never expanded and RSS 0_91 with its DOCTYPE still parses`() {
        val entities = parse("doctype-entities.xml", "https://entities.example/feed").items.single()
        val old = parse("rss091-doctype.xml", "https://ninety.example/rss")

        assertTrue(entities.title.length < 100) { entities.title }
        assertFalse(entities.title.contains("aaaaaaaaaa"))
        assertEquals("Café opening", old.items.single().title)
    }

    // broken-item.xml, an invalid character reference, fails the phone's parser even relaxed but not
    // kXML, which casts the number to a char; the emulator probe holds that case. A document that
    // breaks off is incomplete with both: the phone's parser ends it early, kXML closes it by itself
    // and the missing "</rss>" gives it away, along with the torso of its last item.
    @Test
    fun `a document that breaks off keeps the items read before and is incomplete`() {
        val feed = parse("truncated.xml", "https://cut.example/rss")

        assertFalse(feed.complete)
        assertEquals(listOf("c-1"), feed.items.map { it.key })
        assertEquals(setOf("c-1"), feed.presentKeys)
    }

    @Test
    fun `what a server appends after the root's end is never parsed and the document is complete`() {
        listOf("trailing-php.xml", "trailing-script.xml", "trailing-bom.xml", "trailing-comments.xml").forEach { name ->
            val feed = parse(name, "https://trailing.example/rss")

            assertTrue(feed.complete) { name }
            assertEquals(listOf("t-1", "t-2"), feed.items.map { it.key }.sorted()) { name }
        }
    }

    @Test
    fun `the end tag is matched in the decoded text, so UTF-16 and whitespace before its bracket count`() {
        val text = "<rss version=\"2.0\"><channel><title>Wide</title>" +
            "<item><guid>w-1</guid><title>Wide one</title></item></channel></rss >\n<!-- cached -->\n"
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)

        val parse = parser.parse(XmlBytes.of(ByteArrayInputStream(bytes)), URL.toHttpUrl(), NOW) as FeedParse.Feed

        assertTrue(parse.feed.complete)
        assertEquals("Wide one", parse.feed.items.single().title)
    }

    // kXML closes it by itself and so loses the last item, which it cannot tell from a torso; the
    // phone's parser ends it early and keeps the item (the probe holds that).
    @Test
    fun `a document cut right after an item is incomplete`() {
        val feed = parseText(
            "<rss version=\"2.0\"><channel><title>Cut</title><item><guid>c-1</guid><title>Whole</title></item>",
        )

        assertFalse(feed.complete)
    }

    @Test
    fun `a tag of a hundred thousand attributes fails fast, as no feed on the root and in part inside`() {
        val attributes = (0 until 100_000).joinToString(" ") { "xmlns:a$it=\"https://n.example/$it\"" }
        // A '>' inside a quoted value does not end the tag, or it would take the limit apart.
        val quoted = (0 until 20_000).joinToString(" ") { "a$it=\">\"" }

        assertTimeoutPreemptively(Duration.ofSeconds(2)) {
            val onRoot = "<rss version=\"2.0\" $attributes><channel><title>T</title></channel></rss>"
            val quotedRoot = "<rss version=\"2.0\" $quoted><channel><title>T</title></channel></rss>"
            val inItem = "<rss version=\"2.0\"><channel><title>T</title>" +
                "<item><guid>before</guid><title>Before</title></item>" +
                "<item $attributes><guid>late</guid><title>Late</title></item></channel></rss>"

            assertEquals(FeedParse.NotAFeed(null), parser.parse(XmlBytes.of(onRoot.byteInputStream()), null, NOW))
            assertEquals(FeedParse.NotAFeed(null), parser.parse(XmlBytes.of(quotedRoot.byteInputStream()), null, NOW))
            val partial = parseText(inItem)
            assertFalse(partial.complete)
            assertEquals(listOf("before"), partial.items.map { it.key })
        }
    }

    @Test
    fun `isPermaLink is read from the guid whose value is used, not from a later one`() {
        val feed = parseText(
            "<rss version=\"2.0\"><channel><title>Two guids</title><item><title>One</title>" +
                "<guid>https://zpravy.example.cz/a/1</guid><guid isPermaLink=\"false\">other-1</guid>" +
                "</item></channel></rss>",
        )

        val item = feed.items.single()
        assertEquals("https://zpravy.example.cz/a/1", item.key)
        assertEquals("https://zpravy.example.cz/a/1", item.url)
    }

    @Test
    fun `long comments and CDATA are no tokens and pass the limit`() {
        val long = "x".repeat(200_000)
        val feed = parseText(
            "<rss version=\"2.0\"><!-- $long --><channel><title>Long</title>" +
                "<item><guid>l-1</guid><title>Long one</title><description><![CDATA[<p>$long</p>]]></description>" +
                "</item></channel></rss>",
        )

        assertTrue(feed.complete)
        assertEquals("Long one", feed.items.single().title)
    }

    @Test
    fun `the big picture is the smallest declared that fills the widest card, else the largest from 560 px`() {
        fun item(key: String, pictures: String) = "<item><guid>$key</guid><title>$key</title>$pictures</item>"
        fun thumb(name: String, width: Int?) =
            "<media:content url=\"https://img.example/$name.jpg\" medium=\"image\"" +
                (width?.let { " width=\"$it\"" } ?: "") + "/>"
        val feed = parseText(
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\"><channel><title>Big</title>" +
                item("fills", thumb("s", 300) + thumb("m", 1200) + thumb("l", 2048) + thumb("xl", 4000)) +
                item("largest", thumb("s", 300) + thumb("m", 700) + thumb("l", 1280)) +
                item("small", thumb("s", 240) + thumb("m", 520)) +
                item("single", thumb("only", null)) +
                item("undeclared", thumb("a", null) + thumb("b", null)) +
                "</channel></rss>",
        ).items.associateBy { it.key }

        assertEquals("https://img.example/l.jpg", feed.getValue("fills").bigImageUrl)
        assertEquals("https://img.example/s.jpg", feed.getValue("fills").imageUrl)
        assertEquals("https://img.example/l.jpg", feed.getValue("largest").bigImageUrl)
        // Declared, but too small: no big picture, and the thumbnail stays as it was chosen.
        assertNull(feed.getValue("small").bigImageUrl)
        assertEquals("https://img.example/m.jpg", feed.getValue("small").imageUrl)
        // Without a width the thumbnail itself waits to be measured; nothing else is chosen for it.
        assertNull(feed.getValue("single").bigImageUrl)
        assertEquals("https://img.example/only.jpg", feed.getValue("single").imageUrl)
        assertNull(feed.getValue("undeclared").bigImageUrl)
        assertEquals("https://img.example/a.jpg", feed.getValue("undeclared").imageUrl)
    }

    @Test
    fun `an item offers at most 16 pictures to choose from`() {
        val small = (0 until 20).joinToString("") {
            "<media:thumbnail url=\"https://img.example/t$it.jpg\" width=\"10\"/>"
        }
        val feed = parseText(
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\"><channel><title>Many</title>" +
                "<item><guid>m-1</guid><title>Many pictures</title>$small" +
                "<media:thumbnail url=\"https://img.example/fits.jpg\" width=\"300\"/></item></channel></rss>",
        )

        assertEquals("https://img.example/t0.jpg", feed.items.single().imageUrl)
    }

    @Test
    fun `of more than 200 items the 200 newest are kept, not the first 200 of the document`() {
        val items = (0 until 250).joinToString("") { index ->
            // The document lists the oldest first, so its first 200 are the wrong ones.
            val day = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(index * 3600L)
            "<item><guid>g$index</guid><title>Item $index</title><pubDate>${rfc822(day)}</pubDate></item>"
        }
        val feed = parseText("<rss version=\"2.0\"><channel><title>Many</title>$items</channel></rss>")

        assertEquals(FeedParser.MAX_ITEMS, feed.items.size)
        assertEquals("g249", feed.items.first().key)
        assertEquals("g50", feed.items.last().key)
        assertEquals(250, feed.presentKeys.size)
        assertTrue(feed.complete)
    }

    @Test
    fun `an address items with different titles share in one document merges nothing`() {
        val feed = parseText(
            "<rss version=\"2.0\"><channel>" +
                "<item><guid>1</guid><title>One</title><link>https://site.example/</link></item>" +
                "<item><guid>2</guid><title>Two</title><link>https://site.example/#top</link></item>" +
                "<item><guid>3</guid><title>Three</title><link>https://site.example/three</link></item>" +
                "</channel></rss>",
        )

        assertEquals(
            mapOf("1" to null, "2" to null, "3" to "https://site.example/three"),
            feed.items.associate { it.key to it.urlKey },
        )
    }

    @Test
    fun `an address listed twice with one title is one story and keeps its key`() {
        val feed = parseText(
            "<rss version=\"2.0\"><channel>" +
                "<item><guid>s#0</guid><title>Story</title><link>https://site.example/s?at=rss</link></item>" +
                "<item><guid>s#2</guid><title>Story</title><link>https://site.example/s?at=rss</link></item>" +
                "</channel></rss>",
        )

        assertEquals(2, feed.items.size)
        assertEquals(listOf("https://site.example/s?at=rss"), feed.items.map { it.urlKey }.distinct())
    }

    @Test
    fun `one other title under a shared address takes the key from every item there`() {
        val feed = parseText(
            "<rss version=\"2.0\"><channel>" +
                "<item><guid>s#0</guid><title>Story</title><link>https://site.example/s</link></item>" +
                "<item><guid>s#2</guid><title>Story</title><link>https://site.example/s</link></item>" +
                "<item><guid>o</guid><title>Other</title><link>https://site.example/s</link></item>" +
                "</channel></rss>",
        )

        assertEquals(listOf(null, null, null), feed.items.map { it.urlKey })
    }

    @Test
    fun `a daily item under one address and title at another time is another story`() {
        val today = Instant.ofEpochMilli(NOW).minus(Duration.ofHours(1))
        val feed = parseText(
            "<rss version=\"2.0\"><channel>" +
                "<item><guid>d2</guid><title>Weather</title><link>https://site.example/weather</link>" +
                "<pubDate>${rfc822(today)}</pubDate></item>" +
                "<item><guid>d1</guid><title>Weather</title><link>https://site.example/weather</link>" +
                "<pubDate>${rfc822(today.minus(Duration.ofDays(1)))}</pubDate></item>" +
                "</channel></rss>",
        )

        assertEquals(listOf("d2" to null, "d1" to null), feed.items.map { it.key to it.urlKey })
    }

    @Test
    fun `a summary every item of the document repeats is dropped, as a link site's Comments`() {
        val comments = "<description><![CDATA[<a href=\"https://news.example/item?id=%d\">Comments</a>]]></description>"
        val feed = parseText(
            "<rss version=\"2.0\"><channel>" +
                "<item><guid>1</guid><title>One</title>${comments.format(1)}</item>" +
                "<item><guid>2</guid><title>Two</title>${comments.format(2)}</item>" +
                "<item><guid>3</guid><title>Three</title></item>" +
                "</channel></rss>",
        )

        assertEquals(listOf<String?>(null, null, null), feed.items.map { it.summary })
    }

    @Test
    fun `summaries that differ, or one item's alone, are kept`() {
        val differ = parseText(
            "<rss version=\"2.0\"><channel>" +
                "<item><guid>1</guid><title>One</title><description>Comments</description></item>" +
                "<item><guid>2</guid><title>Two</title><description>Comments</description></item>" +
                "<item><guid>3</guid><title>Three</title><description>Something else</description></item>" +
                "</channel></rss>",
        )
        val alone = parseText(
            "<rss version=\"2.0\"><channel>" +
                "<item><guid>1</guid><title>One</title><description>Only one</description></item>" +
                "<item><guid>2</guid><title>Two</title></item>" +
                "</channel></rss>",
        )

        assertEquals(listOf("Comments", "Comments", "Something else"), differ.items.map { it.summary })
        assertEquals(listOf("Only one", null), alone.items.map { it.summary })
    }

    @Test
    fun `the shared summary is judged before the newest are cut, over the whole document`() {
        val item = "<item><guid>%d</guid><title>Item %d</title><description>%s</description></item>"
        val text = "<rss version=\"2.0\"><channel>" +
            // Without times the first 200 are kept; the one that differs is past them.
            (0 until 250).joinToString("") { item.format(it, it, if (it == 249) "Unlike" else "Same") } +
            "</channel></rss>"

        val feed = parseText(text)

        assertEquals(FeedParser.MAX_ITEMS, feed.items.size)
        assertTrue(feed.items.all { it.summary == "Same" }) { "${feed.items.map { it.summary }.distinct()}" }
    }

    @Test
    fun `the rule alone needs two summaries and leaves items without one as they are`() {
        val items = listOf("A", null, "A").mapIndexed { index, summary ->
            ParsedItem("k$index", null, null, "Title $index", summary, null, null)
        }

        assertEquals(listOf<String?>(null, null, null), FeedSummaries.withoutShared(items).map { it.summary })
        assertEquals(listOf("A", null), FeedSummaries.withoutShared(items.take(2)).map { it.summary })
    }

    @Test
    fun `a body over the size limit is cut and read in part`() {
        val item = "<item><guid>%d</guid><title>Item %d</title><description>${"x".repeat(1000)}</description></item>"
        val text = "<rss version=\"2.0\"><channel><title>Big</title>" +
            (0 until 200).joinToString("") { item.format(it, it) } + "</channel></rss>"
        val limited = CappedInputStream(ByteArrayInputStream(text.toByteArray()), 50_000)

        val parse = parser.parse(XmlBytes.of(limited), URL.toHttpUrl(), NOW) as FeedParse.Feed

        assertFalse(parse.feed.complete)
        assertTrue(parse.feed.items.size in 1..60) { "${parse.feed.items.size}" }
    }

    @Test
    fun `a page or another document is no feed`() {
        val html = parser.parse(XmlBytes.of(fixture("page-feeds.html").inputStream()), URL.toHttpUrl(), NOW)
        val opml = parser.parse(XmlBytes.of(fixture("opml-nested.opml").inputStream()), URL.toHttpUrl(), NOW)

        assertTrue(html is FeedParse.NotAFeed) { "$html" }
        assertEquals(FeedParse.NotAFeed("opml"), opml)
    }

    // android.jar's org.xmlpull stubs throw when called; kXML's classes have to win on this classpath.
    @Test
    fun `the test classpath has kXML's XmlPullParser, not android_jar's stubs`() {
        assertEquals("org.kxml2.io.KXmlParser", testParsers.newParser().javaClass.name)
        org.junit.jupiter.api.Assertions.assertDoesNotThrow { org.xmlpull.v1.XmlPullParserException("x") }
    }

    // The benchmark builds' seed writes these for the baseline profile journey, which scrolls what they
    // give a new source: 20 cards each, most with a picture.
    @Test
    fun `the journey's feeds read whole, the articles with pictures`() {
        val articles = parse("journey/articles.xml", "https://feeds.example.org/articles.xml")
        val notes = parse("journey/notes.xml", "https://feeds.example.org/notes.xml")

        assertTrue(articles.complete && notes.complete)
        assertEquals(40, articles.items.size)
        assertEquals(25, notes.items.size)
        assertTrue(articles.items.take(20).count { it.imageUrl != null } >= 15)
    }

    @Test
    fun `the parser runs relaxed, with document declarations off`() {
        val settings = testParsers.newParser().readerSettings()

        assertTrue(settings.getFeature(FEATURE_RELAXED))
        assertTrue(settings.getFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES))
        assertFalse(settings.getFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_DOCDECL))
    }

    private fun parse(name: String, url: String, httpCharset: String? = null): ParsedFeed {
        val parse = parser.parse(XmlBytes.of(fixture(name).inputStream(), httpCharset), url.toHttpUrl(), NOW)
        return (parse as FeedParse.Feed).feed
    }

    private fun parseText(text: String): ParsedFeed =
        (parser.parse(XmlBytes.of(text.byteInputStream()), URL.toHttpUrl(), NOW) as FeedParse.Feed).feed

    private fun rfc822(instant: Instant): String =
        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(instant.atOffset(java.time.ZoneOffset.UTC))

    private companion object {

        const val URL = "https://zpravy.example.cz/rss"

        val NOW = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()
    }
}
