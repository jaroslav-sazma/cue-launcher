package app.cue.launcher.data.scenario

import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderLimits
import app.cue.launcher.data.reader.ReaderTabConfig
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The reader's part of a whole configuration: optional, never written as null, and checked as a whole.
class ReaderConfigFormatTest {

    private val reader = ReaderConfig(
        enabled = true,
        feeds = listOf(
            ReaderFeedConfig(url = "https://example.org/feed.xml", title = "Example", siteUrl = "https://example.org/"),
            ReaderFeedConfig(
                url = "https://example.net/rss",
                title = "Example News – All",
                name = "Example News",
                siteUrl = "https://example.net/",
            ),
        ),
        tabs = listOf(ReaderTabConfig("https://example.com/"), ReaderTabConfig("https://news.example/", "News")),
    )

    @Test
    fun `the reader part goes there and back with a source's own name`() {
        val text = ScenarioFormat.encodeConfig(emptyList(), LauncherConfig(reader = reader))

        assertEquals(reader, config(text).reader)
    }

    @Test
    fun `a source without its own name, title or website writes none of them`() {
        val bare = ReaderConfig(enabled = false, feeds = listOf(ReaderFeedConfig(url = "https://example.org/feed")))
        val root = parse(ScenarioFormat.encodeConfig(emptyList(), LauncherConfig(reader = bare)))
        val feed = root.getValue("reader").jsonObject.getValue("feeds").jsonArray.single().jsonObject

        assertEquals(setOf("url"), feed.keys)
        assertEquals(bare, config(root.toString()).reader)
    }

    @Test
    fun `a tab writes its own name only when it has one`() {
        val tabs = encoded(reader).getValue("reader").jsonObject.getValue("tabs").jsonArray.map { it.jsonObject }

        assertEquals(setOf("url"), tabs[0].keys)
        assertEquals(setOf("url", "name"), tabs[1].keys)
        assertEquals(
            listOf(null, "Scores"),
            config(tabs("""{ "url": "https://a.example/" }, { "url": "https://b.example/", "name": "Scores" }"""))
                .reader!!.tabs.map { it.name },
        )
    }

    @Test
    fun `a configuration without the reader writes no reader field and reads back as none`() {
        val text = ScenarioFormat.encodeConfig(emptyList(), LauncherConfig())

        assertFalse("reader" in parse(text))
        assertNull(config(text).reader)
    }

    @Test
    fun `a reader written as null is read as no reader at all`() {
        val text = """{ "schemaVersion": 1, "scenarios": [], "drawer": {}, "reader": null }"""

        assertNull(config(text).reader)
    }

    @Test
    fun `a reader part alone does not make a file a configuration`() {
        val text = """{ "schemaVersion": 1, "scenarios": [], "reader": { "enabled": true, "feeds": [], "tabs": [] } }"""

        val read = ScenarioFormat.read(text)

        assertInstanceOf(ScenarioRead.Ok::class.java, read)
        assertNull((read as ScenarioRead.Ok).config)
    }

    @Test
    fun `a reader part without enabled is read, and leaves the switch as it is`() {
        val read = config(withReader("""{ "feeds": [ { "url": "https://a.example/feed" } ] }""")).reader

        assertEquals(ReaderConfig(feeds = listOf(ReaderFeedConfig("https://a.example/feed"))), read)
        assertNull(read?.enabled)
    }

    @Test
    fun `the switch is written whenever it is known, and never as null`() {
        val off = encoded(ReaderConfig(enabled = false))
        val unknown = encoded(ReaderConfig())

        assertEquals("false", off.getValue("reader").jsonObject.getValue("enabled").toString())
        assertFalse("enabled" in unknown.getValue("reader").jsonObject)
    }

    @Test
    fun `the scenarios-only export never carries the reader`() {
        val text = ScenarioFormat.encodeSet("Mine", emptyList())

        assertFalse("reader" in parse(text))
    }

