package app.cue.launcher.wearcontract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The whole of what the watch shows, put by the phone as the data of one DataItem at
// WearPaths.CONTENT and returned as the answer to WearPaths.CONTENT_REQUEST. The phone evaluates;
// the watch only picks, at the moment it draws, the entries valid then, in their order. An entry is
// valid from validFrom up to, not including, validUntil; a null validUntil lasts until the next
// content. Nothing scheduled is known past horizonEnd.
@Serializable
data class WatchContent(
    val protocolVersion: Int = WearProtocol.VERSION,
    val generatedAt: Long,
    val horizonEnd: Long,
    val entries: List<WatchContentEntry> = emptyList(),
)

@Serializable
data class WatchContentEntry(
    val scenarioId: String,
    val order: Int,
    val name: String,
    val isStatic: Boolean = false,
    val validFrom: Long,
    val validUntil: Long? = null,
    val layout: WatchLayout,
    val text: String? = null,
    val text2: String? = null,
    val semantic: WatchSemantic = WatchSemantic.UNSPECIFIED,
    val progress: WatchProgress? = null,
    val items: List<WatchContentItem> = emptyList(),

    // A Home Assistant state shows in a text, a label or on an item: the content holds the neutral
    // glyph and a dash in its place, and the watch app asks for the state on WearPaths.HA_STATES
    // while it shows the entry.
    val haLive: Boolean = false,
) {
    fun isValidAt(at: Long): Boolean = at >= validFrom && (validUntil == null || at < validUntil)
}

// A tap sends WatchTap with the scenario, this index and itemKey; the phone runs the actions its own
// scenario has there, never anything the watch would name, and only while its own key for the item
// is still this one.
@Serializable
data class WatchContentItem(
    val index: Int,
    val label: String? = null,

    // The item as the phone made it, opaque to the watch, which only sends it back with a tap.
    val itemKey: String? = null,

    // Material Design Icons names, best first: the watch draws the first one it has.
    val glyphs: List<String> = emptyList(),

    // An app's icon instead of a glyph, by the package the phone would open.
    val appPackage: String? = null,
    val enabled: Boolean = true,

    // Asks for a confirming gesture on the watch before the tap is sent.
    val protected: Boolean = false,
    val run: WatchRunClass,
    val open: WatchOpenHint? = null,

    // Only for a button whose one action is the Mac's lock: the state it shows, null when unknown.
    val macLocked: Boolean? = null,

    // The item remembers the place: the watch reads its own location and sends it on
    // WearPaths.PLACE. run stays PHONE_SCREEN, which is what a watch that does not know this does.
    val readsPlace: Boolean = false,

    // The glyph Home Assistant draws for the item changes with a state the watch app asks for, so
    // glyphs holds only the neutral one: the app shows a placeholder until the phone answers. The
    // widget draws glyphs as they are.
    val glyphFromState: Boolean = false,

    // The watch app shows the entity's state under the item, and holds its line while the phone's
    // answer is awaited. Null from a phone that does not say, where any item with an itemKey may.
    val showsState: Boolean? = null,
)

// What a TRY_WATCH item opens on the watch when an app there takes it; otherwise the tap goes to the
// phone like any other.
@Serializable
data class WatchOpenHint(
    val packageName: String? = null,
    val uri: String? = null,

    // Tried before uri: walking directions to a remembered place, for Maps on the watch.
    val walkUri: String? = null,
)

@Serializable
enum class WatchRunClass {
    // On the phone, which needs neither its screen nor the user there.
    @SerialName("phone")
    PHONE,

    // On the phone's screen, which the watch asks the user to look at.
    @SerialName("phone_screen")
    PHONE_SCREEN,

    @SerialName("try_watch")
    TRY_WATCH,

    @SerialName("never")
    NEVER,
}

@Serializable
enum class WatchLayout {
    @SerialName("icon_text")
    ICON_TEXT,

    @SerialName("text_only")
    TEXT_ONLY,

    @SerialName("text_two_icons")
    TEXT_TWO_ICONS,

