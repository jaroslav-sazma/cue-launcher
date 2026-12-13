package app.cue.launcher.data.scenario

import app.cue.launcher.engine.WatchBlock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SurfacesFormatTest {

    @Test
    fun `a scenario without surfaces is on the phone and writes none`() {
        val scenario = read(scenario(surfaces = null)).accepted.single().scenario

        assertEquals(listOf(Surface.PHONE), scenario.surfaces)
        assertTrue(scenario.showsOnPhone)
        assertFalse(scenario.showsOnWatch)
        assertFalse("surfaces" in ScenarioFormat.canonicalJson(scenario))
    }

    @Test
    fun `the watch surfaces roundtrip`() {
        listOf(listOf(Surface.PHONE, Surface.WATCH), listOf(Surface.WATCH)).forEach { surfaces ->
            val json = surfaces.joinToString(prefix = "[", postfix = "]") { "\"${it.jsonName}\"" }
            val scenario = read(scenario(surfaces = json)).accepted.single().scenario

            assertEquals(surfaces, scenario.surfaces)
            assertTrue(""""surfaces":$json""".replace(" ", "") in ScenarioFormat.canonicalJson(scenario))
            assertEquals(listOf(scenario), read(ScenarioFormat.encodeScenario(scenario)).accepted.map { it.scenario })
        }
    }

    @Test
    fun `surfaces are tidied to one order without repeats`() {
        val scenario = read(scenario(surfaces = """["watch","phone","watch"]""")).accepted.single().scenario

        assertEquals(listOf(Surface.PHONE, Surface.WATCH), scenario.surfaces)
    }

    @Test
    fun `the phone alone written out is the default again`() {
        val scenario = read(scenario(surfaces = """["phone"]""")).accepted.single().scenario

        assertFalse("surfaces" in ScenarioFormat.canonicalJson(scenario))
    }

    @Test
    fun `an unknown surface is named`() {
        val read = read(scenario(surfaces = """["phone","tablet"]"""))

        assertEquals(listOf(ScenarioDefect.UnknownEnum("surfaces[]", "tablet")), read.rejected.single().defects)
    }

    @Test
    fun `no surface at all is a defect`() {
        val read = read(scenario(surfaces = "[]"))

        assertEquals(listOf(ScenarioDefect.NoSurface), read.rejected.single().defects)
    }

    @Test
    fun `the watch refuses what it cannot keep current`() {
        val read = read(scenario(surfaces = """["watch"]""", condition = """{"type":"wifi","mode":"any"}"""))

        assertEquals(
            listOf(ScenarioDefect.WatchUnsupported(listOf(WatchBlock.UnsignalledState(ConditionType.WIFI)))),
            read.rejected.single().defects,
        )
    }

    @Test
    fun `the same condition stays fine on the phone`() {
        val read = read(scenario(surfaces = null, condition = """{"type":"wifi","mode":"any"}"""))

        assertTrue(read.rejected.isEmpty()) { read.rejected.toString() }
    }

    @Test
    fun `a widget does not go to the watch`() {
        val widget = """{"schemaVersion":1,"id":"cal","name":"Calendar","size":"4x2","surfaces":["phone","watch"],""" +
            """"content":{"kind":"launcher_widget","widget":"calendar"}}"""

        assertEquals(
            listOf(ScenarioDefect.WatchUnsupported(listOf(WatchBlock.LauncherWidget))),
            read(widget).rejected.single().defects,
        )
    }

    @Test
    fun `a TV scene does not use surfaces, but an unknown value still turns it down`() {
        listOf("[]", """["watch"]""", """["phone","watch"]""").forEach { surfaces ->
            assertEquals(1, read(scene(surfaces)).scenes.size, surfaces)
        }
        val read = read(scene("""["tablet"]"""))

        assertTrue(read.scenes.isEmpty())
        assertEquals(listOf(ScenarioDefect.UnknownEnum("surfaces[]", "tablet")), read.rejected.single().defects)
    }

    private fun scene(surfaces: String): String =
        """{"schemaVersion":1,"id":"evening","name":"Evening","surfaces":$surfaces,""" +
            """"conditions":[{"type":"manual"}],"tv":{"accent":"#8C9EFF"}}"""

    private fun scenario(surfaces: String?, condition: String = """{"type":"ha_event","code":"doorbell"}"""): String =
        """{"schemaVersion":1,"id":"door","name":"Door","size":"1x1",""" +
            (surfaces?.let { """"surfaces":$it,""" } ?: "") +
            """"conditions":[$condition],"content":{"kind":"template","layout":"icon_text","items":[""" +
            """{"action":{"kind":"system","action":"flashlight"}}]}}"""

    private fun read(text: String): ScenarioRead.Ok {
        val read = ScenarioFormat.read(text)
        assertTrue(read is ScenarioRead.Ok) { read.toString() }
        return read as ScenarioRead.Ok
    }
}
