package app.cue.launcher.wearcontract

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchShownTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun entry(
        validFrom: Long,
        validUntil: Long? = null,
        order: Int = 0,
        name: String = "A",
        items: List<WatchContentItem> = listOf(item("gate")),
    ) = WatchContentEntry(
        scenarioId = "s$order",
        order = order,
        name = name,
        validFrom = validFrom,
        validUntil = validUntil,
        layout = WatchLayout.ICON_TEXT,
        items = items,
    )

    private fun item(glyph: String) = WatchContentItem(0, "Go", glyphs = listOf(glyph), run = WatchRunClass.PHONE)

    private fun content(at: Long, vararg entries: WatchContentEntry) =
        WatchContent(generatedAt = at, horizonEnd = at + 48 * hour, entries = entries.toList())

    private fun throughout(at: Long) =
        content(at, entry(validFrom = at - WATCH_REPLAY_LOOKBACK_MILLIS, validUntil = at + 48 * hour))

    @Test
    fun `a state that holds throughout shows the same, though its start and end moved with the projection`() {
        val later = now + 10 * minute

        assertTrue(throughout(now).showsSameAs(throughout(later)))
        assertEquals(throughout(now).shownForm(), throughout(later).shownForm())
    }

    @Test
    fun `a start that only passed now, and a window, stay what they are`() {
        val later = now + 10 * minute
        fun window(at: Long) = content(at, entry(validFrom = now + 5 * minute, validUntil = now + hour))

        assertTrue(window(now).showsSameAs(window(later)))
        assertFalse(window(now).showsSameAs(content(later, entry(validFrom = later, validUntil = now + hour))))
        val startedNow = content(now, entry(validFrom = now - hour, validUntil = now + 48 * hour))
        assertFalse(throughout(now).showsSameAs(startedNow))
    }

    @Test
    fun `anything else of the content tells two projections apart`() {
        val renamed = throughout(now).let { it.copy(entries = it.entries.map { e -> e.copy(name = "B") }) }
        val older = throughout(now).copy(protocolVersion = WearProtocol.VERSION - 1)

        assertFalse(throughout(now).showsSameAs(renamed))
        assertFalse(throughout(now).showsSameAs(older))
    }

    @Test
    fun `the shown hash is the shown form's, alike for both sides of a moved projection`() {
        val later = now + 10 * minute
        val renamed = throughout(now).let { it.copy(entries = it.entries.map { e -> e.copy(name = "B") }) }

        assertEquals(throughout(now).shownHash(), throughout(later).shownHash())
        assertNotEquals(throughout(now).shownHash(), renamed.shownHash())
        assertEquals(64, throughout(now).shownHash().length)
    }

    @Test
    fun `the phone puts a moved horizon again only once a watch would take it, its clock off by the margin`() {
        val horizon = now + 48 * hour
        val due = horizon - WATCH_HORIZON_KEPT_MILLIS + WATCH_CLOCK_MARGIN_MILLIS

        assertFalse(horizonRefreshDue(horizon, due - minute))
        assertTrue(horizonRefreshDue(horizon, due))
        assertTrue(keepsStoredHorizon(horizon, due - 24 * hour))
        listOf(due, due - WATCH_CLOCK_MARGIN_MILLIS + 1, due + WATCH_CLOCK_MARGIN_MILLIS).forEach { watchNow ->
            assertFalse(keepsStoredHorizon(horizon, watchNow)) { "$watchNow" }
        }
    }

    @Test
    fun `the phone's refresh moves the horizon on by a whole refresh, taken by a watch whose clock is far behind`() {
        val horizon = now + 48 * hour
        val due = horizon - WATCH_HORIZON_KEPT_MILLIS + WATCH_CLOCK_MARGIN_MILLIS
        val refreshed = due + 48 * hour

        assertEquals(WIDGET_DAY_MILLIS / 2, WATCH_HORIZON_REFRESH_MILLIS)
        assertTrue(refreshed - horizon >= WATCH_HORIZON_REFRESH_MILLIS)
        assertTrue(due - now <= WIDGET_DAY_MILLIS / 2 + WATCH_CLOCK_MARGIN_MILLIS) { "well before a day without a put" }
        listOf(hour, 6 * hour, 12 * hour).forEach { behind ->
            assertTrue(keepsStoredHorizon(horizon, due - behind)) { "by its own clock alone, $behind behind" }
            assertFalse(keepsStoredHorizon(horizon, due - behind, refreshed)) { "$behind behind" }
        }
        assertTrue(keepsStoredHorizon(horizon, now + hour, horizon + WATCH_HORIZON_REFRESH_MILLIS - 1))
        assertFalse(keepsStoredHorizon(horizon, now, horizon - 1)) { "a horizon moved back" }
    }

    @Test
    fun `the widget's signature holds what it draws for the day ahead and nothing of the moment`() {
        val signature = throughout(now).widgetSignature(now)
        val line = signature.single()

        assertEquals(WidgetLine(0, "A", WatchSemantic.UNSPECIFIED, listOf("gate"), false, null, null), line)
        assertEquals(signature, throughout(now + 10 * minute).widgetSignature(now + 10 * minute))
    }

    @Test
    fun `an entry past the day or over is not in it, a window within it is`() {
        val tomorrow = entry(validFrom = now + 25 * hour, order = 1)
        val over = entry(validFrom = now - 2 * hour, validUntil = now - hour, order = 2)
        val soon = entry(validFrom = now + 2 * hour, validUntil = now + 3 * hour, order = 3)

        val lines = content(now, tomorrow, over, soon).widgetSignature(now)

        assertEquals(listOf(3), lines.map { it.order })
        assertEquals(now + 2 * hour to now + 3 * hour, lines.single().from to lines.single().until)
    }

    @Test
    fun `a name, a glyph or a place to walk to that changes is a change, a later item's is not`() {
        val base = content(now, entry(validFrom = 0L))
        fun with(entry: WatchContentEntry) = content(now, entry).widgetSignature(now)
        val second = WatchContentItem(1, "Other", glyphs = listOf("lamp"), run = WatchRunClass.PHONE)
        val walk = WatchContentItem(
            1, "Walk", run = WatchRunClass.TRY_WATCH, open = WatchOpenHint(walkUri = "google.navigation:q=1,2&mode=w"),
        )

        assertNotEquals(base.widgetSignature(now), with(entry(validFrom = 0L, name = "B")))
        assertNotEquals(base.widgetSignature(now), with(entry(validFrom = 0L, items = listOf(item("door")))))
        assertEquals(base.widgetSignature(now), with(entry(validFrom = 0L, items = base.entries[0].items + second)))
        assertTrue(with(entry(validFrom = 0L, items = base.entries[0].items + walk)).single().walks == true)
    }

    @Test
    fun `past the detail window only when an entry holds counts`() {
        val later = entry(validFrom = now + 2 * hour, validUntil = now + 3 * hour)

        val line = content(now, later).widgetSignature(now, detailWithin = 30 * minute).single()

        assertNull(line.name)
        assertNull(line.glyphs)
        assertEquals(now + 2 * hour, line.from)
    }
}
