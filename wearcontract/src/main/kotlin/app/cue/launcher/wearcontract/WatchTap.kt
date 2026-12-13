package app.cue.launcher.wearcontract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// A tap on the watch, sent on WearPaths.TAP to run the item on the phone, or on WearPaths.OPEN_TOKEN
// to ask for the link that runs it on the phone's screen. It names the item, never an action: the
// phone runs what its own scenario has there now, and only when that scenario shows now and its item
// at itemIndex still has the itemKey of the button the wearer tapped (WatchContentItem); otherwise
// it answers STALE. generatedAt carries no weight on the phone. confirmed says the wearer confirmed
// it on the watch, which stands in for the phone's fingerprint prompt, and only on WearPaths.TAP.
@Serializable
data class WatchTap(
    val protocolVersion: Int = WearProtocol.VERSION,
    val scenarioId: String,
    val itemIndex: Int,
    val generatedAt: Long,
    val confirmed: Boolean = false,
    val itemKey: String? = null,
)

@Serializable
data class WatchTapReply(
    val protocolVersion: Int = WearProtocol.VERSION,
    val result: WatchTapResult,
)

// token comes with OK alone: a single-use secret for WatchOpenLink, valid for a minute.
@Serializable
data class WatchOpenReply(
    val protocolVersion: Int = WearProtocol.VERSION,
    val result: WatchTapResult,
    val token: String? = null,
)

// What became of a tap, in the words the watch shows. A reply the watch cannot read counts as FAILED.
@Serializable
enum class WatchTapResult {
    @SerialName("ok")
    OK,

    // The scenario no longer shows on the watch, or the item is switched off or does not run that way.
    @SerialName("unavailable")
    UNAVAILABLE,

    // The item changed on the phone since the watch drew it: the watch fetches the content anew.
    @SerialName("stale")
    STALE,

    // A protected item came without the watch's confirmation.
    @SerialName("confirm")
    CONFIRM,

    // The item needs the phone's screen: the watch opens it there instead.
    @SerialName("phone_screen")
    PHONE_SCREEN,

    // The phone needs the user for it: a permission, the vault's password, a setting.
    @SerialName("open_phone")
    OPEN_PHONE,

    @SerialName("ha_not_configured")
    HA_NOT_CONFIGURED,

    @SerialName("ha_unreachable")
    HA_UNREACHABLE,

    @SerialName("ha_rejected")
    HA_REJECTED,

    @SerialName("ha_timeout")
    HA_TIMEOUT,

    @SerialName("mac_not_paired")
    MAC_NOT_PAIRED,

    @SerialName("mac_unreachable")
    MAC_UNREACHABLE,

    @SerialName("location_off")
    LOCATION_OFF,

    @SerialName("place_not_found")
    PLACE_NOT_FOUND,

    // No scenario waits for a remembered place, so none was taken.
    @SerialName("place_not_awaited")
    PLACE_NOT_AWAITED,

    @SerialName("missing")
    TARGET_MISSING,

    // Not finished in time: it may still have run.
    @SerialName("timeout")
    TIMEOUT,

    @SerialName("failed")
    FAILED,
}

// The link the phone's companion app opens on the phone for the watch, through RemoteActivityHelper:
// a BROWSABLE VIEW of cue://<applicationId>/watch/open?t=<token>. The host keeps a debug build's link
// from opening the release build beside it, and the other way round.
object WatchOpenLink {
    const val SCHEME = "cue"
    const val PATH = "/watch/open"
    const val TOKEN = "t"

    fun uri(applicationId: String, token: String): String = "$SCHEME://$applicationId$PATH?$TOKEN=$token"

    // The token of a link of exactly that form, or null: anything else does nothing.
    fun tokenOf(scheme: String?, host: String?, path: String?, query: String?): String? {
        val token = query?.takeIf { it.startsWith("$TOKEN=") }?.removePrefix("$TOKEN=")
        return token?.takeIf { scheme == SCHEME && !host.isNullOrEmpty() && path == PATH && it.matches(TOKEN_SHAPE) }
    }

    // 128 bits in URL-safe Base64 without padding.
    private val TOKEN_SHAPE = Regex("[A-Za-z0-9_-]{22}")
}
