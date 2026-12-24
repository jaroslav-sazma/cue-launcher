package app.cue.launcher.data.reader.load

import app.cue.launcher.data.reader.db.EntryState
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.feed.FeedFormat
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.ParsedItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class ReaderRulesTest {

    private val now = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()

    @Test
    fun `the day of the archive is the phone's local day, midnight to midnight, daylight saving included`() {
        val prague = ZoneId.of("Europe/Prague")
        // Half past midnight in Prague, still the 23rd in UTC.
        val lateEvening = Instant.parse("2026-12-23T23:30:00Z").toEpochMilli()
        val march = Instant.parse("2026-03-29T12:00:00Z").toEpochMilli()

        assertEquals(Instant.parse("2026-12-23T23:00:00Z").toEpochMilli(), ReaderRules.startOfDay(lateEvening, prague))
        assertEquals(Instant.parse("2026-12-22T23:00:00Z").toEpochMilli(), ReaderRules.startOfDay(now, prague))
        assertEquals(
            23L * 60 * 60 * 1000,
            ReaderRules.startOfNextDay(march, prague) - ReaderRules.startOfDay(march, prague),
        )
    }

    @Test
    fun `opening skips feeds fetched in the last five minutes, a pull only those of the last half minute`() {
        val feeds = listOf(
            feed(1, lastAttemptAt = now - 4 * MINUTE),
            feed(2, lastAttemptAt = now - 6 * MINUTE),
            feed(3, lastAttemptAt = now - 20 * SECOND),
            feed(4, lastAttemptAt = null),
        )

        assertEquals(listOf(4L, 2L), ReaderRules.due(feeds, LoadKind.OPEN, now).map { it.id })
        assertEquals(listOf(4L, 2L, 1L), ReaderRules.due(feeds, LoadKind.PULL, now).map { it.id })
        assertEquals(listOf(4L, 2L), ReaderRules.due(feeds, LoadKind.IMPORT, now).map { it.id })
    }

    @Test
    fun `the feed that waited longest goes first, a Retry-After still running is honoured by a pull too`() {
        val feeds = listOf(
            feed(1, lastAttemptAt = now - 2 * HOUR),
            feed(2, lastAttemptAt = now - 3 * HOUR),
            feed(3, lastAttemptAt = now - 9 * HOUR, retryNotBefore = now + MINUTE),
            feed(4, lastAttemptAt = now - 9 * HOUR, retryNotBefore = now - MINUTE),
            feed(5, lastAttemptAt = now - HOUR, gone = true),
        )

        assertEquals(listOf(4L, 2L, 1L), ReaderRules.due(feeds, LoadKind.OPEN, now).map { it.id })
        assertEquals(listOf(4L, 2L, 1L, 5L), ReaderRules.due(feeds, LoadKind.PULL, now).map { it.id })
    }

    @Test
    fun `a partial document says what is there but never what is missing`() {
        val snapshot = FeedSnapshot(
            firstLoad = false,
            entries = mapOf(
                "old" to EntryState("old", null, null, absentSince = null, readAt = null),
                "back" to EntryState("back", null, null, absentSince = now - HOUR, readAt = null),
            ),
            articlesByUrlKey = emptyMap(),
            keyOnlyUrlKeys = emptySet(),
        )
        val document = listOf(item("back"), item("new"))

        val partial = ReaderRules.plan(snapshot, feed(document, complete = false), now)
        val complete = ReaderRules.plan(snapshot, feed(document, complete = true), now)

        assertEquals(listOf("new"), partial.newEntries.map { it.itemKey })
        assertTrue(partial.markAbsent.isEmpty())
        assertEquals(listOf("back"), partial.markPresent)
        assertEquals(listOf("old"), complete.markAbsent)
        assertEquals(listOf("back"), complete.markPresent)
    }

    @Test
    fun `a first load makes articles of its 20 newest items only, the rest are keys`() {
        val snapshot = FeedSnapshot(
            firstLoad = true,
            entries = emptyMap(),
            articlesByUrlKey = emptyMap(),
            keyOnlyUrlKeys = emptySet(),
        )
        val plan = ReaderRules.plan(snapshot, feed((1..30).map { item("i$it") }, complete = true), now)

        assertEquals(30, plan.newEntries.size)
        assertEquals(20, plan.newArticles.size)
        assertEquals((1..20).map { "i$it" }, plan.newArticles.map { it.title })
        assertTrue(plan.newEntries.drop(20).all { it.target == ArticleTarget.KeyOnly })
    }

    @Test
    fun `a story the document lists twice under one address is one article, past the first 20 too`() {
        val snapshot = FeedSnapshot(
            firstLoad = true,
            entries = emptyMap(),
            articlesByUrlKey = emptyMap(),
            keyOnlyUrlKeys = emptySet(),
        )
        val twice = "https://news.example/story"
        val document = listOf(item("a#0", twice, title = "Story")) + (1..25).map { item("i$it") } +
            item("a#2", twice, title = "Story")

        val plan = ReaderRules.plan(snapshot, feed(document, complete = true), now)

        assertEquals(20, plan.newArticles.size)
        assertEquals(1, plan.newArticles.count { it.urlKey == twice })
        val targets = plan.newEntries.filter { it.urlKey == twice }.map { it.target }
        assertEquals(listOf(ArticleTarget.New(0), ArticleTarget.New(0)), targets)
    }

    @Test
    fun `when the screen starts it loads`() {
        val stopped = 1_000_000L

        val away = ScreenStop(stopped, ownActivity = false, changingConfiguration = false)
        val ownActivity = ScreenStop(stopped, ownActivity = true, changingConfiguration = false)
        val rebuilt = ScreenStop(stopped, ownActivity = false, changingConfiguration = true)

        assertTrue(LoadTrigger.loadsOnStart(null, stopped))
        assertFalse(LoadTrigger.loadsOnStart(rebuilt, stopped + HOUR))
        assertFalse(LoadTrigger.loadsOnStart(away, stopped + 59 * SECOND))
        assertTrue(LoadTrigger.loadsOnStart(away, stopped + MINUTE))
        assertFalse(LoadTrigger.loadsOnStart(ownActivity, stopped + 29 * MINUTE))
        assertTrue(LoadTrigger.loadsOnStart(ownActivity, stopped + 30 * MINUTE))
        // Only a restart of the phone runs the elapsed time backwards.
        assertTrue(LoadTrigger.loadsOnStart(away, stopped - SECOND))
    }

    private fun feed(id: Long, lastAttemptAt: Long?, retryNotBefore: Long? = null, gone: Boolean = false) = FeedEntity(
        id = id,
        url = "https://f$id.example/",
        lastAttemptAt = lastAttemptAt,
        retryNotBefore = retryNotBefore,
        gone = gone,
        addedAt = 0,
    )

    private fun feed(items: List<ParsedItem>, complete: Boolean) =
        ParsedFeed(FeedFormat.RSS, null, null, items, items.map { it.key }.toSet(), complete)

    private fun item(key: String, url: String? = null, title: String = key) =
        ParsedItem(key, url, url, title, null, null, now)

    private companion object {

        const val SECOND = 1000L

        const val MINUTE = 60 * SECOND

        const val HOUR = 60 * MINUTE
    }
}