    @Test
    fun `addresses are read in the form the rule gives them`() {
        val read = config(
            withReader(
                """{ "enabled": true,
                     "feeds": [ { "url": "HTTPS://Příklad.CZ/feed", "siteUrl": "https://WWW.Example.org/" } ],
                     "tabs": [ { "url": "https://Example.COM/Path" } ] }""",
            ),
        ).reader

        assertNotNull(read)
        assertEquals("https://xn--pklad-zsa96e.cz/feed", read!!.feeds.single().url)
        assertEquals("https://example.com/Path", read.tabs.single().url)
        assertEquals("https://www.example.org/", read.feeds.single().siteUrl)
    }

    @Test
    fun `more sources or tabs than the reader holds refuse the whole configuration`() {
        val feeds = (0..ReaderLimits.MAX_SOURCES).joinToString { """{ "url": "https://s$it.example/feed" }""" }
        val tabs = (0..ReaderLimits.MAX_TABS).joinToString { """{ "url": "https://t$it.example/" }""" }

        assertEquals(
            ScenarioDefect.TooMany("reader.feeds", ReaderLimits.MAX_SOURCES),
            defect(withReader("""{ "enabled": true, "feeds": [ $feeds ] }""")),
        )
        assertEquals(
            ScenarioDefect.TooMany("reader.tabs", ReaderLimits.MAX_TABS),
            defect(withReader("""{ "enabled": true, "tabs": [ $tabs ] }""")),
        )
    }

    @Test
    fun `a title or name over the cap refuses the whole configuration and names the field`() {
        val long = "x".repeat(ReaderLimits.TITLE_MAX + 1)

        assertEquals(
            ScenarioDefect.TooLong("reader.feeds[1].title", ReaderLimits.TITLE_MAX),
            defect(feeds("""{ "url": "https://a.example/" }, { "url": "https://b.example/", "title": "$long" }""")),
        )
        assertEquals(
            ScenarioDefect.TooLong("reader.feeds[0].name", ReaderLimits.TITLE_MAX),
            defect(feeds("""{ "url": "https://a.example/", "name": "$long" }""")),
        )
        assertEquals(
            ScenarioDefect.TooLong("reader.tabs[1].name", ReaderLimits.TITLE_MAX),
            defect(tabs("""{ "url": "https://a.example/" }, { "url": "https://b.example/", "name": "$long" }""")),
        )
        val capped = "x".repeat(ReaderLimits.TITLE_MAX)
        val read = config(tabs("""{ "url": "https://a.example/", "name": "$capped" }""")).reader
        assertEquals(capped, read!!.tabs[0].name)
    }

    @Test
    fun `a tab with an overlong name and an address the rule refuses names its name`() {
        val long = "x".repeat(ReaderLimits.TITLE_MAX + 1)

        assertEquals(
            ScenarioDefect.TooLong("reader.tabs[0].name", ReaderLimits.TITLE_MAX),
            defect(tabs("""{ "url": "file:///x", "name": "$long" }""")),
        )
    }

    @Test
    fun `an address the rule refuses refuses the whole configuration and names the field`() {
        val tooLong = "https://example.org/" + "a".repeat(2048)

        assertEquals(
            ScenarioDefect.InvalidAddress("reader.feeds[3].url"),
            defect(
                feeds(
                    """{ "url": "https://a.example/" }, { "url": "https://b.example/" },
                       { "url": "https://c.example/" }, { "url": "http://d.example/" }""",
                ),
            ),
        )
        assertEquals(
            ScenarioDefect.InvalidAddress("reader.feeds[0].url"),
            defect(feeds("""{ "url": "https://user:secret@a.example/feed" }""")),
        )
        assertEquals(
            ScenarioDefect.TooLong("reader.feeds[0].url", 2048),
            defect(feeds("""{ "url": "$tooLong" }""")),
        )
        assertEquals(
            ScenarioDefect.InvalidAddress("reader.feeds[0].siteUrl"),
            defect(feeds("""{ "url": "https://a.example/feed", "siteUrl": "javascript:alert(1)" }""")),
        )
        assertEquals(
            ScenarioDefect.InvalidAddress("reader.tabs[1].url"),
            defect(tabs("""{ "url": "https://a.example/" }, { "url": "file:///x" }""")),
        )
        assertEquals(
            ScenarioDefect.InvalidAddress("reader.tabs[0].url"),
            defect(tabs("""{ "url": "https://[::1" }""")),
        )
    }

