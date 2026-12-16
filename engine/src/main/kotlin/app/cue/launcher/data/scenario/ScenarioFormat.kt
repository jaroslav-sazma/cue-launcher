package app.cue.launcher.data.scenario

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

// The library's own limit of 400 still lets a hostile file through to a tree whose toString() or
// validation overflows the stack of a Default worker, which nothing catches. Real scenarios, ha data
// included, nest a handful of levels.
@OptIn(ExperimentalSerializationApi::class)
val scenarioJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    maxNestingDepth = SCENARIO_MAX_NESTING
}

internal const val SCENARIO_MAX_NESTING = 128

internal val scenarioJsonPretty = Json(scenarioJson) {
    prettyPrint = true
    prettyPrintIndent = "  "
}

internal const val FIELD_SCHEMA_VERSION = "schemaVersion"
internal const val FIELD_SCENARIOS = "scenarios"
internal const val FIELD_NAME = "name"
internal const val FIELD_ID = "id"
internal const val FIELD_SIZE = "size"
internal const val FIELD_TYPE = "type"
internal const val FIELD_CONDITIONS = "conditions"
internal const val FIELD_DURATION = "durationSec"
internal const val FIELD_UNTIL = "until"
internal const val FIELD_EXTRACT = "extract"
internal const val FIELD_EXTRACT_KIND = "kind"
internal const val FIELD_CONTENT = "content"
internal const val FIELD_TV = "tv"
internal const val FIELD_SURFACES = "surfaces"

// A missing type reads as an empty name. An until that is not an object is left to the decoder,
// which rejects the scenario as unreadable.
internal fun unknownUntilType(condition: JsonObject): String? {
    val until = condition[FIELD_UNTIL] as? JsonObject ?: return null
    val type = (until[FIELD_TYPE] as? JsonPrimitive)?.takeIf { it.isString }?.content
    return if (type != null && EndEventType.fromJsonName(type) != null) null else type.orEmpty()
}

// Read from the raw JSON, so a kind from a newer version is named in the defect instead of the whole
// scenario turning into an unreadable one.
internal fun unknownExtractKinds(condition: JsonObject): List<String> =
    (condition[FIELD_EXTRACT] as? JsonArray).orEmpty()
        .mapNotNull { rule -> ((rule as? JsonObject)?.get(FIELD_EXTRACT_KIND) as? JsonPrimitive)?.content }
        .filter { ExtractKind.fromJsonName(it) == null }

private fun versioned(fields: JsonObject): JsonObject = buildJsonObject {
    put(FIELD_SCHEMA_VERSION, JsonPrimitive(SCENARIO_SCHEMA_VERSION))
    fields.forEach { (key, value) -> put(key, value) }
}

object ScenarioFormat {

    fun toJsonObject(scenario: Scenario): JsonObject = versioned(scenarioJson.encodeToJsonElement(scenario).jsonObject)

    fun encodeScenario(scenario: Scenario): String = scenarioJsonPretty.encodeToString(toJsonObject(scenario))

    fun encodeScene(scene: Scene): String =
        scenarioJsonPretty.encodeToString(versioned(scenarioJson.encodeToJsonElement(scene).jsonObject))

    fun encodeSet(name: String, scenarios: List<Scenario>): String = scenarioJsonPretty.encodeToString(
        buildJsonObject {
            put(FIELD_SCHEMA_VERSION, JsonPrimitive(SCENARIO_SCHEMA_VERSION))
            put(FIELD_NAME, JsonPrimitive(name))
            put(FIELD_SCENARIOS, JsonArray(scenarios.map(::toJsonObject)))
        },
    )

    fun encodeConfig(scenarios: List<Scenario>, config: LauncherConfig): String {
        val configFields = scenarioJson.encodeToJsonElement(config).jsonObject
        return scenarioJsonPretty.encodeToString(
            buildJsonObject {
                put(FIELD_SCHEMA_VERSION, JsonPrimitive(SCENARIO_SCHEMA_VERSION))
                put(FIELD_SCENARIOS, JsonArray(scenarios.map(::toJsonObject)))
                configFields.forEach { (key, value) -> put(key, value) }
            },
        )
    }

    fun canonicalJson(scenario: Scenario): String = scenarioJson.encodeToString(toJsonObject(scenario))

    fun encodeConditions(conditions: List<Condition>): String = scenarioJson.encodeToString(conditions)

    fun decodeConditions(json: String): List<Condition> = runCatching {
        scenarioJson.decodeFromString<List<Condition>>(json)
    }.getOrDefault(emptyList())

    fun decodeCanonical(json: String): Scenario? = runCatching {
        scenarioJson.decodeFromString<Scenario>(json)
    }.getOrNull()

    fun read(text: String): ScenarioRead = readScenarioDocument(text)
}
