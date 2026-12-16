package app.cue.launcher.tv.manage

import app.cue.launcher.system.tvmanage.ChannelCandidate
import app.cue.launcher.system.tvmanage.ChannelKind
import app.cue.launcher.system.tvmanage.MANAGE_PROTOCOL_VERSION
import app.cue.launcher.system.tvmanage.ManageFrames
import app.cue.launcher.system.tvmanage.ManageHandshake
import app.cue.launcher.system.tvmanage.OpenedChannel
import app.cue.launcher.system.tvmanage.protocolError
import app.cue.launcher.system.tvmanage.shownText
import app.cue.launcher.system.tvmanage.type
import app.cue.launcher.tv.scenes.ManualChoice
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException

data class TvIdentity(val tvName: String, val profileName: String, val kid: Boolean)

sealed interface PairResult {
    data class Paired(val pairId: String) : PairResult

    // The code was used by another phone, or left the screen, before this one finished.
    data object Expired : PairResult

    data object Full : PairResult

    data object Failed : PairResult
}

// What a connection needs from the rest of the launcher.
interface ManageHost {
    val config: TvConfig

    fun candidates(): List<ChannelCandidate>

    fun identity(): TvIdentity

    suspend fun pair(secret: ByteArray, pairKey: ByteArray, name: String): PairResult

    suspend fun unpair(pairId: String)

    // Read after the connection is tagged with the phone, see ManageConnection.run.
    fun isPaired(pairId: String): Boolean

    suspend fun state(): JsonObject
}

