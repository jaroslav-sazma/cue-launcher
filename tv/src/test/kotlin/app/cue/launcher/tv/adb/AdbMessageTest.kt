package app.cue.launcher.tv.adb

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AdbMessageTest {

    @Test
    fun `the header is six little-endian words, the last the command inverted`() {
        val payload = "host::\u0000".toByteArray(Charsets.US_ASCII)
        val bytes = AdbMessage(AdbMessage.CNXN, 0x01000001, 256 * 1024, payload).encode()

        assertEquals(AdbMessage.HEADER_BYTES + payload.size, bytes.size)
        val header = ByteBuffer.wrap(bytes, 0, AdbMessage.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x4e584e43, header.int)
        assertEquals(0x01000001, header.int)
        assertEquals(0x00040000, header.int)
        assertEquals(payload.size, header.int)
        assertEquals(payload.sumOf { it.toInt() and 0xFF }, header.int)
        assertEquals(0x4e584e43.inv(), header.int)
        assertArrayEquals(payload, bytes.copyOfRange(AdbMessage.HEADER_BYTES, bytes.size))
        assertArrayEquals(byteArrayOf(0x43, 0x4e, 0x58, 0x4e), bytes.copyOfRange(0, 4), "CNXN in ASCII on the wire")
    }

    @Test
    fun `the checksum adds the payload's bytes unsigned`() {
        assertEquals(0, AdbMessage.checksumOf(ByteArray(0)))
        assertEquals(0xFF + 0x80 + 1, AdbMessage.checksumOf(byteArrayOf(-1, -128, 1)))
    }

    @Test
    fun `what is written reads back as it was`() {
        val sent = AdbMessage(AdbMessage.WRTE, 7, 1, "uid=2000(shell)\n".toByteArray())

        val read = ByteArrayInputStream(sent.encode()).readMessage()

        assertEquals(sent.command, read.command)
        assertEquals(sent.arg0, read.arg0)
        assertEquals(sent.arg1, read.arg1)
        assertArrayEquals(sent.payload, read.payload)
    }

    @Test
    fun `a message that arrives a few bytes at a time reads as one`() {
        val first = AdbMessage(AdbMessage.WRTE, 7, 1, "uid=2000(shell) gid=2000(shell)\n".toByteArray())
        val second = AdbMessage(AdbMessage.CLSE, 7, 1)
        val input = Trickle(first.encode() + second.encode())

        val read = listOf(input.readMessage(), input.readMessage())

        assertArrayEquals(first.payload, read[0].payload)
        assertEquals(AdbMessage.CLSE, read[1].command)
        assertEquals(-1, input.read())
    }

    @Test
    fun `a zero checksum is accepted, as a daemon past version 0x01000001 sends it`() {
        val bytes = AdbMessage(AdbMessage.WRTE, 7, 1, byteArrayOf(1, 2, 3)).encode()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(16, 0)

        assertArrayEquals(byteArrayOf(1, 2, 3), ByteArrayInputStream(bytes).readMessage().payload)
    }

    @Test
    fun `a wrong checksum, a broken magic or an oversized payload ends the connection`() {
        val wrongSum = AdbMessage(AdbMessage.WRTE, 7, 1, byteArrayOf(1, 2, 3)).encode()
        ByteBuffer.wrap(wrongSum).order(ByteOrder.LITTLE_ENDIAN).putInt(16, 7)
        val badMagic = AdbMessage(AdbMessage.OKAY, 7, 1).encode()
        ByteBuffer.wrap(badMagic).order(ByteOrder.LITTLE_ENDIAN).putInt(20, AdbMessage.OKAY)
        val oversized = AdbMessage(AdbMessage.WRTE, 7, 1).encode()
        ByteBuffer.wrap(oversized).order(ByteOrder.LITTLE_ENDIAN).putInt(12, AdbMessage.MAX_PAYLOAD + 1)

        assertThrows<AdbProtocolException> { ByteArrayInputStream(wrongSum).readMessage() }
        assertThrows<AdbProtocolException> { ByteArrayInputStream(badMagic).readMessage() }
        assertThrows<AdbProtocolException> { ByteArrayInputStream(oversized).readMessage() }
    }

    @Test
    fun `a connection closed mid-message is an end of stream, not a short message`() {
        val bytes = AdbMessage(AdbMessage.WRTE, 7, 1, byteArrayOf(1, 2, 3)).encode()

        assertThrows<EOFException> { ByteArrayInputStream(bytes.copyOf(10)).readMessage() }
        assertThrows<EOFException> { ByteArrayInputStream(bytes.copyOf(bytes.size - 1)).readMessage() }
    }

    // A socket hands over what has arrived, 1 to 3 bytes per read here, never the whole message.
    private class Trickle(private val bytes: ByteArray) : InputStream() {
        private var position = 0
        private var reads = 0

        override fun read(): Int = if (position < bytes.size) bytes[position++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position == bytes.size) return -1
            val n = minOf(len, bytes.size - position, reads++ % 3 + 1)
            bytes.copyInto(b, off, position, position + n)
            position += n
            return n
        }
    }
}
