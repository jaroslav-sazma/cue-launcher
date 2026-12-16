package app.cue.launcher.system.ha

import app.cue.launcher.engine.WifiState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class HaPresenceMemoryTest {

    private val memory = HaPresenceMemory(freshMillis = 30_000)

    @Test
    fun `an answer is reused on the Wi-Fi it came from while it is fresh`() {
        memory.remember(UUID, HOME, visible = true, nowMillis = 1_000)

        assertEquals(true, memory.remembered(UUID, HOME, nowMillis = 31_000))
        assertNull(memory.remembered(UUID, HOME, nowMillis = 31_001))
    }

    @Test
    fun `an answer from home is never reused on another Wi-Fi`() {
        memory.remember(UUID, HOME, visible = true, nowMillis = 1_000)

        assertNull(memory.remembered(UUID, CAFE, nowMillis = 2_000))
    }

    @Test
    fun `without a Wi-Fi handle nothing is remembered or reused`() {
        memory.remember(UUID, null, visible = true, nowMillis = 1_000)
        assertNull(memory.remembered(UUID, HOME, nowMillis = 2_000))

        memory.remember(UUID, HOME, visible = true, nowMillis = 1_000)
        assertNull(memory.remembered(UUID, null, nowMillis = 2_000))
    }

    @Test
    fun `an answer from a clock that went back is not trusted`() {
        memory.remember(UUID, HOME, visible = true, nowMillis = 5_000)

        assertNull(memory.remembered(UUID, HOME, nowMillis = 4_000))
    }

    @Test
    fun `an instance without a uuid is never visible`() {
        memory.remember("", HOME, visible = true, nowMillis = 1_000)

        assertEquals(false, memory.remembered("", HOME, nowMillis = 1_000))
    }

    @Test
    fun `forgetting clears every answer`() {
        memory.remember(UUID, HOME, visible = true, nowMillis = 1_000)

        memory.forget()

        assertNull(memory.remembered(UUID, HOME, nowMillis = 1_000))
    }

    @Test
    fun `the Wi-Fi handle is what the Home Assistant network carries`() {
        val wifi = WifiState(connected = true, ssid = "Doma", networkHandle = HOME)

        assertEquals(HOME, wifi.toHaNetwork().wifiHandle)
        assertNull(WifiState(connected = true).toHaNetwork().wifiHandle)
        assertNull(null.toHaNetwork().wifiHandle)
    }

    private companion object {
        const val UUID = "0123abcd"
        const val HOME = 100L
        const val CAFE = 200L
    }
}