// One connection from a phone, run on its own thread from the handshake to the close. The socket's
// read timeout bounds every wait, and the caller closes the socket to end one early. Until a session
// has its hello answered — and a pairing connection for its whole life — the reads also share one
// deadline from the accept, so a peer that trickles a byte at a time cannot hold a slot for longer.
class ManageConnection(
    private val host: ManageHost,
    private val tag: (pairId: String) -> Boolean = { true },
    private val handshakeDeadlineMs: Long = HANDSHAKE_DEADLINE_MS,
    private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS },
) {

    fun run(input: InputStream, output: OutputStream, setReadTimeout: (Int) -> Unit) {
        val timed = DeadlineInput(input, nowMs() + handshakeDeadlineMs, nowMs, setReadTimeout)
        val channel = ManageHandshake.accept(timed, output, host::candidates)
        try {
            // Tagged first, checked second: a removal of the phone either finished before the check,
            // or its drop comes after the tag and closes this connection. The key that opened the
            // handshake may have been read before the removal.
            val pairId = channel.pairId
            if (channel.kind == ChannelKind.Session && !(tag(checkNotNull(pairId)) && host.isPaired(pairId))) return
            converse(channel, timed, setReadTimeout)
        } finally {
            channel.secret?.fill(0)
            channel.pairKey?.fill(0)
        }
    }

    private fun converse(channel: OpenedChannel, timed: DeadlineInput, setReadTimeout: (Int) -> Unit) {
        val hello = ManageFrames.read(channel.input) ?: return
        if (hello.type != HELLO) protocolError("the first frame is ${hello.type}, not hello")
        if ((hello["v"] as? JsonPrimitive)?.longOrNull != MANAGE_PROTOCOL_VERSION.toLong()) {
            send(channel.output, "bye") { put("reason", "version-mismatch") }
            return
        }
        val identity = host.identity()
        send(channel.output, HELLO) {
            put("v", MANAGE_PROTOCOL_VERSION)
            put("tv", identity.tvName)
            put("profile", identity.profileName)
            put("kid", identity.kid)
        }
        when (channel.kind) {
            ChannelKind.Pairing -> pairing(channel, identity)
            ChannelKind.Session -> {
                timed.lift()
                session(channel, checkNotNull(channel.pairId), setReadTimeout)
            }
        }
    }

    private fun pairing(channel: OpenedChannel, identity: TvIdentity) {
        val request = ManageFrames.read(channel.input) ?: return
        if (request.type != "pair-request") protocolError("expected pair-request, got ${request.type}")
        val name = phoneName((request["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
            ?: return error(channel.output, request, "bad-request", "name is required")
        val result = runBlocking { host.pair(checkNotNull(channel.secret), checkNotNull(channel.pairKey), name) }
        when (result) {
            is PairResult.Paired -> send(channel.output, "pair-ok") {
                put("pairId", result.pairId)
                put("tv", identity.tvName)
                put("profile", identity.profileName)
            }
            PairResult.Expired -> error(channel.output, request, "pairing-expired")
            PairResult.Full -> error(channel.output, request, "too-many-phones")
            PairResult.Failed -> error(channel.output, request, "storage-failed")
        }
        // The pairing connection never turns into a session: what follows is the phone's bye.
        ManageFrames.read(channel.input)
    }

    private fun session(channel: OpenedChannel, pairId: String, setReadTimeout: (Int) -> Unit) {
        setReadTimeout(IDLE_TIMEOUT_MS)
        while (true) {
            val request = ManageFrames.read(channel.input) ?: return
            if (!answer(channel.output, request, pairId)) return
        }
    }

    // False once the connection is to end.
    @Suppress("CyclomaticComplexMethod", "ReturnCount")
    private fun answer(output: OutputStream, request: JsonObject, pairId: String): Boolean {
        when (request.type) {
            "bye" -> return false
            "state" -> send(output, request, runBlocking { host.state() })
            "config-get" -> {
                val snapshot = runBlocking { host.config.snapshot() }
                reply(output, request, "config") {
                    put("version", snapshot.version)
                    put("config", snapshot.config)
                }
            }
            "config-put" -> configPut(output, request)
            "scene-activate" -> sceneActivate(output, request)
            // Answered first: forgetting the phone also closes this connection.
            "unpair" -> {
                reply(output, request, "ok") {}
                runBlocking { host.unpair(pairId) }
                return false
            }
            else -> error(output, request, "unknown-request", "unknown type ${request.type}")
        }
        return true
    }

    private fun configPut(output: OutputStream, request: JsonObject) {
        val ifVersion = (request["ifVersion"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
        val config = request["config"] as? JsonObject
        if (ifVersion == null || config == null) return error(output, request, "bad-request", "ifVersion and config")
        when (val outcome = runBlocking { host.config.put(ifVersion, config) }) {
            is PutOutcome.Applied -> reply(output, request, "put-ok") { put("version", outcome.version) }
            is PutOutcome.Conflict -> error(output, request, "version-conflict") { put("version", outcome.version) }
            is PutOutcome.Invalid -> error(output, request, "invalid-payload") {
                put(
                    "problems",
                    JsonArray(
                        outcome.problems.map { problem ->
                            buildJsonObject {
                                put("path", problem.path)
                                put("detail", problem.detail)
                            }
                        },
                    ),
                )
            }
            PutOutcome.KeyFailed -> error(output, request, "key-failed")
            PutOutcome.StorageFailed -> error(output, request, "storage-failed")
        }
    }

    private fun sceneActivate(output: OutputStream, request: JsonObject) {
        if ((request["off"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull == true) {
            runBlocking { host.config.switchOff() }
            return reply(output, request, "ok") {}
        }
        val id = (request["scene"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val choice: ManualChoice? = (request["duration"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.let(::manualChoiceOf)
        if (id == null || choice == null) return error(output, request, "bad-request", "scene and duration, or off")
        when (runBlocking { host.config.activate(id, choice) }) {
            ActivateOutcome.Done -> reply(output, request, "ok") {}
            ActivateOutcome.UnknownScene -> error(output, request, "unknown-scene")
            ActivateOutcome.NotSwitchable -> error(output, request, "not-switchable")
        }
    }

    private fun reply(output: OutputStream, request: JsonObject, type: String, members: JsonObjectBuilder.() -> Unit) {
        send(output, type) {
            echoedId(request)?.let { put("id", it) }
            members()
        }
    }

    private fun send(output: OutputStream, request: JsonObject, body: JsonObject) {
        val echoed = echoedId(request)
        ManageFrames.write(output, if (echoed == null) body else JsonObject(body + ("id" to echoed)))
    }

    private fun error(
        output: OutputStream,
        request: JsonObject,
        code: String,
        message: String? = null,
        members: JsonObjectBuilder.() -> Unit = {},
    ) = reply(output, request, "error") {
        put("code", code)
        message?.let { put("message", it) }
        members()
    }

    // Each read waits only for what is left of the deadline; lift() ends it for the session's reads.
    private class DeadlineInput(
        private val source: InputStream,
        private val deadline: Long,
        private val now: () -> Long,
        private val setReadTimeout: (Int) -> Unit,
    ) : InputStream() {

        @Volatile
        private var lifted = false

        fun lift() {
            lifted = true
        }

        override fun read(): Int {
            arm()
            return source.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            arm()
            return source.read(b, off, len)
        }

        override fun close() {
            source.close()
        }

        private fun arm() {
            if (lifted) return
            val left = deadline - now()
            if (left <= 0) throw SocketTimeoutException("the handshake outlasted its deadline")
            setReadTimeout(minOf(left, HANDSHAKE_TIMEOUT_MS.toLong()).toInt())
        }
    }

    companion object {
        const val HANDSHAKE_TIMEOUT_MS = 15_000
        const val HANDSHAKE_DEADLINE_MS = 20_000L
        const val IDLE_TIMEOUT_MS = 60_000
        const val MAX_NAME_CHARS = 40
        private const val HELLO = "hello"
        private const val NANOS_PER_MS = 1_000_000L

        fun send(output: OutputStream, type: String, members: JsonObjectBuilder.() -> Unit) {
            ManageFrames.write(
                output,
                buildJsonObject {
                    put("type", type)
                    members()
                },
            )
        }

        // A name the phone chose is shown on the TV, so short.
        fun phoneName(raw: String?): String? = raw
            ?.let(::shownText)
            ?.trim()
            ?.take(MAX_NAME_CHARS)
            ?.takeIf { it.isNotEmpty() }
    }
}

// Only a primitive comes back: an object or an array would have the TV serialize a structure of the
// phone's making.
private fun echoedId(request: JsonObject): JsonPrimitive? =
    (request["id"] as? JsonPrimitive)?.takeUnless { it is JsonNull }
