package app.cue.launcher.system.tvmanage

import app.cue.launcher.system.bridge.ChaCha20Poly1305
import app.cue.launcher.system.bridge.Hkdf
import app.cue.launcher.system.bridge.X25519
import app.cue.launcher.system.bridge.X25519KeyPair
import app.cue.launcher.system.bridge.X25519_KEY_BYTES
import app.cue.launcher.system.bridge.lengthPrefixed
import app.cue.launcher.system.bridge.sha256
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.util.Objects

// docs/tv-config-protocol.md, both ends of it: the TV accepts, the phone connects. The constructions
// are the bridge's L2CAP transport (docs/bridge-protocol.md): an ephemeral X25519 exchange whose
// record keys mix a key both sides already hold into the HKDF salt, and ChaCha20-Poly1305 records
// under per-direction counters.
const val MANAGE_PROTOCOL_VERSION = 1
const val MANAGE_SECRET_BYTES = 32
const val PAIR_KEY_BYTES = 32

const val PAIRING_RECORDS_INFO = "app.cue.tv/pairing/v1"
const val SESSION_RECORDS_INFO = "app.cue.tv/session/v1"
const val PAIR_KEY_INFO = "app.cue.tv/pair-key/v1"

class ManageProtocolException(message: String, cause: Throwable? = null) : IOException(message, cause)

fun protocolError(message: String, cause: Throwable? = null): Nothing = throw ManageProtocolException(message, cause)

enum class ChannelKind(val info: String) {
    Pairing(PAIRING_RECORDS_INFO),
    Session(SESSION_RECORDS_INFO),
}

class ChannelKeys(val phoneToTv: ByteArray, val tvToPhone: ByteArray)

object ManageDerivation {

    private const val KEY_BYTES = ChaCha20Poly1305.KEY_BYTES

    fun salt(key: ByteArray, phonePublicKey: ByteArray, tvPublicKey: ByteArray): ByteArray =
        sha256(lengthPrefixed(key, phonePublicKey, tvPublicKey))

    fun records(sharedSecret: ByteArray, salt: ByteArray, kind: ChannelKind): ChannelKeys {
        val okm = Hkdf.sha256(sharedSecret, salt, kind.info.encodeToByteArray(), 2 * KEY_BYTES)
        return ChannelKeys(okm.copyOf(KEY_BYTES), okm.copyOfRange(KEY_BYTES, 2 * KEY_BYTES)).also { okm.fill(0) }
    }

    // Only a pairing connection derives it, from its own exchange: a pairing secret seen later opens
    // nothing recorded under the key.
    fun pairKey(sharedSecret: ByteArray, salt: ByteArray): ByteArray =
        Hkdf.sha256(sharedSecret, salt, PAIR_KEY_INFO.encodeToByteArray(), PAIR_KEY_BYTES)
}

// The bridge's L2CAP record: the keys are fresh per connection, so a counter that starts at 0 never
// repeats under a key and is never persisted.
object RecordCodec {

    const val MAX_PLAINTEXT_BYTES = 16_384
    const val MIN_CIPHERTEXT_BYTES = 1 + ChaCha20Poly1305.TAG_BYTES
    const val MAX_CIPHERTEXT_BYTES = MAX_PLAINTEXT_BYTES + ChaCha20Poly1305.TAG_BYTES
    private const val LENGTH_BYTES = 2

    private val NO_AAD = ByteArray(0)

    fun nonce(counter: Long): ByteArray {
        require(counter >= 0) { "counter $counter is out of range" }
        return ByteBuffer.allocate(ChaCha20Poly1305.NONCE_BYTES).putInt(0).putLong(counter).array()
    }

    fun seal(key: ByteArray, counter: Long, plaintext: ByteArray): ByteArray {
        require(plaintext.size in 1..MAX_PLAINTEXT_BYTES) { "a ${plaintext.size}-byte plaintext does not fit a record" }
        val ciphertext = ChaCha20Poly1305.seal(key, nonce(counter), NO_AAD, plaintext)
        return ByteBuffer.allocate(LENGTH_BYTES + ciphertext.size)
            .putShort(ciphertext.size.toShort()).put(ciphertext).array()
    }

    // Null only when the stream ends cleanly between records.
    fun readCiphertext(input: InputStream): ByteArray? {
        val first = input.read()
        if (first < 0) return null
        val second = input.read()
        if (second < 0) protocolError("the stream ended inside a record")
        val length = (first shl Byte.SIZE_BITS) or second
        if (length !in MIN_CIPHERTEXT_BYTES..MAX_CIPHERTEXT_BYTES) {
            protocolError("record length $length is out of range")
        }
        return ByteArray(length).also { readFully(input, it, "a record") }
    }

    // Null when the record does not open with this key and counter.
    fun open(key: ByteArray, counter: Long, ciphertext: ByteArray): ByteArray? = try {
        ChaCha20Poly1305.open(key, nonce(counter), NO_AAD, ciphertext)
    } catch (_: GeneralSecurityException) {
        null
    }
}

fun readFully(input: InputStream, into: ByteArray, what: String) {
    try {
        DataInputStream(input).readFully(into)
    } catch (e: EOFException) {
        protocolError("the stream ended inside $what", e)
    }
}

// The key a connection may be using, as the TV knows it: a paired phone's, or the pairing secret of
// the code on screen. pairId is null for the secret.
class ChannelCandidate(val kind: ChannelKind, val key: ByteArray, val pairId: String?)

class OpenedChannel(
    val kind: ChannelKind,
    val pairId: String?,
    val secret: ByteArray?,
    val pairKey: ByteArray?,
    val input: InputStream,
    val output: OutputStream,
)

