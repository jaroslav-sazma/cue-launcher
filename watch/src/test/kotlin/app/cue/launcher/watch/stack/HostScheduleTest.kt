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
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

class HostScheduleTest {

    private val now = 1_797_000_000_000L
    private val minute = 60_000L
    private val hour = 3_600_000L
    private val zone = ZoneId.of("Europe/Prague")

    // The host reads its minute of the day; an entry shows in exactly the whole minutes that lie inside
    // its validity, wherever in a minute its start and end fall.
    @ParameterizedTest
    @ValueSource(longs = [0L, 1L, 999L, 59_999L, 60_000L, 61_000L, 500_500L, 1_212_345L, 43_000_000L])
    fun `the host shows an entry in exactly the whole minutes of its validity`(offset: Long) {
        val from = now + hour + offset
        val until = from + hour + offset / 3
        val plan = plan(entry("a", from = from, until = until))
        val window = plan.shown.single().window

        for (millis in samples(from) + samples(until) + listOf(from + hour / 2)) {
            val start = Math.floorDiv(millis, minute) * minute
            val expected = start >= from && start + minute <= until
            assertEquals(expected, window.holdsAt(plan.elapsedAt(millis))) { "at $millis" }
        }
    }

    // Both the render and the host count by the clock on the wall: only while it repeats an hour can a
    // boundary near the change come early or late, and never by more than that hour.
    @ParameterizedTest
    @ValueSource(
        strings = ["2027-03-28T01:00:40Z", "2027-03-28T00:59:20Z", "2027-10-31T01:00:40Z", "2027-10-31T00:59:20Z"],
    )
    fun `across a change of daylight saving time a boundary strays only within the repeated hour`(at: String) {
        val until = Instant.parse(at).toEpochMilli()
        val change = Math.floorDiv(until, hour) * hour + if (until % hour > hour / 2) hour else 0L
        val content = WatchContent(
            generatedAt = until - 2 * hour,
            horizonEnd = until + hour,
            entries = listOf(entry("a", from = 0L, until = until)),
        )
        val plan = planWidget(content, until - 2 * hour, zone = zone)
        val window = plan.shown.single().window

        for (millis in samples(until)) {
            val start = Math.floorDiv(millis, minute) * minute
            if ((start + minute <= until) != window.holdsAt(plan.elapsedAt(millis))) {
                assertTrue(abs(millis - change) <= hour) { "at $millis" }
            }
        }
    }

    // Rendered in the second pass of the hour the clock repeats, everything ahead is unambiguous.
    @Test
    fun `a render in the second pass of the repeated hour is exact`() {
        val render = Instant.parse("2027-10-31T01:30:00Z").toEpochMilli()
        val entries = listOf(
            entry("now", from = render - 3 * hour, until = render + 20 * minute, order = 0),
            entry("soon", from = render + 15 * minute, until = render + 2 * hour, order = 1),
        )
        val plan = planWidget(content(render, entries), render, zone = zone)

        for (millis in render until render + 3 * hour step minute) {
            for (entry in entries) {
                val holds = entry.validAt(millis)
                assertEquals(holds, plan.windowOf(entry.scenarioId).holdsAt(plan.elapsedAt(millis))) {
                    "${entry.scenarioId} at ${Instant.ofEpochMilli(millis)}"
                }
            }
        }
    }

    // Rendered in the first pass, at 02:30 CEST, an end at 02:20 CET and a start at 02:10 CET lie before
    // the render by the wall clock: the card valid now is kept, the start is never before the render,
    // and every error stays inside the repeated hour, both its passes.
    @Test
    fun `a render in the first pass of the repeated hour keeps a valid card and errs only within that hour`() {
        val render = Instant.parse("2027-10-31T00:30:00Z").toEpochMilli()
        val repeated = Instant.parse("2027-10-31T00:00:00Z").toEpochMilli() until
            Instant.parse("2027-10-31T02:00:00Z").toEpochMilli()
        val entries = listOf(
            entry("ending", from = render - hour, until = Instant.parse("2027-10-31T01:20:00Z").toEpochMilli()),
            entry(
                "starting",
                from = Instant.parse("2027-10-31T01:10:00Z").toEpochMilli(),
                until = Instant.parse("2027-10-31T03:00:00Z").toEpochMilli(),
                order = 1,
            ),
        )
        val plan = planWidget(content(render, entries), render, zone = zone)

        assertEquals(HostWindow(null, 30), plan.windowOf("ending"))
        assertEquals(HostWindow(1, 90), plan.windowOf("starting"))
        for (millis in render until render + 4 * hour step minute) {
            for (entry in entries) {
                val holds = entry.validAt(millis)
                if (holds != plan.windowOf(entry.scenarioId).holdsAt(plan.elapsedAt(millis))) {
                    assertTrue(millis in repeated) { "${entry.scenarioId} at ${Instant.ofEpochMilli(millis)}" }
                }
            }
        }
        assertTrue((render until Instant.parse("2027-10-31T01:00:00Z").toEpochMilli() step minute).all {
            plan.windowOf("ending").holdsAt(plan.elapsedAt(it))
        })
    }

