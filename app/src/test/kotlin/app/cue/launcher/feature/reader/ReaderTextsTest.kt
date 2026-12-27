package app.cue.launcher.feature.reader

import app.cue.launcher.R
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.FeedStatus
import app.cue.launcher.data.reader.load.ReaderClock
import app.cue.launcher.data.reader.load.ReaderRules
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.opml.OpmlSource
import app.cue.launcher.data.reader.opml.OpmlSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ReaderTextsTest {

    private val zone = ZoneId.of("Europe/Prague")

    // 23 December 2026, 10:00 in Prague.
    private val now = ZonedDateTime.of(2026, 12, 23, 10, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun hoursAgo(hours: Double) = now - (hours * 3_600_000).toLong()

    @Test
    fun `an article's age reads in minutes, hours, yesterday, days and then its date`() {
        assertEquals(ArticleAge.Now, ArticleAge.of(now - 30_000, now, zone))
        assertEquals(ArticleAge.Now, ArticleAge.of(now + 3_600_000, now, zone))
        assertEquals(ArticleAge.Minutes(5), ArticleAge.of(now - 5 * 60_000, now, zone))
        assertEquals(ArticleAge.Hours(2), ArticleAge.of(hoursAgo(2.5), now, zone))
        assertEquals(ArticleAge.Hours(23), ArticleAge.of(hoursAgo(23.9), now, zone))
        assertEquals(ArticleAge.Yesterday, ArticleAge.of(hoursAgo(25.0), now, zone))
        assertEquals(ArticleAge.Days(2), ArticleAge.of(hoursAgo(47.0), now, zone))
        assertEquals(ArticleAge.Days(6), ArticleAge.of(hoursAgo(6 * 24.0), now, zone))
        assertEquals(ArticleAge.On(LocalDate.of(2026, 12, 16), true), ArticleAge.of(hoursAgo(7 * 24.0), now, zone))
        assertEquals(ArticleAge.On(LocalDate.of(2025, 12, 1), false), ArticleAge.of(hoursAgo(387 * 24.0), now, zone))
    }

    @Test
    fun `days follow the phone's calendar, not 24-hour spans`() {
        val lateLastNight = ZonedDateTime.of(2026, 12, 21, 23, 30, 0, 0, zone).toInstant().toEpochMilli()

        assertEquals(ArticleAge.Days(2), ArticleAge.of(lateLastNight, now, zone))
    }

    @Test
    fun `a source's status says how its last load went`() {
        val feed = FeedEntity(id = 1, url = "https://a.example/feed", addedAt = 0)

        assertEquals(SourceStatus.New, SourceStatus.of(feed, now, zone))
        assertEquals(
            SourceStatus.Loaded(ArticleAge.Minutes(3)),
            SourceStatus.of(feed.copy(status = FeedStatus.OK, lastSuccessAt = now - 180_000), now, zone),
        )
        assertEquals(SourceStatus.Partial, SourceStatus.of(feed.copy(status = FeedStatus.PARTIAL), now, zone))
        val failed = feed.copy(status = FeedStatus.ERROR, error = FetchError.HTTP, httpStatus = 403)
        assertEquals(SourceStatus.Failed(FetchError.HTTP, 403), SourceStatus.of(failed, now, zone))
        assertEquals(SourceStatus.Gone, SourceStatus.of(failed.copy(gone = true, httpStatus = 410), now, zone))
        val waiting = failed.copy(retryNotBefore = now + 60_000)
        assertEquals(SourceStatus.Waiting(LocalTime.of(10, 1)), SourceStatus.of(waiting, now, zone))
        assertEquals(
            SourceStatus.Waiting(LocalTime.of(1, 1)),
            SourceStatus.of(waiting, now, ZoneId.of("America/Los_Angeles")),
        )
        val waited = failed.copy(retryNotBefore = now - 1)
        assertEquals(SourceStatus.Failed(FetchError.HTTP, 403), SourceStatus.of(waited, now, zone))
        val unsaved = feed.copy(status = FeedStatus.ERROR, error = FetchError.STORAGE)
        assertEquals(SourceStatus.Failed(FetchError.STORAGE, null), SourceStatus.of(unsaved, now, zone))
        assertTrue(SourceStatus.of(unsaved, now, zone).isError)
    }

    @Test
    fun `only a real failure takes the error colour, not a part loaded or the server's pause`() {
        assertTrue(SourceStatus.Failed(FetchError.HTTP, 403).isError)
        assertTrue(SourceStatus.Failed(FetchError.NETWORK, null).isError)
        assertTrue(SourceStatus.Gone.isError)
        assertFalse(SourceStatus.Partial.isError)
        assertFalse(SourceStatus.Waiting(LocalTime.of(14, 5)).isError)
        assertFalse(SourceStatus.New.isError)
        assertFalse(SourceStatus.Loaded(ArticleAge.Now).isError)
    }

    @Test
    fun `a source's row tells what did not go as it should, not a load that did`() {
        assertTrue(SourceStatus.Failed(FetchError.HTTP, 403).isProblem)
        assertTrue(SourceStatus.Gone.isProblem)
        assertTrue(SourceStatus.Partial.isProblem)
        assertTrue(SourceStatus.Waiting(LocalTime.of(14, 5)).isProblem)
        assertFalse(SourceStatus.New.isProblem)
        assertFalse(SourceStatus.Loaded(ArticleAge.Now).isProblem)
    }

    @Test
    fun `an address is shown without https and without a lone trailing slash`() {
        assertEquals("www.example.cz/rss/clanky/", SourceAddress.shown("https://www.example.cz/rss/clanky/"))
        assertEquals("www.scores.example", SourceAddress.shown("https://www.scores.example/"))
        assertEquals("news.example/rss?c=a/b", SourceAddress.shown("https://news.example/rss?c=a/b"))
        assertEquals("http://plain.example/feed", SourceAddress.shown("http://plain.example/feed"))
        assertEquals("http://plain.example", SourceAddress.shown("http://plain.example/"))
        assertEquals("forum.example/?a=1", SourceAddress.shown("https://forum.example/?a=1"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `the Sources page's clock ticks on each minute, wherever it started`() = runTest {
        val start = now + 25_000
        val clock = object : ReaderClock {
            override fun now(): Long = start + currentTime

            override fun zone(): ZoneId = zone
        }

        val ticks = minuteTicks(clock).take(3).toList()

        assertEquals(listOf(start, now + 60_000, now + 120_000), ticks)
    }

    @Test
    fun `a launch over the reader is marked before it, and the mark taken back if it fails`() {
        val calls = ArrayList<String>()
        val own = OwnLaunch(opening = { calls += "opening" }, failed = { calls += "failed" })

        assertTrue(own.launch { calls += "launched" })
        assertEquals(listOf("opening", "launched"), calls)

        calls.clear()
        assertFalse(own.launch { throw SecurityException("not exported") })
        assertEquals(listOf("opening", "failed"), calls)
    }

    @Test
    fun `the import summary says what it adds, has, cannot use and has no room for`() {
        val sources = (1..12).map { OpmlSource("https://s$it.example/feed", null, null) }

        assertEquals(
            listOf(
                SummaryLine(R.plurals.reader_opml_adds, 12),
                SummaryLine(R.plurals.reader_opml_present, 3),
                SummaryLine(R.plurals.reader_opml_unusable, 1),
                SummaryLine(R.plurals.reader_opml_over_cap, 5, ReaderRules.MAX_SOURCES),
            ),
            OpmlSummaryLines.of(OpmlSummary(sources, alreadyPresent = 3, unusable = 1, overCap = 5)),
        )
        assertEquals(
            listOf(SummaryLine(R.plurals.reader_opml_adds, 0), SummaryLine(R.plurals.reader_opml_present, 2)),
            OpmlSummaryLines.of(OpmlSummary(emptyList(), alreadyPresent = 2, unusable = 0, overCap = 0)),
        )
    }
}
