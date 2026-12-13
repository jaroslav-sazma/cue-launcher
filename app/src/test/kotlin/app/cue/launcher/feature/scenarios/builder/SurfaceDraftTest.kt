package app.cue.launcher.feature.scenarios.builder

import androidx.compose.runtime.saveable.SaverScope
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionType
import app.cue.launcher.data.scenario.DEFAULT_SURFACES
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.Surface
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.data.scenario.WifiMode
import app.cue.launcher.engine.WatchBlock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SurfaceDraftTest {

    private val both = listOf(Surface.PHONE, Surface.WATCH)
    private val watchOnly = listOf(Surface.WATCH)

    @Test
    fun `the choice is offered once a watch with Cue has answered, or when the scenario is on the watch already`() {
        assertFalse(offersSurfaces(DEFAULT_SURFACES, watchSeen = false))
        assertTrue(offersSurfaces(DEFAULT_SURFACES, watchSeen = true))
        assertTrue(offersSurfaces(watchOnly, watchSeen = false))
    }

    @Test
    fun `choosing Phone for a watch scenario keeps the choice offered, also once recreated`() {
        val state = BuilderState(draft = completeDraft().copy(surfaces = both))
        state.draft = state.draft.copy(surfaces = DEFAULT_SURFACES)

        val saved = with(BuilderState.Saver) { SaverScope { true }.save(state) }
        val restored = BuilderState.Saver.restore(saved!!)!!

        assertTrue(offersSurfaces(state.initialSurfaces, watchSeen = false))
        assertTrue(offersSurfaces(restored.initialSurfaces, watchSeen = false))
        assertFalse(offersSurfaces(BuilderState(draft = completeDraft()).initialSurfaces, watchSeen = false))
    }

    @Test
    fun `a scenario for the watch saves its surfaces`() {
        val scenario = scenarioOf(completeDraft().copy(surfaces = both), id = "s1", name = "Door")

        assertEquals(both, scenario?.surfaces)
        assertEquals(both, scenarioDraftOf(scenario!!).surfaces)
    }

    @Test
    fun `a watch scenario the watch cannot show is not saved`() {
        val draft = completeDraft(Condition.Wifi(WifiMode.ANY)).copy(surfaces = both)

        assertTrue(draft.surfaceBlocked)
        assertEquals(listOf(WatchBlock.UnsignalledState(ConditionType.WIFI)), draft.watchBlocks)
        assertNull(scenarioOf(draft, id = "s1", name = "Home"))
        assertEquals(PRIORITY_STEP, BuilderState(draft = draft, step = SUMMARY_STEP).incompleteStep)
    }

    @Test
    fun `on the phone alone the same scenario is fine and still says why the watch is out`() {
        val draft = completeDraft(Condition.Wifi(WifiMode.ANY))

        assertFalse(draft.surfaceBlocked)
        assertEquals(listOf(WatchBlock.UnsignalledState(ConditionType.WIFI)), draft.watchBlocks)
        assertEquals(DEFAULT_SURFACES, scenarioOf(draft, id = "s1", name = "Home")?.surfaces)
    }

    @Test
    fun `a watch only scenario holds no slot on the phone`() {
        val draft = completeDraft().copy(surfaces = watchOnly, pinnedPosition = 1)

        val scenario = scenarioOf(draft, id = "s1", name = "Door")

        assertNull(scenario?.pinnedPosition)
    }

    @Test
    fun `the editor carries the surfaces and refuses to save what the watch cannot show`() {
        val original = scenarioOf(completeDraft().copy(surfaces = both), id = "s1", name = "Door")!!
        val wifi = scenarioDraftOf(original).copy(conditions = listOf(Condition.Wifi(WifiMode.ANY)))

        val edited = editedScenario(original, wifi, "Door")

        assertEquals(both, edited.surfaces)
        assertEquals(listOf(WatchBlock.UnsignalledState(ConditionType.WIFI)), watchSaveBlocks(edited))
        assertEquals(emptyList<WatchBlock>(), watchSaveBlocks(edited.copy(surfaces = DEFAULT_SURFACES)))
    }

    @Test
    fun `the surfaces survive the builder being recreated`() {
        val state = BuilderState(draft = completeDraft().copy(surfaces = watchOnly))

        val saved = with(BuilderState.Saver) { SaverScope { true }.save(state) }
        val restored = BuilderState.Saver.restore(saved!!)!!

        assertEquals(watchOnly, restored.draft.surfaces)
    }

    @Test
    fun `peers on the watch are every watch scenario, on the phone those of the size there`() {
        val small = scenario("small", TileSize.GRID_1X1, both)
        val medium = scenario("medium", TileSize.GRID_2X2, watchOnly)
        val phone = scenario("phone", TileSize.GRID_1X1, DEFAULT_SURFACES)
        val draft = PriorityPeer(name = "This", priority = 0, fallback = false, isDraft = true)

        val onWatch = priorityPeers(listOf(small, medium, phone), TileSize.GRID_1X1, draft, onWatch = true)
        val onPhone = priorityPeers(listOf(small, medium, phone), TileSize.GRID_1X1, draft)

        assertEquals(setOf("small", "medium", "This"), onWatch.map { it.name }.toSet())
        assertEquals(setOf("small", "phone", "This"), onPhone.map { it.name }.toSet())
    }

    @Test
    fun `a watch only scenario is no pin holder on the phone`() {
        val pinned = scenario("pinned", TileSize.GRID_1X1, watchOnly).copy(pinnedPosition = 0)

        assertEquals(emptyMap<Int, List<String>>(), pinHolders(listOf(pinned), TileSize.GRID_1X1, excludeId = null))
    }

    private fun scenario(name: String, size: TileSize, surfaces: List<Surface>): Scenario {
        val draft = completeDraft()
        return scenarioOf(draft, id = name, name = name)!!.copy(
            size = size,
            surfaces = surfaces,
            content = when (size) {
                TileSize.GRID_1X1 -> tileContentOf(draft.content)!!
                else -> TileContent.AppWidget("p", "c", "1")
            },
        )
    }

    private fun completeDraft(condition: Condition = Condition.HaEvent("doorbell")): ScenarioDraft {
        val draft = ScenarioDraft().withCondition(condition).withSize(TileSize.GRID_1X1)
        val item = draft.content.items.first().withAction(0, TapAction.App("com.example.camera"), "Camera")
        return draft.copy(content = draft.content.withItem(0, item))
    }
}
