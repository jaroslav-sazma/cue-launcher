package app.cue.launcher.system.tvmanage

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

data class TvEndpoint(val host: String, val port: Int)

data class TvHello(val tvName: String, val profileName: String, val kid: Boolean)

sealed interface PairOutcome {
    class Paired(val pairId: String, val pairKey: ByteArray, val hello: TvHello) : PairOutcome

    // The code left the TV's screen, or another phone used it first: the TV took the record under no
    // key, or said so.
    data object Expired : PairOutcome

    data object Full : PairOutcome

    data object Failed : PairOutcome

    data object Unreachable : PairOutcome

    data object Mismatch : PairOutcome
}

sealed interface OpenOutcome {
    class Opened(val session: TvSession, val hello: TvHello) : OpenOutcome

    data object Unreachable : OpenOutcome

    // The TV answered the handshake and then closed on the first record: no key of its profile opens
    // it, so the profile does not know this phone (any more).
    data object Rejected : OpenOutcome

    data object Mismatch : OpenOutcome
}

// One request, one answer, in order. The ids only guard that order.
interface TvConversation {
    fun request(type: String, members: JsonObject = EMPTY): JsonObject

    companion object {
        val EMPTY = JsonObject(emptyMap())
    }
}

class TvSession internal constructor(private val socket: Closeable, private val channel: ConnectedChannel) :
    TvConversation, Closeable {

    private var nextId = 0

    override fun request(type: String, members: JsonObject): JsonObject {
        val id = nextId++
        ManageFrames.write(
            channel.output,
            buildJsonObject {
                put("type", type)
                put("id", id)
                members.forEach { (name, value) -> put(name, value) }
            },
        )
        val answer = ManageFrames.read(channel.input) ?: throw IOException("the TV closed the session")
        if ((answer["id"] as? JsonPrimitive)?.intOrNull != id) protocolError("an answer out of order")
        return answer
    }

    // bye is a courtesy: the TV ends an idle session on its own after a minute.
    override fun close() {
        try {
            ManageFrames.write(channel.output, buildJsonObject { put("type", BYE) })
        } catch (_: IOException) {
            // The TV is gone already.
        } finally {
            socket.close()
        }
    }
}

