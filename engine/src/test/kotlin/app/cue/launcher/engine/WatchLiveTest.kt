package app.cue.launcher.engine

import app.cue.launcher.data.ha.HaIconAttributes
import app.cue.launcher.data.ha.HaIconSet
import app.cue.launcher.data.ha.HaIconTable
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.Surface
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.data.scenario.TriggerPayload
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId

class WatchLiveTest {

    private val now = 1_797_000_000_000L

    private val gate = TemplateItem(
        label = "Gate",
        actions = listOf(TapAction.HaAction("cover.open_cover", "cover.gate", JsonObject(emptyMap()), confirm = true)),
    )
    private val camera = TemplateItem(label = "Camera", actions = listOf(TapAction.DeepLink("app://camera")))
    private val boiler = TemplateItem(
        label = "Boiler {ha:sensor.boiler}",
        icon = "mdi:water-boiler",
        actions = listOf(TapAction.HaAction("script.turn_on", "script.boiler", JsonObject(emptyMap()))),
    )

    private val doorbell = Scenario(
        id = "doorbell",
        name = "Doorbell",
        size = TileSize.GRID_2X2,
        surfaces = listOf(Surface.PHONE, Surface.WATCH),
        conditions = listOf(Condition.HaEvent("doorbell", durationSec = 300)),
        content = TileContent.Template(
            TemplateLayout.FOUR_ICONS,
            text = "Gate {ha:cover.gate}, {notif:who}",
            items = listOf(gate, camera, boiler),
        ),
    )

    private val rang = Activation(
        "doorbell",
        since = now - 1_000,
        expiresAt = now + 60_000,
        payload = TriggerPayload(fields = mapOf("notif:who" to "Courier")),
    )

    private val icons = HaIconContext(
        table = HaIconTable(
            instance = "home",
            version = "1",
            domains = mapOf(
                "cover" to mapOf("_" to HaIconSet(default = "mdi:gate", states = mapOf("open" to "mdi:gate-open"))),
            ),
        ),
    )

    private fun entry(): WatchEntry =
        watchProjection(listOf(doorbell), listOf(rang), now, ZoneId.of("UTC")).entries.single { it.isValidAt(now) }

    @Test
    fun `a text with a Home Assistant state goes to the watch with a dash in its place`() {
        val entry = entry()

        assertEquals("Gate $WATCH_LIVE_PLACEHOLDER, Courier", entry.text)
        assertEquals("Boiler $WATCH_LIVE_PLACEHOLDER", entry.items[2].label)
        assertTrue(entry.haLive)
        assertFalse(watchProjection(listOf(doorbell.copy(content = plain())), listOf(rang), now, ZoneId.of("UTC"))
            .entries.single().haLive)
    }

    @Test
    fun `the live entry fills the states in, follows the gate's glyph and names only a state that holds`() {
        val entry = entry()
        val keys = entry.items.mapTo(mutableSetOf()) { watchItemKey("doorbell", it) }
        val states = mapOf("cover.gate" to "open", "sensor.boiler" to "54 °C", "script.boiler" to "off")

        val live = watchLiveEntry(doorbell, entry, keys, states, icons)!!

        assertEquals("Gate open, Courier", live.text)
        assertNull(live.text2)
        assertEquals(listOf(0, 2), live.items.map { it.index })
        assertEquals(listOf("mdi:gate-open", "mdi:gate"), live.items[0].stateGlyphs)
        assertEquals("open", live.items[0].state)
        assertTrue(live.items[0].active)
        assertEquals("Boiler 54 °C", live.items[1].label)
        assertNull(live.items[1].state) { "a script only runs" }
        assertTrue(live.items[1].stateGlyphs.isEmpty()) { "an icon of its own stays" }
    }

    @Test
    fun `an item the watch names by an old key, or a state not read, is not filled in`() {
        val entry = entry()

        val live = watchLiveEntry(doorbell, entry, setOf("old"), emptyMap(), icons)!!

        assertNull(live.text)
        assertTrue(live.items.isEmpty())
    }

