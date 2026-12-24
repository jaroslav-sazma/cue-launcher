package app.cue.launcher.data.reader.html

import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.feed.HtmlAttributes
import app.cue.launcher.data.reader.feed.XmlBytes
import app.cue.launcher.data.reader.text.ReaderText
import okhttp3.HttpUrl
import java.io.InputStream
import java.nio.charset.Charset

data class FeedLink(val url: String, val title: String?)

enum class IconRel { APPLE_TOUCH, ICON, FAVICON }

data class IconCandidate(val url: String, val rel: IconRel, val size: Int?)

data class HtmlHead(
    val title: String?,
    val base: String,
    val feeds: List<FeedLink>,
    // In the order the reader tries them: the largest apple-touch-icon, the largest raster icon, the
    // site's /favicon.ico. SVG is skipped in v1; the monogram is what is left when none of these loads.
    val icons: List<IconCandidate>,
)

// Scripts and comments are passed over, so a <link> written inside a script is not one.
object HtmlHeadReader {

    const val MAX_BYTES = 256 * 1024

    fun read(input: InputStream, pageUrl: HttpUrl, httpCharset: String?): HtmlHead {
        val bytes = readHead(input)
        val head = String(bytes, charsetOf(bytes, httpCharset))
        return parse(head, pageUrl)
    }

    fun parse(text: String, pageUrl: HttpUrl): HtmlHead {
        val tags = Tags(text)
        var title: String? = null
        var base: HttpUrl? = null
        val links = ArrayList<Map<String, String>>()
        var tag = tags.next()
        while (tag != null && tag.name != "body" && tag.name != "/head") {
            when {
                tag.name == "title" && title == null -> title = tags.textUntil("title")
                tag.name == "base" && base == null -> base = ReaderUrls.link(pageUrl, tag.attributes["href"])
                tag.name == "link" -> links.add(tag.attributes)
            }
            tag = tags.next()
        }
        val resolved = base ?: pageUrl
        return HtmlHead(
            title = title?.let(ReaderText::fromText)?.takeIf { it.isNotEmpty() }
                ?.let { ReaderText.ellipsize(it, ReaderText.FEED_TITLE_MAX) },
            base = resolved.toString(),
            feeds = feedsOf(links, resolved),
            icons = iconsOf(links, resolved),
        )
    }

    private fun feedsOf(links: List<Map<String, String>>, base: HttpUrl): List<FeedLink> = links
        .filter { link ->
            val rel = relations(link)
            "alternate" in rel && "stylesheet" !in rel && link["type"]?.trim()?.lowercase() in FEED_TYPES
        }
        .mapNotNull { link ->
            val url = ReaderUrls.link(base, link["href"])?.toString()?.let(ReaderUrls::source)?.toString()
            url?.let { FeedLink(it, link["title"]?.let(ReaderText::fromText)?.takeIf(String::isNotEmpty)) }
        }
        .distinctBy { it.url }

    private fun iconsOf(links: List<Map<String, String>>, base: HttpUrl): List<IconCandidate> {
        val declared = links.mapNotNull { link ->
            val rel = relations(link)
            val kind = when {
                "apple-touch-icon" in rel || "apple-touch-icon-precomposed" in rel -> IconRel.APPLE_TOUCH
                "icon" in rel -> IconRel.ICON
                else -> null
            }
            val url = ReaderUrls.image(base, link["href"])
            val vector = link["type"]?.lowercase()?.contains("svg") == true ||
                url?.encodedPath?.lowercase()?.endsWith(".svg") == true ||
                link["sizes"]?.trim()?.lowercase() == "any"
            if (kind == null || url == null || vector) {
                null
            } else {
                IconCandidate(url.toString(), kind, largest(link["sizes"]))
            }
        }
        val ordered = IconRel.entries.flatMap { rel ->
            declared.filter { it.rel == rel }.sortedByDescending { it.size ?: 0 }
        }
        return (ordered + favicon(base)).distinctBy { it.url }
    }

