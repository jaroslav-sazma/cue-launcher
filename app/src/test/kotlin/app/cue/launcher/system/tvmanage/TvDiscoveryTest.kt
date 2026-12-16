package app.cue.launcher.system.tvmanage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TvDiscoveryTest {

    @Test
    fun `an advertised TV is tried only with an address and a port that can exist`() {
        assertEquals(TvEndpoint("192.168.1.20", 41_234), discoveredEndpoint("192.168.1.20", 41_234))
        assertEquals(TvEndpoint("192.168.1.20", 65_535), discoveredEndpoint("192.168.1.20", 65_535))
        assertNull(discoveredEndpoint("192.168.1.20", 0))
        assertNull(discoveredEndpoint("192.168.1.20", 65_536))
        assertNull(discoveredEndpoint("192.168.1.20", -1))
        assertNull(discoveredEndpoint(null, 41_234))
    }
}
