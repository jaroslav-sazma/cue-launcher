package app.cue.launcher.tv.adb

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class AdbClientTest {

    private val payload = adbPublicKeyPayload(AdbVectors.blob, "cue@test")
    private val timeouts = AdbTimeouts(authMillis = 10, approvalMillis = 60, execMillis = 30)

    @Test
    fun `CNXN goes first with version 0x01000001, 256 KiB and the host's features`() {
        val adbd = FakeAdbd(trusted = AdbVectors.publicKey)

        AdbClient(adbd, timeouts).handshake(AdbVectors.key, publicKey = null)

        val cnxn = adbd.sent.first()
        assertEquals(AdbMessage.CNXN, cnxn.command)
        assertEquals(0x01000001, cnxn.arg0)
        assertEquals(256 * 1024, cnxn.arg1)
        assertEquals("host::features=shell_v2,cmd\u0000", cnxn.payload.toString(Charsets.US_ASCII))
        assertEquals(10, adbd.readTimeouts.first())
    }

    @Test
    fun `a key the daemon knows connects on its signature alone`() {
        val adbd = FakeAdbd(trusted = AdbVectors.publicKey)

        val handshake = AdbClient(adbd, timeouts).handshake(AdbVectors.key, payload)

        val connected = assertInstanceOf(AdbHandshake.Connected::class.java, handshake)
        assertEquals("device::ro.product.name=fake", connected.peer.banner)
        assertEquals(1, adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_SIGNATURE).size)
        assertTrue(adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
    }

    @Test
    fun `an unknown key is never offered unless the caller allows it`() {
        val adbd = FakeAdbd(trusted = null, approves = true)
        var asked = false

        val handshake = AdbClient(adbd, timeouts).handshake(AdbVectors.key, publicKey = null) { asked = true }

        assertEquals(AdbHandshake.SignatureRefused, handshake)
        assertTrue(adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
        assertFalse(asked)
    }

    @Test
    fun `allowed, the key goes after the refused signature, and the dialog gets the approval timeout`() {
        val adbd = FakeAdbd(trusted = null, approves = true)
        var asked = false

        val handshake = AdbClient(adbd, timeouts).handshake(AdbVectors.key, payload) { asked = true }

        assertInstanceOf(AdbHandshake.Connected::class.java, handshake)
        val auth = adbd.sentOf(AdbMessage.AUTH).map { it.arg0 }
        assertEquals(listOf(AdbMessage.AUTH_SIGNATURE, AdbMessage.AUTH_RSAPUBLICKEY), auth)
        assertTrue(adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).single().payload.contentEquals(payload))
        assertTrue(asked)
        assertEquals(60, adbd.readTimeouts.last())
    }

    @Test
    fun `a dialog left unanswered or refused is not approved`() {
        val timedOut = FakeAdbd(trusted = null, approves = false)
        val closed = FakeAdbd(trusted = null, approves = false).apply { hungUp = true }

        assertEquals(AdbHandshake.NotApproved, AdbClient(timedOut, timeouts).handshake(AdbVectors.key, payload))
        assertEquals(AdbHandshake.NotApproved, AdbClient(closed, timeouts).handshake(AdbVectors.key, payload))
    }

    @Test
    fun `a daemon that asks for no authentication connects at once`() {
        val adbd = FakeAdbd(authRequired = false)

        assertInstanceOf(AdbHandshake.Connected::class.java, AdbClient(adbd, timeouts).handshake(AdbVectors.key, null))
        assertTrue(adbd.sentOf(AdbMessage.AUTH).isEmpty())
    }

    @Test
    fun `exec opens exec, acknowledges every write and returns the output once the daemon closes`() {
        val adbd = FakeAdbd(trusted = AdbVectors.publicKey, prints = listOf("uid=2000(shell) ", "gid=2000(shell)\n"))
        val client = AdbClient(adbd, timeouts)
        val peer = (client.handshake(AdbVectors.key, null) as AdbHandshake.Connected).peer

        val output = client.exec(peer, "id")

        assertEquals("uid=2000(shell) gid=2000(shell)\n", output)
        val open = adbd.sentOf(AdbMessage.OPEN).single()
        assertEquals("exec:id\u0000", open.payload.toString(Charsets.UTF_8))
        assertEquals(0, open.arg1)
        val acks = adbd.sentOf(AdbMessage.OKAY)
        assertEquals(2, acks.size)
        assertTrue(acks.all { it.arg0 == open.arg0 && it.arg1 == FakeAdbd.REMOTE_ID })
        val close = adbd.sent.last()
        assertEquals(AdbMessage.CLSE, close.command)
        assertEquals(open.arg0 to FakeAdbd.REMOTE_ID, close.arg0 to close.arg1)
        assertEquals(30, adbd.readTimeouts.last())
    }

    @Test
    fun `a write to a stream this end never opened ends the connection`() {
        val adbd = FakeAdbd(trusted = AdbVectors.publicKey)
        val client = AdbClient(adbd, timeouts)
        val peer = (client.handshake(AdbVectors.key, null) as AdbHandshake.Connected).peer
        adbd.reply(AdbMessage(AdbMessage.OKAY, FakeAdbd.REMOTE_ID, 1))
        adbd.reply(AdbMessage(AdbMessage.WRTE, FakeAdbd.REMOTE_ID, 99, "not ours".toByteArray()))

        assertThrows<AdbProtocolException> { client.exec(peer, "id") }
        assertTrue(adbd.sentOf(AdbMessage.OKAY).isEmpty(), "Nothing foreign is acknowledged")
    }

    @Test
    fun `a service the daemon refuses to open says so`() {
        val adbd = FakeAdbd(trusted = AdbVectors.publicKey, refusesExec = true)
        val client = AdbClient(adbd, timeouts)
        val peer = (client.handshake(AdbVectors.key, null) as AdbHandshake.Connected).peer

        assertThrows<AdbExecRefusedException> { client.exec(peer, "id") }
    }

    @Test
    fun `a command longer than the daemon takes is not sent`() {
        val adbd = FakeAdbd(trusted = AdbVectors.publicKey)
        val client = AdbClient(adbd, timeouts)
        val peer = (client.handshake(AdbVectors.key, null) as AdbHandshake.Connected).peer.copy(maxPayload = 8)

        assertThrows<java.io.IOException> { client.exec(peer, "echo far too long") }
        assertTrue(adbd.sentOf(AdbMessage.OPEN).isEmpty())
    }
}
