package app.cue.launcher.system.tvmanage

import app.cue.launcher.system.bridge.BridgeFixtures
import app.cue.launcher.system.bridge.X25519
import app.cue.launcher.system.bridge.X25519KeyPair
import app.cue.launcher.system.bridge.X25519_KEY_BYTES
import app.cue.launcher.system.bridge.hex
import app.cue.launcher.system.bridge.objects
import app.cue.launcher.system.bridge.str
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class TvLinkTest {

    private val secret = ByteArray(MANAGE_SECRET_BYTES) { (it * 5 + 1).toByte() }
    private val pairKey = ByteArray(PAIR_KEY_BYTES) { (it * 11 + 3).toByte() }
    private val link = TvLink()

    private fun offer(tv: FakeTv) =
        PairingOffer(tv.endpoint.host, tv.endpoint.port, secret, "Living room", "Main profile")

    private fun pairing() = listOf(ChannelCandidate(ChannelKind.Pairing, secret.copyOf(), null))

    private fun paired() = listOf(ChannelCandidate(ChannelKind.Session, pairKey.copyOf(), "phone-1"))

    @Test
    fun `the code's secret pairs, and both ends derive the same pair key`() {
        FakeTv(
            ::pairing,
            answer = { FakeTv.frame("pair-ok") { put("pairId", "0123456789abcdef") } },
        ).use { tv ->
            val outcome = link.pair(offer(tv), "Pixel")

            val paired = assertInstanceOf(PairOutcome.Paired::class.java, outcome)
            assertEquals("0123456789abcdef", paired.pairId)
            assertArrayEquals(tv.opened!!.pairKey, paired.pairKey)
            assertEquals("Living room", paired.hello.tvName)
            // The phone's bye may land while this reads: take() would copy a list that grew under it.
            assertEquals(listOf("hello", "pair-request"), tv.received.toList().take(2).map { it.type })
            assertEquals("Pixel", tv.received[1]["name"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun `a code no longer on screen, or used up, reads as expired, a full profile as full`() {
        FakeTv(candidates = { emptyList() }).use { tv ->
            assertEquals(PairOutcome.Expired, link.pair(offer(tv), "Pixel"))
        }
        FakeTv(::pairing, answer = { FakeTv.error("pairing-expired") }).use { tv ->
            assertEquals(PairOutcome.Expired, link.pair(offer(tv), "Pixel"))
        }
        FakeTv(::pairing, answer = { FakeTv.error("too-many-phones") }).use { tv ->
            assertEquals(PairOutcome.Full, link.pair(offer(tv), "Pixel"))
        }
        FakeTv(::pairing, answer = { FakeTv.frame("pair-ok") { put("pairId", "../../etc") } }).use { tv ->
            assertEquals(PairOutcome.Failed, link.pair(offer(tv), "Pixel"))
        }
    }

    @Test
    fun `a session under a known key opens, and answers come back to their requests`() {
        FakeTv(::paired, answer = { FakeTv.frame("state") { put("configVersion", 7) } }).use { tv ->
            val opened = assertInstanceOf(OpenOutcome.Opened::class.java, link.open(tv.endpoint, pairKey))
            assertEquals("Main profile", opened.hello.profileName)
            opened.session.use { session ->
                assertEquals(7, session.request("state")["configVersion"]?.jsonPrimitive?.int)
                assertEquals(1, session.request("state")["id"]?.jsonPrimitive?.int)
            }
            assertEquals("phone-1", tv.opened!!.pairId)
        }
    }

    @Test
    fun `a TV that holds none of the phone's keys closes without a word, which reads as rejected`() {
        FakeTv(::paired).use { tv ->
            assertEquals(OpenOutcome.Rejected, link.open(tv.endpoint, ByteArray(PAIR_KEY_BYTES) { 9 }))
        }
    }

    @Test
    fun `another version is a mismatch, and nobody listening is unreachable`() {
        FakeTv(::paired, hello = { FakeTv.frame("bye") { put("reason", "version-mismatch") } }).use { tv ->
            assertEquals(OpenOutcome.Mismatch, link.open(tv.endpoint, pairKey))
        }
        val newer = FakeTv.frame("hello") {
            put("v", MANAGE_PROTOCOL_VERSION + 1)
            put("tv", "Living room")
        }
        FakeTv(::paired, hello = { newer }).use { tv ->
            assertEquals(OpenOutcome.Mismatch, link.open(tv.endpoint, pairKey))
        }
        FakeTv(::pairing, hello = { FakeTv.frame("hello") }).use { tv ->
            assertEquals(PairOutcome.Mismatch, link.pair(offer(tv), "Pixel"))
            assertEquals(listOf("hello"), tv.received.map { it.type })
        }
        val closed = ServerSocket(0).use { it.localPort }
        assertEquals(OpenOutcome.Unreachable, link.open(TvEndpoint("127.0.0.1", closed), pairKey))
        assertEquals(PairOutcome.Unreachable, link.pair(PairingOffer("127.0.0.1", closed, secret, "", ""), "Pixel"))
    }

    // The phone's half of the bridge's L2CAP construction: under the vectors' keys its first bytes are
    // its public key, and its first record opens under the salt the vectors give, with this protocol's
    // label.
    @Test
    fun `the phone's handshake is byte for byte the construction of the bridge's vectors`() {
        val vector = BridgeFixtures.load("l2cap.json").objects("derivation").first { it.str("expect") == "keys" }
        var phoneKey = ByteArray(0)
        var salt = ByteArray(0)
        var hello: String? = null
        var tvFailure: Throwable? = null
        ServerSocket(0).use { server ->
            val tvSide = thread {
                tvFailure = runCatching {
                    server.accept().use { socket ->
                        val input = DataInputStream(socket.getInputStream())
                        phoneKey = ByteArray(X25519_KEY_BYTES).also(input::readFully)
                        socket.getOutputStream().write(vector.hex("macPublicKey"))
                        salt = ManageDerivation.salt(vector.hex("kBle"), phoneKey, vector.hex("macPublicKey"))
                        val keys = ManageDerivation.records(vector.hex("sharedSecret"), salt, ChannelKind.Session)
                        val record = RecordCodec.readCiphertext(input) ?: return@use
                        hello = RecordCodec.open(keys.phoneToTv, 0, record)?.decodeToString()?.drop(LENGTH_BYTES)
                    }
                }.exceptionOrNull()
            }
            Socket("127.0.0.1", server.localPort).use { socket ->
                val private = X25519.privateKey(vector.hex("phonePrivateKey"))
                val ephemeral = X25519KeyPair(vector.hex("phonePublicKey"), private)
                val channel = ManageHandshake.connect(
                    socket.getInputStream(),
                    socket.getOutputStream(),
                    ChannelKind.Session,
                    vector.hex("kBle"),
                    ephemeral,
                )
                ManageFrames.write(channel.output, FakeTv.frame("hello") { put("v", JsonPrimitive(1)) })
                tvSide.join(FakeTv.TIMEOUT_MS.toLong())
            }
        }
        tvFailure?.let { throw AssertionError("The TV side of the handshake failed", it) }
        assertArrayEquals(vector.hex("phonePublicKey"), phoneKey)
        assertEquals(vector.str("salt"), salt.toHexString())
        assertEquals("""{"type":"hello","v":1}""", hello)
    }

    private companion object {
        const val LENGTH_BYTES = 4
    }
}
