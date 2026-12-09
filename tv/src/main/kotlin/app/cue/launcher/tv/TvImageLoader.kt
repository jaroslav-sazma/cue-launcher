package app.cue.launcher.tv

import app.cue.launcher.tv.continuewatching.youtubeThumbnailFallbacksOf
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.intercept.Interceptor
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ErrorResult
import coil3.request.ImageResult
import okhttp3.MediaType
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.util.concurrent.TimeUnit

// The manifest removes OkHttp's startup initializer, so the context its platform needs arrives here,
// with the first client, which Coil builds only for the first image it has to fetch.
internal fun tvImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
    .components {
        add(YoutubeThumbnails)
        add(
            OkHttpNetworkFetcherFactory(
                callFactory = {
                    OkHttp.initialize(context)
                    imageHttpClient()
                },
            ),
        )
    }
    .diskCache {
        DiskCache.Builder()
            .directory(context.cacheDir.resolve(IMAGE_CACHE_DIR))
            .maxSizeBytes(TvTokens.Behavior.POSTER_CACHE_MB * BYTES_PER_MB)
            .build()
    }
    .build()

// A server that stalls or sends without end holds a row's image no longer than CALL_SECONDS, and
// nothing larger than any artwork needs reaches the disk cache.
internal fun imageHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
    .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
    .callTimeout(CALL_SECONDS, TimeUnit.SECONDS)
    .addInterceptor(ImageSizeLimit(MAX_IMAGE_BYTES))
    .build()

// An application interceptor, so the limit counts what Coil reads: after OkHttp's transparent gzip.
// Trap: anything but an IOException thrown here crashes OkHttp's dispatcher thread; an IOException
// reaches Coil, which makes it an error result like any failed fetch.
internal class ImageSizeLimit(private val maxBytes: Long) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val limited = try {
            response.body.limitedTo(maxBytes)
        } catch (failure: IOException) {
            response.close()
            throw failure
        }
        return response.newBuilder().body(limited).build()
    }
}

// A body that declares more than maxBytes fails at once; one that does not say, or says less, fails
// as soon as it has given more.
internal fun ResponseBody.limitedTo(maxBytes: Long): ResponseBody {
    val declared = contentLength()
    if (declared > maxBytes) throw ImageTooLargeException(maxBytes)
    val type = contentType()
    val source = LimitedSource(source(), maxBytes).buffer()
    return object : ResponseBody() {
        override fun contentType(): MediaType? = type

        override fun contentLength(): Long = declared

        override fun source(): BufferedSource = source
    }
}

internal class ImageTooLargeException(maxBytes: Long) : IOException("The image is larger than $maxBytes bytes")

private class LimitedSource(delegate: okio.Source, private val maxBytes: Long) : ForwardingSource(delegate) {
    private var total = 0L

    override fun read(sink: Buffer, byteCount: Long): Long {
        val read = super.read(sink, byteCount)
        if (read > 0) total += read
        if (total > maxBytes) throw ImageTooLargeException(maxBytes)
        return read
    }
}

// A YouTube video's largest still is missing for many videos, and its server answers 404; the card and
// the backdrop then take the next size down rather than the title alone. Trap: each size keeps its own
// disk key. Coil stores a 404 under the request's disk key and answers from it from then on, so sizes
// sharing the largest one's key all read its 404; stored under their own, the 404s spare the next
// load the network instead.
internal object YoutubeThumbnails : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val first = chain.proceed()
        val original = (chain.request.data as? String)?.takeIf { first is ErrorResult }
        val fallbacks = original?.let(::youtubeThumbnailFallbacksOf).orEmpty()
        var result = first
        for (fallback in fallbacks) {
            val request = chain.request.newBuilder()
                .data(fallback)
                .diskCacheKey(fallback)
                .memoryCacheKey(chain.request.memoryCacheKey ?: original)
                .build()
            result = chain.withRequest(request).proceed()
            if (result !is ErrorResult) break
        }
        return if (result is ErrorResult) first else result
    }
}

private const val IMAGE_CACHE_DIR = "artwork"
private const val BYTES_PER_MB = 1024L * 1024L

// Far above any artwork the rows ask for: News posters at most 480 wide, backdrops 1440, YouTube's
// stills 1280, each a few hundred kilobytes at most; Watch Next's from other apps vary more.
internal const val MAX_IMAGE_BYTES = 8 * BYTES_PER_MB
private const val CONNECT_SECONDS = 10L
private const val READ_SECONDS = 10L
private const val CALL_SECONDS = 15L
