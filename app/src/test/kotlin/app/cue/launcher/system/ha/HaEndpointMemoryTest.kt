package app.cue.launcher.system.ha

import app.cue.launcher.data.ha.HaConfig
import app.cue.launcher.data.ha.HaEndpointKind
import app.cue.launcher.data.ha.HaNetwork
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// The selector's order is HaEndpointMemory.order with the atHome it computed; these follow the phone
// through the situations in which an address worked and check what is tried first afterwards.
class HaEndpointMemoryTest {

    private val memory = HaEndpointMemory(awayAtHomeMillis = AWAY_AT_HOME)

    private fun order(network: HaNetwork, atHome: Boolean, nowMillis: Long = 0, config: HaConfig = both) =
        memory.order(config, network, atHome, nowMillis).map { it.kind }

    // By default the attempt led with what the order said at that moment, as the gateway's does.
    private fun learn(
        network: HaNetwork,
        atHome: Boolean,
        kind: HaEndpointKind,
        nowMillis: Long,
        triedFirst: HaEndpointKind = order(network, atHome, nowMillis).first(),
    ) = memory.remember(network, atHome, kind, triedFirst, nowMillis)

    @Test
    fun `home, away and home again tries the home address first once back`() {
        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true))
        learn(WIFI_UNNAMED, atHome = true, HOME, nowMillis = 0)

        assertEquals(listOf(AWAY), order(MOBILE, atHome = false))
        learn(MOBILE, atHome = false, AWAY, nowMillis = 1_000)

        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true, nowMillis = 2_000))
    }

    @Test
    fun `away by a missed mDNS lookup, then home on the same Wi-Fi, tries the home address first`() {
        assertEquals(listOf(AWAY), order(WIFI_UNNAMED, atHome = false))
        learn(WIFI_UNNAMED, atHome = false, AWAY, nowMillis = 0)

        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true, nowMillis = 30_000))
    }

    @Test
    fun `an https home address that worked at home is not tried first away`() {
        learn(WIFI_UNNAMED, atHome = true, HOME, nowMillis = 0)

        assertEquals(listOf(AWAY, HOME), order(WIFI_UNNAMED, atHome = false, config = httpsHome))
        assertEquals(listOf(AWAY, HOME), order(MOBILE, atHome = false, config = httpsHome))
    }

    @Test
    fun `what worked away still leads away`() {
        learn(MOBILE, atHome = false, HOME, nowMillis = 0, triedFirst = AWAY)

        assertEquals(listOf(HOME, AWAY), order(MOBILE, atHome = false, nowMillis = DAY, config = httpsHome))
    }

    @Test
    fun `a home that only the away address reaches keeps it, also after a trip away`() {
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 0)
        learn(MOBILE, atHome = false, AWAY, nowMillis = 1_000)

        assertEquals(listOf(AWAY, HOME), order(WIFI_UNNAMED, atHome = true, nowMillis = 2_000))
    }

    @Test
    fun `an away address learnt at home gives way to the home address after its time`() {
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 0)

        assertEquals(listOf(AWAY, HOME), order(WIFI_UNNAMED, atHome = true, nowMillis = AWAY_AT_HOME))
        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true, nowMillis = AWAY_AT_HOME + 1))
    }

    @Test
    fun `using the away address at home does not put off trying the home one again`() {
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 0)
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = AWAY_AT_HOME / 2)
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = AWAY_AT_HOME)

        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true, nowMillis = AWAY_AT_HOME + 1))
    }

    @Test
    fun `an away answer to a route from before the expiry does not renew it`() {
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 0)
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = AWAY_AT_HOME + 1, triedFirst = AWAY)

        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true, nowMillis = AWAY_AT_HOME + 1))
    }

    @Test
    fun `an away address answering after the home one failed again counts from then`() {
        val again = AWAY_AT_HOME + 1
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 0)
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = again, triedFirst = HOME)

        assertEquals(listOf(AWAY, HOME), order(WIFI_UNNAMED, atHome = true, nowMillis = again + AWAY_AT_HOME))
        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true, nowMillis = again + AWAY_AT_HOME + 1))
    }

    @Test
    fun `the home address working again at home replaces the away one`() {
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 0)
        learn(WIFI_UNNAMED, atHome = true, HOME, nowMillis = AWAY_AT_HOME + 1)
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = AWAY_AT_HOME + 2)

        assertEquals(listOf(AWAY, HOME), order(WIFI_UNNAMED, atHome = true, nowMillis = 2 * AWAY_AT_HOME))
    }

    @Test
    fun `an away address learnt at home under a clock that went back is not trusted`() {
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 5_000)

        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true, nowMillis = 4_000))
    }

    @Test
    fun `named networks are kept apart`() {
        learn(COTTAGE, atHome = true, AWAY, nowMillis = 0)

        assertEquals(listOf(AWAY, HOME), order(COTTAGE, atHome = true))
        assertEquals(listOf(HOME, AWAY), order(FLAT, atHome = true))
    }

    @Test
    fun `forgetting clears every network`() {
        learn(WIFI_UNNAMED, atHome = true, AWAY, nowMillis = 0)
        learn(MOBILE, atHome = false, HOME, nowMillis = 0, triedFirst = AWAY)

        memory.forget()

        assertEquals(listOf(HOME, AWAY), order(WIFI_UNNAMED, atHome = true))
        assertEquals(listOf(AWAY, HOME), order(MOBILE, atHome = false, config = httpsHome))
    }

    private companion object {
        const val AWAY_AT_HOME = 600_000L
        const val DAY = 86_400_000L

        val HOME = HaEndpointKind.HOME
        val AWAY = HaEndpointKind.AWAY

        val both = HaConfig(
            urlInternal = "http://192.168.1.10:8123",
            urlExternal = "https://example.ui.nabu.casa",
            token = "token",
        )
        val httpsHome = both.copy(urlInternal = "https://ha.example.org")

        val WIFI_UNNAMED = HaNetwork(connected = true, wifiHandle = 100L)
        val MOBILE = HaNetwork()
        val COTTAGE = HaNetwork(connected = true, ssid = "Chata", wifiHandle = 200L)
        val FLAT = HaNetwork(connected = true, ssid = "Byt", wifiHandle = 300L)
    }
}
