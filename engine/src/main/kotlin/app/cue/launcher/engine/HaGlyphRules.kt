package app.cue.launcher.engine

import app.cue.launcher.data.ha.HaIconAttributes
import app.cue.launcher.data.ha.HaIconTable
import app.cue.launcher.data.ha.haIconStates
import app.cue.launcher.data.ha.haStateGlyphs
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TileContent

fun haGlyphRefs(scenarios: List<Scenario>, activations: List<Activation>, now: Long): Set<String> {
    val byScenario = activations.associateBy(Activation::scenarioId)
    // An event that brings a glyph puts it on every Home Assistant icon left empty (TemplatePayload).
    return visibleScenarios(scenarios, byScenario, now)
        .filter { scenario -> scenario.isFallback || byScenario[scenario.id]?.payload?.icon == null }
        .flatMapTo(mutableSetOf()) { haGlyphEntities(it.content) }
}

// An icon the user chose stays as it is; only one left empty follows its entity the way Home
// Assistant draws it.
fun haGlyphEntities(content: TileContent): Set<String> =
    (content as? TileContent.Template)?.items?.mapNotNullTo(mutableSetOf(), ::haGlyphEntity).orEmpty()

fun haGlyphEntity(item: TemplateItem): String? = if (item.icon.isNullOrBlank()) haIconEntity(item) else null

// Whether the glyph Home Assistant draws for the entity can change with its state, so drawing it before
// the state is known could show the wrong one — a gate open while it is closed. An entity that only
// runs, or whose icon attribute fixes the glyph, never changes it; one the table or its attributes are
// not known for yet may. Whole lists are compared: the glyph drawn is the first one the bundled font
// has, so two states with the same best glyph still draw differently where the font lacks it.
fun haGlyphFollowsState(entity: String, table: HaIconTable?, attributes: HaIconAttributes?): Boolean {
    val domain = entity.substringBefore('.')
    return when {
        domain in STATELESS_DOMAINS || attributes?.icon != null -> false
        table == null || !table.covers(setOf(domain)) || attributes == null -> true
        else -> (haIconStates(table, entity, attributes) + null)
            .mapTo(mutableSetOf()) { state -> haStateGlyphs(table, entity, state, attributes) }
            .size > 1
    }
}

// item as resolved, so an icon the event brought counts as the user's own.
fun haItemGlyphFollowsState(item: TemplateItem, icons: HaIconContext): Boolean =
    haGlyphEntity(item)?.let { haGlyphFollowsState(it, icons.table, icons.attributes[it]) } == true

// What Home Assistant draws for each entity: for its state, for unavailable or unknown when that is all
// it has, and with no state at all only where the state could not change it. An entity left out draws
// the neutral glyph, or a placeholder while it is pending (haGlyphPending).
fun haTileGlyphs(
    content: TileContent,
    values: Map<String, String>,
    icons: HaIconContext,
    unavailable: Map<String, String> = emptyMap(),
): Map<String, List<String>> = haGlyphEntities(content)
    .associateWith { entity ->
        val state = values["$HA_VALUE_NAMESPACE:$entity"]?.trim()?.lowercase() ?: unavailable[entity]
        val attributes = icons.attributes[entity]
        when {
            state != null -> haStateGlyphs(icons.table, entity, state, attributes)
            haGlyphFollowsState(entity, icons.table, attributes) -> emptyList()
            else -> haStateGlyphs(icons.table, entity, null, attributes)
        }
    }
    .filterValues(List<String>::isNotEmpty)

// The entities whose glyph waits for a state that has not settled yet in this reading.
fun haGlyphPending(
    content: TileContent,
    values: Map<String, String>,
    icons: HaIconContext,
    states: HaTileStates,
): Set<String> = haGlyphEntities(content).filterTo(mutableSetOf()) { entity ->
    entity in states.pending && entity !in states.unavailable &&
        values["$HA_VALUE_NAMESPACE:$entity"] == null &&
        haGlyphFollowsState(entity, icons.table, icons.attributes[entity])
}

// Home Assistant greys the icon of an entity it has no state for, whatever the icon is.
fun haUnavailableEntities(content: TileContent, unavailable: Map<String, String>): Set<String> =
    haIconRefs(content).filterTo(mutableSetOf()) { it in unavailable }

internal val STATELESS_DOMAINS = setOf("script", "scene", "button", "input_button", "event", "notify")
