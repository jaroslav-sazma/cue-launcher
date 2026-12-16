package app.cue.launcher.tv.manage

import app.cue.launcher.data.scenario.scenarioJson
import app.cue.launcher.system.bridge.X25519
import app.cue.launcher.system.bridge.X25519KeyPair
import app.cue.launcher.system.bridge.X25519_KEY_BYTES
import app.cue.launcher.system.tvmanage.ChannelCandidate
import app.cue.launcher.system.tvmanage.ChannelKind
import app.cue.launcher.system.tvmanage.MANAGE_SECRET_BYTES
import app.cue.launcher.system.tvmanage.ManageDerivation
import app.cue.launcher.system.tvmanage.ManageFrames
import app.cue.launcher.system.tvmanage.ManageHandshake
import app.cue.launcher.system.tvmanage.ManageProtocolException
import app.cue.launcher.system.tvmanage.OpenedChannel
import app.cue.launcher.system.tvmanage.PAIR_KEY_BYTES
import app.cue.launcher.system.tvmanage.RecordCodec
import app.cue.launcher.system.tvmanage.RecordInput
import app.cue.launcher.system.tvmanage.type
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference

class ManageChannelTest {

    private val secret = ByteArray(MANAGE_SECRET_BYTES) { it.toByte() }
    private val pairKey = ByteArray(PAIR_KEY_BYTES) { (it * 7).toByte() }

    @Test
    fun `the code's secret opens a pairing channel and both sides derive one pair key`() {
        val opened = AtomicReference<OpenedChannel>()
        val hello = AtomicReference<JsonObject>()
        Loopback { socket ->
            val channel = ManageHandshake.accept(socket.getInputStream(), socket.getOutputStream(), ::candidates)
            opened.set(channel)
            hello.set(ManageFrames.read(channel.input))
        }.use { link ->
            val phone = link.phone(ChannelKind.Pairing, secret)
            link.tvThread.join()

            assertEquals(ChannelKind.Pairing, opened.get().kind)
            assertNull(opened.get().pairId)
            assertArrayEquals(phone.pairKey, opened.get().pairKey)
            assertEquals("hello", hello.get().type)
        }
    }

    @Test
    fun `a paired phone's key opens a session that names the phone`() {
        val opened = AtomicReference<OpenedChannel>()
        Loopback { socket ->
            opened.set(ManageHandshake.accept(socket.getInputStream(), socket.getOutputStream(), ::candidates))
        }.use { link ->
            link.phone(ChannelKind.Session, pairKey)
            link.tvThread.join()

            assertEquals(ChannelKind.Session, opened.get().kind)
            assertEquals("phone-1", opened.get().pairId)
            assertNull(opened.get().pairKey)
        }
    }

    @Test
    fun `a key the profile does not know opens nothing, nor does the secret used as a session key`() {
        listOf(
            ChannelKind.Session to ByteArray(PAIR_KEY_BYTES) { 1 },
            ChannelKind.Session to secret,
            ChannelKind.Pairing to pairKey,
        ).forEach { (kind, key) ->
            val failure = AtomicReference<Throwable>()
            Loopback { socket ->
                failure.set(
                    runCatching {
                        ManageHandshake.accept(socket.getInputStream(), socket.getOutputStream(), ::candidates)
                    }.exceptionOrNull(),
                )
            }.use { link ->
                link.phone(kind, key)
                link.tvThread.join()
                assert(failure.get() is ManageProtocolException) { "$kind under a foreign key was taken" }
            }
        }
    }

