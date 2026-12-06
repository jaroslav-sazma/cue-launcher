package app.cue.launcher.data.scenario

import app.cue.launcher.engine.contentFor
import app.cue.launcher.engine.scenario
import app.cue.launcher.engine.sizeClassQueues
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SceneFormatTest {

    @Test
    fun `a scenario with a tv look and no tile reads as a scene`() {
        val read = ok(EVENING)

        assertTrue(read.accepted.isEmpty())
        assertTrue(read.rejected.isEmpty())
        assertEquals(
            Scene(
                id = "evening",
                name = "Evening",
                priority = 20,
                match = ConditionMatch.ANY,
                conditions = listOf(
                    Condition.TimeWindow(from = "20:00", to = "23:30", days = listOf(5, 6)),
                    Condition.Manual,
                ),
                tv = TvPayload(
                    dock = listOf("com.netflix.ninja", "org.jellyfin.androidtv"),
                    rows = listOf("news", "continue"),
                    newsGenre = "thriller",
                    accent = "#8C9EFF",
                ),
            ),
            read.scenes.single(),
        )
    }

    @Test
    fun `a scene survives a round trip`() {
        val scene = ok(EVENING).scenes.single()

        assertEquals(listOf(scene), ok(ScenarioFormat.encodeScene(scene)).scenes)
    }

    @Test
    fun `an absent part of the look stays out of the file`() {
        val scene = Scene(id = "s", name = "S", tv = TvPayload(accent = "#FFFFFF"))
        val tv = scenarioJson.parseToJsonElement(ScenarioFormat.encodeScene(scene)).jsonObject["tv"]!!.jsonObject

        assertEquals(setOf("accent"), tv.keys)
    }

    @Test
    fun `unknown fields are ignored and an unknown row is kept`() {
        val read = ok(
            """
            {"schemaVersion":1,"id":"s","name":"S","future":true,"conditions":[{"type":"manual"}],
             "tv":{"rows":["continue","inputs","weather"],"wallpaper":"blue"}}
            """,
        )

        assertEquals(listOf("continue", "inputs", "weather"), read.scenes.single().tv.rows)
    }

    @Test
    fun `the look is tidied on the way in`() {
        val read = ok(
            """
            {"schemaVersion":1,"id":"s","name":"S",
             "tv":{"dock":[" com.a ","com.a","","com.b"],"rows":[" news "],"newsGenre":"  ","accent":" #00ff00 "}}
            """,
        )

        val tv = read.scenes.single().tv
        assertEquals(listOf("com.a", "com.b"), tv.dock)
        assertEquals(listOf("news"), tv.rows)
        assertNull(tv.newsGenre)
        assertEquals(0x00FF00, tv.accentRgb)
    }

    @Test
    fun `an accent that does not parse leaves the accent alone`() {
        assertNull(TvPayload(accent = "teal").accentRgb)
        assertEquals(0x8C9EFF, TvPayload(accent = "#8C9EFF").accentRgb)
    }

    @Test
    fun `without a tile and without a look the scenario is refused as before`() {
        val read = ok("""{"schemaVersion":1,"id":"s","name":"S","size":"1x1"}""")

        assertInstanceOf(ScenarioDefect.Malformed.Unreadable::class.java, read.rejected.single().defects.single())
        assertTrue(read.scenes.isEmpty())
    }

    @Test
    fun `a tile that also carries a look is a tile on the phone and a scene on the TV`() {
        val tile = scenario("both").copy(tv = TvPayload(accent = "#123456"))
        val read = ok(ScenarioFormat.encodeScenario(tile))

        assertEquals(tile, read.accepted.single().scenario)
        assertTrue(read.scenes.isEmpty())
        assertEquals(listOf("both"), read.tvScenes.map(Scene::id))
        assertEquals(tile, ScenarioFormat.decodeCanonical(ScenarioFormat.canonicalJson(tile)))
    }

    @Test
    fun `a set holds tiles and scenes side by side`() {
        val tile = ScenarioFormat.toJsonObject(scenario("tile"))
        val scene = JsonObject(EVENING_JSON)
        val read = ok("""{"schemaVersion":1,"name":"Mixed","scenarios":[$tile,$scene]}""")

        assertEquals(listOf("tile"), read.accepted.map { it.scenario.id })
        assertEquals(listOf("evening"), read.scenes.map(Scene::id))
    }

    @Test
    fun `the phone's queues hold its tiles whatever look they carry, and a scene never reaches them`() {
        val tile = ScenarioFormat.toJsonObject(
            scenario("tile", conditions = emptyList()).copy(tv = TvPayload(accent = "#123456")),
        )
        val read = ok("""{"schemaVersion":1,"name":"Mixed","scenarios":[$tile,${JsonObject(EVENING_JSON)}]}""")

        val queues = sizeClassQueues(read.accepted.map { it.scenario }, activations = emptyList(), now = 0L)

        assertEquals(listOf("tile"), queues.small.entries.map { it.scenario.id })
    }

    @Test
    fun `the manual switch takes no field and ignores a duration or an end`() {
        val read = ok(
            """
            {"schemaVersion":1,"id":"s","name":"S","conditions":[
             {"type":"manual","durationSec":30,"until":{"type":"someday"}}],"tv":{}}
            """,
        )

        assertEquals(listOf(Condition.Manual), read.scenes.single().conditions)
        assertEquals("""[{"type":"manual"}]""", ScenarioFormat.encodeConditions(listOf(Condition.Manual)))
    }

    @Test
    fun `a scene is checked by the same rules as a tile`() {
        val read = ok(
            """
            {"schemaVersion":1,"name":"Sets","scenarios":[
             {"id":"","name":"Blank","tv":{}},
             {"id":"p","name":"Priority","priority":-1,"tv":{}},
             {"id":"t","name":"Time","conditions":[{"type":"time_window","from":"25:00","to":"23:00"}],"tv":{}},
             {"id":"i","name":"Instants","conditions":[{"type":"manual"},{"type":"alarm"}],"tv":{}},
             {"id":"e","name":"Enum","conditions":[{"type":"weather"}],"tv":{}}
            ]}
            """,
        )

        assertTrue(read.scenes.isEmpty())
        assertEquals(
            listOf(
                listOf(ScenarioDefect.BlankId("Blank")),
                listOf(ScenarioDefect.NegativePriority(-1)),
                listOf(ScenarioDefect.InvalidTime("time_window.from", "25:00")),
                listOf(ScenarioDefect.MultipleInstantConditions(2)),
                listOf(ScenarioDefect.UnknownEnum("conditions[].type", "weather")),
            ),
            read.rejected.map(RejectedScenario::defects),
        )
    }

    @Test
    fun `a look too long to show is refused by its field`() {
        val long = "x".repeat(SCENARIO_TEXT_MAX_LENGTH + 1)
        val defects = validateScene(Scene(id = "s", name = "S", tv = TvPayload(dock = listOf(long))))

        assertEquals(listOf(ScenarioDefect.TooLong("tv.dock", SCENARIO_TEXT_MAX_LENGTH)), defects)
    }

    @Test
    fun `a manual condition makes no phone scenario invalid`() {
        val tile = scenario("t", conditions = listOf(Condition.Manual), content = contentFor(TileSize.GRID_1X1))

        assertTrue(validateScenario(tile).isEmpty())
        assertFalse(tile.isFallback)
    }

    private fun ok(text: String): ScenarioRead.Ok {
        val read = ScenarioFormat.read(text.trimIndent())
        assertInstanceOf(ScenarioRead.Ok::class.java, read, read.toString())
        return read as ScenarioRead.Ok
    }

    private companion object {
        const val EVENING = """
            {"schemaVersion":1,"id":"evening","name":"Evening","priority":20,"match":"any",
             "conditions":[{"type":"time_window","from":"20:00","to":"23:30","days":[5,6]},{"type":"manual"}],
             "tv":{"dock":["com.netflix.ninja","org.jellyfin.androidtv"],"rows":["news","continue"],
                   "newsGenre":"thriller","accent":"#8C9EFF"}}
        """

        val EVENING_JSON: Map<String, kotlinx.serialization.json.JsonElement> =
            scenarioJson.parseToJsonElement(EVENING.trimIndent()).jsonObject
    }
}
