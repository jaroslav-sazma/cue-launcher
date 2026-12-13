package app.cue.launcher.system

import android.location.LocationManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PlaceReaderTest {

    @Test
    fun `the fused provider is taken first, the satellites without it, and a device with neither finds nothing`() {
        assertEquals(LocationManager.FUSED_PROVIDER, locationProviderOf { true })
        assertEquals(LocationManager.GPS_PROVIDER, locationProviderOf { it == LocationManager.GPS_PROVIDER })
        assertNull(locationProviderOf { it == LocationManager.NETWORK_PROVIDER })
    }
}