// The phone's end of a connection; pairKey is set on a pairing connection only.
class ConnectedChannel(val input: InputStream, val output: OutputStream, val pairKey: ByteArray?)

object ManageHandshake {

    // The TV's side. The phone speaks first, its public key and then its first record; the record
    // that opens under one of the candidates' keys is what tells which phone, or which code, this is,
    // so no identity ever travels in the clear. candidates is read only once that record is in, so a
    // code that was used up or a phone removed meanwhile no longer counts. Contract: candidates hands
    // over copies of the keys, which are wiped here — all but a pairing secret that opened the record,
    // which goes on in OpenedChannel.secret for its holder to wipe.
    fun accept(
        input: InputStream,
        output: OutputStream,
        candidates: () -> List<ChannelCandidate>,
        ephemeral: X25519KeyPair = X25519.generate(),
    ): OpenedChannel {
        val phoneKey = ByteArray(X25519_KEY_BYTES).also { readFully(input, it, "the handshake") }
        output.write(ephemeral.publicKey)
        output.flush()
        val shared = agree(ephemeral, phoneKey, "phone")
        var tried = emptyList<ChannelCandidate>()
        var handedOver: ByteArray? = null
        try {
            val first = RecordCodec.readCiphertext(input) ?: protocolError("no first record")
            tried = candidates()
            for (candidate in tried) {
                val salt = ManageDerivation.salt(candidate.key, phoneKey, ephemeral.publicKey)
                val keys = ManageDerivation.records(shared, salt, candidate.kind)
                val opened = RecordCodec.open(keys.phoneToTv, 0, first) ?: continue
                val pairing = candidate.kind == ChannelKind.Pairing
                val pairKey = if (pairing) ManageDerivation.pairKey(shared, salt) else null
                handedOver = candidate.key.takeIf { pairing }
                return OpenedChannel(
                    kind = candidate.kind,
                    pairId = candidate.pairId,
                    secret = handedOver,
                    pairKey = pairKey,
                    input = RecordInput(input, keys.phoneToTv, firstCounter = 1, initial = opened),
                    output = RecordOutput(output, keys.tvToPhone),
                )
            }
            protocolError("the first record opens under no key of this profile")
        } finally {
            shared.fill(0)
            tried.forEach { if (it.key !== handedOver) it.key.fill(0) }
        }
    }

    // The phone's side: its key, then the TV's. The caller's first frame, its hello, becomes the
    // record the TV tries its keys on, so whether the TV knows this key shows only in its answer.
    fun connect(
        input: InputStream,
        output: OutputStream,
        kind: ChannelKind,
        key: ByteArray,
        ephemeral: X25519KeyPair = X25519.generate(),
    ): ConnectedChannel {
        output.write(ephemeral.publicKey)
        output.flush()
        val tvKey = ByteArray(X25519_KEY_BYTES).also { readFully(input, it, "the handshake") }
        val shared = agree(ephemeral, tvKey, "TV")
        try {
            val salt = ManageDerivation.salt(key, ephemeral.publicKey, tvKey)
            val keys = ManageDerivation.records(shared, salt, kind)
            val pairKey = if (kind == ChannelKind.Pairing) ManageDerivation.pairKey(shared, salt) else null
            return ConnectedChannel(RecordInput(input, keys.tvToPhone), RecordOutput(output, keys.phoneToTv), pairKey)
        } finally {
            shared.fill(0)
        }
    }

    private fun agree(ephemeral: X25519KeyPair, peerKey: ByteArray, peer: String): ByteArray = try {
        X25519.agree(ephemeral.privateKey, peerKey)
    } catch (e: GeneralSecurityException) {
        protocolError("the $peer's ephemeral key yields no usable secret", e)
    }
}

// Record boundaries carry no meaning: a read may return part of a record's plaintext, and the
// framing above reads fully across them.
class RecordInput(
    private val source: InputStream,
    private val key: ByteArray,
    firstCounter: Long = 0,
    initial: ByteArray = ByteArray(0),
) : InputStream() {

    private var counter = firstCounter
    private var plaintext = initial
    private var position = 0
    private var ended = false

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toUByte().toInt()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        Objects.checkFromIndexSize(off, len, b.size)
        if (len > 0 && position == plaintext.size && !next()) return -1
        val count = minOf(len, plaintext.size - position)
        plaintext.copyInto(b, off, position, position + count)
        position += count
        return count
    }

    override fun available(): Int = plaintext.size - position

    override fun close() {
        source.close()
    }

    private fun next(): Boolean {
        val ciphertext = if (ended) null else RecordCodec.readCiphertext(source)
        if (ciphertext == null) {
            ended = true
            return false
        }
        plaintext = RecordCodec.open(key, counter, ciphertext)
            ?: protocolError("record $counter does not open")
        counter++
        position = 0
        return true
    }
}

// Bytes wait here until a record is full or the writer flushes, so one flushed frame of up to 16 KiB
// travels as one record.
class RecordOutput(private val sink: OutputStream, private val key: ByteArray) : OutputStream() {

    private val buffer = ByteArray(RecordCodec.MAX_PLAINTEXT_BYTES)
    private var size = 0
    private var counter = 0L

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        Objects.checkFromIndexSize(off, len, b.size)
        var from = off
        val end = off + len
        while (from < end) {
            val take = minOf(end - from, buffer.size - size)
            b.copyInto(buffer, size, from, from + take)
            size += take
            from += take
            if (size == buffer.size) emit()
        }
    }

    override fun flush() {
        if (size > 0) emit()
        sink.flush()
    }

    override fun close() {
        try {
            flush()
        } finally {
            sink.close()
        }
    }

    private fun emit() {
        sink.write(RecordCodec.seal(key, counter, buffer.copyOf(size)))
        counter++
        size = 0
    }
}