    @SerialName("four_icons")
    FOUR_ICONS,
}

@Serializable
enum class WatchSemantic {
    @SerialName("unspecified")
    UNSPECIFIED,

    @SerialName("info")
    INFO,

    @SerialName("safe")
    SAFE,

    @SerialName("caution")
    CAUTION,

    @SerialName("danger")
    DANGER,
}

@Serializable
data class WatchProgress(
    val value: Int = 0,
    val max: Int = 0,
    val indeterminate: Boolean = false,
    val segments: List<WatchProgressMark> = emptyList(),
    val points: List<WatchProgressMark> = emptyList(),
)

// A segment's length or a point's position, as the phone's tile has them.
@Serializable
data class WatchProgressMark(
    val at: Int,
    val semantic: WatchSemantic = WatchSemantic.UNSPECIFIED,
)

// The watch's list screen asks for a freshly evaluated content; the answer is a WatchContent, or,
// when shown is the shownHash of the content the phone would send, a WatchContentUnchanged. The
// watch names the content it holds only while it would keep that one against a content that shows
// the same (keepsStoredHorizon); a phone that does not know the field sends the content.
@Serializable
data class WatchContentRequest(
    val protocolVersion: Int = WearProtocol.VERSION,
    val shown: String? = null,
)

// Not a WatchContent, which it lacks the fields of, so a watch that sent no shown never stores it.
@Serializable
data class WatchContentUnchanged(
    val protocolVersion: Int = WearProtocol.VERSION,
    val unchanged: String,
)

// The answer the phone gives a request: the content's bytes, or that it is the one the watch holds.
fun watchContentAnswer(request: WatchContentRequest?, content: WatchContent): ByteArray {
    val hash = request?.shown?.takeIf { it == content.shownHash() }
    return if (hash != null) {
        WearCodec.encode(WatchContentUnchanged.serializer(), WatchContentUnchanged(unchanged = hash))
    } else {
        WearCodec.encode(WatchContent.serializer(), content)
    }
}

// Whether an answer says the content named in the request (shown) is still the phone's.
fun answersUnchanged(answer: ByteArray, shown: String?): Boolean =
    shown != null && WearCodec.decode(WatchContentUnchanged.serializer(), answer)?.unchanged == shown

sealed interface WatchContentRead {

    data class Current(val content: WatchContent) : WatchContentRead

    // From a phone of another protocol: nothing of it is shown, the watch says which side to update.
    data class Mismatch(val compatibility: PeerCompatibility) : WatchContentRead

    data object Unreadable : WatchContentRead
}

// Only a newer content replaces the stored one, so a put overtaken on the way cannot bring an older
// one back — unless the stored one was made past the watch's clock by more than the tolerance: the
// phone's clock went back, and nothing it sends would ever count as newer again.
fun replacesStoredContent(storedAt: Long?, incomingAt: Long, now: Long): Boolean =
    storedAt == null || incomingAt >= storedAt || storedAt > now + CLOCK_TOLERANCE_MILLIS

private const val CLOCK_TOLERANCE_MILLIS = 5 * 60_000L

@Serializable
private data class Versioned(val protocolVersion: Int)

// Read as a content of this version first, the common case, and for its version alone only when that
// fails, so a content of another version whose entries this one cannot parse still says which side
// is behind.
fun readWatchContent(bytes: ByteArray): WatchContentRead {
    WearCodec.decode(WatchContent.serializer(), bytes)?.let { content ->
        val compatibility = compatibilityWith(content.protocolVersion)
        return if (compatibility == PeerCompatibility.COMPATIBLE) {
            WatchContentRead.Current(content)
        } else {
            WatchContentRead.Mismatch(compatibility)
        }
    }
    val compatibility = WearCodec.decode(Versioned.serializer(), bytes)?.protocolVersion?.let(::compatibilityWith)
    return when (compatibility) {
        null, PeerCompatibility.COMPATIBLE -> WatchContentRead.Unreadable
        else -> WatchContentRead.Mismatch(compatibility)
    }
}
