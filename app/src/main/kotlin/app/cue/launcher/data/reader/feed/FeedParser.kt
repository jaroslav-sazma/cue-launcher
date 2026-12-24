package app.cue.launcher.data.reader.feed

import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.text.ReaderText
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.security.MessageDigest

enum class FeedFormat { RSS, ATOM, RDF }

data class ParsedItem(
    val key: String,
    val url: String?,
    // Null when the document links another item with another title or time to the same address: only
    // an address that names one story in its document may merge with another feed's article.
    val urlKey: String?,
    val title: String,
    val summary: String?,
    val imageUrl: String?,
    // As the feed gives it; the future is clipped only when the article is first stored.
    val publishedAt: Long?,
    // Only a declared width earns it; without one the thumbnail is measured once it is downloaded.
    val bigImageUrl: String? = null,
)

data class ParsedFeed(
    val format: FeedFormat,
    val title: String?,
    val siteUrl: String?,
    // The newest by their time, newest first, at most MAX_ITEMS.
    val items: List<ParsedItem>,
    // Every item key the document holds, kept or not. Any document's say what the feed still lists;
    // only a complete one's what it no longer does.
    val presentKeys: Set<String>,
    // False when the document broke off, was cut at a limit, held too many items or had its root
    // closed by the parser rather than by its own end tag.
    val complete: Boolean,
)

sealed interface FeedParse {

    data class Feed(val feed: ParsedFeed) : FeedParse

    data class NotAFeed(val root: String?) : FeedParse
}

class FeedParser(private val parsers: XmlParsers, private val slots: ImageSlots) {

    fun parse(bytes: XmlBytes, documentUrl: HttpUrl?, nowMillis: Long): FeedParse {
        val parser = bytes.startParser(parsers.newParser().readerSettings())
        return FeedReading(parser, documentUrl, slots, bytes::closed).read(nowMillis)
    }

    companion object {

        const val MAX_ITEMS = 200

        const val MAX_DOCUMENT_ITEMS = 2000

        const val MAX_RAW_TEXT = 32_768

        const val MAX_KEY = 512

        const val MAX_IMAGES = 16
    }
}

private class TooManyItems : RuntimeException()

