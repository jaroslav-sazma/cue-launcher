package app.cue.launcher.feature.settings.tv

import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.ConditionType
import app.cue.launcher.data.scenario.SceneDocumentRead
import app.cue.launcher.data.scenario.TV_ROW_NEWS
import app.cue.launcher.data.scenario.WifiMode
import app.cue.launcher.data.scenario.readSceneDocument
import app.cue.launcher.data.scenario.sceneDocumentOf
import app.cue.launcher.data.tv.TvConfig
import app.cue.launcher.data.tv.TvConfigChecks
import app.cue.launcher.data.tv.TvConfigCodec
import app.cue.launcher.feature.scenarios.builder.CONDITION_CATALOG
import app.cue.launcher.feature.scenarios.builder.ScenarioDraft
import app.cue.launcher.feature.scenarios.builder.TV_CONDITION_CATALOG
import app.cue.launcher.feature.scenarios.builder.conditionCatalog
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TvSceneDraftTest {

    private val window = Condition.TimeWindow(from = "15:00", to = "17:00", days = listOf(7))
    private val draft = TvSceneDraft(
        conditions = ScenarioDraft(
            conditions = listOf(window, Condition.Manual),
            match = ConditionMatch.ANY,
            priorityText = "10",
        ),
        look = TvLookDraft(
            dock = listOf("org.jellyfin.androidtv", "com.netflix.ninja"),
            rows = listOf(TV_ROW_NEWS),
            newsGenre = "comedy",
            accent = "#F4B5D0",
        ),
    )

    @Test
    fun `the TV's catalog holds only what a TV measures, and the phone's builder keeps its own`() {
        assertEquals(listOf(ConditionType.TIME_WINDOW, ConditionType.MANUAL), TV_CONDITION_CATALOG)
        assertFalse(ConditionType.MANUAL in CONDITION_CATALOG)
        assertFalse(ConditionType.MANUAL in conditionCatalog(bridgePaired = true))
    }

    @Test
    fun `an editor draft comes to one scene document the shared reader takes as it is`() {
        val scene = checkNotNull(sceneOf(draft, "afternoon", "Afternoon"))
        val document = sceneDocumentOf(scene)

        val read = assertInstanceOf(SceneDocumentRead.One::class.java, readSceneDocument(document.toString()))
        assertEquals(scene, read.scene)
        assertEquals("1", document.getValue("schemaVersion").jsonPrimitive.content)
        assertFalse("content" in document)
        val tv = document.getValue("tv").jsonObject
        val dock = tv.getValue("dock").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("org.jellyfin.androidtv", "com.netflix.ninja"), dock)
        assertEquals("#F4B5D0", tv.getValue("accent").jsonPrimitive.content)
        assertEquals("comedy", tv.getValue("newsGenre").jsonPrimitive.content)
    }

    @Test
    fun `a part left alone is left out of the document`() {
        val scene = checkNotNull(sceneOf(draft.copy(look = TvLookDraft(accent = "#8FD3C4")), "a", "A"))
        assertEquals(setOf("accent"), sceneDocumentOf(scene).getValue("tv").jsonObject.keys)
    }

    @Test
    fun `a condition a TV cannot measure, no conditions without the choice, or a bad priority make no scene`() {
        val wifiOnly = listOf(Condition.Wifi(mode = WifiMode.ANY))
        val wifi = draft.copy(conditions = draft.conditions.copy(conditions = wifiOnly))
        assertFalse(wifi.withinTvCatalog())
        assertNull(sceneOf(wifi, "a", "A"))
        assertNull(sceneOf(draft.copy(conditions = ScenarioDraft()), "a", "A"))
        assertNull(sceneOf(draft.copy(conditions = draft.conditions.copy(priorityText = "-1")), "a", "A"))
        assertNull(sceneOf(draft, "a", "   "))
        checkNotNull(sceneOf(draft.copy(conditions = ScenarioDraft().asFallback()), "a", "Standing look"))
    }

    @Test
    fun `a scene read back into the editor makes the same scene`() {
        val scene = checkNotNull(sceneOf(draft, "afternoon", "Afternoon"))
        assertEquals(scene, sceneOf(tvSceneDraftOf(scene), "afternoon", "Afternoon"))
    }

    @Test
    fun `scenes go into the profile's copy by id, a new one at the end, and the copy still checks`() {
        val config = config(dock = null, accent = "#F2EEE9")
        val first = checkNotNull(sceneOf(draft, "afternoon", "Afternoon"))
        val renamed = first.copy(name = "Later")
        val withScene = config.withScene(first).withScene(renamed)

        assertEquals(listOf("Later"), withScene.sceneEntries.map { it.scene?.name })
        assertTrue(TvConfigChecks.problems(withScene, state = null).isEmpty())
        assertTrue(withScene.withoutScene("afternoon").scenes.isEmpty())
        assertEquals(withScene, TvConfigCodec.decode(TvConfigCodec.encode(withScene)))
    }

    @Test
    fun `a copy the TV would turn down is caught on the phone`() {
        val config = config(dock = listOf("a.b", "a.b", "not a package"), accent = "#123456")
        assertEquals(listOf("dock"), TvConfigChecks.problems(config, state = null))
    }

    private fun config(dock: List<String>?, accent: String) =
        TvConfig(scenes = emptyList(), dock = dock, accent = accent, inputsRow = false, genre = null, country = null)
}
