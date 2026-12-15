package app.cue.launcher.watch.stack

import androidx.compose.runtime.Immutable
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.WatchSemantic
import app.cue.launcher.wearcontract.keepsStoredHorizon
import app.cue.launcher.wearcontract.showsSameAs

// Immutable, though it holds lists the Compose compiler cannot see into: the stack's items are
// compared by value, so the copies a Home Assistant answer makes every few seconds skip their
// recomposition while nothing in them changed, and so does every card a new content left as it was.
// For that it holds nothing of the content as a whole, such as when the phone made it.
@Immutable
data class StackCard(
    val scenarioId: String,
    val title: String,
    val layout: WatchLayout,
    val text: String?,
    val text2: String?,
    val semantic: WatchSemantic,
    val buttons: List<StackButton>,

    // A Home Assistant state shows on it, which the app asks the phone for while it shows the card.
    val haLive: Boolean = false,

    // The phone is being asked for those states and has not answered yet: what holds the content's
    // dash in their place is a placeholder.
    val livePending: Boolean = false,
) {
    // text_only has no buttons of its own: its one item is the whole card, as on the phone's tile.
    val bodyButton: StackButton? get() = if (layout == WatchLayout.TEXT_ONLY) buttons.firstOrNull() else null

    val iconButtons: List<StackButton> get() = if (layout == WatchLayout.TEXT_ONLY) emptyList() else buttons

    val loneButton: StackButton? get() = if (layout == WatchLayout.ICON_TEXT) buttons.firstOrNull() else null
}

@Immutable
data class StackButton(
    val index: Int,
    val label: String?,
    val glyphs: List<String>,
    val enabled: Boolean,
    val key: String? = null,

    // The Home Assistant state the phone last read for it, untranslated, and whether the phone's
    // tile accents that state.
    val state: String? = null,
    val active: Boolean = false,

    // The glyph waits for that state (WatchContentItem.glyphFromState); unavailable is an entity Home
    // Assistant has no state for, its glyph greyed.
    val glyphFromState: Boolean = false,
    val unavailable: Boolean = false,

    // A state shows under it, so its line holds a placeholder while that state is awaited
    // (WatchContentItem.showsState).
    val statePending: Boolean = false,
)

fun stackAt(content: WatchContent?, now: Long): List<StackCard> {
    if (content == null) return emptyList()
    return content.entries
        .filter { it.isShownAt(now, content.horizonEnd) }
        .sortedBy { it.order }
        .map(::cardOf)
}

// With no phone in range only a remembered place still works, in Maps on the watch: what is left are
// the entries that offer to walk there, every other item in them switched off.
fun offlineContent(content: WatchContent?, opensPlaceHere: (WatchOpenHint) -> Boolean): WatchContent? {
    if (content == null) return null
    val entries = content.entries.mapNotNull { entry ->
        val places = entry.items.filter { item ->
            val hint = item.open
            item.enabled && item.run == WatchRunClass.TRY_WATCH && hint?.walkUri != null && opensPlaceHere(hint)
        }
        entry.takeIf { places.isNotEmpty() }
            ?.copy(items = entry.items.map { if (it in places) it else it.copy(enabled = false) })
    }
    return content.copy(entries = entries)
}

// Scheduled content never outlives the horizon the phone computed it for, even if an entry claims to.
internal fun WatchContentEntry.isShownAt(now: Long, horizonEnd: Long): Boolean =
    isValidAt(now) && (validUntil == null || now < horizonEnd)

// The next moment the stack changes by time alone, or null when nothing in it is timed.
fun nextChangeAfter(content: WatchContent?, now: Long): Long? {
    val horizonEnd = content?.horizonEnd ?: return null
    return content.entries
        .flatMap { listOfNotNull(it.validFrom, it.validUntil?.coerceAtMost(horizonEnd)) }
        .filter { it > now }
        .minOrNull()
}

// The phone measures afresh at every request, so the same scenarios come back with a new time of
// making, a horizon moved on and a state that holds throughout shifted with it (showsSameAs). While
// the stored horizon still lies a day and a half ahead, past everything the widget's document and
// the app's list read, and the new one moved it on by less than the phone's refresh
// (keepsStoredHorizon), such a content changes nothing and is not stored.
fun showsTheSame(stored: WatchContent, incoming: WatchContent, now: Long): Boolean =
    stored.showsSameAs(incoming) && keepsStoredHorizon(stored.horizonEnd, now, incoming.horizonEnd)

// The stack's outline for the skeleton: each entry's template and the time it shows in, a line each
// in queue order, and nothing of what it says.
fun outlineOf(content: WatchContent): String = content.entries
    .sortedBy { it.order }
    .joinToString("\n") { entry ->
        val until = entry.validUntil?.coerceAtMost(content.horizonEnd)
        "${entry.layout.name} ${entry.validFrom} ${until ?: OPEN_END}"
    }

// An outline that cannot be read draws fewer cards, never fails.
fun layoutsAt(outline: String, now: Long): List<WatchLayout> = outline.lineSequence()
    .mapNotNull { line ->
        val (layout, from, until) = line.split(' ').takeIf { it.size == OUTLINE_FIELDS } ?: return@mapNotNull null
        val shown = (from.toLongOrNull() ?: return@mapNotNull null) <= now &&
            (until == OPEN_END || (until.toLongOrNull() ?: return@mapNotNull null) > now)
        WatchLayout.entries.firstOrNull { it.name == layout }?.takeIf { shown }
    }
    .toList()

private const val OPEN_END = "-"
private const val OUTLINE_FIELDS = 3

fun cardOf(entry: WatchContentEntry): StackCard = StackCard(
    scenarioId = entry.scenarioId,
    title = entry.name,
    layout = entry.layout,
    text = entry.text?.takeIf { it.isNotBlank() },
    text2 = entry.text2?.takeIf { it.isNotBlank() },
    semantic = entry.semantic,
    buttons = entry.items.take(itemsOf(entry.layout)).map(::buttonOf),
    haLive = entry.haLive,
)

private fun buttonOf(item: WatchContentItem) = StackButton(
    index = item.index,
    label = item.label?.takeIf { it.isNotBlank() },
    glyphs = item.glyphs.ifEmpty { listOf(FALLBACK_GLYPH) },
    enabled = item.enabled && item.run != WatchRunClass.NEVER,
    key = item.itemKey,
    glyphFromState = item.glyphFromState,
    statePending = item.showsState ?: (item.itemKey != null),
)

private fun itemsOf(layout: WatchLayout): Int = when (layout) {
    WatchLayout.ICON_TEXT, WatchLayout.TEXT_ONLY -> 1
    WatchLayout.TEXT_TWO_ICONS -> 2
    WatchLayout.FOUR_ICONS -> FOUR
}

private const val FOUR = 4

// An app's own icon lives on the phone; the watch shows a generic one beside the label.
private const val FALLBACK_GLYPH = "application-outline"
