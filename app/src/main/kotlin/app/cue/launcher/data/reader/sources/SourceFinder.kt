package app.cue.launcher.data.reader.sources

import app.cue.launcher.data.reader.ReaderAddress
import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.ReaderAddressResult
import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.db.ReaderLoadDao
import app.cue.launcher.data.reader.feed.XmlBytes
import app.cue.launcher.data.reader.html.FeedLink
import app.cue.launcher.data.reader.html.HtmlHeadReader
import app.cue.launcher.data.reader.load.AddResult
import app.cue.launcher.data.reader.load.NewSource
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.load.ReaderStore
import app.cue.launcher.data.reader.net.FEED_TYPES
import app.cue.launcher.data.reader.net.FeedFetcher
import app.cue.launcher.data.reader.net.FeedRequest
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.FetchOutcome
import app.cue.launcher.data.reader.net.ReaderCalls
import app.cue.launcher.data.reader.net.fetchErrorOf
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

sealed interface SourceProbe {

    data class Invalid(val problem: ReaderAddressProblem) : SourceProbe

    data class Known(val feedId: Long) : SourceProbe

    // A feed, with what its preview shows. Adding it stores what was fetched as its first load.
    data class Feed(
        val url: String,
        val title: String,
        val latestTitles: List<String>,
        val siteUrl: String?,
        val fetched: FetchOutcome.Fresh,
    ) : SourceProbe

    // A page and the feeds it lists itself; none means "This site lists no feed", with Add as a tab.
    data class Page(val url: String, val title: String?, val feeds: List<FeedLink>) : SourceProbe

    data class Failed(val error: FetchError, val code: Int? = null) : SourceProbe
}

// One fetch of the address, and then a feed, a page with the feeds it lists, or neither. Nothing else
// is tried: no usual paths, no guesses.
class SourceFinder(
    private val calls: ReaderCalls,
    private val fetcher: FeedFetcher,
    private val dao: ReaderLoadDao,
    private val store: ReaderStore,
    private val clock: ReaderClock,
    private val log: ReaderLog = ReaderLog.NONE,
) {

    @Suppress("ReturnCount", "TooGenericExceptionCaught")
    suspend fun probe(input: String): SourceProbe {
        val url = ReaderUrls.source(input) ?: return SourceProbe.Invalid(problemOf(input))
        dao.feedByUrl(url.toString())?.let { return SourceProbe.Known(it.id) }
        return try {
            calls.execute(Request.Builder().url(url).header("Accept", ACCEPT).build()) { inspect(url, it) }
        } catch (e: IOException) {
            SourceProbe.Failed(fetchErrorOf(e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.warn("Reading ${url.redact()} failed", e)
            SourceProbe.Failed(FetchError.NETWORK)
        }
    }

    suspend fun add(feed: SourceProbe.Feed): AddResult {
        val now = clock.now()
        val result = store.add(NewSource(feed.url, feed.title, feed.siteUrl), now)
        if (result is AddResult.Added) store.record(result.feedId, feed.fetched, now)
        return result
    }

    private fun inspect(url: HttpUrl, response: Response): SourceProbe {
        if (response.code != FeedFetcher.HTTP_OK) return SourceProbe.Failed(FetchError.HTTP, response.code)
        val kind = RootSniffer.kind(response.peekBody(RootSniffer.BYTES).bytes(), response.header("Content-Type"))
        return when (kind) {
            RootSniffer.Kind.FEED ->
                feedOf(url, fetcher.read(FeedRequest(url.toString()), response, clock.now()), response)
            RootSniffer.Kind.HTML -> {
                val head = HtmlHeadReader.read(
                    response.body.byteStream(),
                    response.request.url,
                    response.body.contentType()?.parameter("charset"),
                )
                SourceProbe.Page(response.request.url.toString(), head.title, head.feeds)
            }
            RootSniffer.Kind.OTHER -> SourceProbe.Page(response.request.url.toString(), null, emptyList())
        }
    }

    private fun feedOf(url: HttpUrl, outcome: FetchOutcome, response: Response): SourceProbe = when (outcome) {
        is FetchOutcome.Fresh -> SourceProbe.Feed(
            url = outcome.movedTo ?: url.toString(),
            title = outcome.feed.title ?: url.host,
            latestTitles = outcome.feed.items.take(PREVIEW_TITLES).map { it.title },
            siteUrl = outcome.feed.siteUrl?.let(ReaderUrls::source)?.toString(),
            fetched = outcome,
        )
        is FetchOutcome.Failed -> SourceProbe.Failed(outcome.error, outcome.code)
        else -> SourceProbe.Failed(FetchError.HTTP, response.code)
    }

    private fun problemOf(input: String): ReaderAddressProblem =
        (ReaderAddress.normalize(input) as? ReaderAddressResult.Invalid)?.problem ?: ReaderAddressProblem.HOST

    private companion object {

        const val PREVIEW_TITLES = 3

        const val ACCEPT = "$FEED_TYPES, text/html;q=0.7, */*;q=0.5"
    }
}

// What a body is by its first element, past a BOM, whitespace, the XML declaration, comments and a
// DOCTYPE; the Content-Type decides only when the first bytes do not.
object RootSniffer {

    const val BYTES = 4096L

    enum class Kind { FEED, HTML, OTHER }

    fun kind(head: ByteArray, contentType: String?): Kind {
        val text = decoded(head)
        val type = contentType?.lowercase().orEmpty()
        val root = rootOf(text)
        return when {
            root in FEED_ROOTS || root?.endsWith(":rdf") == true -> Kind.FEED
            // A page may leave both tags out and start with a <meta> or a <title>.
            root == "html" || root == "head" || "html" in type -> Kind.HTML
            root == null && "xml" in type -> Kind.FEED
            else -> Kind.OTHER
        }
    }

    @Suppress("ReturnCount")
    private fun rootOf(text: String): String? {
        var index = 0
        while (index < text.length) {
            index = text.indexOf('<', index).takeIf { it >= 0 } ?: return null
            val skip = when {
                text.startsWith("<?", index) -> text.indexOf("?>", index)
                text.startsWith("<!--", index) -> text.indexOf("-->", index)
                text.startsWith("<!", index) -> text.indexOf('>', index)
                else -> return text.substring(index + 1).takeWhile { it.isLetterOrDigit() || it == ':' || it == '-' }
                    .lowercase().takeIf { it.isNotEmpty() }
            }
            if (skip < 0) return null
            index = skip + 1
        }
        return null
    }

    private fun decoded(head: ByteArray): String = when (val bom = XmlBytes.bomOf(head)) {
        Charsets.UTF_16BE, Charsets.UTF_16LE -> String(head, bom)
        else -> String(head, Charsets.ISO_8859_1)
    }

    private val FEED_ROOTS = setOf("rss", "feed", "rdf")
}