    // Without a new render the count starts over a day after it, and the document cannot tell: a past
    // window shows again, one open at its end hides at the wrap until its start comes round, and a card
    // valid now that ends beyond the day stays.
    @Test
    fun `past a day without a render the document repeats its day`() {
        val plan = plan(
            entry("meeting", from = now + hour, until = now + 2 * hour, order = 0),
            entry("evening", from = now + 10 * hour, until = now + 30 * hour, order = 1),
            entry("long", from = now - hour, until = now + 30 * hour, order = 2),
        )

        assertEquals(MINUTES_PER_DAY - 1, plan.elapsedAt(now + 24 * hour - minute))
        assertEquals(0, plan.elapsedAt(now + 24 * hour))
        assertEquals(HostWindow(600, null), plan.windowOf("evening"))
        assertTrue(plan.windowOf("long").isOpen)
        assertEquals("meeting", plan.firstAt(now + 90 * minute))
        assertEquals("evening", plan.firstAt(now + 24 * hour - minute))
        assertEquals("long", plan.firstAt(now + 24 * hour))
        assertEquals("meeting", plan.firstAt(now + 25 * hour + 30 * minute))
        assertEquals("long", plan.firstAt(now + 31 * hour))
        assertEquals("evening", plan.firstAt(now + 34 * hour))
        assertEquals("long", plan.firstAt(now + 72 * hour + 5 * hour))
    }

    @Test
    fun `the document's day ends at its 1440th minute`() {
        val plan = plan(
            entry("last-start", from = now + (MINUTES_PER_DAY - 1) * minute, until = null, order = 0),
            entry("next-day-start", from = now + MINUTES_PER_DAY * minute, until = null, order = 1),
            entry("last-end", from = now - hour, until = now + (MINUTES_PER_DAY - 1) * minute, order = 2),
            entry("day-end", from = now + hour, until = now + MINUTES_PER_DAY * minute, order = 3),
        )

        assertEquals(HostWindow(MINUTES_PER_DAY - 1, null), plan.windowOf("last-start"))
        assertTrue(plan.shown.none { it.card.scenarioId == "next-day-start" })
        assertEquals(HostWindow(null, MINUTES_PER_DAY - 1), plan.windowOf("last-end"))
        assertEquals(HostWindow(60, null), plan.windowOf("day-end"))
        assertEquals(3, plan.counted.size)
    }

    @Test
    fun `the minutes since the render run on past midnight`() {
        val render = LocalDateTime.parse("2027-01-10T23:50:30").atZone(zone).toInstant().toEpochMilli()
        val content = WatchContent(
            generatedAt = render,
            horizonEnd = render + 48 * hour,
            entries = listOf(entry("a", from = render + 20 * minute, until = render + 50 * minute)),
        )
        val plan = planWidget(content, render, zone = zone)

        assertEquals(23 * 60 + 50, plan.renderMinute)
        assertNull(plan.firstAt(render + 5 * minute))
        assertEquals("a", plan.firstAt(render + 30 * minute))
        assertNull(plan.firstAt(render + 55 * minute))
    }

    @Test
    fun `an entry valid now has no lower bound`() {
        val plan = plan(entry("a", from = now - hour, until = now + hour))

        assertNull(plan.shown.single().window.from)
        assertEquals(60, plan.shown.single().window.until)
    }

