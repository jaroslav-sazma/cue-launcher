package app.cue.launcher.system.ha

import app.cue.launcher.data.ha.HaConfig
import app.cue.launcher.data.ha.HaEndpoint
import app.cue.launcher.data.ha.HaEndpointKind
import app.cue.launcher.data.ha.HaNetwork
import app.cue.launcher.data.ha.haEndpointOrder
import app.cue.launcher.data.ha.haNetworkKey
import java.util.concurrent.ConcurrentHashMap

// Which address last worked counts only for the situation it worked in, at home or away: an away
// address that answered because the home one was never tried must not outrank it on coming home.
// An away address that worked at home is given up awayAtHomeMillis after it was learnt — not after
// its last success, or a phone in use would never try the home address again — so a moment the home
// address did not answer does not send every call through the internet until the process ends.
internal class HaEndpointMemory(private val awayAtHomeMillis: Long) {

    private val lastWorking = ConcurrentHashMap<Key, Learnt>()

    fun order(config: HaConfig, network: HaNetwork, atHome: Boolean, nowMillis: Long): List<HaEndpoint> =
        haEndpointOrder(config, atHome, remembered(network, atHome, nowMillis))

    private fun remembered(network: HaNetwork, atHome: Boolean, nowMillis: Long): HaEndpointKind? =
        lastWorking[Key(haNetworkKey(network), atHome)]?.takeIf { it.holds(atHome, nowMillis) }?.kind

    // An entry that ran out is renewed only by an attempt that tried the other address first: one
    // that led with the same kind had its route from before the expiry and never gave home a turn.
    fun remember(
        network: HaNetwork,
        atHome: Boolean,
        kind: HaEndpointKind,
        triedFirst: HaEndpointKind,
        nowMillis: Long,
    ) {
        lastWorking.compute(Key(haNetworkKey(network), atHome)) { _, learnt ->
            learnt?.takeIf { it.kind == kind && (it.holds(atHome, nowMillis) || triedFirst == kind) }
                ?: Learnt(kind, nowMillis)
        }
    }

    fun forget() = lastWorking.clear()

    private fun Learnt.holds(atHome: Boolean, nowMillis: Long): Boolean =
        !atHome || kind != HaEndpointKind.AWAY || nowMillis - atMillis in 0..awayAtHomeMillis

    private data class Key(val network: String?, val atHome: Boolean)

    private data class Learnt(val kind: HaEndpointKind, val atMillis: Long)
}
