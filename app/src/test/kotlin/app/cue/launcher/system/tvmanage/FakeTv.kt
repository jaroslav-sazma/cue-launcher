package app.cue.launcher.system.tvmanage

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

// The TV's side of docs/tv-config-protocol.md over real loopback, built from the very handshake and
// framing the TV launcher runs (:engine), with a scripted answer to each request.
class FakeTv(
    private val candidates: () -> List<ChannelCandidate>,
    private val hello: (JsonObject) -> JsonObject? = { HELLO },
    private val answer: (JsonObject) -> JsonObject? = { null },
) : AutoCloseable {

    private val listener = ServerSocket(0)
    val received = CopyOnWriteArrayList<JsonObject>()
    @Volatile var opened: OpenedChannel? = null
    val endpoint = TvEndpoint("127.0.0.1", listener.localPort)

    private val worker = thread(isDaemon = true) {
        while (!listener.isClosed) {
            val socket = try {
                listener.accept()
            } catch (_: IOException) {
                break
            }
            socket.use(::serve)
        }
    }

    @Suppress("ReturnCount")
    private fun serve(socket: Socket) {
        socket.soTimeout = TIMEOUT_MS
        try {
            val channel = ManageHandshake.accept(socket.getInputStream(), socket.getOutputStream(), candidates)
            opened = channel
            val first = ManageFrames.read(channel.input) ?: return
            received += first
            val reply = hello(first) ?: return
            ManageFrames.write(channel.output, reply)
            while (true) {
                val request = ManageFrames.read(channel.input) ?: return
                received += request
                if (request.type == "bye") return
                val body = answer(request) ?: return
                val id = request["id"]
                ManageFrames.write(channel.output, if (id == null) body else JsonObject(body + ("id" to id)))
            }
        } catch (_: IOException) {
            // The phone's handshake did not open, or it went away: the TV closes without a word.
        }
    }

    override fun close() {
        listener.close()
        worker.join(TIMEOUT_MS.toLong())
    }

    companion object {
        const val TIMEOUT_MS = 5_000
        val HELLO = frame("hello") {
            put("v", MANAGE_PROTOCOL_VERSION)
            put("tv", "Living room")
            put("profile", "Main profile")
            put("kid", false)
        }

        fun frame(type: String, members: JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
            put("type", type)
            members()
        }

        fun error(code: String, members: JsonObjectBuilder.() -> Unit = {}) = frame("error") {
            put("code", JsonPrimitive(code))
            members()
        }
    }
}
