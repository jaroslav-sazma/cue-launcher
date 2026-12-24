package app.cue.launcher.data.reader.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ReaderTextTest {

    @Test
    fun `named, decimal and hex references are decoded, unknown and unclosed ones stay as written`() {
        assertEquals(
            "AT&T – 5${Char(0xA0)}€ “quoted” čeština",
            HtmlEntities.decode("AT&amp;T &ndash; 5&nbsp;&euro; &ldquo;quoted&rdquo; &ccaron;e&scaron;tina"),
        )
        assertEquals("A – B — C", HtmlEntities.decode("A &#8211; B &#x2014; C"))
        assertEquals("&unknownname; & &amp", HtmlEntities.decode("&unknownname; & &amp"))
    }

    @Test
    fun `a text of bare ampersands decodes in linear time, a reference at its end included`() {
        val bare = "&".repeat(200_000)

        assertTimeoutPreemptively(Duration.ofSeconds(1)) {
            assertEquals("$bare;x&", HtmlEntities.decode("$bare;x&amp;"))
        }
        assertEquals("&;", HtmlEntities.decode("&;"))
    }

    @Test
    fun `references that cannot be characters become the replacement character, the C1 range reads as windows-1252`() {
        assertEquals("�|�|�", HtmlEntities.decode("&#0;|&#xD800;|&#x110000;"))
        assertEquals("–“”", HtmlEntities.decode("&#150;&#147;&#148;"))
    }

    @Test
    fun `markup goes before references are decoded, so an escaped tag stays text`() {
        assertEquals("Use the <video> tag", ReaderText.fromHtml("Use the &lt;video&gt; tag"))
        assertEquals("Bold and italic text", ReaderText.fromHtml("<b>Bold</b> and <i>italic</i> <span>text</span>"))
    }

    @Test
    fun `scripts, styles and comments are removed with their content, block elements leave a space`() {
        val html = "<p>One</p><script>var a = '<p>';</script><style>p { color: red }</style><!-- hidden --><p>Two</p>"

        assertEquals("One Two", ReaderText.fromHtml(html))
    }

    @Test
    fun `a lone less-than sign and an unclosed tag are kept as text`() {
        assertEquals("1 < 2", ReaderText.fromHtml("1 < 2"))
        assertEquals("tail <b", ReaderText.fromHtml("tail <b"))
    }

    @Test
    fun `whitespace collapses, one no-break space stays, invisible format characters go`() {
        val nbsp = Char(0xA0)
        assertEquals("a b 5${nbsp}%", ReaderText.collapse("  a \n\t b   5$nbsp%  "))
        assertEquals("ab", ReaderText.collapse("a${Char(0x200B)}${Char(0x202E)}b"))
    }

    @Test
    fun `a long text is cut at a word with an ellipsis, a short one is left alone`() {
        val text = "word ".repeat(100).trim()
        val cut = ReaderText.ellipsize(text, ReaderText.SUMMARY_MAX)

        assertTrue(cut.length <= ReaderText.SUMMARY_MAX) { cut }
        assertTrue(cut.endsWith("word…")) { cut }
        assertEquals("short", ReaderText.ellipsize("short", ReaderText.SUMMARY_MAX))
    }

    @Test
    fun `a cut never splits a surrogate pair`() {
        val text = "a".repeat(9) + "😀" + "b".repeat(10)
        val cut = ReaderText.ellipsize(text, 11)

        assertTrue(cut.none { Character.isSurrogate(it) } || cut.contains("😀")) { cut }
    }

    @Test
    fun `a cut through a pair, or right after a lone high surrogate, keeps no half`() {
        val pair = "a".repeat(9) + "😀"
        assertEquals("a".repeat(9), withoutHalfPair(pair.take(10)))
        assertEquals(pair, withoutHalfPair(pair.take(11)))
        assertEquals("a".repeat(9) + "…", ReaderText.ellipsize(pair + "b", 10))

        val lone = "a".repeat(9) + Char(0xD83D) + "bc"
        assertEquals("a".repeat(9) + "…", ReaderText.ellipsize(lone, 11))
        assertEquals("a".repeat(9), withoutHalfPair("a".repeat(9) + Char(0xD83D)))
    }

    @Test
    fun `an own name is taken as written, so entities stay and a second pass changes nothing`() {
        assertEquals("Q&amp;A", ownName("Q&amp;A"))
        assertEquals("&lt;b&gt; & co", ownName(" &lt;b&gt;\n & co "))
        assertEquals("Live scores", ownName(" Live\n\tscores${Char(0x202E)} "))
        listOf("Q&amp;A", "AT&T", "x".repeat(ReaderText.FEED_TITLE_MAX + 5), "Scores").forEach { raw ->
            val once = ownName(raw)
            assertEquals(once, ownName(once)) { raw }
        }
    }

    @Test
    fun `an own name cut by its field's limit drops the half pair and is not cut again`() {
        val typed = "a".repeat(ReaderText.FEED_TITLE_MAX - 1) + "😀"
        val field = withoutHalfPair(typed.take(ReaderText.FEED_TITLE_MAX))

        assertEquals("a".repeat(ReaderText.FEED_TITLE_MAX - 1), field)
        assertEquals(field, ownName(field))
        assertEquals("ab", ownName("ab" + Char(0xD83D)))
    }
}
