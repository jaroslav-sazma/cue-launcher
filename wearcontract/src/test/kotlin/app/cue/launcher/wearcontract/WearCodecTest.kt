package app.cue.launcher.wearcontract

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WearCodecTest {

    @Test
    fun `a hello request survives the round trip`() {
        val request = HelloRequest(versionCode = 200_001)

        val bytes = WearCodec.encode(HelloRequest.serializer(), request)
        val decoded = WearCodec.decode(HelloRequest.serializer(), bytes)

        assertEquals(request, decoded)
        assertEquals(WearProtocol.VERSION, decoded?.protocolVersion)
    }

    @Test
    fun `the sender's version is written even when it is the default`() {
        val text = WearCodec.encode(HelloRequest.serializer(), HelloRequest(versionCode = 1)).decodeToString()

        assertEquals("""{"protocolVersion":${WearProtocol.VERSION},"versionCode":1}""", text)
    }

    @Test
    fun `a hello reply survives the round trip`() {
        val reply = HelloReply(protocolVersion = 3, versionCode = 13)

        val bytes = WearCodec.encode(HelloReply.serializer(), reply)

        assertEquals(reply, WearCodec.decode(HelloReply.serializer(), bytes))
    }

    @Test
    fun `a field added by a newer peer is ignored`() {
        val newer = """{"protocolVersion":1,"versionCode":14,"deviceName":"Pixel"}""".encodeToByteArray()

        assertEquals(HelloReply(1, 14), WearCodec.decode(HelloReply.serializer(), newer))
    }

    @Test
    fun `a field an older peer leaves out takes its default`() {
        val older = """{"versionCode":12}""".encodeToByteArray()

        assertEquals(HelloRequest(WearProtocol.VERSION, 12), WearCodec.decode(HelloRequest.serializer(), older))
    }

    @Test
    fun `a payload that is not the message decodes to null`() {
        listOf("", "pong", "{}", """{"versionCode":"x"}""", "[1,2]").forEach { payload ->
            assertNull(WearCodec.decode(HelloReply.serializer(), payload.encodeToByteArray())) { payload }
        }
    }

    @Test
    fun `an unknown member nested far deeper than any stack is skipped without overflowing it`() {
        val deep = "[".repeat(100_000) + "]".repeat(100_000)
        val payload = """{"protocolVersion":1,"x":$deep,"versionCode":14}""".encodeToByteArray()

        assertEquals(HelloReply(1, 14), WearCodec.decode(HelloReply.serializer(), payload))
    }

    @Test
    fun `a hello request is answered with this side's version, anything else not at all`() {
        val request = WearCodec.encode(HelloRequest.serializer(), HelloRequest(versionCode = 13))

        val answer = answerHello(request, versionCode = 200_001)?.let { WearCodec.decode(HelloReply.serializer(), it) }

        assertEquals(HelloReply(WearProtocol.VERSION, 200_001), answer)
        assertNull(answerHello("ping".encodeToByteArray(), versionCode = 200_001))
    }

    @Test
    fun `the paths stay under the prefix the listeners are bound for`() {
        assertEquals(true, WearPaths.HELLO.startsWith(WearPaths.PREFIX))
    }

    @Test
    fun `compatibility compares the peer's protocol with this one`() {
        assertEquals(PeerCompatibility.COMPATIBLE, compatibilityWith(WearProtocol.VERSION))
        assertEquals(PeerCompatibility.PEER_OUTDATED, compatibilityWith(WearProtocol.VERSION - 1))
        assertEquals(PeerCompatibility.SELF_OUTDATED, compatibilityWith(WearProtocol.VERSION + 1))
    }
}
