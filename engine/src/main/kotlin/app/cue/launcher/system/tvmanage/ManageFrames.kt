package app.cue.launcher.system.tvmanage

import app.cue.launcher.data.scenario.SCENARIO_MAX_NESTING
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

// The bridge's TCP framing without its sidecar: a u32be length, then a UTF-8 JSON object with a
// string member "type". A config with its scenes can be larger than a bridge message, hence 4 MiB.
object ManageFrames {

    const val MAX_BODY_BYTES = 4 * 1024 * 1024
    private const val LENGTH_BYTES = 4

    // The library's own limit of 400 lets a frame through whose tree overflows the stack of the
    // thread that reads or answers it, and a StackOverflowError ends the launcher, not the connection.
    // A scene inside a config-put sits three levels down, and may nest as deep as a scenario file.
    private const val SCENE_DEPTH_IN_FRAME = 3
    const val MAX_NESTING = SCENARIO_MAX_NESTING + SCENE_DEPTH_IN_FRAME

    @OptIn(ExperimentalSerializationApi::class)
    private val frameJson = Json { maxNestingDepth = MAX_NESTING }

    fun write(output: OutputStream, body: JsonObject) {
        val bytes = body.toString().encodeToByteArray()
        require(bytes.size in 1..MAX_BODY_BYTES) { "a ${bytes.size}-byte body does not fit a frame" }
        output.write(ByteBuffer.allocate(LENGTH_BYTES).putInt(bytes.size).array())
        output.write(bytes)
        output.flush()
    }

    // Null at a clean end of the stream between frames; anything malformed throws, and the caller
    // closes the connection without a reply.
    fun read(input: InputStream): JsonObject? {
        val head = ByteArray(LENGTH_BYTES)
        val first = input.read()
        if (first < 0) return null
        head[0] = first.toByte()
        readFully(input, head, 1, "a frame's length")
        val length = ByteBuffer.wrap(head).int
        if (length !in 1..MAX_BODY_BYTES) protocolError("frame length $length is out of range")
        val body = ByteArray(length).also { readFully(input, it, "a frame") }
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(body))
                .toString()
        } catch (e: CharacterCodingException) {
            protocolError("a frame is not UTF-8", e)
        }
        val parsed = try {
            frameJson.parseToJsonElement(text)
        } catch (e: SerializationException) {
            protocolError("a frame is not JSON", e)
        }
        val message = parsed as? JsonObject ?: protocolError("a frame is not a JSON object")
        val type = message["type"] as? JsonPrimitive
        if (type == null || !type.isString || type.contentOrNull.isNullOrEmpty()) {
            protocolError("a frame has no type")
        }
        return message
    }

    private fun readFully(input: InputStream, into: ByteArray, from: Int, what: String) {
        var at = from
        while (at < into.size) {
            val count = input.read(into, at, into.size - at)
            if (count < 0) protocolError("the stream ended inside $what")
            at += count
        }
    }
}

val JsonObject.type: String get() = (this["type"] as JsonPrimitive).content
