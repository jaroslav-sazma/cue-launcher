package app.cue.launcher.tv

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import coil3.Image
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.util.concurrent.TimeUnit

class TvImageLoaderTest {

    @Test
    fun `an image up to the limit is read whole, its type and length kept`() {
        val body = ByteArray(LIMIT.toInt()) { it.toByte() }.toResponseBody(JPEG).limitedTo(LIMIT)

        assertEquals(JPEG, body.contentType())
        assertEquals(LIMIT, body.contentLength())
        assertEquals(LIMIT.toInt(), body.bytes().size)
    }

    @Test
    fun `a body that declares more than the limit fails before any of it is read`() {
        val failure = assertThrows<IOException> { ByteArray(LIMIT.toInt() + 1).toResponseBody(JPEG).limitedTo(LIMIT) }

        assertEquals(ImageTooLargeException::class, failure::class)
    }

    @Test
    fun `a body that does not say how long it is fails once it has given more than the limit`() {
        val body = undeclared(LIMIT + 1).limitedTo(LIMIT)

        assertThrows<ImageTooLargeException> { body.bytes() }
    }

    @Test
    fun `a body that says less than it sends fails the same way`() {
        val body = Buffer().write(ByteArray(LIMIT.toInt() * 2)).asResponseBody(JPEG, 10).limitedTo(LIMIT)

        assertThrows<ImageTooLargeException> { body.source().readByteArray() }
    }

    @Test
    fun `an undeclared body within the limit is read whole`() {
        assertEquals(LIMIT.toInt(), undeclared(LIMIT).limitedTo(LIMIT).bytes().size)
    }

    @Test
    fun `the client bounds every fetch in time and size`() {
        val client = imageHttpClient()

        assertEquals(TimeUnit.SECONDS.toMillis(10), client.connectTimeoutMillis.toLong())
        assertEquals(TimeUnit.SECONDS.toMillis(10), client.readTimeoutMillis.toLong())
        assertEquals(TimeUnit.SECONDS.toMillis(15), client.callTimeoutMillis.toLong())
        assertEquals(1, client.interceptors.count { it is ImageSizeLimit })
        assertEquals(8L * 1024 * 1024, MAX_IMAGE_BYTES)
    }

    @Test
    fun `a video without its largest stills shows the next one down, and its next load asks the server nothing`() {
        val ytimg = Ytimg(ok = setOf(still("mqdefault")))

        val first = ytimg.load(still("maxresdefault"))
        val asked = ytimg.asked.toList()
        val again = ytimg.load(still("maxresdefault"))

        assertEquals(still("mqdefault"), (first as SuccessResult).request.data)
        assertEquals(still("maxresdefault"), first.request.memoryCacheKey)
        assertEquals(listOf("maxresdefault", "hq720", "mqdefault").map(::still), asked)
        assertTrue(again is SuccessResult)
        assertEquals(asked, ytimg.asked)
    }

    @Test
    fun `a still that loads, or a failed image that is no YouTube still, is left as it is`() {
        val ytimg = Ytimg(ok = setOf(still("maxresdefault")))

        assertEquals(still("maxresdefault"), (ytimg.load(still("maxresdefault")) as SuccessResult).request.data)
        val other = ytimg.load("https://example.com/vi/$VIDEO/maxresdefault.jpg")
        assertEquals("https://example.com/vi/$VIDEO/maxresdefault.jpg", (other as ErrorResult).request.data)
        assertEquals(2, ytimg.asked.size)
    }

    // i.ytimg.com behind Coil's network fetcher with its default cache strategy: a still that is missing
    // answers 404, and the answer, a 404 included, is stored under the request's disk key, from which
    // every later request under that key is answered without the server.
    private class Ytimg(private val ok: Set<String>) {
        val asked = ArrayList<String>()
        private val disk = HashMap<String, Boolean>()

        fun load(url: String): ImageResult = runBlocking {
            YoutubeThumbnails.intercept(Chain(ImageRequest.Builder(context()).data(url).build()))
        }

        private fun fetch(request: ImageRequest): ImageResult {
            val url = request.data as String
            val found = disk.getOrPut(request.diskCacheKey ?: url) {
                asked += url
                url in ok
            }
            return if (found) SuccessResult(Still, request) else ErrorResult(null, request, IOException("HTTP 404"))
        }

        private inner class Chain(override val request: ImageRequest) : Interceptor.Chain {
            override val size: Size = Size.ORIGINAL

            override fun withRequest(request: ImageRequest): Interceptor.Chain = Chain(request)

            override fun withSize(size: Size): Interceptor.Chain = this

            override suspend fun proceed(): ImageResult = fetch(request)
        }
    }

    private object Still : Image {
        override val size = 1L
        override val width = 1
        override val height = 1
        override val shareable = true

        override fun draw(canvas: Canvas) = Unit
    }

    private fun still(name: String) = "https://i.ytimg.com/vi/$VIDEO/$name.jpg"

    private fun undeclared(size: Long): ResponseBody = Buffer().write(ByteArray(size.toInt())).asResponseBody(JPEG, -1)

    private companion object {
        const val LIMIT = 64L * 1024
        const val VIDEO = "UiEa8GRvFGw"
        val JPEG = "image/jpeg".toMediaType()

        // The JVM's android.jar has no working Context; a request only holds it.
        fun context(): Context {
            val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe")
                .apply { isAccessible = true }.get(null)
            return unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
                .invoke(unsafe, ContextWrapper::class.java) as Context
        }
    }
}
