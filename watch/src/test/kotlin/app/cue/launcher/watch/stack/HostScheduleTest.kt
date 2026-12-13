package app.cue.launcher.watch.stack

import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchRunClass
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

class HostScheduleTest {

    private val now = 1_797_000_000_000L
    private val hour = 3_600_000L
    private val zone = ZoneId.of("Europe/Prague")

    // Whether the host reads the epoch second exactly, as a float, or as the float of the float of
    // the milliseconds divided by 1000 — what renderer 1.6.1 was measured to do — it shows an entry
    // in exactly the whole seconds that lie inside its validity.
    @ParameterizedTest
    @ValueSource(longs = [0L, 1L, 999L, 63_999L, 64_000L, 127_999L, 500_500L, 1_212_345L, 43_000_000L])
    fun `the host shows an entry exactly in the seconds of its validity`(offset: Long) {
        val from = now + hour + offset
        val until = from + hour + offset / 3
        val window = planWidget(content(entry("a", from = from, until = until)), now, timed = true, zone = zone)
            .shown.single().window

        val seconds = Math.ceilDiv(from, 1_000L) until Math.floorDiv(until, 1_000L)
        for (millis in samples(from) + samples(until) + listOf(from + hour / 2)) {
            val expected = Math.floorDiv(millis, 1_000L) in seconds
            READS.forEachIndexed { model, read ->
                assertEquals(expected, window.holdsAt(read(millis), secondOfDay(millis))) {
                    "at $millis by read $model"
                }
            }
        }
    }

    // A boundary minutes from a change of daylight saving time strays only while the watch's offset
    // is not the boundary's, and never beyond the coarse clock's band.
    @ParameterizedTest
    @ValueSource(
        strings = ["2027-03-28T01:00:40Z", "2027-03-28T00:59:20Z", "2027-10-31T01:00:40Z", "2027-10-31T00:59:20Z"],
    )
    fun `near a change of daylight saving time a boundary strays only within the band`(at: String) {
        val until = Instant.parse(at).toEpochMilli()
        val content = WatchContent(
            generatedAt = until - hour,
            horizonEnd = until + hour,
            entries = listOf(entry("a", from = 0L, until = until)),
        )
        val window = planWidget(content, until - hour, timed = true, zone = zone).shown.single().window

        for (millis in samples(until)) {
            val expected = Math.floorDiv(millis, 1_000L) < Math.floorDiv(until, 1_000L)
            if (expected != window.holdsAt(READS.last()(millis), secondOfDay(millis))) {
                val offset = zone.rules.getOffset(Instant.ofEpochMilli(millis))
                assertFalse(offset == zone.rules.getOffset(Instant.ofEpochMilli(until))) { "at $millis" }
                assertTrue(abs(millis - until) <= (2 * HOST_SLACK + 2 * HOST_STEP) * 1_000L)
            }
        }
    }

    @Test
    fun `an entry valid now has no lower bound`() {
        val plan = planWidget(content(entry("a", from = now - hour, until = now + hour)), now, timed = true)

        assertNull(plan.shown.single().window.from)
        assertEquals((now + hour) / 1_000L, plan.shown.single().window.until!!.epochSecond)
    }

    @Test
    fun `the constants the host compares are whole steps`() {
        val boundary = HostBoundary.of(now / 1_000L + 7, zone)

        assertEquals(0L, boundary.early % HOST_STEP)
        assertEquals(0L, boundary.late % HOST_STEP)
        assertEquals(boundary.early.toFloat().toLong(), boundary.early)
        assertEquals(boundary.late.toFloat().toLong(), boundary.late)
    }

    @Test
    fun `nothing after an open entry can be first, but everything is counted`() {
        val plan = planWidget(
            content(
                entry("timed", from = now + hour, until = now + 2 * hour, order = 0),
                entry("static", from = 0L, until = null, order = 1),
                entry("other", from = 0L, until = null, order = 2),
                entry("later", from = now + hour, until = now + 2 * hour, order = 3),
            ),
            now,
            timed = true,
        )

        assertEquals(listOf("timed", "static"), plan.shown.map { it.card.scenarioId })
        assertEquals(4, plan.counted.size)
    }

