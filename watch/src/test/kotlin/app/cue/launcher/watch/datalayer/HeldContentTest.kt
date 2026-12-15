package app.cue.launcher.watch.datalayer

import app.cue.launcher.wearcontract.WATCH_HORIZON_KEPT_MILLIS
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.shownHash
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class HeldContentTest {

    private val now = 1_797_000_000_000L
    private val hour = 3_600_000L

    @Test
    fun `the content request names what the store holds once the caught-up content is taken, while it keeps it`() {
        val stored = content(now, "a")
        val same = stored.copy(generatedAt = now + 60_000L, horizonEnd = stored.horizonEnd + 60_000L)
        val newer = content(now + 60_000L, "b")
        val older = content(now - hour, "c")

        assertEquals(stored.shownHash(), heldShownHashOf(stored, emptyList(), now))
        assertEquals(stored.shownHash(), heldShownHashOf(stored, listOf(same, older), now))
        assertEquals(newer.shownHash(), heldShownHashOf(stored, listOf(newer), now))
        assertEquals(newer.shownHash(), heldShownHashOf(null, listOf(older, newer), now))
        assertNull(heldShownHashOf(null, emptyList(), now))
        assertNull(heldShownHashOf(stored, emptyList(), stored.horizonEnd - WATCH_HORIZON_KEPT_MILLIS + 1)) {
            "a horizon less than a day and a half ahead asks for the content, which the store then takes"
        }
    }

    private fun content(at: Long, id: String) = WatchContent(
        generatedAt = at,
        horizonEnd = at + 48 * hour,
        entries = listOf(
            WatchContentEntry(scenarioId = id, order = 0, name = id, validFrom = 0L, layout = WatchLayout.ICON_TEXT),
        ),
    )
}
