package app.cue.launcher.system.watch

import app.cue.launcher.engine.WATCH_HORIZON_MILLIS
import app.cue.launcher.engine.watchReplayStart
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.widgetSignature
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchUrgencyTest {

    private val now = 1_797_000_000_000L
    private val hour = 3_600_000L
    private val minute = 60_000L

    private val earlier = now - hour
    private val base = WatchContent(
        generatedAt = earlier,
        horizonEnd = earlier + WATCH_HORIZON_MILLIS,
        entries = listOf(
            card(0, watchReplayStart(earlier), until = earlier + WATCH_HORIZON_MILLIS),
            card(1, now + 2 * hour, until = now + 3 * hour),
            card(2, now - 30 * minute, until = now + 20 * hour),
        ),
    )
    private val throughout = card(0, watchReplayStart(now), until = now + WATCH_HORIZON_MILLIS)
    private val later = base.entries[1]
    private val running = base.entries[2]

    @Test
    fun `the same plan, measured afresh, is drawn alike, and so are a card's text and a later card's looks`() {
        assertTrue(WatchUrgency.drawsAlike(base, at(throughout, later, running)))
        assertTrue(WatchUrgency.drawsAlike(base, at(throughout.copy(text = "New"), later, running)))
        assertTrue(WatchUrgency.drawsAlike(base, at(throughout, later.copy(name = "Later"), running)))
    }

    @Test
    fun `a name soon, a card gone, a card added within the plan or a window that moved is drawn anew`() {
        val added = card(3, now + 40 * hour, until = now + 41 * hour)

        assertFalse(WatchUrgency.drawsAlike(base, at(throughout.copy(name = "First"), later, running)))
        assertFalse(WatchUrgency.drawsAlike(base, at(throughout, running)))
        assertFalse(WatchUrgency.drawsAlike(base, at(throughout, later, running, added)))
        assertFalse(WatchUrgency.drawsAlike(base, at(throughout, later.copy(validFrom = now + 20 * minute), running)))
    }

    @Test
    fun `the phone keeps only what the widget draws, which tells apart what the whole content does`() {
        val walk = WatchContentItem(
            index = 0,
            label = "Walk",
            itemKey = "key",
            glyphs = listOf("walk"),
            run = WatchRunClass.TRY_WATCH,
            open = WatchOpenHint(packageName = "maps", uri = "geo:50.08,14.42", walkUri = "google.navigation:q=50.08"),
        )
        val content = at(card(0, now - hour, until = now + hour).copy(text = "Parked", items = listOf(walk)))

        val text = WatchUrgency.encodedDrawn(content)

        listOf("Parked", "Walk", "key", "50.08", "maps").forEach { assertFalse(it in text) { "$it in $text" } }
        assertTrue(WatchUrgency.drawsAlike(WatchUrgency.drawnPart(content), content))
        assertEquals(WatchUrgency.drawnPart(content).widgetSignature(now), content.widgetSignature(now))
        assertTrue(WatchUrgency.drawsAnew(content, null))
        assertTrue(WatchUrgency.drawsAnew(content, WatchPut("h", now)))
        assertFalse(WatchUrgency.drawsAnew(content, WatchPut("h", now, drawn = text)))
    }

    private fun at(vararg entries: WatchContentEntry) =
        WatchContent(generatedAt = now, horizonEnd = now + WATCH_HORIZON_MILLIS, entries = entries.toList())

    private fun card(order: Int, from: Long, until: Long?) = WatchContentEntry(
        scenarioId = "s$order",
        order = order,
        name = "S",
        validFrom = from,
        validUntil = until,
        layout = WatchLayout.TEXT_ONLY,
    )
}