    // Ten meetings in the next two days ahead of an entry that is always there: the cap keeps the
    // soonest, and between and after them the widget shows the static entry, never the empty face.
    @Test
    fun `the static entry stays the last candidate beyond the cap`() {
        val meetings = (0 until 10).map {
            entry("m$it", from = now + (2 * it + 1) * hour, until = now + (2 * it + 2) * hour, order = 9 - it)
        }
        val static = entry("static", 0L, null, order = 20)
        val plan = planWidget(content(*meetings.toTypedArray(), static), now, timed = true)

        assertEquals(9, plan.shown.size)
        assertEquals("static", plan.shown.last().card.scenarioId)
        assertEquals((0 until 8).map { "m$it" }.reversed(), plan.shown.dropLast(1).map { it.card.scenarioId })
        assertEquals("static", plan.firstAt(now))
        for (it in 0 until 8) {
            assertEquals("m$it", plan.firstAt(now + (2 * it + 1) * hour + hour / 2))
            assertEquals("static", plan.firstAt(now + (2 * it + 2) * hour + hour / 2))
        }
        assertEquals("static", plan.firstAt(now + 18 * hour + hour / 2))
        assertEquals(11, plan.counted.size)
    }

    @Test
    fun `overlapping windows keep the queue's order`() {
        val plan = planWidget(
            content(
                entry("late-start", from = now + 2 * hour, until = now + 4 * hour, order = 0),
                entry("early-start", from = now + hour, until = now + 5 * hour, order = 1),
                entry("static", 0L, null, order = 2),
            ),
            now,
            timed = true,
        )

        assertEquals("early-start", plan.firstAt(now + hour + hour / 2))
        assertEquals("late-start", plan.firstAt(now + 3 * hour))
        assertEquals("static", plan.firstAt(now + 6 * hour))
    }

    @Test
    fun `fewer candidates drop the latest starts and keep the static entry`() {
        val entries = (0 until 6).map {
            entry("e$it", from = now + (it + 1) * hour, until = now + (it + 2) * hour, order = it)
        }
        val plan = planWidget(content(*entries.toTypedArray(), entry("static", 0L, null, order = 9)), now, timed = true)
            .fewer(2)

        assertEquals(listOf("e0", "e1", "static"), plan.shown.map { it.card.scenarioId })
    }

    @Test
    fun `ended, too short and past the horizon are left out`() {
        val plan = planWidget(
            content(
                entry("ended", from = now - 2 * hour, until = now - hour),
                entry("empty", from = now + hour, until = now + hour + 400L),
                entry("late", from = now + 72 * hour, until = now + 73 * hour),
            ),
            now,
            timed = true,
        )

        assertTrue(plan.shown.isEmpty())
        assertTrue(plan.counted.isEmpty())
    }

    @Test
    fun `nothing starts past the host clock's 2038 and an end past it never comes`() {
        val beyond = Int.MAX_VALUE * 1_000L
        val plan = planWidget(
            WatchContent(
                generatedAt = now,
                horizonEnd = beyond + 48 * hour,
                entries = listOf(
                    entry("starts-after", from = beyond + hour, until = beyond + 2 * hour, order = 0),
                    entry("ends-after", from = now - hour, until = beyond + hour, order = 1),
                ),
            ),
            now,
            timed = true,
        )

        assertEquals(listOf("ends-after"), plan.shown.map { it.card.scenarioId })
        assertTrue(plan.shown.single().window.isOpen)
    }

    @Test
    fun `without the host's clock only what holds at the render is planned, always shown`() {
        val plan = planWidget(
            content(
                entry("now", from = now - hour, until = now + hour),
                entry("later", from = now + hour, until = now + 2 * hour),
            ),
            now,
            timed = false,
        )

        assertEquals(listOf("now"), plan.shown.map { it.card.scenarioId })
        assertTrue(plan.shown.single().window.isOpen)
        assertEquals(1, plan.counted.size)
    }

    private fun WidgetPlan.firstAt(millis: Long): String? =
        shown.firstOrNull { it.window.holdsAt(READS.last()(millis), secondOfDay(millis)) }?.card?.scenarioId

    private fun samples(around: Long): List<Long> = ((around - 600_000L)..(around + 600_000L) step 250L).toList()

    private fun secondOfDay(millis: Long): Int =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalTime().toSecondOfDay()

    private fun content(vararg entries: WatchContentEntry) =
        WatchContent(generatedAt = now, horizonEnd = now + 48 * hour, entries = entries.toList())

    private fun entry(id: String, from: Long, until: Long?, order: Int = 0) = WatchContentEntry(
        scenarioId = id,
        order = order,
        name = id,
        validFrom = from,
        validUntil = until,
        layout = WatchLayout.ICON_TEXT,
        items = listOf(WatchContentItem(index = 0, label = id, run = WatchRunClass.PHONE)),
    )

    private companion object {
        val READS = listOf<(Long) -> Long>(
            { millis -> millis / 1_000L },
            { millis -> (millis / 1_000L).toFloat().toLong() },
            { millis -> (millis.toFloat() / 1_000f).toLong() },
        )
    }
}
