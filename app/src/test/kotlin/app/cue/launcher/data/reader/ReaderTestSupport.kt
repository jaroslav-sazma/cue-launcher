package app.cue.launcher.data.reader

import app.cue.launcher.data.reader.feed.ImageSlots
import app.cue.launcher.data.reader.feed.XmlParsers
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.opml.XmlSerializers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.kxml2.io.KXmlParser
import org.kxml2.io.KXmlSerializer
import java.io.File
import java.time.ZoneId
import java.util.Collections

// kXML stands in for the phone's parser on the JVM. Where the two differ in relaxed mode (&nbsp;, an
// undeclared prefix, whitespace before <?xml) the tests assert nothing; the emulator probe does.
val testParsers = XmlParsers { KXmlParser() }

// The 88 dp slot and the 640 dp content at a density of 3.
val testSlots = ImageSlots(thumbnailPx = 264, bigPx = 1920)

val testSerializers = XmlSerializers { KXmlSerializer() }

val REPOSITORY: File = generateSequence(File("").absoluteFile) { it.parentFile }
    .first { File(it, "fixtures/scenarios").isDirectory }

fun fixture(name: String): File = File(REPOSITORY, "fixtures/reader/$name")

class FakeClock(var now: Long, private val zone: ZoneId = ZoneId.of("Europe/Prague")) : ReaderClock {
    override fun now(): Long = now

    override fun zone(): ZoneId = zone
}

class Reply(
    val code: Int = 200,
    val body: ByteArray = ByteArray(0),
    val contentType: String? = "application/rss+xml; charset=utf-8",
    val headers: Map<String, String> = emptyMap(),
)

fun page(fixtureName: String) = Reply(body = fixture(fixtureName).readBytes(), contentType = "text/html")

fun moved(code: Int, location: String) = Reply(code = code, contentType = null, headers = mapOf("Location" to location))

// Answers in place of the network, by full address, and keeps every request it was asked.
class FakeServer(private val replies: Map<String, Reply>) : Interceptor {

    val requests: MutableList<Request> = Collections.synchronizedList(ArrayList())

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        requests.add(request)
        val reply = replies[request.url.toString()] ?: Reply(code = 404)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(reply.code)
            .message("Test")
            .apply { reply.headers.forEach { (name, value) -> header(name, value) } }
            .body(reply.body.toResponseBody(reply.contentType?.toMediaType()))
            .build()
    }
}
