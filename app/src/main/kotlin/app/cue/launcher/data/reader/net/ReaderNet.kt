package app.cue.launcher.data.reader.net

import app.cue.launcher.data.reader.feed.BodyTooLargeException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionSpec
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Stored by name in feed.error: a value is renamed only with a migration.
enum class FetchError {
    UNREACHABLE,
    TIMEOUT,
    PRIVATE_ADDRESS,
    INSECURE,
    REDIRECTS,
    TLS,
    TOO_LARGE,
    NETWORK,
    HTTP,
    NOT_A_FEED,
    STORAGE,
}

// An IOException, so OkHttp hands it to the call's failure like any other; anything else thrown on
// its dispatcher's thread would take the process down.
class ReaderRefusal(val error: FetchError, message: String) : IOException(message)

// What the network side may connect to before every step, the first included: https only, no
// credentials in the address, and no address literal that is not public, which OkHttp would connect
// to without asking Dns.
object ReaderAddressGuard {

    fun check(url: HttpUrl) {
        val refusal = when {
            !url.isHttps -> ReaderRefusal(FetchError.INSECURE, "not https: ${url.redact()}")
            url.username.isNotEmpty() || url.password.isNotEmpty() ->
                ReaderRefusal(FetchError.INSECURE, "credentials in ${url.redact()}")
            PublicAddresses.literal(url.host) == PublicAddresses.Literal.REFUSED ->
                ReaderRefusal(FetchError.PRIVATE_ADDRESS, "not a public address: ${url.host}")
            else -> null
        }
        if (refusal != null) throw refusal
    }
}

// Redirects are followed here rather than by OkHttp, so each target passes the guard, and the
// responses before it are chained as priorResponse: a feed's address is rewritten only when every
// step was permanent.
class ReaderRedirects(private val maxHops: Int = MAX_HOPS) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var prior: Response? = null
        var hops = 0
        while (true) {
            ReaderAddressGuard.check(request.url)
            val raw = chain.proceed(request)
            val response = prior?.let { raw.newBuilder().priorResponse(it).build() } ?: raw
            val location = response.header("Location")?.takeIf { response.code in REDIRECTS }
            if (location == null) return response
            response.close()
            val target = response.request.url.resolve(location)
                ?: throw ReaderRefusal(FetchError.INSECURE, "a redirect leaves http(s)")
            if (++hops > maxHops) throw ReaderRefusal(FetchError.REDIRECTS, "more than $maxHops redirects")
            prior = response.newBuilder().body(ResponseBody.EMPTY).build()
            request = request.newBuilder().url(target).get().build()
        }
    }

    companion object {

        const val MAX_HOPS = 5

        val REDIRECTS = setOf(301, 302, 303, 307, 308)

        val PERMANENT = setOf(301, 308)
    }
}

private class UserAgent(private val agent: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().newBuilder().header("User-Agent", agent).build())
}

// The reader's one client, for feeds, pages, icons and images alike. TLS only, so OkHttp itself
// refuses an http:// that got past everything else; network_security_config.xml allows cleartext for
// the whole app because of Home Assistant and cannot be narrowed to one process. A transport, in the
// tests, answers in place of the network.
fun readerHttpClient(userAgent: String, dns: Dns = PublicDns(), transport: Interceptor? = null): OkHttpClient =
    OkHttpClient.Builder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = MAX_REQUESTS
                maxRequestsPerHost = MAX_REQUESTS_PER_HOST
            },
        )
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(dns)
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .addInterceptor(UserAgent(userAgent))
        .addInterceptor(ReaderRedirects())
        .apply { transport?.let(::addInterceptor) }
        .build()

const val MAX_REQUESTS = 6

const val MAX_REQUESTS_PER_HOST = 2

const val CONNECT_TIMEOUT_SECONDS = 5L

const val READ_TIMEOUT_SECONDS = 10L

// The whole call, reading and parsing the body included: a 5 MB feed over slow mobile data needs far
// more than the idle limit, which alone would let a server trickling a byte at a time hold a slot.
const val CALL_TIMEOUT_SECONDS = 30L

const val FEED_TYPES =
    "application/rss+xml, application/atom+xml, application/rdf+xml;q=0.9, application/xml;q=0.8, text/xml;q=0.8"

// A call through the client's dispatcher, which holds the six requests and two per host, with the
// response handled on the dispatcher's thread before the call's slot frees: reading and parsing a
// body counts against the limit too. Cancelling the coroutine cancels the call.
class ReaderCalls(private val client: () -> OkHttpClient) {

    suspend fun <T> execute(request: Request, handle: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client().newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                    // Whatever escapes here is rethrown on the dispatcher's thread and takes the
                    // process down, so all of it goes to the caller.
                    @Suppress("TooGenericExceptionCaught")
                    override fun onResponse(call: Call, response: Response) {
                        val result = try {
                            response.use(handle)
                        } catch (e: Throwable) {
                            continuation.resumeWithException(e)
                            return
                        }
                        continuation.resume(result)
                    }
                },
            )
        }
}

// The clients' work follows the screen: the reader's own and the images' one, which shares its pool
// but has a dispatcher of its own. A stop cancels every call of both, whoever made it (a load, an icon,
// adding a source, an image), and the pooled connections are closed; evictAll() leaves a connection
// still in use alone, so each dispatcher closes them all again whenever it runs idle while the screen
// is stopped.
class ScreenBoundClient {

    @Volatile
    private var started = false

    private val clients = CopyOnWriteArrayList<OkHttpClient>()

    fun watch(client: OkHttpClient) {
        client.dispatcher.idleCallback = Runnable { if (!started) client.connectionPool.evictAll() }
        clients.add(client)
    }

    fun start() {
        started = true
    }

    // Safe on the main thread: a cancelled call closes its raw socket or resets its stream later.
    fun stop() {
        started = false
        clients.forEach { it.dispatcher.cancelAll() }
    }

    // Not on the main thread: closing a pooled TLS connection may write to its socket.
    fun closeIdle() {
        clients.forEach { it.connectionPool.evictAll() }
    }
}

// An article's image is drawn at a card's size, so nothing near this is ever needed; a server that
// sends without end fills neither the memory nor the disk cache. An IOException, which reaches the
// image loader as a failed fetch rather than taking the dispatcher's thread down.
class ReaderBodyLimit(private val maxBytes: Long) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val body = response.body
        if (body.contentLength() > maxBytes) {
            response.close()
            throw BodyTooLargeException(maxBytes)
        }
        val limited = object : ForwardingSource(body.source()) {
            private var total = 0L

            override fun read(sink: Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0) total += read
                if (total > maxBytes) throw BodyTooLargeException(maxBytes)
                return read
            }
        }
        return response.newBuilder().body(limited.buffer().asResponseBody(body.contentType(), body.contentLength()))
            .build()
    }

    companion object {
        const val IMAGE_BYTES = 4L * 1024 * 1024
    }
}

fun fetchErrorOf(error: IOException): FetchError = when (error) {
    is ReaderRefusal -> error.error
    is PrivateAddressException -> FetchError.PRIVATE_ADDRESS
    is BodyTooLargeException -> FetchError.TOO_LARGE
    is SocketTimeoutException -> FetchError.TIMEOUT
    is UnknownHostException, is ConnectException, is NoRouteToHostException -> FetchError.UNREACHABLE
    is SSLException -> FetchError.TLS
    is UnknownServiceException -> FetchError.INSECURE
    is InterruptedIOException -> FetchError.TIMEOUT
    else -> FetchError.NETWORK
}
