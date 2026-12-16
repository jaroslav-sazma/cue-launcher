package app.cue.launcher.system.ha

import java.util.concurrent.ConcurrentHashMap

// What discovery last answered about an instance, kept only for the Wi-Fi network it answered on.
// Without the location permission every Wi-Fi looks the same to the launcher, so the network's handle
// is what tells them apart: a "visible" from home carried to the next Wi-Fi would send the token to a
// cleartext home address there. It is the Wi-Fi's own handle, never the active network's, which an
// always-on VPN or mobile data next to an unvalidated Wi-Fi keeps across a change of Wi-Fi. No
// handle, nothing remembered.
internal class HaPresenceMemory(private val freshMillis: Long) {

    private val seen = ConcurrentHashMap<String, Seen>()

    fun remembered(uuid: String, wifi: Long?, nowMillis: Long): Boolean? = when {
        uuid.isBlank() -> false
        wifi == null -> null
        else -> seen[uuid]
            ?.takeIf { it.wifi == wifi && nowMillis - it.atMillis in 0..freshMillis }
            ?.visible
    }

    fun remember(uuid: String, wifi: Long?, visible: Boolean, nowMillis: Long) {
        if (uuid.isBlank() || wifi == null) return
        seen[uuid] = Seen(wifi, visible, nowMillis)
    }

    fun forget() = seen.clear()

    private data class Seen(val wifi: Long, val visible: Boolean, val atMillis: Long)
}
