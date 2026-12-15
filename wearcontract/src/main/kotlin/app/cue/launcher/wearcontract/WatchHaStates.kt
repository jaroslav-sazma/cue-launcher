package app.cue.launcher.wearcontract

import kotlinx.serialization.Serializable

// The watch app asks for the Home Assistant states of the entries it shows that are haLive, every
// few seconds while it is started and never otherwise. It names the entries and their items as the
// content had them, never an entity: the phone reads what its own scenario shows there, once per
// request, and answers only for the items whose key it still has.
@Serializable
data class WatchHaRequest(
    val protocolVersion: Int = WearProtocol.VERSION,
    val cards: List<WatchHaCard> = emptyList(),
)

@Serializable
data class WatchHaCard(
    val scenarioId: String,
    val itemKeys: List<String> = emptyList(),
)

@Serializable
data class WatchHaReply(
    val protocolVersion: Int = WearProtocol.VERSION,
    val cards: List<WatchHaCardState> = emptyList(),
)

// A null text keeps the content's own: it shows no state, or none was read.
@Serializable
data class WatchHaCardState(
    val scenarioId: String,
    val text: String? = null,
    val text2: String? = null,
    val items: List<WatchHaItemState> = emptyList(),
)

// glyphs are Material Design Icons names, best first, in place of the item's; state is Home
// Assistant's own, untranslated, which the watch names in its language; active is a state the
// phone's tile accents, an open gate or a light that is on; label is the item's, its states filled in;
// unavailable is an entity Home Assistant has no state for (state is unavailable or unknown), whose
// glyph is greyed as Home Assistant greys it.
@Serializable
data class WatchHaItemState(
    val index: Int,
    val itemKey: String,
    val glyphs: List<String> = emptyList(),
    val state: String? = null,
    val active: Boolean = false,
    val label: String? = null,
    val unavailable: Boolean = false,
)

// What either side takes of a request at most, so a request costs the phone a bounded read.
object WatchHaLimits {
    const val MAX_CARDS = 16
    const val MAX_ITEMS = 4
}