// The phone's end of docs/tv-config-protocol.md over TCP. Everything blocks: callers run it on an IO
// thread and close the socket, through onSocket, to cut a wait short.
class TvLink(
    private val dial: (TvEndpoint) -> Socket = ::dialTcp,
    private val onSocket: (Socket) -> Unit = {},
) {

    @Suppress("ReturnCount")
    fun pair(offer: PairingOffer, phoneName: String): PairOutcome {
        val socket = connect(TvEndpoint(offer.host, offer.port)) ?: return PairOutcome.Unreachable
        socket.use {
            val channel = try {
                handshake(socket, ChannelKind.Pairing, offer.secret)
            } catch (_: IOException) {
                return PairOutcome.Unreachable
            }
            return try {
                when (val answer = hello(channel)) {
                    HelloAnswer.Closed -> PairOutcome.Expired
                    HelloAnswer.Mismatch -> PairOutcome.Mismatch
                    is HelloAnswer.Hello -> pairRequest(channel, phoneName, answer.hello)
                }
            } catch (_: IOException) {
                PairOutcome.Failed
            } finally {
                channel.pairKey?.fill(0)
            }
        }
    }

    @Suppress("ReturnCount")
    fun open(endpoint: TvEndpoint, pairKey: ByteArray): OpenOutcome {
        val socket = connect(endpoint) ?: return OpenOutcome.Unreachable
        var opened = false
        try {
            val channel = handshake(socket, ChannelKind.Session, pairKey)
            val outcome = when (val answer = hello(channel)) {
                HelloAnswer.Closed -> OpenOutcome.Rejected
                HelloAnswer.Mismatch -> OpenOutcome.Mismatch
                is HelloAnswer.Hello -> OpenOutcome.Opened(TvSession(socket, channel), answer.hello)
            }
            opened = outcome is OpenOutcome.Opened
            return outcome
        } catch (_: IOException) {
            return OpenOutcome.Unreachable
        } finally {
            if (!opened) socket.closeQuietly()
        }
    }

    private fun handshake(socket: Socket, kind: ChannelKind, key: ByteArray): ConnectedChannel =
        ManageHandshake.connect(socket.getInputStream(), socket.getOutputStream(), kind, key)

    private fun connect(endpoint: TvEndpoint): Socket? = try {
        dial(endpoint).also(onSocket)
    } catch (_: IOException) {
        null
    }

    private sealed interface HelloAnswer {
        // The TV closed without a word: none of its keys opened the phone's first record.
        data object Closed : HelloAnswer

        data object Mismatch : HelloAnswer

        class Hello(val hello: TvHello) : HelloAnswer
    }

    private fun hello(channel: ConnectedChannel): HelloAnswer {
        ManageFrames.write(
            channel.output,
            buildJsonObject {
                put("type", HELLO)
                put("v", MANAGE_PROTOCOL_VERSION)
            },
        )
        val answer = ManageFrames.read(channel.input) ?: return HelloAnswer.Closed
        val version = (answer["v"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
        return when {
            answer.type == HELLO && version != MANAGE_PROTOCOL_VERSION.toLong() -> HelloAnswer.Mismatch
            answer.type == HELLO -> HelloAnswer.Hello(
                TvHello(
                    tvName = answer.text("tv"),
                    profileName = answer.text("profile"),
                    kid = (answer["kid"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: false,
                ),
            )
            answer.type == BYE -> HelloAnswer.Mismatch
            else -> protocolError("expected hello, got ${answer.type}")
        }
    }

    private fun pairRequest(channel: ConnectedChannel, phoneName: String, hello: TvHello): PairOutcome {
        ManageFrames.write(
            channel.output,
            buildJsonObject {
                put("type", "pair-request")
                put("name", phoneName)
            },
        )
        val answer = ManageFrames.read(channel.input) ?: return PairOutcome.Failed
        val outcome = when {
            answer.type == "pair-ok" -> answer.text("pairId").takeIf(PAIR_ID::matches)?.let { pairId ->
                PairOutcome.Paired(
                    pairId = pairId,
                    pairKey = checkNotNull(channel.pairKey).copyOf(),
                    hello = hello.copy(
                        tvName = answer.text("tv").ifEmpty { hello.tvName },
                        profileName = answer.text("profile").ifEmpty { hello.profileName },
                    ),
                )
            } ?: PairOutcome.Failed
            answer.type != "error" -> PairOutcome.Failed
            answer.text("code") == "pairing-expired" -> PairOutcome.Expired
            answer.text("code") == "too-many-phones" -> PairOutcome.Full
            else -> PairOutcome.Failed
        }
        ManageFrames.write(channel.output, buildJsonObject { put("type", BYE) })
        return outcome
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 4_000
        const val READ_TIMEOUT_MS = 15_000
        private const val HELLO = "hello"
        private val PAIR_ID = Regex("[0-9a-f]{16}")
    }
}

fun dialTcp(endpoint: TvEndpoint): Socket = Socket().apply {
    try {
        connect(InetSocketAddress(endpoint.host, endpoint.port), TvLink.CONNECT_TIMEOUT_MS)
        soTimeout = TvLink.READ_TIMEOUT_MS
        tcpNoDelay = true
    } catch (failure: IOException) {
        closeQuietly()
        throw failure
    }
}

private const val BYE = "bye"

// What the TV calls itself is shown on the phone: nothing that could reorder or hide text.
private fun JsonObject.text(name: String): String =
    (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
        .trim()
        .take(PairingOffer.MAX_NAME_CHARS)

private fun Closeable.closeQuietly() {
    try {
        close()
    } catch (_: IOException) {
        // Closing is all that was wanted.
    }
}
