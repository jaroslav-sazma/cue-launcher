package app.cue.launcher.tv.adb

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

// One message of adb's transport protocol (system/core/adb/protocol.txt): a 24-byte little-endian
// header — command, two arguments, payload length, payload checksum, command inverted — and the
// payload.
class AdbMessage(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray = EMPTY) {

    fun encode(): ByteArray = ByteBuffer.allocate(HEADER_BYTES + payload.size)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putInt(command)
        .putInt(arg0)
        .putInt(arg1)
        .putInt(payload.size)
        .putInt(checksumOf(payload))
        .putInt(command.inv())
        .put(payload)
        .array()

    override fun toString(): String = "${commandName(command)}($arg0, $arg1, ${payload.size} bytes)"

    companion object {
        const val HEADER_BYTES = 24

        const val CNXN = 0x4e584e43
        const val AUTH = 0x48545541
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257

        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSAPUBLICKEY = 3

        // The first version that lets either side leave the checksum at zero; the daemon still
        // fills it in before CNXN settles the version, and so does this client, always.
        const val VERSION = 0x01000001
        const val MAX_PAYLOAD = 256 * 1024

        val EMPTY = ByteArray(0)

        fun checksumOf(payload: ByteArray): Int = payload.sumOf { it.toInt() and BYTE_MASK }

        fun commandName(command: Int): String {
            val bytes = ByteBuffer.allocate(Int.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).putInt(command).array()
            return String(bytes, Charsets.US_ASCII)
        }
    }
}

class AdbProtocolException(message: String) : IOException(message)

fun OutputStream.writeMessage(message: AdbMessage) {
    write(message.encode())
    flush()
}

// A payload above what CNXN allows, a broken magic or a checksum that does not add up ends the
// connection: nothing on the other end of 127.0.0.1:5555 but adbd should be talking.
fun InputStream.readMessage(): AdbMessage {
    val header = ByteBuffer.wrap(readExactly(AdbMessage.HEADER_BYTES)).order(ByteOrder.LITTLE_ENDIAN)
    val command = header.int
    val arg0 = header.int
    val arg1 = header.int
    val length = header.int
    val checksum = header.int
    val magic = header.int
    val name = AdbMessage.commandName(command)
    if (magic != command.inv() || length !in 0..AdbMessage.MAX_PAYLOAD) {
        throw AdbProtocolException("Bad header for $name: magic ${magic.toUInt().toString(HEX)}, $length bytes")
    }
    val payload = if (length == 0) AdbMessage.EMPTY else readExactly(length)
    if (checksum != 0 && checksum != AdbMessage.checksumOf(payload)) {
        throw AdbProtocolException("Bad checksum for $name")
    }
    return AdbMessage(command, arg0, arg1, payload)
}

private fun InputStream.readExactly(count: Int): ByteArray {
    val bytes = ByteArray(count)
    var read = 0
    while (read < count) {
        val n = read(bytes, read, count - read)
        if (n < 0) throw EOFException("Closed after $read of $count bytes")
        read += n
    }
    return bytes
}

private const val BYTE_MASK = 0xFF
private const val HEX = 16
