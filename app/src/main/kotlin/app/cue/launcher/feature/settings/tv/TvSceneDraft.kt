package app.cue.launcher.feature.settings.tv

import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.SceneDocumentRead
import app.cue.launcher.data.scenario.TvPayload
import app.cue.launcher.data.scenario.readSceneDocument
import app.cue.launcher.data.scenario.sceneDocumentOf
import app.cue.launcher.feature.scenarios.builder.ScenarioDraft
import app.cue.launcher.feature.scenarios.builder.TV_CONDITION_CATALOG
import app.cue.launcher.feature.scenarios.builder.conditionTypeOf
import app.cue.launcher.feature.scenarios.builder.parsePriority

// What a scene's look is made of in the editor: each part null while the scene leaves it as the user
// set it on the TV.
data class TvLookDraft(
    val dock: List<String>? = null,
    val rows: List<String>? = null,
    val newsGenre: String? = null,
    val accent: String? = null,
)

// The phone's scenario builder edits the conditions, the name and the priority as it does for a tile;
// the look is the TV's own part.
data class TvSceneDraft(val conditions: ScenarioDraft = ScenarioDraft(), val look: TvLookDraft = TvLookDraft())

fun tvSceneDraftOf(scene: Scene): TvSceneDraft = TvSceneDraft(
    conditions = ScenarioDraft(
        match = scene.match,
        conditions = scene.conditions,
        fallback = scene.conditions.isEmpty(),
        name = scene.name,
        priorityText = scene.priority.toString(),
        enabled = scene.enabled,
    ),
    look = TvLookDraft(
        dock = scene.tv.dock,
        rows = scene.tv.rows,
        newsGenre = scene.tv.newsGenre,
        accent = scene.tv.accent,
    ),
)

// Only what a TV measures may be in a scene the phone makes.
fun TvSceneDraft.withinTvCatalog(): Boolean = conditions.conditions.all { conditionTypeOf(it) in TV_CONDITION_CATALOG }

// The scene the draft comes to, through the very reader the TV checks a put with; null while the draft
// is not one valid scene yet.
@Suppress("ReturnCount")
fun sceneOf(draft: TvSceneDraft, id: String, name: String): Scene? {
    val priority = parsePriority(draft.conditions.priorityText) ?: return null
    if (!draft.conditions.canContinue || name.isBlank() || !draft.withinTvCatalog()) return null
    val scene = Scene(
        id = id,
        name = name.trim(),
        enabled = draft.conditions.enabled,
        priority = priority,
        match = draft.conditions.match,
        conditions = draft.conditions.conditions,
        tv = TvPayload(
            dock = draft.look.dock,
            rows = draft.look.rows,
            newsGenre = draft.look.newsGenre,
            accent = draft.look.accent,
        ),
    )
    return (readSceneDocument(sceneDocumentOf(scene).toString()) as? SceneDocumentRead.One)?.scene
}
