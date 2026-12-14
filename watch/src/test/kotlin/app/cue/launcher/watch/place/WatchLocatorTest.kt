package app.cue.launcher.watch.place

import android.location.LocationManager
import app.cue.launcher.wearcontract.FixOutcome
import app.cue.launcher.wearcontract.FixReading
import app.cue.launcher.wearcontract.WatchFix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WatchLocatorTest {

    private val now = 1_000_000L
    private val elapsedNow = 50_000L

    private fun found(accuracy: Float, takenAt: Long) =
        FixOutcome.Found(FixReading(50.08, 14.42, accuracyMeters = accuracy, elapsedRealtimeMillis = takenAt))

    @Test
    fun `a found fix is stamped by the watch's clock less its age`() {
        assertEquals(
            WatchLocation.Found(WatchFix(50.08, 14.42, accuracyMeters = 9f, fixedAt = now - 3_000L)),
            locationOf(found(9f, takenAt = elapsedNow - 3_000L), elapsedNow, now),
        )
        assertEquals(
            WatchLocation.Found(WatchFix(50.08, 14.42, accuracyMeters = 40f, fixedAt = now)),
            locationOf(found(40f, takenAt = elapsedNow + 5L), elapsedNow, now),
        )
    }

    @Test
    fun `a search that found only a rough fix, or none, sends nothing`() {
        assertEquals(WatchLocation.Imprecise(120), locationOf(FixOutcome.Imprecise(120), elapsedNow, now))
        assertEquals(WatchLocation.NotFound, locationOf(FixOutcome.NotFound, elapsedNow, now))
    }

    @Test
    fun `the fused provider and the satellites are both asked, and a watch with neither finds nothing`() {
        assertEquals(
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER),
            locationProvidersOf { true },
        )
        assertEquals(listOf(LocationManager.GPS_PROVIDER), locationProvidersOf { it == LocationManager.GPS_PROVIDER })
        assertEquals(emptyList<String>(), locationProvidersOf { false })
    }
}
