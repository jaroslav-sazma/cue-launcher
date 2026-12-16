package app.cue.launcher.wearcontract

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchContentTest {

    private val content = WatchContent(
        generatedAt = 1_000L,
        horizonEnd = 2_000L,
        entries = listOf(
            WatchContentEntry(
                scenarioId = "door",
                order = 0,
                name = "Doorbell",
                validFrom = 1_000L,
                validUntil = 1_500L,
                layout = WatchLayout.TEXT_TWO_ICONS,
                text = "Someone at the door",
                semantic = WatchSemantic.CAUTION,
                progress = WatchProgress(
                    value = 3,
                    max = 10,
                    segments = listOf(WatchProgressMark(4, WatchSemantic.SAFE)),
                ),
                items = listOf(
                    WatchContentItem(
                        index = 0,
                        label = "Camera",
                        glyphs = listOf("cctv"),
                        run = WatchRunClass.TRY_WATCH,
                        open = WatchOpenHint(packageName = "com.example.camera"),
                    ),
                    WatchContentItem(
                        index = 1,
                        label = "Open",
                        glyphs = listOf("door-open", "home-assistant"),
                        protected = true,
                        run = WatchRunClass.PHONE,
                        showsState = true,
                    ),
                ),
            ),
            WatchContentEntry(
                scenarioId = "static",
                order = 1,
                name = "Always",
                isStatic = true,
                validFrom = 0L,
                layout = WatchLayout.ICON_TEXT,
                items = listOf(
                    WatchContentItem(
                        index = 0,
                        run = WatchRunClass.PHONE,
                        enabled = false,
                        macLocked = null,
                        glyphs = listOf("laptop"),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `the content survives the round trip`() {
        val bytes = WearCodec.encode(WatchContent.serializer(), content)

        assertEquals(WatchContentRead.Current(content), readWatchContent(bytes))
    }

    @Test
    fun `the enums travel by their wire names`() {
        val text = WearCodec.encode(WatchContent.serializer(), content).decodeToString()

        listOf("\"text_two_icons\"", "\"caution\"", "\"try_watch\"", "\"phone\"").forEach { name ->
            assertTrue(name in text) { "$name missing from $text" }
        }
    }

    @Test
    fun `a field a newer phone adds is ignored`() {
        val newer = """
            {"protocolVersion":1,"generatedAt":5,"horizonEnd":9,"weather":"sunny","entries":[
            {"scenarioId":"a","order":0,"name":"A","validFrom":5,"layout":"icon_text","colour":"red",
            "items":[{"index":0,"run":"phone","haptic":true}]}]}
        """.trimIndent().encodeToByteArray()

        val read = readWatchContent(newer) as WatchContentRead.Current

        assertEquals("a", read.content.entries.single().scenarioId)
        assertEquals(WatchRunClass.PHONE, read.content.entries.single().items.single().run)
    }

    @Test
    fun `an older phone's item and state read without the glyph's wait or its grey`() {
        val older = """
            {"protocolVersion":1,"generatedAt":5,"horizonEnd":9,"entries":[
            {"scenarioId":"a","order":0,"name":"A","validFrom":5,"layout":"icon_text",
            "items":[{"index":0,"run":"phone","glyphs":["home-assistant"]}]}]}
        """.trimIndent().encodeToByteArray()
        val state = """{"index":0,"itemKey":"k","glyphs":["mdi:gate"],"state":"closed"}""".encodeToByteArray()

        val item = (readWatchContent(older) as WatchContentRead.Current).content.entries.single().items.single()

        assertFalse(item.glyphFromState)
        assertNull(item.showsState) { "the watch cannot tell, so it keeps the line for every keyed item" }
        assertFalse(WearCodec.decode(WatchHaItemState.serializer(), state)!!.unavailable)
    }

    @Test
    fun `a content of another protocol is a mismatch, whatever its entries look like`() {
        val newer = """{"protocolVersion":${WearProtocol.VERSION + 1},"entries":"not a list"}""".encodeToByteArray()
        val older = """{"protocolVersion":${WearProtocol.VERSION - 1},"generatedAt":1}""".encodeToByteArray()

        assertEquals(WatchContentRead.Mismatch(PeerCompatibility.SELF_OUTDATED), readWatchContent(newer))
        assertEquals(WatchContentRead.Mismatch(PeerCompatibility.PEER_OUTDATED), readWatchContent(older))
    }

    @Test
    fun `a content of another protocol that parses whole is a mismatch too`() {
        val version = WearProtocol.VERSION - 1
        val older = WearCodec.encode(WatchContent.serializer(), content.copy(protocolVersion = version))

        assertEquals(WatchContentRead.Mismatch(PeerCompatibility.PEER_OUTDATED), readWatchContent(older))
    }

    @Test
    fun `a payload that is not a content is unreadable`() {
        listOf("", "{}", "[]", """{"protocolVersion":1}""", """{"protocolVersion":1,"generatedAt":"x"}""")
            .forEach { payload ->
                assertEquals(WatchContentRead.Unreadable, readWatchContent(payload.encodeToByteArray())) { payload }
            }
    }

    @Test
    fun `an entry is valid from its start up to, not including, its end`() {
        val entry = content.entries.first()

        assertFalse(entry.isValidAt(999L))
        assertTrue(entry.isValidAt(1_000L))
        assertTrue(entry.isValidAt(1_499L))
        assertFalse(entry.isValidAt(1_500L))
        assertTrue(content.entries.last().isValidAt(Long.MAX_VALUE))
    }

    @Test
    fun `a tap and a content request survive the round trip`() {
        val tap = WatchTap(scenarioId = "door", itemIndex = 1, generatedAt = 1_000L)
        val request = WatchContentRequest()

        assertEquals(tap, WearCodec.decode(WatchTap.serializer(), WearCodec.encode(WatchTap.serializer(), tap)))
        val requestBytes = WearCodec.encode(WatchContentRequest.serializer(), request)
        assertEquals(request, WearCodec.decode(WatchContentRequest.serializer(), requestBytes))
    }

    @Test
    fun `a request naming the content the phone would send is answered unchanged, any other with the content`() {
        val held = content.shownHash()
        val moved = content.copy(generatedAt = 1_100L, horizonEnd = 2_100L)

        val unchanged = answerOf(WatchContentRequest(shown = held), moved)
        assertTrue(answersUnchanged(unchanged, held))
        assertFalse(answersUnchanged(unchanged, "other"))
        assertFalse(answersUnchanged(unchanged, null))
        assertEquals(WatchContentRead.Unreadable, readWatchContent(unchanged))

        val renamed = content.copy(entries = content.entries.map { it.copy(name = "Renamed") })
        listOf(
            answerOf(WatchContentRequest(shown = held), renamed) to renamed,
            answerOf(WatchContentRequest(), moved) to moved,
            answerOf(null, moved) to moved,
        ).forEach { (answer, sent) ->
            assertFalse(answersUnchanged(answer, held))
            assertEquals(WatchContentRead.Current(sent), readWatchContent(answer))
        }
    }

    @Test
    fun `an answer from the encoded content is byte for byte the one encoded from the content`() {
        val held = content.shownHash()
        val moved = content.copy(generatedAt = 1_100L, horizonEnd = 2_100L)
        val renamed = content.copy(entries = content.entries.map { it.copy(name = "Renamed") })
        val requests = listOf(
            WatchContentRequest(shown = held),
            WatchContentRequest(shown = "other"),
            WatchContentRequest(),
            null,
        )

        listOf(content, moved, renamed).forEach { sent ->
            val bytes = WearCodec.encode(WatchContent.serializer(), sent)
            requests.forEach { request ->
                val expected = encodedAnswerOf(request, sent)
                val answer = watchContentAnswer(request, sent.shownHash(), bytes)
                assertTrue(expected.contentEquals(answer)) { "${sent.entries.map { it.name }} for $request" }
            }
        }
    }

    private fun answerOf(request: WatchContentRequest?, sent: WatchContent): ByteArray =
        watchContentAnswer(request, sent.shownHash(), WearCodec.encode(WatchContent.serializer(), sent))

    // The answer encoded from the content itself, as the phone gave it before it kept the bytes.
    private fun encodedAnswerOf(request: WatchContentRequest?, sent: WatchContent): ByteArray {
        val hash = request?.shown?.takeIf { it == sent.shownHash() }
        return if (hash != null) {
            WearCodec.encode(WatchContentUnchanged.serializer(), WatchContentUnchanged(unchanged = hash))
        } else {
            WearCodec.encode(WatchContent.serializer(), sent)
        }
    }

    @Test
    fun `an older watch's request reads without the content it holds, and a newer field is ignored`() {
        val older = WearCodec.decode(WatchContentRequest.serializer(), """{"protocolVersion":1}""".encodeToByteArray())
        val newer = """{"protocolVersion":1,"shown":"abc","later":true}""".encodeToByteArray()

        assertEquals(WatchContentRequest(), older)
        assertEquals(WatchContentRequest(shown = "abc"), WearCodec.decode(WatchContentRequest.serializer(), newer))
    }

    @Test
    fun `the content paths stay under the prefix and apart from the hello`() {
        listOf(WearPaths.CONTENT, WearPaths.CONTENT_REQUEST, WearPaths.TAP).forEach { path ->
            assertTrue(path.startsWith(WearPaths.PREFIX)) { path }
        }
        assertEquals(4, setOf(WearPaths.HELLO, WearPaths.CONTENT, WearPaths.CONTENT_REQUEST, WearPaths.TAP).size)
    }

    @Test
    fun `only a newer content replaces the stored one, unless the stored one lies in the future`() {
        val now = 1_000_000_000L
        val minute = 60_000L

        assertTrue(replacesStoredContent(storedAt = null, incomingAt = now, now = now))
        assertTrue(replacesStoredContent(storedAt = now - minute, incomingAt = now, now = now))
        assertFalse(replacesStoredContent(storedAt = now, incomingAt = now - minute, now = now))
        assertFalse(replacesStoredContent(storedAt = now + 4 * minute, incomingAt = now, now = now))
        assertTrue(replacesStoredContent(storedAt = now + 6 * minute, incomingAt = now - 60 * minute, now = now))
    }
}
