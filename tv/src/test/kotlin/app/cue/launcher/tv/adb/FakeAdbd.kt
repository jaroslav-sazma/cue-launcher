package app.cue.launcher.tv.adb

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.concurrent.CountDownLatch
import javax.crypto.Cipher

// An adbd on the other end of the channel, answering each message as the real one does: CNXN with a
// token, a signature it knows with CNXN and one it does not with another token, the public key with
// CNXN once the user approves, OPEN with OKAY, the output and CLSE. Read with nothing queued, it
// behaves as a socket whose read timed out, or as one the daemon closed.
internal class FakeAdbd(
    private val trusted: RSAPublicKey? = null,
    private val approves: Boolean = false,
    private val authRequired: Boolean = true,
    private val prints: List<String> = listOf("uid=2000(shell) gid=2000(shell)\n"),
    private val refusesExec: Boolean = false,
) : AdbChannel {
    val sent = ArrayList<AdbMessage>()
    val readTimeouts = ArrayList<Int>()

    @Volatile
    var closed = false
        private set
    var hungUp = false

    // A read with nothing queued blocks, as a socket's does, until the channel is closed, and then
    // fails as a socket's does.
    var blocksWhenIdle = false
    private val closing = CountDownLatch(1)

    // Runs once, the first time the client waits with nothing to read.
    var onWait: (() -> Unit)? = null

    private var inbound = ByteArray(0)
    private var position = 0
    private var tokens = 0

    override val input: InputStream = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position == inbound.size) {
                onWait?.also { onWait = null }?.invoke()
            }
            if (position == inbound.size && blocksWhenIdle) {
                closing.await()
                throw SocketException("Socket closed")
            }
            if (position == inbound.size) {
                if (hungUp || closed) return -1
                throw SocketTimeoutException("Read timed out")
            }
            val n = minOf(len, inbound.size - position)
            inbound.copyInto(b, off, position, position + n)
            position += n
            return n
        }
    }

    override val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            val message = ByteArrayInputStream(b, off, len).readMessage()
            sent += message
            answer(message)
        }
    }

    override fun setReadTimeout(millis: Int) {
        readTimeouts += millis
    }

    override fun close() {
        closed = true
        closing.countDown()
    }

    fun reply(message: AdbMessage) {
        inbound = inbound.copyOfRange(position, inbound.size) + message.encode()
        position = 0
    }

    fun sentOf(command: Int, arg0: Int? = null): List<AdbMessage> =
        sent.filter { it.command == command && (arg0 == null || it.arg0 == arg0) }

    private fun answer(message: AdbMessage) {
        when (message.command) {
            AdbMessage.CNXN -> if (authRequired) sendToken() else connect()
            AdbMessage.AUTH -> when (message.arg0) {
                AdbMessage.AUTH_SIGNATURE -> if (signedByTrusted(message.payload)) connect() else sendToken()
                // The user's answer comes while the client waits.
                AdbMessage.AUTH_RSAPUBLICKEY -> if (approves) {
                    val before = onWait
                    onWait = {
                        before?.invoke()
                        connect()
                    }
                }
            }
            AdbMessage.OPEN -> open(message)
        }
    }

    private fun open(message: AdbMessage) {
        if (refusesExec) {
            reply(AdbMessage(AdbMessage.CLSE, 0, message.arg0))
            return
        }
        reply(AdbMessage(AdbMessage.OKAY, REMOTE_ID, message.arg0))
        prints.forEach { reply(AdbMessage(AdbMessage.WRTE, REMOTE_ID, message.arg0, it.toByteArray())) }
        reply(AdbMessage(AdbMessage.CLSE, REMOTE_ID, message.arg0))
    }

    private fun sendToken() {
        tokens++
        reply(AdbMessage(AdbMessage.AUTH, AdbMessage.AUTH_TOKEN, 0, token()))
    }

    private fun token() = ByteArray(TOKEN_BYTES) { (tokens * 31 + it).toByte() }

    private fun connect() {
        val banner = "device::ro.product.name=fake\u0000".toByteArray()
        reply(AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, AdbMessage.MAX_PAYLOAD, banner))
    }

    // As adbd checks it: the signature opens under the public key to the DigestInfo and the token.
    private fun signedByTrusted(signature: ByteArray): Boolean {
        val opened = trusted?.let { key ->
            runCatching {
                Cipher.getInstance("RSA/ECB/PKCS1Padding").run {
                    init(Cipher.DECRYPT_MODE, key)
                    doFinal(signature)
                }
            }.getOrNull()
        }
        return opened != null && opened.contentEquals(SHA1_DIGEST_INFO + token())
    }

    companion object {
        const val REMOTE_ID = 7
        const val TOKEN_BYTES = 20
    }
}

// The throwaway key of test resources adb/vectors.json and what was computed for it outside this code.
internal object AdbVectors {
    private val json = Json.parseToJsonElement(
        requireNotNull(AdbVectors::class.java.getResource("/adb/vectors.json")).readText(),
    ).jsonObject

    private fun field(name: String) = json.getValue(name).jsonPrimitive.content

    val privateKey: PrivateKey = KeyFactory.getInstance("RSA")
        .generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(field("privateKeyPkcs8"))))

    val publicKey: RSAPublicKey = (privateKey as RSAPrivateCrtKey).let {
        KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(it.modulus, it.publicExponent)) as RSAPublicKey
    }

    val blob: ByteArray = Base64.getDecoder().decode(field("publicKeyBlob"))
    val fingerprint: String = field("fingerprint")
    val token: ByteArray = field("token").hexToByteArray()
    val signature: ByteArray = field("signature").hexToByteArray()

    val key: AdbKey = object : AdbKey {
        override val publicKey: RSAPublicKey = AdbVectors.publicKey

        override fun sign(token: ByteArray): ByteArray = signAdbToken(privateKey, token)
    }
}

// The vectors' key as the Keystore would keep it: made by a call that may create it, gone once
// deleted. failure, when set, is what every call throws.
internal class FakeAdbKeys(var present: Boolean = true, private val failure: Exception? = null) : AdbKeySource {
    var created = 0
    var deleted = 0

    override fun key(create: Boolean): AdbKey? {
        failure?.let { throw it }
        if (!present && create) {
            present = true
            created++
        }
        return AdbVectors.key.takeIf { present }
    }

    override fun delete(): Boolean {
        failure?.let { throw it }
        if (present) deleted++
        return present.also { present = false }
    }
}
