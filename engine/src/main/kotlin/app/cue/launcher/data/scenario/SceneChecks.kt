package app.cue.launcher.data.scenario

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

// The same checks as a tile scenario's, less the tile; a tv look has nothing that can be invalid
// beyond its length caps.
fun validateScene(scene: Scene): List<ScenarioDefect> {
    val tooLong = lengthDefects(scene)
    if (tooLong.isNotEmpty()) return tooLong

    val defects = mutableListOf<ScenarioDefect>()
    if (scene.id.isBlank()) defects += ScenarioDefect.BlankId(scene.name)
    if (scene.priority < 0) defects += ScenarioDefect.NegativePriority(scene.priority)
    defects += conditionDefects(scene)
    return defects
}

internal fun lengthDefects(scene: Scene): List<ScenarioDefect> = tooLong(coreCaps(scene))

internal fun tvCaps(tv: TvPayload): List<Capped> =
    tv.dock.orEmpty().map { text("tv.dock", it) } +
        tv.rows.orEmpty().map { text("tv.rows", it) } +
        listOf(text("tv.newsGenre", tv.newsGenre), text("tv.accent", tv.accent))

internal fun readSceneObject(obj: JsonObject, id: String?, name: String?): ScenarioOutcome {
    val decoded = runCatching { scenarioJson.decodeFromJsonElement<Scene>(obj) }
    val scene = decoded.getOrNull()
    val defects = scene?.let(::validateScene)
        ?: listOf(ScenarioDefect.Malformed.Unreadable(decoded.exceptionOrNull()?.message))
    return if (scene != null && defects.isEmpty()) {
        ScenarioOutcome.AcceptedScene(scene.tidied())
    } else {
        ScenarioOutcome.Rejected(RejectedScenario(id, name, defects))
    }
}
