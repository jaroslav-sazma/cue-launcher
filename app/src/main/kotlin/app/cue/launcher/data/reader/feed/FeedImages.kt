package app.cue.launcher.data.reader.feed

import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.text.HtmlEntities
import okhttp3.HttpUrl

enum class ImageSource { THUMBNAIL, CONTENT, ENCLOSURE, INLINE }

data class ImageSlots(val thumbnailPx: Int, val bigPx: Int)

data class ImageCandidate(val source: ImageSource, val url: HttpUrl, val width: Int?, val height: Int?) {

    // A declared 1×1 is a counting pixel.
    val usable: Boolean get() = !(width == 1 && height == 1)
}

// Trap: an enclosure is often the photo at full size, too much to fetch for a thumbnail, so of the
// candidates that give their width the smallest that still fills the card's slot wins.
object FeedImages {

    fun choose(candidates: List<ImageCandidate>, slotPx: Int): HttpUrl? {
        val usable = candidates.filter(ImageCandidate::usable)
        val sized = sizedOf(usable)
        return if (sized.isNotEmpty()) {
            (sized.filter { it.first >= slotPx }.minByOrNull { it.first } ?: sized.maxBy { it.first }).second.url
        } else {
            usable.minByOrNull { it.source.ordinal }?.url
        }
    }

    // The big card's picture, from declared widths only: the smallest that fills the card at its widest,
    // else the largest that is still big enough. Null leaves it to the thumbnail's measured size.
    fun chooseBig(candidates: List<ImageCandidate>, slotPx: Int): HttpUrl? {
        val sized = sizedOf(candidates.filter(ImageCandidate::usable))
        val filling = sized.filter { it.first >= slotPx }.minByOrNull { it.first }
        return (filling ?: sized.filter { it.first >= BIG_MIN_WIDTH }.maxByOrNull { it.first })?.second?.url
    }

    private fun sizedOf(usable: List<ImageCandidate>): List<Pair<Int, ImageCandidate>> =
        usable.mapNotNull { candidate -> candidate.width?.takeIf { it > 0 }?.let { it to candidate } }

    // The first <img> of an HTML text that is not a counting pixel. Only its own attributes are read,
    // so a srcset or a lazy-loading attribute is passed over: it would be a choice, not the image the
    // text names.
    fun firstInline(html: String, base: HttpUrl?): ImageCandidate? {
        var from = 0
        while (true) {
            val tag = IMG.find(html, from) ?: return null
            from = tag.range.last + 1
            val attributes = HtmlAttributes.parse(tag.value)
            val width = attributes["width"]?.let(::dimension)
            val height = attributes["height"]?.let(::dimension)
            val url = ReaderUrls.image(base, attributes["src"])
            val pixel = width == 1 && height == 1
            if (url != null && !pixel) return ImageCandidate(ImageSource.INLINE, url, width, height)
        }
    }

    fun dimension(text: String): Int? = text.trim().removeSuffix("px").toIntOrNull()?.takeIf { it > 0 }

    // An image at least this wide, declared or measured, may carry the day's big card.
    const val BIG_MIN_WIDTH = 560

    private val IMG = Regex("""<img\b[^>]*>""", RegexOption.IGNORE_CASE)
}

// Attributes of one HTML start tag, read tolerantly: double, single or no quotes, names lower case,
// references in values decoded, the first of a repeated name kept.
object HtmlAttributes {

    fun parse(tag: String): Map<String, String> {
        val inner = tag.removePrefix("<").removeSuffix(">").removeSuffix("/")
        val nameEnd = inner.indexOfFirst { it.isWhitespace() }.takeIf { it >= 0 } ?: return emptyMap()
        val attributes = LinkedHashMap<String, String>()
        ATTRIBUTE.findAll(inner.substring(nameEnd)).forEach { match ->
            val name = match.groupValues[1].lowercase()
            val value = match.groupValues.drop(2).firstOrNull { it.isNotEmpty() } ?: ""
            attributes.putIfAbsent(name, HtmlEntities.decode(value))
        }
        return attributes
    }

    private val ATTRIBUTE = Regex("""([^\s=/"'<>]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+)))?""")
}
