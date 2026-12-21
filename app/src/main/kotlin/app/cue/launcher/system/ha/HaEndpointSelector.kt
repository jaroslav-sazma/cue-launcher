package app.cue.launcher.system.ha

import app.cue.launcher.data.ha.HaConfig
import app.cue.launcher.data.ha.HaEndpoint
import app.cue.launcher.data.ha.HaEndpointKind
import app.cue.launcher.data.ha.HaNetwork
import app.cue.launcher.data.ha.haHomeNetworkMatches
import app.cue.launcher.data.ha.normalizeHaUrl
import app.cue.launcher.engine.WallClock
import app.cue.launcher.engine.WifiState
import app.cue.launcher.system.WifiConditions
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.first

@SingleIn(AppScope::class)
@Inject
class HaEndpointSelector(
    private val wifiConditions: WifiConditions,
    private val discovery: HaDiscovery,
    private val clock: WallClock,
) {

    private val lastWorking = HaEndpointMemory(AWAY_AT_HOME_MILLIS)

    suspend fun network(): HaNetwork = wifiConditions.observe().first().wifi.toHaNetwork()

    suspend fun endpoints(config: HaConfig): List<HaEndpoint> = endpoints(config, network())

    suspend fun endpoints(config: HaConfig, network: HaNetwork): List<HaEndpoint> =
        route(config, network).endpoints

    suspend fun route(config: HaConfig, network: HaNetwork): HaRoute {
        val atHome = atHome(config, network)
        return HaRoute(atHome, lastWorking.order(config, network, atHome, clock.nowMillis()))
    }

    // A listed network answers without touching the radio; the paired instance answering on mDNS is
    // the fallback for a phone that never got the location permission. Both have to be on Wi-Fi —
    // on mobile data there is no local network to be at home on.
    suspend fun atHome(config: HaConfig, network: HaNetwork): Boolean = when {
        !network.connected -> false
        haHomeNetworkMatches(config.homeNetworks, network.ssid, network.bssid) -> true
        else -> config.isPaired && discovery.visible(
            uuid = config.instanceUuid,
            wifi = network.wifiHandle,
            awayAddress = normalizeHaUrl(config.urlExternal).isNotEmpty(),
        )
    }

    fun remember(network: HaNetwork, atHome: Boolean, kind: HaEndpointKind, triedFirst: HaEndpointKind) {
        lastWorking.remember(network, atHome, kind, triedFirst, clock.nowMillis())
    }

    fun invalidate() {
        lastWorking.forget()
        discovery.forget()
    }

    private companion object {
        const val AWAY_AT_HOME_MILLIS = 10 * 60_000L
    }
}

data class HaRoute(val atHome: Boolean, val endpoints: List<HaEndpoint>)

fun WifiState?.toHaNetwork(): HaNetwork = HaNetwork(
    connected = this?.connected == true,
    ssid = this?.ssid,
    bssid = this?.bssid,
    wifiHandle = this?.networkHandle,
)
