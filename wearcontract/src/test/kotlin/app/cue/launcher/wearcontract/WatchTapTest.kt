package app.cue.launcher.wearcontract

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchTapTest {

    @Test
    fun `a tap carries the item and the confirmation, never an action`() {
        val tap = WatchTap(scenarioId = "door", itemIndex = 1, generatedAt = 5L, confirmed = true)
        val json = WearCodec.encode(WatchTap.serializer(), tap).decodeToString()

        assertEquals(
            """{"protocolVersion":1,"scenarioId":"door","itemIndex":1,"generatedAt":5,"confirmed":true}""",
            json,
        )
        assertEquals(tap, WearCodec.decode(WatchTap.serializer(), json.encodeToByteArray()))
    }

    @Test
    fun `a tap of a watch that does not know confirmation reads as unconfirmed`() {
        val old = """{"protocolVersion":1,"scenarioId":"door","itemIndex":0,"generatedAt":5}"""

        assertFalse(WearCodec.decode(WatchTap.serializer(), old.encodeToByteArray())!!.confirmed)
    }

    @Test
    fun `a tap sends back the key of the item it was made on, which a watch without keys leaves out`() {
        val tap = WatchTap(scenarioId = "door", itemIndex = 0, generatedAt = 5L, itemKey = "k1")
        val json = WearCodec.encode(WatchTap.serializer(), tap).decodeToString()
        val item = """{"index":0,"itemKey":"k1","run":"phone"}"""

        assertEquals(
            """{"protocolVersion":1,"scenarioId":"door","itemIndex":0,"generatedAt":5,""" +
                """"confirmed":false,"itemKey":"k1"}""",
            json,
        )
        assertEquals("k1", WearCodec.decode(WatchContentItem.serializer(), item.encodeToByteArray())?.itemKey)
        val old = """{"protocolVersion":1,"scenarioId":"door","itemIndex":0,"generatedAt":5}"""
        assertNull(WearCodec.decode(WatchTap.serializer(), old.encodeToByteArray())!!.itemKey)
        assertEquals(
            """{"protocolVersion":1,"result":"stale"}""",
            WearCodec.encode(WatchTapReply.serializer(), WatchTapReply(result = WatchTapResult.STALE)).decodeToString(),
        )
    }

    @Test
    fun `a result the watch does not know is no reply at all`() {
        val newer = """{"protocolVersion":1,"result":"something_new"}"""

        assertNull(WearCodec.decode(WatchTapReply.serializer(), newer.encodeToByteArray()))
    }

    @Test
    fun `results travel by their wire names`() {
        val reply = WatchOpenReply(result = WatchTapResult.OK, token = TOKEN)

        assertEquals(
            """{"protocolVersion":1,"result":"ok","token":"$TOKEN"}""",
            WearCodec.encode(WatchOpenReply.serializer(), reply).decodeToString(),
        )
    }

    @Test
    fun `the link carries the token under the build's own host`() {
        assertEquals(
            "cue://app.cue.launcher.debug/watch/open?t=$TOKEN",
            WatchOpenLink.uri("app.cue.launcher.debug", TOKEN),
        )
        assertEquals(TOKEN, WatchOpenLink.tokenOf("cue", "app.cue.launcher", "/watch/open", "t=$TOKEN"))
    }

    @Test
    fun `anything but that exact link yields no token`() {
        val bad = listOf(
            listOf("https", "app.cue.launcher", "/watch/open", "t=$TOKEN"),
            listOf("cue", "", "/watch/open", "t=$TOKEN"),
            listOf("cue", "app.cue.launcher", "/watch/open/", "t=$TOKEN"),
            listOf("cue", "app.cue.launcher", "/watch/open", "x=$TOKEN"),
            listOf("cue", "app.cue.launcher", "/watch/open", "t=$TOKEN&x=1"),
            listOf("cue", "app.cue.launcher", "/watch/open", "t=short"),
            listOf("cue", "app.cue.launcher", "/watch/open", null),
        )

        bad.forEach { link -> assertNull(WatchOpenLink.tokenOf(link[0], link[1], link[2], link[3])) { "$link" } }
    }

    @Test
    fun `a place names the item and carries the fix, the check none`() {
        val check = WatchPlaceRequest(scenarioId = "parking", itemIndex = 0, itemKey = "k0")
        val fix = WatchFix(latitude = 50.08, longitude = 14.42, accuracyMeters = 8.5f, fixedAt = 5L)
        val json = WearCodec.encode(WatchPlaceRequest.serializer(), check.copy(fix = fix)).decodeToString()

        assertEquals(
            """{"protocolVersion":1,"scenarioId":"parking","itemIndex":0,"itemKey":"k0",""" +
                """"fix":{"latitude":50.08,"longitude":14.42,"accuracyMeters":8.5,"fixedAt":5}}""",
            json,
        )
        assertEquals(check.copy(fix = fix), WearCodec.decode(WatchPlaceRequest.serializer(), json.encodeToByteArray()))
        val checkJson = WearCodec.encode(WatchPlaceRequest.serializer(), check)
        assertNull(WearCodec.decode(WatchPlaceRequest.serializer(), checkJson)?.fix)
    }

    @Test
    fun `only a precise real point stamped around now is a fix the phone saves`() {
        val now = 60 * 60_000L
        val fix = WatchFix(latitude = -33.86, longitude = 151.21, accuracyMeters = 12f, fixedAt = now - 1_000L)

        assertTrue(fix.isPlausibleAt(now))
        assertTrue(fix.copy(latitude = 90.0, longitude = -180.0).isPlausibleAt(now))
        assertTrue(fix.copy(accuracyMeters = PlaceFixLimits.USABLE_METERS).isPlausibleAt(now))
        // The watch sends only a fix of its own search; minutes either way are the clocks drifting.
        assertTrue(fix.copy(fixedAt = now - 10 * 60_000L).isPlausibleAt(now))
        assertTrue(fix.copy(fixedAt = now + 10 * 60_000L).isPlausibleAt(now))
        listOf(
            fix.copy(latitude = 90.1),
            fix.copy(longitude = Double.POSITIVE_INFINITY),
            fix.copy(latitude = Double.NaN),
            fix.copy(accuracyMeters = -1f),
            fix.copy(accuracyMeters = 51f),
            fix.copy(accuracyMeters = null),
            fix.copy(fixedAt = now - 15 * 60_000L - 1),
            fix.copy(fixedAt = now + 15 * 60_000L + 1),
        ).forEach { assertFalse(it.isPlausibleAt(now)) { "$it" } }
    }

    @Test
    fun `a real point stamped around now is only imprecise when its accuracy alone is past the cut-off`() {
        val now = 60 * 60_000L
        val rough = WatchFix(latitude = 50.08, longitude = 14.42, accuracyMeters = 140f, fixedAt = now - 1_000L)

        assertTrue(rough.isImpreciseAt(now))
        assertFalse(rough.isPlausibleAt(now))
        listOf(
            rough.copy(accuracyMeters = PlaceFixLimits.USABLE_METERS),
            rough.copy(accuracyMeters = null),
            rough.copy(accuracyMeters = Float.NaN),
            rough.copy(accuracyMeters = Float.POSITIVE_INFINITY),
            rough.copy(latitude = 91.0),
            rough.copy(fixedAt = now - 15 * 60_000L - 1),
        ).forEach { assertFalse(it.isImpreciseAt(now)) { "$it" } }
    }

    @Test
    fun `a content item of a watch that knows nothing of places neither reads one nor walks there`() {
        val old = """{"index":0,"run":"phone_screen"}"""
        val item = WearCodec.decode(WatchContentItem.serializer(), old.encodeToByteArray())

        assertFalse(item!!.readsPlace)
        assertNull(WearCodec.decode(WatchOpenHint.serializer(), """{"uri":"geo:1,2"}""".encodeToByteArray())?.walkUri)
    }

    private companion object {
        const val TOKEN = "AAAAAAAAAAAAAAAAAAAA_-"
    }
}
