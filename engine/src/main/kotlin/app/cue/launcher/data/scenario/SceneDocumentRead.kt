package app.cue.launcher.data.scenario

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

sealed interface SceneDocumentRead {
    data class One(val scene: Scene) : SceneDocumentRead

    data class Refused(val defects: List<ScenarioDefect>) : SceneDocumentRead
}

// The import's cap on a file, the format's 4 MB.
const val MAX_SCENE_DOCUMENT_CHARS = 4 * 1024 * 1024

val SCENE_TOO_LARGE: ScenarioDefect = ScenarioDefect.Malformed.Unreadable("larger than 4 MB")

private val NOT_A_SCENE = ScenarioDefect.MissingField("tv")

// The one rule both ends of the TV's management apply to a scene: the TV to what it stores, the
// phone to what it sends. A document is taken when it comes to exactly one valid scene: a single
// scenario, or a set or a configuration whose one scene it is and in which nothing is turned down —
// the tiles beside it are the phone's and the TV ignores them. Two scenes, none, or anything the
// validator turns down is refused.
fun readSceneDocument(document: String): SceneDocumentRead {
    if (document.length > MAX_SCENE_DOCUMENT_CHARS) return SceneDocumentRead.Refused(listOf(SCENE_TOO_LARGE))
    return when (val read = ScenarioFormat.read(document)) {
        is ScenarioRead.Failed -> SceneDocumentRead.Refused(listOf(read.defect))
        is ScenarioRead.Ok -> {
            val scenes = read.tvScenes
            when {
                scenes.size == 1 && read.rejected.isEmpty() -> SceneDocumentRead.One(scenes.single())
                else -> SceneDocumentRead.Refused(
                    read.rejected.flatMap(RejectedScenario::defects).ifEmpty { listOf(NOT_A_SCENE) },
                )
            }
        }
    }
}

// The document a phone writes for a scene it made: the format's own, with its schemaVersion.
fun sceneDocumentOf(scene: Scene): JsonObject =
    scenarioJson.parseToJsonElement(ScenarioFormat.encodeScene(scene)).jsonObject
