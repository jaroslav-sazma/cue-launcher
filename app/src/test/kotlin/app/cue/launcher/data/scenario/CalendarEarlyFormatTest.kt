package app.cue.launcher.data.scenario

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File

class CalendarEarlyFormatTest {

    @Test
    fun `the minutes before the start and the end are read and written back`() {
        val condition = Condition.CalendarEvent(startEarlyMinutes = 15, endEarlyMinutes = 5)
        val json = ScenarioFormat.encodeScenario(scenario(condition))

        assertEquals(
            mapOf(
                "type" to "\"calendar_event\"",
                "negate" to "false",
                "startEarlyMinutes" to "15",
                "endEarlyMinutes" to "5",
            ),
            writtenCondition(json),
        )
        assertEquals(listOf(condition), ok(json).accepted.single().scenario.conditions)
    }

    @Test
    fun `a calendar condition without minutes is written as before`() {
        val json = ScenarioFormat.encodeScenario(scenario(Condition.CalendarEvent()))

        assertEquals(mapOf("type" to "\"calendar_event\"", "negate" to "false"), writtenCondition(json))
    }

    @Test
    fun `left out, the minutes are zero`() {
        val condition = ok(document("""{"type":"calendar_event"}""")).accepted.single().scenario.conditions.single()

        assertEquals(Condition.CalendarEvent(startEarlyMinutes = 0, endEarlyMinutes = 0), condition)
    }

    @Test
    fun `every fixture written again carries no minutes it did not have`() {
        val fixtures = fixtureDir().listFiles { file -> file.extension == "json" }.orEmpty()

        fixtures.forEach { file ->
            val scenarios = (ScenarioFormat.read(file.readText()) as ScenarioRead.Ok).accepted.map { it.scenario }
            scenarios.forEach { scenario ->
                val json = ScenarioFormat.encodeScenario(scenario)
                assertFalse("EarlyMinutes" in json) { "${file.name}: $json" }
            }
        }
    }

    @Test
    fun `a day either way is the limit`() {
        val limit = Condition.CalendarEvent(startEarlyMinutes = 1440, endEarlyMinutes = 1440)

        assertEquals(emptyList<ScenarioDefect>(), validateScenario(scenario(limit)))
        assertEquals(
            listOf(
                ScenarioDefect.InvalidEarlyMinutes("calendar_event.startEarlyMinutes", 1441),
                ScenarioDefect.InvalidEarlyMinutes("calendar_event.endEarlyMinutes", -1),
            ),
            validateScenario(scenario(Condition.CalendarEvent(startEarlyMinutes = 1441, endEarlyMinutes = -1))),
        )
    }

    @Test
    fun `an imported scenario with minutes out of range is turned down`() {
        val read = ok(document("""{"type":"calendar_event","startEarlyMinutes":2000}"""))

        assertEquals(
            listOf(ScenarioDefect.InvalidEarlyMinutes("calendar_event.startEarlyMinutes", 2000)),
            read.rejected.single().defects,
        )
    }

    @Test
    fun `minutes that are not whole make the scenario unreadable`() {
        val read = ok(document("""{"type":"calendar_event","endEarlyMinutes":7.5}"""))

        assertTrue(read.accepted.isEmpty())
        assertTrue(read.rejected.single().defects.single() is ScenarioDefect.Malformed.Unreadable)
    }

    private fun scenario(condition: Condition): Scenario = Scenario(
        id = "meeting-dnd",
        name = "Meeting → Do Not Disturb",
        size = TileSize.GRID_1X1,
        conditions = listOf(condition),
        content = TileContent.Template(
            layout = TemplateLayout.ICON_TEXT,
            items = listOf(TemplateItem(actions = listOf(TapAction.SystemAction(SystemActionType.DND_ON)))),
        ),
    )

    private fun document(condition: String): String =
        """
        {"schemaVersion":1,"id":"meeting-dnd","name":"Meeting","size":"1x1",
        "conditions":[$condition],
        "content":{"kind":"template","layout":"icon_text","items":[
        {"action":{"kind":"system","action":"dnd_on"}}]}}
        """.trimIndent().replace("\n", "")

    private fun writtenCondition(json: String): Map<String, String> =
        scenarioJson.parseToJsonElement(json).jsonObject.getValue("conditions").jsonArray.single().jsonObject
            .mapValues { (_, value) -> value.toString() }

    private fun ok(text: String): ScenarioRead.Ok {
        val read = ScenarioFormat.read(text)
        assertTrue(read is ScenarioRead.Ok) { "expected Ok, got $read" }
        return read as ScenarioRead.Ok
    }

    private fun fixtureDir(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "fixtures/scenarios") }
        .first { it.isDirectory }
}