    @Test
    fun `a state the event supplied, or a script's or a scene's, is never asked for`() {
        val script = TemplateItem(
            label = "Boiler",
            actions = listOf(TapAction.HaAction("script.turn_on", "script.boiler", JsonObject(emptyMap()))),
        )
        val scene = TemplateItem(
            label = "Evening",
            actions = listOf(TapAction.HaAction("scene.turn_on", "scene.evening", JsonObject(emptyMap()))),
        )
        val supplied = doorbell.copy(
            content = TileContent.Template(
                TemplateLayout.TEXT_TWO_ICONS,
                text = "Bell {ha:sensor.bell}",
                items = listOf(script, scene),
            ),
        )
        val fired = rang.copy(payload = TriggerPayload(fields = mapOf("ha:sensor.bell" to "rang")))

        val entry = watchProjection(listOf(supplied), listOf(fired), now, ZoneId.of("UTC")).entries.single()

        assertEquals("Bell rang", entry.text)
        assertEquals(emptySet<String>(), watchLiveEntities(supplied.content, fired.payload))
        assertFalse(entry.haLive)
        assertEquals(setOf("sensor.bell"), watchLiveEntities(supplied.content, TriggerPayload.EMPTY))
    }

    @Test
    fun `only the entities that hold a state are followed`() {
        assertEquals(setOf("cover.gate", "sensor.boiler"), watchLiveEntities(doorbell.content, rang.payload))
    }

    @Test
    fun `a gate whose state was not read keeps the neutral glyph rather than a guess`() {
        val entry = entry()
        val keys = entry.items.mapTo(mutableSetOf()) { watchItemKey("doorbell", it) }

        val live = watchLiveEntry(doorbell, entry, keys, mapOf("sensor.boiler" to "54 °C"), icons)!!

        val gate = live.items.single { it.index == 0 }
        assertTrue(gate.stateGlyphs.isEmpty())
        assertNull(gate.state)
        assertFalse(gate.unavailable)
    }

    @Test
    fun `an unavailable gate draws the table's glyph for it, marked to be greyed`() {
        val entry = entry()
        val keys = entry.items.mapTo(mutableSetOf()) { watchItemKey("doorbell", it) }

        val live = watchLiveEntry(doorbell, entry, keys, emptyMap(), icons, mapOf("cover.gate" to "unavailable"))!!

        val gate = live.items.single { it.index == 0 }
        assertEquals(listOf("mdi:gate"), gate.stateGlyphs)
        assertEquals("unavailable", gate.state)
        assertTrue(gate.unavailable)
        assertFalse(gate.active)
    }

    @Test
    fun `the content waits for a followed glyph that changes, and carries one that does not`() {
        val scene = TemplateItem(
            label = "Evening",
            actions = listOf(TapAction.HaAction("scene.turn_on", "scene.evening", JsonObject(emptyMap()))),
        )
        val withScene = doorbell.copy(
            content = (doorbell.content as TileContent.Template).copy(items = listOf(gate, scene)),
        )
        val known = HaIconContext(
            attributes = mapOf("cover.gate" to HaIconAttributes(), "scene.evening" to HaIconAttributes()),
            table = icons.table!!.copy(
                domains = icons.table.domains + ("scene" to mapOf("_" to HaIconSet(default = "mdi:palette"))),
                asked = setOf("cover", "scene"),
            ),
        )

        val items = watchProjection(listOf(withScene), listOf(rang), now, ZoneId.of("UTC"), haIcons = known)
            .entries.single { it.isValidAt(now) }.items

        assertTrue(items[0].glyphFromState)
        assertTrue(items[0].haGlyphs.isEmpty())
        assertFalse(items[1].glyphFromState)
        assertEquals(listOf("mdi:palette"), items[1].haGlyphs)
        assertTrue(items[0].showsState)
        assertFalse(items[1].showsState) { "a scene only runs: no state shows under it" }
    }

    private fun plain() = TileContent.Template(TemplateLayout.ICON_TEXT, text = "Someone rang", items = listOf(camera))
}