    fun favicon(page: HttpUrl): IconCandidate {
        val url = page.newBuilder().encodedPath("/favicon.ico").query(null).fragment(null).build()
        return IconCandidate(url.toString(), IconRel.FAVICON, null)
    }

    private fun relations(link: Map<String, String>): Set<String> =
        link["rel"]?.lowercase()?.split(WHITESPACE)?.filter(String::isNotEmpty)?.toSet().orEmpty()

    private fun largest(sizes: String?): Int? = sizes?.lowercase()?.split(WHITESPACE)
        ?.mapNotNull { SIZE.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
        ?.maxOrNull()

    private fun readHead(input: InputStream): ByteArray {
        val buffer = ByteArray(MAX_BYTES)
        var read = 0
        var done = false
        while (!done && read < MAX_BYTES) {
            val count = input.read(buffer, read, MAX_BYTES - read)
            val from = (read - HEAD_CLOSE.length).coerceAtLeast(0)
            if (count > 0) read += count
            done = count < 0 || endsHead(buffer, from, read)
        }
        return buffer.copyOf(read)
    }

    // A look for </head> in what the last read added, in ASCII, which every charset a page might use
    // spells it in.
    private fun endsHead(buffer: ByteArray, from: Int, to: Int): Boolean =
        String(buffer, from, to - from, Charsets.ISO_8859_1).contains(HEAD_CLOSE, ignoreCase = true)

    private const val HEAD_CLOSE = "</head"

    // BOM, the HTTP header's charset, <meta charset> or the http-equiv form, then UTF-8.
    private fun charsetOf(bytes: ByteArray, httpCharset: String?): Charset {
        val meta = META_CHARSET.find(String(bytes, Charsets.ISO_8859_1))?.groupValues?.get(1)
        return XmlBytes.bomOf(bytes) ?: XmlBytes.supported(httpCharset) ?: XmlBytes.supported(meta) ?: Charsets.UTF_8
    }

    private val FEED_TYPES = setOf("application/rss+xml", "application/atom+xml")

    private val WHITESPACE = Regex("""\s+""")

    private val SIZE = Regex("""\d+x(\d+)""")

    private val META_CHARSET = Regex(
        """<meta\b[^>]*?charset\s*=\s*["']?\s*([A-Za-z0-9._:-]+)""",
        RegexOption.IGNORE_CASE,
    )
}

private class Tag(val name: String, val attributes: Map<String, String>)

private class Tags(private val text: String) {

    private var index = 0

    fun next(): Tag? {
        while (index < text.length) {
            val open = text.indexOf('<', index)
            if (open < 0 || open + 1 >= text.length) break
            index = open + 1
            when {
                text.startsWith("<!--", open) -> index = after(text.indexOf("-->", open + COMMENT), COMMENT)
                text[open + 1] == '/' || text[open + 1].isLetter() -> return tagAt(open)
            }
        }
        index = text.length
        return null
    }

    fun textUntil(name: String): String {
        val close = text.indexOf("</$name", index, ignoreCase = true).takeIf { it >= 0 } ?: text.length
        return text.substring(index, close).also { index = close }
    }

    private fun tagAt(open: Int): Tag {
        val end = text.indexOf('>', open).takeIf { it >= 0 } ?: (text.length - 1)
        val raw = text.substring(open, end + 1)
        val closing = raw.startsWith("</")
        val name = raw.removePrefix("</").removePrefix("<").takeWhile { it.isLetterOrDigit() || it == '-' }.lowercase()
        index = end + 1
        if (!closing && name in RAW_TEXT) {
            index = after(text.indexOf("</$name", index, ignoreCase = true), 0)
        }
        return Tag(if (closing) "/$name" else name, if (closing) emptyMap() else HtmlAttributes.parse(raw))
    }

    private fun after(found: Int, length: Int): Int = if (found < 0) text.length else found + length

    private companion object {

        const val COMMENT = 3

        val RAW_TEXT = setOf("script", "style", "noscript", "template", "textarea")
    }
}
