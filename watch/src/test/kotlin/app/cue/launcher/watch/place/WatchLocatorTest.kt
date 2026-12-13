package app.cue.launcher.watch.place

import android.location.LocationManager
import app.cue.launcher.wearcontract.WatchFix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WatchLocatorTest {

    private val now = 1_000_000L

    private fun at(accuracyMeters: Float?, ageMillis: Long) =
        locationOf(50.08, 14.42, accuracyMeters = accuracyMeters, ageMillis = ageMillis, now = now)

    private fun found(accuracyMeters: Float?, fixedAt: Long) =
        WatchLocation.Found(WatchFix(50.08, 14.42, accuracyMeters = accuracyMeters, fixedAt = fixedAt))

    @Test
    fun `a fresh precise fix is stamped by the watch's clock less its age`() {
        assertEquals(found(9f, now - 3_000L), at(9f, ageMillis = 3_000L))
        assertEquals(found(150f, now), at(150f, ageMillis = -5L))
    }

    @Test
    fun `a fix too rough to find the car by, or not saying how rough, is refused, and a held old one is none`() {
        assertEquals(WatchLocation.Imprecise, at(151f, ageMillis = 0L))
        assertEquals(WatchLocation.Imprecise, at(null, ageMillis = 0L))
        assertEquals(WatchLocation.Imprecise, at(3_000f, ageMillis = 0L))
        assertEquals(WatchLocation.NotFound, at(5f, ageMillis = 120_001L))
    }

    @Test
    fun `the fused provider is taken first, the satellites without it, and a watch with neither finds nothing`() {
        assertEquals(LocationManager.FUSED_PROVIDER, locationProviderOf { true })
        assertEquals(LocationManager.GPS_PROVIDER, locationProviderOf { it == LocationManager.GPS_PROVIDER })
        assertNull(locationProviderOf { false })
    }
}