@Suppress("TooManyFunctions")
private class FeedReading(
    private val p: XmlPullParser,
    private val documentUrl: HttpUrl?,
    private val slots: ImageSlots,
    private val closes: (String) -> Boolean,
) {

    private val bases = ArrayList<HttpUrl?>()

    private var format = FeedFormat.RSS

    private var feedTitle: String? = null

    private var siteUrl: HttpUrl? = null

    private val items = ArrayList<ParsedItem>()

    private val keys = LinkedHashSet<String>()

    private var lastItem: ParsedItem? = null

    // Complete exactly when the parser reaches the root's own END_TAG and "</root>" itself went past.
    // Nothing after it is parsed (servers append whitespace, comments, a BOM, a PHP warning, a
    // <script>); the fetcher only drains it for the fingerprint. Whatever the parser throws on bytes
    // from anywhere means a broken document, and what was read before it stands.
    @Suppress("TooGenericExceptionCaught", "ReturnCount")
    fun read(now: Long): FeedParse {
        val root = try {
            root()
        } catch (_: XmlPullParserException) {
            return FeedParse.NotAFeed(null)
        } catch (_: MarkupTooLongException) {
            return FeedParse.NotAFeed(null)
        }
        if (root == null) return FeedParse.NotAFeed(p.name?.takeIf { p.eventType == XmlPullParser.START_TAG })
        format = root
        val rootPrefix = p.prefix
        val rootLocal = p.name
        val complete = try {
            children(::rootChild)
            val own = p.name == rootLocal && p.prefix == rootPrefix
            val closed = closes(rootPrefix?.let { "$it:$rootLocal" } ?: rootLocal)
            // Closed by the relaxed parser itself: the last item read may be a torso.
            if (own && !closed) dropLastItem()
            own && closed
        } catch (_: XmlPullParserException) {
            false
        } catch (_: BodyTooLargeException) {
            false
        } catch (_: MarkupTooLongException) {
            false
        } catch (_: RuntimeException) {
            false
        }
        return FeedParse.Feed(build(now, complete))
    }

    private fun dropLastItem() {
        lastItem?.let {
            items.remove(it)
            keys.remove(it.key)
        }
    }

    private fun root(): FeedFormat? {
        var event = next()
        while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) event = next()
        val namespace = NAMESPACES[p.namespace.orEmpty().trimEnd('/')]
        return when {
            event != XmlPullParser.START_TAG -> null
            p.name.equals("rss", ignoreCase = true) -> FeedFormat.RSS
            p.name == "feed" && (namespace == null || namespace == "atom") -> FeedFormat.ATOM
            p.name.substringAfter(':') == "RDF" && (namespace == "rdf" || p.prefix == "rdf") -> FeedFormat.RDF
            else -> null
        }
    }

    private fun rootChild(name: String) {
        when {
            format == FeedFormat.ATOM -> channelChild(name)
            name == "channel" -> children { channelChild(it) }
            name == "item" -> item()
        }
    }

    private fun channelChild(name: String) {
        when (name) {
            "title" -> if (feedTitle == null) {
                feedTitle = typedText().let { (raw, type) -> clean(raw, type) }
                    .takeIf { it.isNotEmpty() }?.let { ReaderText.ellipsize(it, ReaderText.FEED_TITLE_MAX) }
            }
            "link" -> if (siteUrl == null) {
                siteUrl = if (format == FeedFormat.ATOM) alternate() else ReaderUrls.link(base(), text())
            }
            "item" -> if (format != FeedFormat.ATOM) item()
            "entry" -> if (format == FeedFormat.ATOM) item()
        }
    }

    private fun item() {
        if (keys.size >= FeedParser.MAX_DOCUMENT_ITEMS) throw TooManyItems()
        val draft = ItemDraft(base(), attribute("about"))
        children { name -> itemChild(name, draft) }
        val item = draft.finish(slots)
        lastItem = if (keys.add(item.key)) item.also(items::add) else null
    }

    @Suppress("CyclomaticComplexMethod")
    private fun itemChild(name: String, draft: ItemDraft) {
        when (name) {
            "title" -> draft.title = draft.title ?: typedText()
            "link" -> when {
                format != FeedFormat.ATOM -> draft.link = draft.link ?: ReaderUrls.link(base(), text())
                relation() == "enclosure" -> enclosure(draft.images, attribute("type"), attribute("href"))
                else -> draft.link = draft.link ?: alternate()
            }
            "atom:link" -> if (relation() == "alternate") draft.link = draft.link ?: alternate()
            "guid" -> if (draft.guid == null) {
                draft.guidIsPermaLink = !attribute("isPermaLink").equals("false", ignoreCase = true)
                draft.guid = text().trim()
            }
            "id" -> draft.id = draft.id ?: text().trim()
            "description", "summary" -> draft.summary = draft.summary ?: typedText()
            "content:encoded" -> draft.content = draft.content ?: (text() to TextType.HTML)
            "content" -> draft.content = draft.content ?: typedText(draft.inline)
            "pubdate" -> draft.pubDate = draft.pubDate ?: text()
            "published", "atom:published" -> draft.published = draft.published ?: text()
            "updated", "atom:updated" -> draft.updated = draft.updated ?: text()
            "dc:date" -> draft.dcDate = draft.dcDate ?: text()
            "enclosure" -> enclosure(draft.images, attribute("type"), attribute("url"))
            "media:thumbnail", "media:content", "media:group" -> media(name, draft.images, 0)
        }
    }

    // The type is an attribute of the start tag, so it is read before the text moves past it.
    private fun typedText(inline: MutableList<ImageCandidate>? = null): Pair<String, TextType> {
        val type = textType()
        return (if (type == TextType.XHTML) text(inline) else text()) to type
    }

    private fun media(name: String, images: MutableList<ImageCandidate>, depth: Int) {
        if (depth > MAX_MEDIA_DEPTH) return
        when (name) {
            "media:thumbnail" -> image(images, ImageSource.THUMBNAIL, attribute("url"))
            "media:content" -> {
                val medium = attribute("medium")?.lowercase()
                val type = attribute("type")?.lowercase()
                // Without either, media:content is taken for a picture, which is what it is in feeds.
                val undeclared = medium == null && type == null
                if (medium == "image" || type?.startsWith("image/") == true || undeclared) {
                    image(images, ImageSource.CONTENT, attribute("url"))
                }
                children { media(it, images, depth + 1) }
            }
            "media:group" -> children { media(it, images, depth + 1) }
        }
    }

    private fun enclosure(images: MutableList<ImageCandidate>, type: String?, href: String?) {
        if (images.size < FeedParser.MAX_IMAGES && type?.lowercase()?.startsWith("image/") == true) {
            ReaderUrls.image(base(), href)?.let { images.add(ImageCandidate(ImageSource.ENCLOSURE, it, null, null)) }
        }
    }

    private fun image(images: MutableList<ImageCandidate>, source: ImageSource, href: String?) {
        if (images.size >= FeedParser.MAX_IMAGES) return
        val url = ReaderUrls.image(base(), href) ?: return
        val width = attribute("width")?.let(FeedImages::dimension)
        val height = attribute("height")?.let(FeedImages::dimension)
        images.add(ImageCandidate(source, url, width, height))
    }

    private fun alternate(): HttpUrl? =
        if (relation() == "alternate") ReaderUrls.link(base(), attribute("href")) else null

    private fun relation(): String = attribute("rel")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "alternate"

    private fun textType(): TextType = if (format != FeedFormat.ATOM) {
        TextType.HTML
    } else {
        when (val type = attribute("type")?.trim()?.lowercase()) {
            null, "", "text", "text/plain" -> TextType.TEXT
            "xhtml", "application/xhtml+xml" -> TextType.XHTML
            else -> if ("html" in type) TextType.HTML else TextType.TEXT
        }
    }

    private fun build(now: Long, complete: Boolean): ParsedFeed {
        // An address several items share is one article only when they all carry one title and one time,
        // a story the feed lists twice. With different titles it is a page they all point to, such as
        // the front page; with one title at different times, a daily item whose page is reused.
        val stories = items.filter { it.urlKey != null }.groupBy { it.urlKey }
            .mapValues { (_, same) -> same.distinctBy { it.title to it.publishedAt }.size }
        val kept = FeedSummaries.withoutShared(items)
            .filter { it.title.isNotEmpty() }
            .map { if ((stories[it.urlKey] ?: 0) > 1) it.copy(urlKey = null) else it }
            .sortedByDescending { minOf(it.publishedAt ?: now, now) }
            .take(FeedParser.MAX_ITEMS)
        return ParsedFeed(format, feedTitle, siteUrl?.toString(), kept, keys.toSet(), complete)
    }

    // The element's whole text, nested markup included (Atom's xhtml), up to the raw limit; what is
    // over it is read past, not kept. Of its pictures only the first usable one is ever taken.
    private fun text(inline: MutableList<ImageCandidate>? = null): String {
        val depth = p.depth
        val out = StringBuilder()
        while (true) {
            when (next()) {
                XmlPullParser.TEXT -> {
                    val room = FeedParser.MAX_RAW_TEXT - out.length
                    if (room > 0) out.append(p.text, 0, minOf(p.text.length, room))
                }
                XmlPullParser.START_TAG -> {
                    val wanted = inline?.takeIf { it.none(ImageCandidate::usable) }
                    if (wanted != null && p.name.equals("img", ignoreCase = true)) {
                        image(wanted, ImageSource.INLINE, attribute("src"))
                    }
                    if (out.length < FeedParser.MAX_RAW_TEXT) out.append(' ')
                }
                XmlPullParser.END_TAG -> if (p.depth == depth) return out.toString()
                XmlPullParser.END_DOCUMENT -> throw XmlPullParserException(TRUNCATED)
            }
        }
    }

    private inline fun children(onChild: (String) -> Unit) {
        val depth = p.depth
        while (true) {
            when (next()) {
                XmlPullParser.START_TAG -> {
                    val childDepth = p.depth
                    onChild(name())
                    skipTo(childDepth)
                }
                XmlPullParser.END_TAG -> if (p.depth == depth) return
                XmlPullParser.END_DOCUMENT -> throw XmlPullParserException(TRUNCATED)
            }
        }
    }

    private fun skipTo(depth: Int) {
        while (!(p.eventType == XmlPullParser.END_TAG && p.depth == depth)) {
            if (next() == XmlPullParser.END_DOCUMENT) throw XmlPullParserException(TRUNCATED)
        }
    }

    private fun next(): Int {
        val event = p.next()
        if (event == XmlPullParser.START_TAG) {
            while (bases.size >= p.depth) bases.removeAt(bases.lastIndex)
            val parent = bases.lastOrNull() ?: documentUrl
            bases.add(xmlBase()?.let { ReaderUrls.link(parent, it) } ?: parent)
        }
        return event
    }

    private fun base(): HttpUrl? = bases.getOrNull(p.depth - 1) ?: documentUrl

    private fun xmlBase(): String? = (0 until p.attributeCount).firstOrNull { index ->
        val name = p.getAttributeName(index)
        name == "xml:base" || name == "base" &&
            (p.getAttributeNamespace(index) == XML_NAMESPACE || p.getAttributePrefix(index) == "xml")
    }?.let(p::getAttributeValue)

    private fun attribute(name: String): String? = p.attribute(name)

    // The element's name as the rules above match it: a known namespace by its usual prefix, Atom's
    // own without one in an Atom document, RSS 1.0's and RSS 2.0's never; an undeclared prefix, which
    // the relaxed parser lets through, as it is written.
    private fun name(): String {
        val local = p.name.substringAfter(':').lowercase()
        val prefix = NAMESPACES[p.namespace.orEmpty().trimEnd('/')]
            ?: p.prefix?.lowercase()
            ?: p.name.substringBefore(':', "").lowercase()
        return when {
            prefix.isEmpty() || prefix == "rss" -> local
            prefix == "atom" && format == FeedFormat.ATOM -> local
            else -> "$prefix:$local"
        }
    }

    private companion object {

        const val XML_NAMESPACE = "http://www.w3.org/XML/1998/namespace"

        const val MAX_MEDIA_DEPTH = 3

        const val TRUNCATED = "the document ends inside an element"

        val NAMESPACES = mapOf(
            "http://www.w3.org/2005/Atom" to "atom",
            "http://purl.org/atom/ns#" to "atom",
            "http://purl.org/rss/1.0" to "rss",
            "http://my.netscape.com/rdf/simple/0.9" to "rss",
            "http://backend.userland.com/rss2" to "rss",
            "http://www.w3.org/1999/02/22-rdf-syntax-ns#" to "rdf",
            "http://purl.org/dc/elements/1.1" to "dc",
            "http://purl.org/dc/terms" to "dcterms",
            "http://purl.org/rss/1.0/modules/content" to "content",
            "http://search.yahoo.com/mrss" to "media",
            "http://www.w3.org/1999/xhtml" to "xhtml",
        )
    }
}

