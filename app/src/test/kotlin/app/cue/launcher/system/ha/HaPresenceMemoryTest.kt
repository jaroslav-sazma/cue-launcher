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

    private val patient = HaPresenceMemory(freshMillis = 30_000, absentMillis = ABSENT)

    // Each lookup is made the moment the previous answer stopped holding, as the selector would.
    private fun assertMisses(wifi: Long, startMillis: Long, backOff: Boolean, holds: List<Long>) {
        var now = startMillis
        for (hold in holds) {
            patient.remember(UUID, wifi, visible = false, nowMillis = now, backOff = backOff)
            assertEquals(false, patient.remembered(UUID, wifi, now + hold), "held for $hold")
            assertNull(patient.remembered(UUID, wifi, now + hold + 1), "held no longer than $hold")
            now += hold + 1
        }
    }

    @Test
    fun `not visible again and again on the same Wi-Fi holds longer each time, up to a cap`() {
        assertMisses(CAFE, startMillis = 1_000, backOff = true, holds = ABSENT + 300_000L)
    }

    @Test
    fun `without an away address a not visible holds the half minute only`() {
        assertMisses(CAFE, startMillis = 1_000, backOff = false, holds = List(ABSENT.size + 1) { 30_000L })
    }

    @Test
    fun `a not visible without an away address takes no step for when one is filled in`() {
        assertMisses(CAFE, startMillis = 1_000, backOff = false, holds = List(3) { 30_000L })

        assertMisses(CAFE, startMillis = 1_000 + 3 * 30_001L, backOff = true, holds = ABSENT)
    }

    @Test
    fun `once the instance was seen on this Wi-Fi a not visible holds the half minute only`() {
        patient.remember(UUID, HOME, visible = true, nowMillis = 1_000)

        assertMisses(HOME, startMillis = 40_000, backOff = true, holds = List(ABSENT.size + 1) { 30_000L })
    }

    @Test
    fun `seen on another Wi-Fi does not stop the hold from growing here`() {
        patient.remember(UUID, HOME, visible = true, nowMillis = 1_000)

        assertMisses(CAFE, startMillis = 2_000, backOff = true, holds = ABSENT + 300_000L)
    }

    @Test
    fun `a new Wi-Fi connection starts the hold over`() {
        assertMisses(CAFE, startMillis = 1_000, backOff = true, holds = ABSENT)

        assertMisses(HOME, startMillis = DAY, backOff = true, holds = ABSENT)
    }

    @Test
    fun `a visible holds the half minute whatever came before it`() {
        assertMisses(CAFE, startMillis = 1_000, backOff = true, holds = ABSENT)

        patient.remember(UUID, CAFE, visible = true, nowMillis = DAY, backOff = true)

        assertEquals(true, patient.remembered(UUID, CAFE, nowMillis = DAY + 30_000))
        assertNull(patient.remembered(UUID, CAFE, nowMillis = DAY + 30_001))
    }

    @Test
    fun `a lookup that ran alongside another takes no step`() {
        patient.remember(UUID, CAFE, visible = false, nowMillis = 1_000, backOff = true)
        patient.remember(UUID, CAFE, visible = false, nowMillis = 1_500, backOff = true)
        patient.remember(UUID, CAFE, visible = false, nowMillis = 31_001, backOff = true)

        assertEquals(false, patient.remembered(UUID, CAFE, nowMillis = 61_001))
        assertNull(patient.remembered(UUID, CAFE, nowMillis = 61_002))
    }

    private companion object {
        val ABSENT = listOf(30_000L, 30_000L, 60_000L, 120_000L, 300_000L)
        const val DAY = 86_400_000L
        const val UUID = "0123abcd"
        const val HOME = 100L
        const val CAFE = 200L
    }
}