    @Test
    fun `frames cross records both ways, a large one split into full records`() {
        val large = "x".repeat(3 * RecordCodec.MAX_PLAINTEXT_BYTES)
        val echoed = AtomicReference<JsonObject>()
        Loopback { socket ->
            val channel = ManageHandshake.accept(socket.getInputStream(), socket.getOutputStream(), ::candidates)
            ManageFrames.read(channel.input)
            val big = checkNotNull(ManageFrames.read(channel.input))
            echoed.set(big)
            ManageFrames.write(channel.output, big)
        }.use { link ->
            val phone = link.phone(ChannelKind.Session, pairKey)
            phone.send("echo") { put("text", large) }
            val back = phone.receive()

            assertEquals(large, back?.get("text")?.jsonPrimitive?.content)
            assertEquals(large, echoed.get()["text"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun `a record that was tampered with, or replayed out of order, ends the channel`() {
        val key = ByteArray(32) { 3 }
        val first = RecordCodec.seal(key, 0, "one".encodeToByteArray())
        val second = RecordCodec.seal(key, 1, "two".encodeToByteArray())
        val flipped = first.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }

        refused { RecordInput(ByteArrayInputStream(flipped), key).read() }
        refused { RecordInput(ByteArrayInputStream(second + first), key).read() }
        assertEquals('o'.code, RecordInput(ByteArrayInputStream(first + second), key).read())
    }

    @Test
    fun `a malformed frame is refused`() {
        fun framed(body: ByteArray) = ByteArrayInputStream(byteArrayOf(0, 0, 0, body.size.toByte()) + body)

        refused { ManageFrames.read(framed("[1]".encodeToByteArray())) }
        refused { ManageFrames.read(framed("{\"type\":1}".encodeToByteArray())) }
        refused { ManageFrames.read(framed(byteArrayOf(0xC3.toByte()))) }
        refused { ManageFrames.read(ByteArrayInputStream(byteArrayOf(0, 0, 0, 0))) }
        refused { ManageFrames.read(ByteArrayInputStream(byteArrayOf(0x7F, 0, 0, 0))) }
        assertNull(ManageFrames.read(ByteArrayInputStream(ByteArray(0))))
        val out = ByteArrayOutputStream()
        ManageFrames.write(out, buildJsonObject { put("type", "state") })
        assertEquals("state", ManageFrames.read(ByteArrayInputStream(out.toByteArray()))?.type)
    }

    @Test
    fun `a frame nested past the limit is refused, one just inside it is read`() {
        fun framed(arrays: Int): ByteArrayInputStream {
            val body = """{"type":"state","x":${"[".repeat(arrays)}${"]".repeat(arrays)}}""".encodeToByteArray()
            return ByteArrayInputStream(ByteBuffer.allocate(4 + body.size).putInt(body.size).put(body).array())
        }

        assertEquals("state", ManageFrames.read(framed(ManageFrames.MAX_NESTING - 1))?.type)
        refused { ManageFrames.read(framed(ManageFrames.MAX_NESTING)) }
        refused { ManageFrames.read(framed(ManageFrames.MAX_BODY_BYTES / 2 - 32)) }
    }

    @Test
    fun `a scene nested as deep as a scenario file may be still fits a config frame`() {
        var arrays = 0
        while (runCatching { scenarioJson.parseToJsonElement(nestedScene(arrays + 1)) }.isSuccess) arrays++
        val scene = nestedScene(arrays)
        val body = """{"type":"config-put","config":{"scenes":[$scene]}}""".encodeToByteArray()
        val frame = ByteBuffer.allocate(4 + body.size).putInt(body.size).put(body).array()

        assertEquals("config-put", ManageFrames.read(ByteArrayInputStream(frame))?.type)
    }

    private fun nestedScene(arrays: Int) = """{"id":"deep","x":${"[".repeat(arrays)}${"]".repeat(arrays)}}"""

    // The salt and the records are the bridge's L2CAP ones under other labels, so its vectors hold.
    @Test
    fun `the salt and the records are byte for byte those of the bridge's L2CAP vectors`() {
        val vectors = Json.parseToJsonElement(File(BRIDGE_VECTORS, "l2cap.json").readText()).jsonObject
        vectors["derivation"]!!.jsonArray.map { it.jsonObject }.filter { it.str("expect") == "keys" }.forEach { v ->
            val phone = X25519.privateKey(v.hex("phonePrivateKey"))
            val shared = X25519.agree(phone, v.hex("macPublicKey"))
            assertEquals(v.str("sharedSecret"), shared.toHexString())
            val salt = ManageDerivation.salt(v.hex("kBle"), v.hex("phonePublicKey"), v.hex("macPublicKey"))
            assertEquals(v.str("salt"), salt.toHexString())
        }
        val seals = vectors["records"]!!.jsonObject["seals"] as JsonArray
        seals.map { it.jsonObject }.forEach { v ->
            val counter = v["counter"]!!.jsonPrimitive.content.toLong()
            assertEquals(v.str("nonce"), RecordCodec.nonce(counter).toHexString())
            if (v.containsKey("record")) {
                assertEquals(v.str("record"), RecordCodec.seal(v.hex("key"), counter, v.hex("plaintext")).toHexString())
            } else {
                val plaintext = ByteArray(v["plaintextBytes"]!!.jsonPrimitive.int) { it.toByte() }
                val record = RecordCodec.seal(v.hex("key"), counter, plaintext)
                assertEquals(v.str("recordSha256"), MessageDigest.getInstance("SHA-256").digest(record).toHexString())
            }
        }
    }

    // Known answers for this protocol's own labels, worked out apart from this code (a stand-alone
    // X25519 and HKDF-SHA256 per docs/tv-config-protocol.md) over the RFC 7748 §6.1 keys, the phone
    // as Bob: a label or a split mistyped the same way on both ends cannot pass.
    @Test
    fun `the record keys and the pair key are the known answers of the protocol's labels`() {
        val tvPublic = KAT_TV_PUBLIC.hexToByteArray()
        val phonePrivate = X25519.privateKey(KAT_PHONE_PRIVATE.hexToByteArray())
        val phone = X25519KeyPair(KAT_PHONE_PUBLIC.hexToByteArray(), phonePrivate)
        val shared = X25519.agree(phone.privateKey, tvPublic)
        assertEquals(KAT_SHARED, shared.toHexString())

        val pairingSalt = ManageDerivation.salt(secret, phone.publicKey, tvPublic)
        val pairing = ManageDerivation.records(shared, pairingSalt, ChannelKind.Pairing)
        assertEquals(KAT_PAIRING_SALT, pairingSalt.toHexString())
        assertEquals(KAT_PAIRING_PT, pairing.phoneToTv.toHexString())
        assertEquals(KAT_PAIRING_TP, pairing.tvToPhone.toHexString())
        assertEquals(KAT_PAIR_KEY, ManageDerivation.pairKey(shared, pairingSalt).toHexString())

        val sessionSalt = ManageDerivation.salt(pairKey, phone.publicKey, tvPublic)
        val session = ManageDerivation.records(shared, sessionSalt, ChannelKind.Session)
        assertEquals(KAT_SESSION_SALT, sessionSalt.toHexString())
        assertEquals(KAT_SESSION_PT, session.phoneToTv.toHexString())
        assertEquals(KAT_SESSION_TP, session.tvToPhone.toHexString())

        // And the phone's own handshake lands on them: its pair key, and its first record under K_pt.
        val tvAnswer = ByteArrayInputStream(tvPublic)
        val sent = ByteArrayOutputStream()
        val connected = ManageHandshake.connect(tvAnswer, sent, ChannelKind.Pairing, secret, phone)
        assertArrayEquals(ManageDerivation.pairKey(shared, pairingSalt), connected.pairKey)
        connected.output.write("hi".encodeToByteArray())
        connected.output.flush()
        val record = sent.toByteArray().copyOfRange(X25519_KEY_BYTES, sent.size())
        assertArrayEquals(RecordCodec.seal(pairing.phoneToTv, 0, "hi".encodeToByteArray()), record)
    }

    private fun refused(read: () -> Any?) {
        assertThrows(ManageProtocolException::class.java) { val _ = read() }
    }

    private fun candidates() = listOf(
        ChannelCandidate(ChannelKind.Session, pairKey.copyOf(), "phone-1"),
        ChannelCandidate(ChannelKind.Pairing, secret.copyOf(), null),
    )

    private fun JsonObject.str(name: String) = (getValue(name) as JsonPrimitive).content

    private fun JsonObject.hex(name: String) = str(name).hexToByteArray()

    private companion object {
        const val KAT_PHONE_PRIVATE = "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"
        const val KAT_PHONE_PUBLIC = "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f"
        const val KAT_TV_PUBLIC = "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"
        const val KAT_SHARED = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"
        const val KAT_PAIRING_SALT = "7199356eea06f148df7eda9199ef15341d70a446f8e8e25b8aebc04f0b4deb80"
        const val KAT_PAIRING_PT = "4d0eaa333fd6a589bf9cba34e21ab816aee23b034874a45342b20a1888219a3e"
        const val KAT_PAIRING_TP = "00bd8daedb852c7ec30ffbaaa086ebc9566f90ebf133d779a381401f340212b4"
        const val KAT_PAIR_KEY = "941ccb4144016e0ef6efb9c3f6935841ecf404ab062d9be1181ab5ecc08cd1a4"
        const val KAT_SESSION_SALT = "ed9ed3f0395fd1095865d4249d75ca86a4073a588c947b737d58cb64e389e60c"
        const val KAT_SESSION_PT = "e216d31e2fba1318f2bf5846652322c9944460e2660cb7b9a1604d6ebb3d1da3"
        const val KAT_SESSION_TP = "3060efc02fb735d9791e3df4c9f836859ca914693f23bb124498935a14e87642"

        val BRIDGE_VECTORS: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "fixtures/bridge") }
            .first { File(it, "l2cap.json").isFile }
    }
}
