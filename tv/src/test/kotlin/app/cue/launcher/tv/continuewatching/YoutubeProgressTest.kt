package app.cue.launcher.tv.continuewatching

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class YoutubeProgressTest {

    @Test
    fun `only a video of two minutes or more, watched for half a minute and not to its end, is kept`() {
        assertEquals(YoutubeVerdict.Keep, youtubeVerdictOf(positionMs = 30_000, durationMs = 120_000 + 60_000))
        assertEquals(YoutubeVerdict.Ignore, youtubeVerdictOf(positionMs = 29_999, durationMs = TEN_MINUTES))
        assertEquals(YoutubeVerdict.Ignore, youtubeVerdictOf(positionMs = 30_000, durationMs = 119_999))
        assertEquals(YoutubeVerdict.Keep, youtubeVerdictOf(positionMs = 30_000, durationMs = 120_000 + 30_001))
        assertEquals(YoutubeVerdict.Ignore, youtubeVerdictOf(positionMs = 60_000, durationMs = 0))
        assertEquals(YoutubeVerdict.Ignore, youtubeVerdictOf(positionMs = 60_000, durationMs = -1))
    }

    @Test
    fun `a video watched to 95 percent or to its last minute is finished`() {
        assertEquals(YoutubeVerdict.Finished, youtubeVerdictOf(positionMs = 9_500_000, durationMs = 10_000_000))
        assertEquals(YoutubeVerdict.Keep, youtubeVerdictOf(positionMs = 9_499_999, durationMs = 10_000_000))
        assertEquals(YoutubeVerdict.Finished, youtubeVerdictOf(TEN_MINUTES - 59_999, TEN_MINUTES))
        assertEquals(YoutubeVerdict.Keep, youtubeVerdictOf(TEN_MINUTES - 60_000, TEN_MINUTES))
    }

    @Test
    fun `the 30 rows watched last stay, and none older than 30 days`() {
        val rows = (0 until 32).map { row("video${"%06d".format(it)}", lastWatched = NOW - it * MINUTE) } +
            row("oldvideo000", lastWatched = NOW - 30 * DAY - 1)

        val stale = staleProgressOf(rows.shuffled(), NOW)

        assertEquals(setOf("video000030", "video000031", "oldvideo000"), stale.toSet())
        assertEquals(emptyList<String>(), staleProgressOf(listOf(row("recentvideo", NOW - 30 * DAY)), NOW))
    }

    @Test
    fun `a record from the helper is taken only in shape, its texts trimmed and cut`() {
        val taken = record(title = "  A title  ", channel = " ")

        assertEquals(row(ID, NOW - 1_000, title = "A title", channel = null), taken)
        assertEquals(300, record(title = "x".repeat(400))?.title?.length)
        assertEquals(-1L, record(duration = -1, position = 10_000)?.durationMs)
    }

    @Test
    fun `a malformed id, no title, an impossible position or a time out of range is refused`() {
        listOf(
            record(id = "short"),
            record(id = "dQw4w9WgXc;"),
            record(id = null),
            record(title = " "),
            record(title = null),
            record(position = -1),
            record(position = TEN_MINUTES + 1),
            record(position = null),
            record(duration = -2),
            record(duration = 8L * DAY),
            record(duration = null),
            record(at = NOW + 61_000),
            record(at = NOW - 31 * DAY),
            record(at = null),
        ).forEach { assertNull(it) }
    }

    @Test
    fun `a row is a card under the app it came from, linked to YouTube a few seconds back`() {
        val item = youtubeItemOf(row(ID, lastWatched = NOW, channel = "Channel"), "cz.cue.ytstub", "Stub")

        assertEquals("yt/$ID", item.key)
        assertEquals("cz.cue.ytstub", item.packageName)
        assertEquals("Stub", item.serviceLabel)
        assertEquals("Channel", item.subtitle)
        assertEquals(NOW, item.lastEngagementMillis)
        assertEquals(ContinueKind.Other, item.kind)
        assertEquals("https://i.ytimg.com/vi/$ID/maxresdefault.jpg", item.imageUri)
        assertEquals(
            "intent://www.youtube.com/watch?v=$ID&t=175s#Intent;scheme=https;package=com.google.android.youtube.tv;end",
            item.intentUri,
        )
    }

    @Test
    fun `the link goes a few seconds back, never before the start`() {
        assertEquals(
            "intent://www.youtube.com/watch?v=$ID&t=0s#Intent;scheme=https;package=com.google.android.youtube.tv;end",
            youtubeIntentUriOf(ID, 3_999),
        )
        assertEquals(true, youtubeIntentUriOf(ID, 605_999).contains("&t=600s#"))
    }

    @Test
    fun `the largest still steps down to the next 16 by 9 ones, and nothing else does`() {
        assertEquals(
            listOf("https://i.ytimg.com/vi/$ID/hq720.jpg", "https://i.ytimg.com/vi/$ID/mqdefault.jpg"),
            youtubeThumbnailFallbacksOf(youtubeThumbnailOf(ID)),
        )
        assertEquals(emptyList<String>(), youtubeThumbnailFallbacksOf("https://i.ytimg.com/vi/$ID/hq720.jpg"))
        assertEquals(emptyList<String>(), youtubeThumbnailFallbacksOf("https://example.com/vi/$ID/maxresdefault.jpg"))
        assertEquals(emptyList<String>(), youtubeThumbnailFallbacksOf("https://i.ytimg.com/vi/x/../maxresdefault.jpg"))
    }

    @Suppress("LongParameterList")
    private fun record(
        id: String? = ID,
        title: String? = "A title",
        channel: String? = "Channel",
        position: Long? = 180_000,
        duration: Long? = TEN_MINUTES,
        at: Long? = NOW - 1_000,
    ) = youtubeRecordOf(id, title, channel, position, duration, at, NOW)

    private fun row(id: String, lastWatched: Long, title: String = "A title", channel: String? = "Channel") =
        YoutubeProgressEntity(id, title, channel, positionMs = 180_000, durationMs = TEN_MINUTES, lastWatched)

    private companion object {
        const val ID = "dQw4w9WgXcQ"
        const val NOW = 1_800_000_000_000L
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * MINUTE
        const val TEN_MINUTES = 10 * MINUTE
    }
}
