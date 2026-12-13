package app.cue.launcher.watch.datalayer

import app.cue.launcher.wearcontract.WatchOpenReply
import app.cue.launcher.wearcontract.WatchTap
import app.cue.launcher.wearcontract.WatchTapReply
import app.cue.launcher.wearcontract.WatchTapResult
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PhoneTapsTest {

    private val tap = WatchTap(scenarioId = "door", itemIndex = 0, generatedAt = 1L, itemKey = "k0")

    private class FakeChannel(
        val phone: suspend () -> String? = { "phone" },
        val answer: suspend (String) -> ByteArray = { error("no answer set") },
    ) : TapChannel {
        val requests = mutableListOf<String>()
        val opened = mutableListOf<String>()

        override suspend fun phoneNode(): String? = phone()

        override suspend fun request(nodeId: String, path: String, payload: ByteArray): ByteArray {
            requests += path
            return answer(path)
        }

        override suspend fun openOnPhone(nodeId: String, uri: String) {
            opened += uri
        }
    }

    private fun taps(channel: TapChannel) =
        PhoneTaps(channel, "app.cue.launcher.debug", TapTimeouts(tap = SHORT, token = SHORT, remote = SHORT), log = {})

    private fun reply(result: WatchTapResult) =
        WearCodec.encode(WatchTapReply.serializer(), WatchTapReply(result = result))

    @Test
    fun `no phone connected, or none the Data Layer can name, is a phone away and sends nothing`() = runBlocking {
        val none = FakeChannel(phone = { null })
        val broken = FakeChannel(phone = { error("Play services") })

        assertEquals(TapResult.Failed(TapFailure.PHONE_AWAY), taps(none).run(tap))
        assertEquals(TapResult.Failed(TapFailure.PHONE_AWAY), taps(broken).run(tap))
        assertTrue(none.requests.isEmpty() && broken.requests.isEmpty())
    }

    @Test
    fun `a lookup of the phone that never ends is bounded too, and nothing can have run`() = runBlocking {
        val hanging = FakeChannel(phone = { awaitCancellation() })

        assertEquals(TapResult.Failed(TapFailure.PHONE_AWAY), taps(hanging).run(tap))
        assertTrue(hanging.requests.isEmpty())
    }

    @Test
    fun `a request the phone does not take is a phone away`() = runBlocking {
        val refusing = FakeChannel(answer = { error("TARGET_NODE_NOT_CONNECTED") })

        assertEquals(TapResult.Failed(TapFailure.PHONE_AWAY), taps(refusing).run(tap))
    }

    @Test
    fun `an answer that comes too late says the action may still have run`() = runBlocking {
        val late = FakeChannel(answer = { awaitCancellation() })

        assertEquals(TapResult.Failed(TapFailure.TIMEOUT), taps(late).run(tap))
        assertEquals(listOf(WearPaths.TAP), late.requests)
    }

    @Test
    fun `the phone's answers come through, a stale one and an unreadable one included`() = runBlocking {
        assertEquals(TapResult.Done, taps(FakeChannel(answer = { reply(WatchTapResult.OK) })).run(tap))
        assertEquals(
            TapResult.Failed(TapFailure.STALE),
            taps(FakeChannel(answer = { reply(WatchTapResult.STALE) })).run(tap),
        )
        assertEquals(
            TapResult.Failed(TapFailure.FAILED),
            taps(FakeChannel(answer = { "garbage".encodeToByteArray() })).run(tap),
        )
    }

    @Test
    fun `a link is opened on the phone only with a token, under this build's host`() = runBlocking {
        val token = "AAAAAAAAAAAAAAAAAAAA_-"
        val granted = FakeChannel(answer = {
            WearCodec.encode(WatchOpenReply.serializer(), WatchOpenReply(result = WatchTapResult.OK, token = token))
        })
        val stale = FakeChannel(answer = {
            WearCodec.encode(WatchOpenReply.serializer(), WatchOpenReply(result = WatchTapResult.STALE))
        })
        val late = FakeChannel(answer = { awaitCancellation() })

        assertEquals(TapResult.Done, taps(granted).openOnPhone(tap))
        assertEquals(listOf("cue://app.cue.launcher.debug/watch/open?t=$token"), granted.opened)
        assertEquals(TapResult.Failed(TapFailure.STALE), taps(stale).openOnPhone(tap))
        assertEquals(TapResult.Failed(TapFailure.FAILED), taps(late).openOnPhone(tap))
        assertTrue(stale.opened.isEmpty() && late.opened.isEmpty())
        assertEquals(TapResult.Failed(TapFailure.PHONE_AWAY), taps(FakeChannel(phone = { null })).openOnPhone(tap))
    }

    private companion object {
        const val SHORT = 200L
    }
}