    @Test
    fun `an address listed twice refuses the whole configuration and names the second`() {
        assertEquals(
            ScenarioDefect.DuplicateAddress("reader.feeds[1].url"),
            defect(feeds("""{ "url": "https://a.example/feed" }, { "url": "https://A.EXAMPLE/feed" }""")),
        )
        assertEquals(
            ScenarioDefect.DuplicateAddress("reader.tabs[2].url"),
            defect(
                withReader(
                    """{ "enabled": true, "tabs": [ { "url": "https://a.example/" }, { "url": "https://b.example/" },
                       { "url": "https://a.example/" } ] }""",
                ),
            ),
        )
    }

    @Test
    fun `addresses the reader would store as one are duplicates`() {
        assertEquals(
            ScenarioDefect.DuplicateAddress("reader.tabs[1].url"),
            defect(tabs("""{ "url": "https://a.example" }, { "url": "https://a.example/" }""")),
        )
        assertEquals(
            ScenarioDefect.DuplicateAddress("reader.feeds[1].url"),
            defect(feeds("""{ "url": "https://a.example:443/feed" }, { "url": "HTTPS://A.example/feed" }""")),
        )
        assertEquals(
            ScenarioDefect.DuplicateAddress("reader.feeds[1].url"),
            defect(feeds("""{ "url": "https://a.example/x/../feed" }, { "url": "https://a.example/feed" }""")),
        )
    }

    @Test
    fun `http and an address without a scheme are refused, not rewritten`() {
        assertEquals(
            ScenarioDefect.InvalidAddress("reader.tabs[0].url"),
            defect(tabs("""{ "url": "a.example/" }""")),
        )
        assertEquals(
            ScenarioDefect.InvalidAddress("reader.feeds[0].siteUrl"),
            defect(feeds("""{ "url": "https://a.example/feed", "siteUrl": "http://a.example/" }""")),
        )
    }

    @Test
    fun `an address is too long by its stored, encoded form`() {
        val path = "é".repeat(400)

        assertEquals(
            ScenarioDefect.TooLong("reader.tabs[0].url", 2048),
            defect(tabs("""{ "url": "https://a.example/$path" }""")),
        )
    }

    @Test
    fun `a feed and a tab may share an address`() {
        val read = config(
            withReader(
                """{ "enabled": true, "feeds": [ { "url": "https://a.example/" } ],
                     "tabs": [ { "url": "https://a.example/" } ] }""",
            ),
        )

        val reader = requireNotNull(read.reader)
        assertTrue(reader.feeds.isNotEmpty() && reader.tabs.isNotEmpty())
    }

    private fun feeds(entries: String) = withReader("""{ "enabled": true, "feeds": [ $entries ] }""")

    private fun tabs(entries: String) = withReader("""{ "enabled": true, "tabs": [ $entries ] }""")

    private fun withReader(part: String) = """{ "schemaVersion": 1, "scenarios": [], "drawer": {}, "reader": $part }"""

    private fun parse(text: String): JsonObject = scenarioJson.parseToJsonElement(text).jsonObject

    private fun encoded(reader: ReaderConfig): JsonObject =
        parse(ScenarioFormat.encodeConfig(emptyList(), LauncherConfig(reader = reader)))

    private fun config(text: String): LauncherConfig {
        val read = ScenarioFormat.read(text)
        assertInstanceOf(ScenarioRead.Ok::class.java, read) { "$read" }
        return requireNotNull((read as ScenarioRead.Ok).config) { "not read as a configuration" }
    }

    private fun defect(text: String): ScenarioDefect {
        val read = ScenarioFormat.read(text)
        assertInstanceOf(ScenarioRead.Failed::class.java, read) { "$read" }
        return (read as ScenarioRead.Failed).defect
    }
}