    @Test
    fun `nothing after an open entry can be first, but everything is counted`() {
        val plan = plan(
            entry("timed", from = now + hour, until = now + 2 * hour, order = 0),
            entry("static", from = 0L, until = null, order = 1),
            entry("other", from = 0L, until = null, order = 2),
            entry("later", from = now + hour, until = now + 2 * hour, order = 3),
        )

        assertEquals(listOf("timed", "static"), plan.shown.map { it.card.scenarioId })
        assertEquals(4, plan.counted.size)
    }

    // Ten meetings in the next day ahead of an entry that is always there: the cap keeps the soonest,
    // and between and after them the widget shows the static entry, never the empty face.
    @Test
    fun `the static entry stays the last candidate beyond the cap`() {
        val meetings = (0 until 10).map {
            entry("m$it", from = now + (2 * it + 1) * hour, until = now + (2 * it + 2) * hour, order = 9 - it)
        }
        val static = entry("static", 0L, null, order = 20)
        val plan = plan(*meetings.toTypedArray(), static)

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
        val plan = plan(
            entry("late-start", from = now + 2 * hour, until = now + 4 * hour, order = 0),
            entry("early-start", from = now + hour, until = now + 5 * hour, order = 1),
            entry("static", 0L, null, order = 2),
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
        val plan = plan(*entries.toTypedArray(), entry("static", 0L, null, order = 9)).fewer(2)

        assertEquals(listOf("e0", "e1", "static"), plan.shown.map { it.card.scenarioId })
    }

    @Test
    fun `ended, inside a single minute and past the horizon are left out`() {
        val plan = plan(
            entry("ended", from = now - 2 * hour, until = now - hour),
            entry("empty", from = now + hour + 10_000L, until = now + hour + 50_000L),
            entry("late", from = now + 72 * hour, until = now + 73 * hour),
        )

        assertTrue(plan.shown.isEmpty())
        assertTrue(plan.counted.isEmpty())
    }

    // The document counts the minutes of one day: what starts later waits for the next render, and an
    // end that far away is none.
    @Test
    fun `a start a day or more away waits for the next render and such an end never comes`() {
        val plan = plan(
            entry("tomorrow", from = now + 30 * hour, until = now + 31 * hour, order = 0),
            entry("until-tomorrow", from = now - hour, until = now + 30 * hour, order = 1),
        )

        assertEquals(listOf("until-tomorrow"), plan.shown.map { it.card.scenarioId })
        assertTrue(plan.shown.single().window.isOpen)
        assertEquals(1, plan.counted.size)
    }

    @Test
    fun `only a plan that switches by time reads the host's clock`() {
        assertFalse(plan(entry("static", 0L, null), entry("now", from = now - hour, until = now + 30 * hour)).timed)
        assertTrue(plan(entry("static", 0L, null), entry("soon", from = now + hour, until = null)).timed)
        assertTrue(plan(entry("ends", from = now - hour, until = now + hour)).timed)
    }

    private fun plan(vararg entries: WatchContentEntry): WidgetPlan = planWidget(
        WatchContent(generatedAt = now, horizonEnd = now + 48 * hour, entries = entries.toList()),
        now,
        zone = zone,
    )

    private fun content(at: Long, entries: List<WatchContentEntry>) =
        WatchContent(generatedAt = at, horizonEnd = at + 48 * hour, entries = entries)

    // Throughout the whole minute that starts at millis.
    private fun WatchContentEntry.validAt(millis: Long): Boolean =
        millis >= validFrom && millis + minute <= (validUntil ?: Long.MAX_VALUE)

    private fun WidgetPlan.windowOf(id: String): HostWindow = shown.single { it.card.scenarioId == id }.window

    private fun WidgetPlan.elapsedAt(millis: Long): Int {
        val time = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
        return hostElapsed(time.hour * 60 + time.minute, renderMinute)
    }

    private fun WidgetPlan.firstAt(millis: Long): String? =
        shown.firstOrNull { it.window.holdsAt(elapsedAt(millis)) }?.card?.scenarioId

    private fun samples(around: Long): List<Long> = ((around - 600_000L)..(around + 600_000L) step 250L).toList()

    private fun entry(id: String, from: Long, until: Long?, order: Int = 0) = WatchContentEntry(
        scenarioId = id,
        order = order,
        name = id,
        validFrom = from,
        validUntil = until,
        layout = WatchLayout.ICON_TEXT,
        items = listOf(WatchContentItem(index = 0, label = id, run = WatchRunClass.PHONE)),
    )
}
