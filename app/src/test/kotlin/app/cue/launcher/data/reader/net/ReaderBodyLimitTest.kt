package app.cue.launcher.data.reader.net

import app.cue.launcher.data.reader.feed.BodyTooLargeException
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ReaderBodyLimitTest {

    @Test
    fun `an image body within the limit passes whole`() {
        val bytes = call(ByteArray(8), declared = true).use { it.body.bytes() }

        assertEquals(8, bytes.size)
    }

    @Test
    fun `a body that declares more than the limit fails before it is read`() {
        assertThrows<BodyTooLargeException> { call(ByteArray(11), declared = true) }
    }

    @Test
    fun `a body that does not say how long it is fails once it gives more`() {
        assertThrows<BodyTooLargeException> { call(ByteArray(11), declared = false).use { it.body.bytes() } }
    }

    private fun call(body: ByteArray, declared: Boolean): Response {
        val server = Interceptor { chain ->
            val content = if (declared) {
                body.toResponseBody()
            } else {
                Buffer().write(body).asResponseBody(contentLength = -1)
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(content).build()
        }
        val client = OkHttpClient.Builder().addInterceptor(ReaderBodyLimit(10)).addInterceptor(server).build()
        return client.newCall(Request.Builder().url("https://img.example/a.jpg").build()).execute()
    }
}
