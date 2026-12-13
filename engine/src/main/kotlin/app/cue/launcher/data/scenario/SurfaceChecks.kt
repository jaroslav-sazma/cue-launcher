package app.cue.launcher.data.scenario

import app.cue.launcher.engine.watchSupport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// What may go to the watch is decided here as much as in the builder, so a file cannot put on the
// watch what the builder would not.
internal fun surfaceDefects(scenario: Scenario): List<ScenarioDefect> = when {
    scenario.surfaces.isEmpty() -> listOf(ScenarioDefect.NoSurface)
    scenario.showsOnWatch -> watchSupport(scenario).takeIf { it.isNotEmpty() }
        ?.let { listOf(ScenarioDefect.WatchUnsupported(it)) }
        .orEmpty()

    else -> emptyList()
}

// Named before decoding, which would only call the whole scenario unreadable.
internal fun unknownSurfaces(scenario: JsonObject): List<ScenarioDefect> =
    (scenario[FIELD_SURFACES] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
        .filter { Surface.fromJsonName(it) == null }
        .map { ScenarioDefect.UnknownEnum("$FIELD_SURFACES[]", it) }
