package app.cue.launcher.data.reader.opml

import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.feed.BodyTooLargeException
import app.cue.launcher.data.reader.feed.CappedInputStream
import app.cue.launcher.data.reader.feed.MarkupTooLongException
import app.cue.launcher.data.reader.feed.XmlBytes
import app.cue.launcher.data.reader.feed.XmlParsers
import app.cue.launcher.data.reader.feed.attribute
import app.cue.launcher.data.reader.feed.readerSettings
import app.cue.launcher.data.reader.load.ReaderRules
import app.cue.launcher.data.reader.text.ReaderText
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlSerializer
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class OpmlSource(val url: String, val title: String?, val siteUrl: String?)

sealed interface OpmlRead {

    data class Sources(val sources: List<OpmlSource>, val repeated: Int, val unusable: Int) : OpmlRead

    data object NotOpml : OpmlRead

    data object TooLarge : OpmlRead
}

data class OpmlSummary(val toAdd: List<OpmlSource>, val alreadyPresent: Int, val unusable: Int, val overCap: Int) {

    val isEmpty: Boolean get() = toAdd.isEmpty() && alreadyPresent == 0 && unusable == 0 && overCap == 0
}

fun interface XmlSerializers {
    fun newSerializer(): XmlSerializer
}

// Folders are flattened. The attribute's name is matched in any case, as some exports write xmlurl,
// and no type is required: some leave it out, and Atom feeds are often marked rss.
class OpmlReader(private val parsers: XmlParsers) {

    fun read(input: InputStream): OpmlRead = try {
        val parser = XmlBytes.of(CappedInputStream(input, MAX_BYTES)).startParser(parsers.newParser().readerSettings())
        sourcesOf(parser)
    } catch (_: BodyTooLargeException) {
        OpmlRead.TooLarge
    } catch (_: XmlPullParserException) {
        OpmlRead.NotOpml
    } catch (_: MarkupTooLongException) {
        OpmlRead.NotOpml
    }

    private fun sourcesOf(parser: XmlPullParser): OpmlRead {
        var event = parser.next()
        while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) event = parser.next()
        if (event != XmlPullParser.START_TAG || !parser.name.equals("opml", ignoreCase = true)) return OpmlRead.NotOpml
        val sources = LinkedHashMap<String, OpmlSource>()
        var repeated = 0
        var unusable = 0
        // Up to the root's end, like a feed: what a server or an editor leaves after it is not read.
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.END_TAG && parser.depth == 1) break
            val raw = feedAddressOf(parser)
            val url = raw?.let(ReaderUrls::source)
            when {
                raw == null -> Unit
                url == null -> unusable++
                url.toString() in sources -> repeated++
                else -> sources[url.toString()] = OpmlSource(
                    url = url.toString(),
                    title = titleOf(parser) ?: url.host,
                    siteUrl = parser.attribute("htmlUrl")?.let(ReaderUrls::source)?.toString(),
                )
            }
        }
        return OpmlRead.Sources(sources.values.toList(), repeated, unusable)
    }

    private fun feedAddressOf(parser: XmlPullParser): String? {
        val outline = parser.eventType == XmlPullParser.START_TAG && parser.name.equals("outline", ignoreCase = true)
        return if (outline) parser.attribute("xmlUrl")?.takeIf(String::isNotBlank) else null
    }

    // A blank title is none: some exports write title="" beside a text.
    private fun titleOf(parser: XmlPullParser): String? = listOf("title", "text")
        .firstNotNullOfOrNull { name -> parser.attribute(name)?.let(ReaderText::fromText)?.takeIf(String::isNotEmpty) }
        ?.let { ReaderText.ellipsize(it, ReaderText.FEED_TITLE_MAX) }

    companion object {

        const val MAX_BYTES = 2L * 1024 * 1024

        // A file's repeat counts as one the reader already has, and what would go past the limit of
        // sources is not added.
        fun summarize(
            read: OpmlRead.Sources,
            existingUrls: Set<String>,
            limit: Int = ReaderRules.MAX_SOURCES,
        ): OpmlSummary {
            val (present, fresh) = read.sources.partition { it.url in existingUrls }
            val room = (limit - existingUrls.size).coerceAtLeast(0)
            return OpmlSummary(
                toAdd = fresh.take(room),
                alreadyPresent = present.size + read.repeated,
                unusable = read.unusable,
                overCap = (fresh.size - room).coerceAtLeast(0),
            )
        }
    }
}

// Through a serializer, never by joining strings, for the & in addresses and the quotes in names.
class OpmlWriter(private val serializers: XmlSerializers) {

    fun write(output: OutputStream, sources: List<OpmlSource>, title: String, createdAt: Long) {
        val xml = serializers.newSerializer()
        xml.setOutput(output, Charsets.UTF_8.name())
        xml.startDocument(Charsets.UTF_8.name(), null)
        xml.startTag(null, "opml").attribute(null, "version", "2.0")
        xml.text("$NEWLINE  ").startTag(null, "head")
        xml.text("$NEWLINE    ").startTag(null, "title").text(title).endTag(null, "title")
        xml.text("$NEWLINE    ").startTag(null, "dateCreated").text(rfc822(createdAt)).endTag(null, "dateCreated")
        xml.text("$NEWLINE  ").endTag(null, "head")
        xml.text("$NEWLINE  ").startTag(null, "body")
        sources.forEach { source ->
            val name = source.title ?: source.url
            xml.text("$NEWLINE    ").startTag(null, "outline")
                .attribute(null, "type", "rss")
                .attribute(null, "text", name)
                .attribute(null, "title", name)
                .attribute(null, "xmlUrl", source.url)
            source.siteUrl?.let { xml.attribute(null, "htmlUrl", it) }
            xml.endTag(null, "outline")
        }
        xml.text("$NEWLINE  ").endTag(null, "body")
        xml.text(NEWLINE).endTag(null, "opml")
        xml.endDocument()
        output.flush()
    }

    private fun rfc822(millis: Long): String =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC))

    private companion object {
        const val NEWLINE = "\n"
    }
}
