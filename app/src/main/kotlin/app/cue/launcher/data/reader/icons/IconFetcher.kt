package app.cue.launcher.data.reader.icons

import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.db.IconEntity
import app.cue.launcher.data.reader.feed.CappedInputStream
import app.cue.launcher.data.reader.html.HtmlHead
import app.cue.launcher.data.reader.html.HtmlHeadReader
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.net.FeedFetcher
import app.cue.launcher.data.reader.net.ReaderCalls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.util.Collections
import kotlin.coroutines.cancellation.CancellationException

sealed interface IconOwner {

    data class Feed(val id: Long) : IconOwner

    data class Tab(val id: Long) : IconOwner
}

// A failure leaves the old icon in place.
object IconRules {

    const val REFRESH_MILLIS = 7L * 24 * 60 * 60 * 1000

    const val RETRY_MILLIS = 24L * 60 * 60 * 1000

    fun due(fetchedAt: Long?, failedAt: Long?, now: Long): Boolean = when {
        failedAt != null && now - failedAt in 0 until RETRY_MILLIS -> false
        fetchedAt != null && now - fetchedAt in 0 until REFRESH_MILLIS -> false
        else -> true
    }

    // A feed that names no site has its address's origin.
    fun pageOf(url: String): HttpUrl? =
        url.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/")?.query(null)?.fragment(null)?.build()
}

// Scaled down to the token's size for the display's density; null for what does not decode, SVG
// among it.
fun interface IconDecoder {
    fun toPng(bytes: ByteArray): ByteArray?
}

interface IconStore {

    suspend fun pageOf(owner: IconOwner): String?

    suspend fun iconOf(owner: IconOwner): IconEntity?

    // Both save nothing once the owner is gone, or once a tab is no longer at the page they were read
    // from: an edit of its address does not wait for a fetch on its way.
    suspend fun save(owner: IconOwner, icon: IconEntity, page: String)

    suspend fun retitle(owner: IconOwner, title: String?, page: String)
}

// Two pages at a time; a request for an owner already on its way is dropped.
class IconFetcher(
    private val calls: ReaderCalls,
    private val store: IconStore,
    private val decoder: IconDecoder,
    private val clock: ReaderClock,
    private val scope: CoroutineScope,
    private val log: ReaderLog = ReaderLog.NONE,
) {

    private val pages = Semaphore(MAX_PAGES)

    private val inFlight: MutableMap<IconOwner, Job> = Collections.synchronizedMap(HashMap())

    private val requests = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))

    fun request(owner: IconOwner) {
        synchronized(inFlight) {
            if (owner !in inFlight) inFlight[owner] = launch(owner)
        }
    }

    // A tab moved to another address: what is on its way for the old one, which saves nothing now,
    // would hold the new one back.
    fun renew(owner: IconOwner) {
        synchronized(inFlight) {
            inFlight.remove(owner)?.cancel()
            inFlight[owner] = launch(owner)
        }
    }

    // An icon is never worth the process: a failing database is logged and the icon is left for later.
    @Suppress("TooGenericExceptionCaught")
    private fun launch(owner: IconOwner): Job = requests.launch {
        try {
            pages.withPermit { refresh(owner) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("The icon of $owner failed", e)
        } finally {
            synchronized(inFlight) {
                if (inFlight[owner] === coroutineContext[Job]) inFlight.remove(owner)
            }
        }
    }

    fun cancel() {
        requests.coroutineContext.cancelChildren()
    }

    suspend fun refresh(owner: IconOwner) {
        val stored = store.iconOf(owner)
        val address = store.pageOf(owner) ?: return
        val page = address.toHttpUrlOrNull()
        if (page == null || !IconRules.due(stored?.fetchedAt, stored?.failedAt, clock.now())) return
        val head = headOf(page)
        // Without a title the tab is named by its host; a page that did not answer keeps the old one.
        if (owner is IconOwner.Tab && head != null) store.retitle(owner, head.title, address)
        val candidates = head?.icons ?: listOf(HtmlHeadReader.favicon(page))
        val now = clock.now()
        val fetched = candidates.take(MAX_CANDIDATES).firstNotNullOfOrNull { fetch(it.url, stored) }
        store.save(owner, fetched?.let { saved(owner, stored, it, now) } ?: failed(owner, stored, now), address)
    }

    private suspend fun headOf(page: HttpUrl): HtmlHead? = try {
        calls.execute(Request.Builder().url(page).header("Accept", "text/html").build()) { response ->
            if (response.code == FeedFetcher.HTTP_OK) {
                val charset = response.body.contentType()?.parameter("charset")
                HtmlHeadReader.read(response.body.byteStream(), response.request.url, charset)
            } else {
                null
            }
        }
    } catch (_: IOException) {
        null
    }

    // The stored icon's validators go with a request for the address it came from, and a 304 keeps it.
    private suspend fun fetch(url: String, stored: IconEntity?): Fetched? {
        val target = url.toHttpUrlOrNull() ?: return null
        val same = stored?.png != null && stored.sourceUrl == url
        val request = Request.Builder().url(target).apply {
            if (same) {
                stored.etag?.let { header("If-None-Match", it) }
                stored.lastModified?.let { header("If-Modified-Since", it) }
            }
        }.build()
        return try {
            calls.execute(request) { response ->
                when (response.code) {
                    FeedFetcher.HTTP_NOT_MODIFIED -> stored?.png?.takeIf { same }
                        ?.let { Fetched(it, url, stored.etag, stored.lastModified) }
                    FeedFetcher.HTTP_OK -> CappedInputStream(response.body.byteStream(), MAX_ICON_BYTES)
                        .use { it.readBytes() }
                        .let(decoder::toPng)
                        ?.let { Fetched(it, url, response.header("ETag"), response.header("Last-Modified")) }
                    else -> null
                }
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun saved(owner: IconOwner, stored: IconEntity?, fetched: Fetched, now: Long) = IconEntity(
        id = stored?.id ?: 0,
        feedId = (owner as? IconOwner.Feed)?.id,
        tabId = (owner as? IconOwner.Tab)?.id,
        png = fetched.png,
        sourceUrl = fetched.url,
        etag = fetched.etag,
        lastModified = fetched.lastModified,
        fetchedAt = now,
        failedAt = null,
    )

    private fun failed(owner: IconOwner, stored: IconEntity?, now: Long) = IconEntity(
        id = stored?.id ?: 0,
        feedId = (owner as? IconOwner.Feed)?.id,
        tabId = (owner as? IconOwner.Tab)?.id,
        png = stored?.png,
        sourceUrl = stored?.sourceUrl,
        etag = stored?.etag,
        lastModified = stored?.lastModified,
        fetchedAt = stored?.fetchedAt,
        failedAt = now,
    )

    private class Fetched(val png: ByteArray, val url: String, val etag: String?, val lastModified: String?)

    private companion object {

        const val MAX_PAGES = 2

        const val MAX_CANDIDATES = 4

        const val MAX_ICON_BYTES = 512L * 1024
    }
}
