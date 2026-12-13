package app.cue.launcher.engine

import app.cue.launcher.data.ha.haStateGlyphs
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TriggerPayload

// A Home Assistant state stands in the pushed content as this, so the content never holds a state
// the phone would not hear change; the watch app asks for the state itself while it shows the entry.
const val WATCH_LIVE_PLACEHOLDER = "–"

// The template as the watch gets it: the event's values filled in, each Home Assistant state from
// states, or as the placeholder where states has none.
internal fun watchTemplate(
    content: TileContent.Template,
    payload: TriggerPayload,
    states: Map<String, String> = emptyMap(),
): TileContent.Template? {
    val shown = haStateRefs(content).associateWith { states[it] ?: WATCH_LIVE_PLACEHOLDER }
    return resolveTemplateValues(content, payload, haStateValues(shown)) as? TileContent.Template
}

// Every entity whose state a watch entry shows: in a text or a label, or as an item's icon and state.
// One whose value the event supplied is shown from the payload, as on the phone, and an item's
// script or scene only runs, so neither is ever read.
fun watchLiveEntities(content: TileContent?, payload: TriggerPayload): Set<String> {
    val template = content as? TileContent.Template ?: return emptySet()
    val icons = haIconRefs(template).filterTo(mutableSetOf()) { it.substringBefore('.') !in STATELESS_DOMAINS }
    return haStateRefs(template) + icons - suppliedRefs(payload)
}

data class WatchLiveEntry(
    val scenarioId: String,

    // Null where the text shows no state, or none was read: the pushed one stands.
    val text: String? = null,
    val text2: String? = null,
    val items: List<WatchLiveItem> = emptyList(),
)

data class WatchLiveItem(
    val index: Int,
    val itemKey: String,

    // What Home Assistant draws for the state, best first, as on the phone's tile; empty for an
    // item with an icon of its own.
    val stateGlyphs: List<String> = emptyList(),
    val state: String? = null,
    val active: Boolean = false,
    val label: String? = null,
)

// The live part of the entry the watch shows, for the items it names by their keys, from the
// states read for watchLiveEntities. Only items that follow an entity, or whose label shows a state,
// are answered. A state is named only for an entity that holds one: a script or a scene only runs.
fun watchLiveEntry(
    scenario: Scenario,
    entry: WatchEntry,
    itemKeys: Set<String>,
    states: Map<String, String>,
    icons: HaIconContext,
): WatchLiveEntry? {
    val content = scenario.content as? TileContent.Template
    val pushed = content?.let { watchTemplate(it, entry.payload) }
    val live = content?.let { watchTemplate(it, entry.payload, states) }
    if (pushed == null || live == null) return null
    val followed = watchLiveEntities(content, entry.payload)
    val items = entry.items.mapIndexedNotNull { index, item ->
        val key = watchItemKey(entry.scenarioId, item)
        if (key !in itemKeys) return@mapIndexedNotNull null
        val template = TemplateItem(label = item.label, icon = item.icon, actions = item.actions)
        val entity = haIconEntity(template)?.takeIf { it in followed }
        val label = live.items.getOrNull(index)?.label?.takeIf { it != pushed.items.getOrNull(index)?.label }
        if (entity == null && label == null) return@mapIndexedNotNull null
        val state = entity?.let(states::get)
        WatchLiveItem(
            index = index,
            itemKey = key,
            stateGlyphs = haGlyphEntity(template)
                ?.takeIf { entity != null }
                ?.let { haStateGlyphs(icons.table, it, state?.trim()?.lowercase(), icons.attributes[it]) }
                .orEmpty(),
            state = state,
            active = state?.trim()?.lowercase() in ACTIVE_HA_STATES,
            label = label,
        )
    }
    return WatchLiveEntry(
        scenarioId = entry.scenarioId,
        text = live.text.takeIf { it != pushed.text },
        text2 = live.text2.takeIf { it != pushed.text2 },
        items = items,
    )
}

private val STATELESS_DOMAINS = setOf("script", "scene", "button", "input_button", "event", "notify")
