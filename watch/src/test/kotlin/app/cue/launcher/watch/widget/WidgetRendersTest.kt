package app.cue.launcher.watch.widget

import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchLayout
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WidgetRendersTest {

    private val now = 1_797_000_000_000L
    private val hour = 3_600_000L

    private fun content(validFrom: Long, validUntil: Long? = null) = WatchContent(
        generatedAt = now,
        horizonEnd = now + 48 * hour,
        entries = listOf(
            WatchContentEntry(
                scenarioId = "s",
                order = 0,
                name = "A",
                validFrom = validFrom,
                validUntil = validUntil,
                layout = WatchLayout.ICON_TEXT,
            ),
        ),
    )

    @Test
    fun `a render half a day old or more is stale`() {
        assertFalse(renderStale(now - 12 * hour + 1, now))
        assertTrue(renderStale(now - 12 * hour, now))
        assertTrue(renderStale(now - 30 * hour, now))
    }

    @Test
    fun `a render after a clock set back is stale, and none on record is not`() {
        assertTrue(renderStale(now + 1, now))
        assertFalse(renderStale(0L, now))
    }

    @Test
    fun `any content redraws a render half a day old, kept or not`() {
        assertTrue(widgetBehind(now - 12 * hour, null, now))
        assertTrue(widgetBehind(now - 12 * hour, content(now - hour), now))
        assertFalse(widgetBehind(now - 11 * hour, content(now - hour), now))
    }

    @Test
    fun `a start or an end past the document's day redraws a recent render`() {
        val renderedAt = now - 6 * hour
        val documentEnd = renderedAt + 24 * hour

        assertTrue(widgetBehind(renderedAt, content(documentEnd + hour), now)) { "a start the document cannot hold" }
        assertTrue(widgetBehind(renderedAt, content(now - hour, documentEnd), now)) { "an end at the day's end" }
        assertFalse(widgetBehind(renderedAt, content(documentEnd - 1, now + 25 * hour), now)) {
            "a start inside the day, its end only past the widget's day from now"
        }
        assertFalse(widgetBehind(renderedAt, content(now + 30 * hour), now)) { "past the widget's day from now too" }
        assertFalse(widgetBehind(0L, content(documentEnd + hour), now)) { "no render on record" }
    }

    @Test
    fun `the document's day starts at the render's minute`() {
        val renderedAt = now - 6 * hour + 59_000L
        val minuteEnd = now - 6 * hour + 24 * hour

        assertTrue(widgetBehind(renderedAt, content(minuteEnd + 1_000L), now))
    }
}
