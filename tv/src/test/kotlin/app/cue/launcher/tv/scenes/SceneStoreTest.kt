package app.cue.launcher.tv.scenes

import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.RejectedScenario
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.ScenarioFormat
import app.cue.launcher.data.scenario.ScenarioRead
import app.cue.launcher.data.scenario.TvPayload
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.io.File

class SceneStoreTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `an inserted scene is listed, replaced under its id and deleted`() = runTest {
        val store = SceneStore(SceneFiles(dir))

        assertEquals(emptyList<Scene>(), store.scenes.first())
        assertInstanceOf(SceneInsert.Stored::class.java, store.insert(document(scene("a"))))
        assertInstanceOf(SceneInsert.Stored::class.java, store.insert(document(scene("b"))))
        assertInstanceOf(SceneInsert.Stored::class.java, store.insert(document(scene("a", name = "Renamed"))))

        assertEquals(setOf("Renamed", "b"), store.scenes.first().map(Scene::name).toSet())
        assertEquals(2, dir.listFiles().orEmpty().size)

        assertTrue(store.delete("a"))
        assertFalse(store.delete("a"))
        assertEquals(listOf("b"), store.scenes.first().map(Scene::id))
    }

    @Test
    fun `the store keeps the document as it came`() = runTest {
        val text = """{"schemaVersion":1,"id":"raw","name":"Raw","tv":{"accent":"#FFFFFF","later":1}}"""
        SceneStore(SceneFiles(dir)).insert(text)

        assertEquals(text, dir.listFiles().orEmpty().single().readText())
    }

    @Test
    fun `a file written from outside is read, a broken one is skipped and a duplicate id goes to the first`() {
        File(dir, "1-first.json").writeText(document(scene("same", name = "First")))
        File(dir, "2-second.json").writeText(document(scene("same", name = "Second")))
        File(dir, "3-broken.json").writeText("{ not json")
        File(dir, "notes.txt").writeText(document(scene("ignored")))

        val warnings = mutableListOf<String>()

        assertEquals(listOf("First"), SceneFiles(dir, warnings::add).read().map(Scene::name))
        assertEquals(2, warnings.size, warnings.toString())
        assertTrue(warnings.any { it.startsWith("Skipped 2-second.json") }, warnings.toString())
        assertTrue(warnings.any { it.startsWith("Skipped 3-broken.json: NotJsonObject") }, warnings.toString())
    }

    @Test
    fun `a partial file a write left behind is swept away by the next read`() {
        File(dir, "scene-0123.json.partial").writeText(document(scene("half")))
        File(dir, "kept.json").writeText(document(scene("kept")))

        assertEquals(listOf("kept"), SceneFiles(dir).read().map(Scene::id))
        assertEquals(listOf("kept.json"), dir.list().orEmpty().toList())
    }

    @Test
    fun `a set whose one scene stands beside a tile is taken as that scene`() = runTest {
        val set = """{"schemaVersion":1,"name":"Set","scenarios":[${document(scene("only"))},""" +
            """{"schemaVersion":1,"id":"t","name":"Tile",${CLOCK_TILE.replace("1x1", "4x2")}}]}"""

        val stored = SceneStore(SceneFiles(dir)).insert(set)

        assertEquals(SceneInsert.Stored(scene("only")), stored)
    }

    @Test
    fun `scenes outlive the store, as a restart would leave them`() = runTest {
        SceneStore(SceneFiles(dir)).insert(document(scene("kept")))

        assertEquals(listOf("kept"), SceneStore(SceneFiles(dir)).scenes.first().map(Scene::id))
    }

    @Test
    fun `a document that is not one valid scene is refused and stores nothing`() = runTest {
        val store = SceneStore(SceneFiles(dir))

        val refusals = listOf(
            doc(""""id":"","name":"Blank","tv":{}"""),
            """{"schemaVersion":1,"name":"Two","scenarios":[${document(scene("x"))},${document(scene("y"))}]}""",
            doc(""""id":"t","name":"Tile only",$CLOCK_TILE"""),
            """{"schemaVersion":2,"id":"n","name":"Newer","tv":{}}""",
            "[]",
        ).map { store.insert(it) }

        assertTrue(refusals.all { it is SceneInsert.Refused }, refusals.toString())
        assertEquals(emptyList<Scene>(), store.scenes.first())
    }

    // The TV stores what the phone's import reads, through the same reader and validator: whatever
    // the one accepts as a scene the other stores, and what one refuses the other refuses for the
    // same defects.
    @ParameterizedTest
    @MethodSource("documents")
    fun `the TV takes a document exactly where the phone's reader does`(document: String) {
        val read = ScenarioFormat.read(document) as ScenarioRead.Ok
        val stored = SceneFiles(dir).insert(document)

        when (stored) {
            is SceneInsert.Stored -> assertEquals(read.tvScenes, listOf(stored.scene))
            is SceneInsert.Refused -> {
                assertTrue(read.tvScenes.isEmpty(), read.toString())
                assertEquals(read.rejected.flatMap(RejectedScenario::defects), stored.defects)
            }
        }
    }

    companion object {
        private const val CLOCK_TILE = """"size":"1x1","content":{"kind":"launcher_widget","widget":"clock"}"""

        private fun doc(fields: String) = """{"schemaVersion":1,$fields}"""

        private fun window(fields: String) = """"conditions":[{"type":"time_window",$fields}]"""

        @JvmStatic
        fun documents(): List<String> = listOf(
            doc(""""id":"ok","name":"Ok","conditions":[{"type":"manual"}],"tv":{"dock":["a"]}"""),
            doc(""""id":"","name":"Blank","tv":{}"""),
            doc(""""id":"p","name":"Priority","priority":-3,"tv":{}"""),
            doc(""""id":"w","name":"Window",${window(""""from":"7","to":"9:00"""")},"tv":{}"""),
            doc(""""id":"d","name":"Days",${window(""""from":"07:00","to":"09:00","days":[8]""")},"tv":{}"""),
            doc(""""id":"e","name":"Enum","conditions":[{"type":"sunrise"}],"tv":{}"""),
            doc(""""id":"m","name":"Two events","conditions":[{"type":"manual"},{"type":"alarm"}],"tv":{}"""),
            doc(""""id":"u","name":"Unreadable","tv":{"dock":"not a list"}"""),
            doc(""""id":"b","name":"Both",$CLOCK_TILE,"tv":{}"""),
            doc(""""id":"o","name":"Overlay",${CLOCK_TILE.replace("1x1", "overlay")},"tv":{}"""),
        )

        private fun scene(id: String, name: String = id) =
            Scene(id = id, name = name, conditions = listOf(Condition.Manual), tv = TvPayload(accent = "#FFFFFF"))

        private fun document(scene: Scene): String = ScenarioFormat.encodeScene(scene)
    }
}
