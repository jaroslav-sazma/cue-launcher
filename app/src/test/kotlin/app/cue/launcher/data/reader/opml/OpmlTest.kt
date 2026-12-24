package app.cue.launcher.data.reader.opml

import app.cue.launcher.data.reader.fixture
import app.cue.launcher.data.reader.testParsers
import app.cue.launcher.data.reader.testSerializers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class OpmlTest {

    private val reader = OpmlReader(testParsers)

    @Test
    fun `every outline with a feed address is read, however deep, in any case, through the address rule`() {
        val read = reader.read(fixture("opml-nested.opml").inputStream()) as OpmlRead.Sources

        assertEquals(
            listOf(
                OpmlSource("https://news.example/feed.xml", "Example News", "https://news.example/"),
                OpmlSource("https://blog.example/atom.xml", "Blog without type", "https://blog.example/"),
                OpmlSource("https://lower.example/rss", "Lower case", null),
                OpmlSource("https://known.example/rss", "Already there", null),
                OpmlSource("https://titles.example/feed?a=1&b=2", "Title wins", null),
            ),
            read.sources,
        )
        assertEquals(1, read.repeated)
        assertEquals(2, read.unusable)
    }

    @Test
    fun `the summary counts what is added, what the reader has, what is unusable and what goes past 500`() {
        val read = reader.read(fixture("opml-nested.opml").inputStream()) as OpmlRead.Sources

        val summary = OpmlReader.summarize(read, setOf("https://known.example/rss"))
        val nearlyFull = OpmlReader.summarize(read, (1..498).map { "https://s$it.example/" }.toSet())

        assertEquals(4, summary.toAdd.size)
        assertEquals(2, summary.alreadyPresent)
        assertEquals(2, summary.unusable)
        assertEquals(0, summary.overCap)
        assertEquals(2, nearlyFull.toAdd.size)
        assertEquals(3, nearlyFull.overCap)
    }

    @Test
    fun `a windows-1250 file, a file that is no OPML, one with no feeds and one over 2 MB`() {
        val czech = reader.read(fixture("opml-windows-1250.opml").inputStream()) as OpmlRead.Sources
        val empty = reader.read("<opml version=\"2.0\"><body><outline text=\"x\"/></body></opml>".byteInputStream())
        val huge = "<opml><body>" + "<outline text=\"padding\"/>".repeat(100_000) + "</body></opml>"

        assertEquals("Žluťoučký kůň", czech.sources.single().title)
        assertEquals(OpmlRead.NotOpml, reader.read(fixture("not-opml.xml").inputStream()))
        assertEquals(OpmlRead.NotOpml, reader.read(ByteArrayInputStream("not xml at all".toByteArray())))
        assertTrue(OpmlReader.summarize(empty as OpmlRead.Sources, emptySet()).isEmpty)
        assertEquals(OpmlRead.TooLarge, reader.read(ByteArrayInputStream(huge.toByteArray())))
    }

    @Test
    fun `a blank title is none, the text comes next, then the host, and nothing after the root is read`() {
        val file = "<opml version=\"2.0\"><body>" +
            "<outline title=\"\" text=\"Named by text\" xmlUrl=\"https://a.example/rss\"/>" +
            "<outline title=\"  \" text=\" \" xmlUrl=\"https://b.example/rss\"/>" +
            "<outline xmlUrl=\"https://c.example/rss\"/>" +
            "</body></opml>\n<script>if (a < b) {}</script>"

        val read = reader.read(file.byteInputStream()) as OpmlRead.Sources

        assertEquals(listOf("Named by text", "b.example", "c.example"), read.sources.map { it.title })
    }

    @Test
    fun `export is flat OPML 2_0 that escapes what it writes, and imports back to the same list`() {
        val sources = listOf(
            OpmlSource("https://news.example/feed?a=1&b=2", "News \"quoted\" & more", "https://news.example/"),
            OpmlSource("https://renamed.example/rss", "My own name", null),
        )
        val out = ByteArrayOutputStream()

        OpmlWriter(testSerializers).write(out, sources, "Reader", 1_766_491_200_000)
        val text = out.toString(Charsets.UTF_8)

        assertTrue(text.contains("<opml version=\"2.0\">")) { text }
        assertTrue(text.contains("xmlUrl=\"https://news.example/feed?a=1&amp;b=2\"")) { text }
        assertTrue(text.contains("<dateCreated>Tue, 23 Dec 2025 12:00:00 GMT</dateCreated>")) { text }
        // kXML puts a value with double quotes in single ones; either way the & is escaped.
        assertTrue(text.contains("News \"quoted\" &amp; more") || text.contains("News &quot;quoted&quot; &amp; more")) {
            text
        }
        val back = reader.read(ByteArrayInputStream(out.toByteArray())) as OpmlRead.Sources
        assertEquals(sources, back.sources)
    }
}
