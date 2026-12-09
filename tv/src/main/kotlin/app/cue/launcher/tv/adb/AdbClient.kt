package app.cue.launcher.tv.adb

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException

interface AdbChannel : Closeable {
    val input: InputStream
    val output: OutputStream

    fun setReadTimeout(millis: Int)
}

fun interface AdbDialer {
    fun dial(): AdbChannel
}

data class AdbPeer(val version: Int, val maxPayload: Int, val banner: String)

sealed interface AdbHandshake {
    data class Connected(val peer: AdbPeer) : AdbHandshake

    // The daemon does not know the key, and this connection was not allowed to offer it.
    data object SignatureRefused : AdbHandshake

    // The key was offered and the dialog on the TV was refused, dismissed or left to time out.
    data object NotApproved : AdbHandshake
}

class AdbTimeouts(val authMillis: Int = 10_000, val approvalMillis: Int = 60_000, val execMillis: Int = 30_000)

class AdbExecRefusedException(service: String) : IOException("The daemon refused $service")

// One adb connection over a channel already open: CNXN and AUTH, then streams of the exec: service.
// Never shell:, whose PTY session takes the processes it started down with it when it closes.
class AdbClient(private val channel: AdbChannel, private val timeouts: AdbTimeouts = AdbTimeouts()) {

    // publicKey is AUTH(RSAPUBLICKEY)'s payload, or null when the key must not be offered: offering
    // it is what puts "Allow USB debugging?" on the screen, so only the user's own step may do so.
    fun handshake(key: AdbKey, publicKey: ByteArray?, onApprovalAsked: () -> Unit = {}): AdbHandshake {
        channel.setReadTimeout(timeouts.authMillis)
        send(AdbMessage(AdbMessage.CNXN, AdbMessage.VERSION, AdbMessage.MAX_PAYLOAD, HOST_BANNER))
        val auth = AuthRound(key, publicKey, onApprovalAsked)
        var outcome: AdbHandshake? = null
        while (outcome == null) outcome = auth.next(readDuringAuth(auth.offered))
        return outcome
    }

    // The command's whole output, once the daemon closes the stream; an exec: stream carries the
    // process's stdout and stderr as they are, without shell_v2's framing.
    fun exec(peer: AdbPeer, command: String): String {
        val service = "exec:$command"
        val request = (service + "\u0000").toByteArray(Charsets.UTF_8)
        if (request.size > peer.maxPayload) throw IOException("The command is longer than the daemon takes")
        channel.setReadTimeout(timeouts.execMillis)
        send(AdbMessage(AdbMessage.OPEN, LOCAL_ID, 0, request))
        val stream = ExecStream()
        while (!stream.closed) stream.accept(channel.input.readMessage())
        if (stream.remote == 0) throw AdbExecRefusedException(service)
        return stream.text()
    }

    // Once the key is offered, the daemon's silence or hanging up is the user's answer.
    private fun readDuringAuth(offered: Boolean): AdbMessage? = try {
        channel.input.readMessage()
    } catch (failure: SocketTimeoutException) {
        if (offered) null else throw failure
    } catch (failure: EOFException) {
        if (offered) null else throw failure
    }

    private fun send(message: AdbMessage) {
        channel.output.writeMessage(message)
    }

    // A token is answered by the signature first; a second token means the key is unknown, and is
    // answered by the key itself when it may be offered. Null while the round goes on.
    private inner class AuthRound(
        private val key: AdbKey,
        private val publicKey: ByteArray?,
        private val onApprovalAsked: () -> Unit,
    ) {
        private var signed = false
        var offered = false
            private set

        fun next(message: AdbMessage?): AdbHandshake? = when {
            message == null -> AdbHandshake.NotApproved
            message.command == AdbMessage.CNXN -> AdbHandshake.Connected(peerOf(message))
            !message.isToken() -> throw AdbProtocolException("Unexpected $message before CNXN")
            !signed -> null.also {
                send(AdbMessage(AdbMessage.AUTH, AdbMessage.AUTH_SIGNATURE, 0, key.sign(message.payload)))
                signed = true
            }
            publicKey == null -> AdbHandshake.SignatureRefused
            !offered -> null.also {
                send(AdbMessage(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY, 0, publicKey))
                offered = true
                channel.setReadTimeout(timeouts.approvalMillis)
                onApprovalAsked()
            }
            else -> AdbHandshake.NotApproved
        }

        private fun AdbMessage.isToken() =
            command == AdbMessage.AUTH && arg0 == AdbMessage.AUTH_TOKEN && payload.size == TOKEN_BYTES
    }

    // remote stays 0 when the daemon closes the stream without opening it: no such service.
    private inner class ExecStream {
        private val output = ByteArrayOutputStream()
        var remote = 0
            private set
        var closed = false
            private set

        fun accept(message: AdbMessage) {
            val fault = when {
                message.arg1 != LOCAL_ID -> "Unexpected $message"
                message.command == AdbMessage.OKAY -> null.also { if (remote == 0) remote = message.arg0 }
                message.command == AdbMessage.WRTE -> write(message)
                message.command == AdbMessage.CLSE -> null.also { close() }
                else -> "Unexpected $message in a stream"
            }
            if (fault != null) throw AdbProtocolException(fault)
        }

        fun text(): String = output.toString(Charsets.UTF_8)

        // The stream the daemon opened is closed from this end too before the connection goes.
        private fun close() {
            closed = true
            if (remote != 0) send(AdbMessage(AdbMessage.CLSE, LOCAL_ID, remote))
        }

        private fun write(message: AdbMessage): String? {
            output.write(message.payload)
            send(AdbMessage(AdbMessage.OKAY, LOCAL_ID, message.arg0))
            return if (output.size() > MAX_OUTPUT_BYTES) "Output over $MAX_OUTPUT_BYTES bytes" else null
        }
    }

    private fun peerOf(message: AdbMessage) = AdbPeer(
        version = message.arg0,
        maxPayload = message.arg1.coerceIn(0, AdbMessage.MAX_PAYLOAD),
        banner = message.payload.toString(Charsets.UTF_8).trimEnd('\u0000'),
    )

    private companion object {
        val HOST_BANNER = "host::features=shell_v2,cmd\u0000".toByteArray(Charsets.US_ASCII)
        const val TOKEN_BYTES = 20
        const val LOCAL_ID = 1
        const val MAX_OUTPUT_BYTES = 1024 * 1024
    }
}
