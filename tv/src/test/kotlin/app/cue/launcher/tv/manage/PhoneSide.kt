package app.cue.launcher.tv.manage

import app.cue.launcher.system.tvmanage.ChannelKind
import app.cue.launcher.system.tvmanage.MANAGE_PROTOCOL_VERSION
import app.cue.launcher.system.tvmanage.ManageFrames
import app.cue.launcher.system.tvmanage.ManageHandshake
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

// The phone's side of docs/tv-config-protocol.md, as the tests drive it. The handshake is the very
// one the phone launcher runs (ManageHandshake.connect in :engine).
class PhoneChannel(val input: InputStream, val output: OutputStream, val pairKey: ByteArray?) {

    fun send(type: String, members: JsonObjectBuilder.() -> Unit = {}) {
        ManageFrames.write(
            output,
            buildJsonObject {
                put("type", type)
                members()
            },
        )
    }

    fun receive(): JsonObject? = ManageFrames.read(input)
}

object PhoneSide {

    // The phone writes its key, reads the TV's, and its first record is the hello the TV opens.
    fun connect(
        input: InputStream,
        output: OutputStream,
        kind: ChannelKind,
        key: ByteArray,
        version: Int = MANAGE_PROTOCOL_VERSION,
    ): PhoneChannel {
        val connected = ManageHandshake.connect(input, output, kind, key)
        val channel = PhoneChannel(connected.input, connected.output, connected.pairKey)
        channel.send("hello") { put("v", version) }
        return channel
    }
}

// A real loopback connection: the TV's side runs on a thread of its own, as on the TV.
class Loopback(tvSide: (Socket) -> Unit) : AutoCloseable {

    private val listener = ServerSocket(0)
    val tvThread = thread(isDaemon = true) { listener.accept().use(tvSide) }
    val socket = Socket("127.0.0.1", listener.localPort).apply { soTimeout = TIMEOUT_MS }

    fun phone(kind: ChannelKind, key: ByteArray, version: Int = MANAGE_PROTOCOL_VERSION): PhoneChannel =
        PhoneSide.connect(socket.getInputStream(), socket.getOutputStream(), kind, key, version)

    override fun close() {
        socket.close()
        listener.close()
        tvThread.join(TIMEOUT_MS.toLong())
    }

    private companion object {
        const val TIMEOUT_MS = 10_000
    }
}
