package app.cue.launcher.system.ha

import java.util.concurrent.ConcurrentHashMap

// What discovery last answered about an instance, kept only for the Wi-Fi network it answered on.
// Without the location permission every Wi-Fi looks the same to the launcher, so the network's handle
// is what tells them apart: a "visible" from home carried to the next Wi-Fi would send the token to a
// cleartext home address there. It is the Wi-Fi's own handle, never the active network's, which an
// always-on VPN or mobile data next to an unvalidated Wi-Fi keeps across a change of Wi-Fi. No
// handle, nothing remembered.
// Under backOff, a run of "not visible" on the same Wi-Fi holds along absentMillis, one step per
// answer; an answer that comes while an earlier "not visible" still holds is a lookup that ran
// alongside it and takes no step.
internal class HaPresenceMemory(
    private val freshMillis: Long,
    private val absentMillis: List<Long> = emptyList(),
) {

    private val seen = ConcurrentHashMap<String, Seen>()

    fun remembered(uuid: String, wifi: Long?, nowMillis: Long): Boolean? = when {
        uuid.isBlank() -> false
        wifi == null -> null
        else -> seen[uuid]
            ?.takeIf { it.wifi == wifi && it.holds(nowMillis) }
            ?.visible
    }

    fun remember(uuid: String, wifi: Long?, visible: Boolean, nowMillis: Long, backOff: Boolean = false) {
        if (uuid.isBlank() || wifi == null) return
        seen.compute(uuid) { _, previous ->
            val here = previous?.takeIf { it.wifi == wifi }
            when {
                !visible && here != null && !here.visible && here.holds(nowMillis) -> here
                visible -> Seen(wifi, visible = true, nowMillis, freshMillis, misses = 0, shown = true)
                else -> {
                    val shown = here?.shown == true
                    val misses = if (backOff) (here?.misses ?: 0) + 1 else 0
                    val holdMillis = absentMillis.getOrNull(misses - 1) ?: absentMillis.lastOrNull()
                    val forMillis = holdMillis?.takeIf { backOff && !shown } ?: freshMillis
                    Seen(wifi, visible = false, nowMillis, forMillis, misses, shown)
                }
            }
        }
    }

    fun forget() = seen.clear()

    private fun Seen.holds(nowMillis: Long): Boolean = nowMillis - atMillis in 0..forMillis

    private data class Seen(
        val wifi: Long,
        val visible: Boolean,
        val atMillis: Long,
        val forMillis: Long,
        val misses: Int,
        val shown: Boolean,
    )
}
