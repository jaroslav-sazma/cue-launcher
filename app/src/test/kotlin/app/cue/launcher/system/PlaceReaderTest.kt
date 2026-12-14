package app.cue.launcher.system

import android.location.LocationManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PlaceReaderTest {

    @Test
    fun `the fused provider and the satellites are both asked, and a device with neither finds nothing`() {
        assertEquals(
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER),
            locationProvidersOf { true },
        )
        assertEquals(listOf(LocationManager.GPS_PROVIDER), locationProvidersOf { it == LocationManager.GPS_PROVIDER })
        assertEquals(emptyList<String>(), locationProvidersOf { it == LocationManager.NETWORK_PROVIDER })
    }
}
