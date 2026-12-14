package app.cue.launcher.watch.widget

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WidgetRendersTest {

    private val now = 1_797_000_000_000L
    private val hour = 3_600_000L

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
}
