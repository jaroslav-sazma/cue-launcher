package app.cue.launcher.data.reader.net

import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.feed.BodyTooLargeException
import app.cue.launcher.data.reader.feed.CappedInputStream
import app.cue.launcher.data.reader.feed.FeedParse
import app.cue.launcher.data.reader.feed.FeedParser
import app.cue.launcher.data.reader.feed.FeedTime
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.XmlBytes
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

data class FeedRequest(
    val url: String,
    val etag: String? = null,
    val lastModified: String? = null,
    val fingerprint: String? = null,
)

sealed interface FetchOutcome {

    // A 200 that read as a feed, complete or in part. movedTo is the new address when every redirect
    // on the way was permanent.
    data class Fresh(
        val feed: ParsedFeed,
        val etag: String?,
        val lastModified: String?,
        val fingerprint: String?,
        val movedTo: String?,
    ) : FetchOutcome

    // A 304, or a 200 whose body is the same to the byte as the last complete one.
    data class Unchanged(val movedTo: String?) : FetchOutcome

    data object Gone : FetchOutcome

    data class RetryLater(val code: Int, val notBefore: Long) : FetchOutcome

    data class Failed(val error: FetchError, val code: Int? = null) : FetchOutcome
}

class FeedFetcher(
    private val calls: ReaderCalls,
    private val parser: FeedParser,
    private val log: ReaderLog = ReaderLog.NONE,
) {

    // A bug met on one feed's bytes fails that feed, not the whole load.
    @Suppress("TooGenericExceptionCaught")
    suspend fun fetch(target: FeedRequest, now: Long): FetchOutcome {
        val url = target.url.toHttpUrlOrNull() ?: return FetchOutcome.Failed(FetchError.INSECURE)
        return try {
            calls.execute(requestOf(url, target)) { response -> read(target, response, now) }
        } catch (e: IOException) {
            FetchOutcome.Failed(fetchErrorOf(e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            log.warn("Reading ${url.redact()} failed", e)
            FetchOutcome.Failed(FetchError.NETWORK)
        }
    }

    private fun requestOf(url: HttpUrl, target: FeedRequest): Request = Request.Builder()
        .url(url)
        .header("Accept", ACCEPT)
        .apply {
            target.etag?.let { header("If-None-Match", it) }
            target.lastModified?.let { header("If-Modified-Since", it) }
        }
        .build()

    // On the dispatcher's thread, inside the call.
    fun read(target: FeedRequest, response: Response, now: Long): FetchOutcome = when (response.code) {
        HTTP_OK -> bodyOf(target, response, now)
        HTTP_NOT_MODIFIED -> FetchOutcome.Unchanged(movedTo(response))
        HTTP_GONE -> FetchOutcome.Gone
        HTTP_TOO_MANY, HTTP_UNAVAILABLE -> retryAfter(response.header("Retry-After"), now)
            ?.let { FetchOutcome.RetryLater(response.code, it) }
            ?: FetchOutcome.Failed(FetchError.HTTP, response.code)
        else -> FetchOutcome.Failed(FetchError.HTTP, response.code)
    }

    // The body goes from the stream straight into the parser, counted after OkHttp's gzip and hashed
    // as it is read; whatever the parser leaves behind is read too, so the fingerprint is the whole
    // body's.
    private fun bodyOf(target: FeedRequest, response: Response, now: Long): FetchOutcome {
        val digest = MessageDigest.getInstance("SHA-256")
        val stream = DigestInputStream(CappedInputStream(response.body.byteStream(), MAX_BODY_BYTES), digest)
        val bytes = XmlBytes.of(stream, response.body.contentType()?.parameter("charset"))
        val parse = parser.parse(bytes, response.request.url, now)
        val drained = parse is FeedParse.Feed && parse.feed.complete && drain(bytes.stream)
        val fingerprint = if (drained) digest.digest().toHexString() else null
        return when {
            parse !is FeedParse.Feed -> FetchOutcome.Failed(FetchError.NOT_A_FEED, HTTP_OK)
            fingerprint != null && fingerprint == target.fingerprint -> FetchOutcome.Unchanged(movedTo(response))
            else -> FetchOutcome.Fresh(
                feed = if (drained || !parse.feed.complete) parse.feed else parse.feed.copy(complete = false),
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                fingerprint = fingerprint,
                movedTo = movedTo(response),
            )
        }
    }

    private fun drain(stream: InputStream): Boolean = try {
        val buffer = ByteArray(DRAIN_BUFFER)
        var read = 0
        while (read >= 0) read = stream.read(buffer)
        true
    } catch (_: BodyTooLargeException) {
        false
    }

    companion object {

        const val MAX_BODY_BYTES = 5L * 1024 * 1024

        // Far enough ahead that a server pausing a busy feed is left alone, never so far that one
        // header shuts a source out for good, pulls included.
        const val MAX_RETRY_AFTER_MILLIS = 24L * 60 * 60 * 1000

        const val HTTP_OK = 200

        const val HTTP_NOT_MODIFIED = 304

        const val HTTP_GONE = 410

        const val HTTP_TOO_MANY = 429

        const val HTTP_UNAVAILABLE = 503

        private const val DRAIN_BUFFER = 8192

        private const val MILLIS_PER_SECOND = 1000L

        private const val ACCEPT = "$FEED_TYPES, */*;q=0.5"

        fun movedTo(response: Response): String? {
            val steps = generateSequence(response.priorResponse) { it.priorResponse }.toList()
            val permanent = steps.isNotEmpty() && steps.all { it.code in ReaderRedirects.PERMANENT }
            return if (permanent) response.request.url.toString() else null
        }

        fun retryAfter(header: String?, now: Long): Long? {
            val text = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val at = text.toLongOrNull()?.let { now + it.coerceAtLeast(0) * MILLIS_PER_SECOND } ?: FeedTime.parse(text)
            return at?.coerceIn(now, now + MAX_RETRY_AFTER_MILLIS)
        }
    }
}