internal enum class TextType { TEXT, HTML, XHTML }

internal fun clean(raw: String, type: TextType): String = when (type) {
    TextType.HTML -> ReaderText.fromHtml(raw)
    TextType.TEXT, TextType.XHTML -> ReaderText.fromText(raw)
}

private class ItemDraft(val base: HttpUrl?, val about: String?) {

    var title: Pair<String, TextType>? = null

    var link: HttpUrl? = null

    var guid: String? = null

    var guidIsPermaLink = true

    var id: String? = null

    var summary: Pair<String, TextType>? = null

    var content: Pair<String, TextType>? = null

    var pubDate: String? = null

    var published: String? = null

    var updated: String? = null

    var dcDate: String? = null

    val images = ArrayList<ImageCandidate>()

    val inline = ArrayList<ImageCandidate>()

    fun finish(slots: ImageSlots): ParsedItem {
        // A guid is the article's address only when it is one; "12345" read against the feed's
        // address would make up a page that does not exist.
        val url = link ?: guid?.takeIf { guidIsPermaLink }?.toHttpUrlOrNull()
        val times = listOf(pubDate, published, updated, dcDate)
        val cleanTitle = title?.let { (raw, type) -> clean(raw, type) }.orEmpty()
        val text = (summary ?: content)?.let { (raw, type) -> clean(raw, type) }
            ?.takeIf { it.isNotEmpty() && it != cleanTitle }
        val key = listOf(guid, about, id).firstOrNull { !it.isNullOrBlank() }?.trim()
            ?: url?.toString()
            ?: digest("${title?.first.orEmpty()}\u0000${times.firstOrNull { it != null }.orEmpty()}")
        val candidates = images + listOfNotNull(inlineImage())
        return ParsedItem(
            key = if (key.length > FeedParser.MAX_KEY) digest(key) else key,
            url = url?.toString(),
            urlKey = url?.let(ReaderUrls::urlKey),
            title = ReaderText.ellipsize(cleanTitle.ifEmpty { text.orEmpty() }, ReaderText.TITLE_MAX),
            summary = text?.takeIf { cleanTitle.isNotEmpty() }
                ?.let { ReaderText.ellipsize(it, ReaderText.SUMMARY_MAX) },
            imageUrl = FeedImages.choose(candidates, slots.thumbnailPx)?.toString(),
            publishedAt = times.firstNotNullOfOrNull(FeedTime::parse),
            bigImageUrl = FeedImages.chooseBig(candidates, slots.bigPx)?.toString(),
        )
    }

    private fun inlineImage(): ImageCandidate? = inline.firstOrNull(ImageCandidate::usable)
        ?: listOfNotNull(content, summary)
            .filter { (_, type) -> type == TextType.HTML }
            .firstNotNullOfOrNull { (raw, _) -> FeedImages.firstInline(raw, link ?: base) }

    private fun digest(text: String): String =
        "sha256:" + MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHexString()
}
