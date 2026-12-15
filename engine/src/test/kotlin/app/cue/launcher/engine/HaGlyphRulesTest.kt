package app.cue.launcher.engine

import app.cue.launcher.data.ha.HaIconAttributes
import app.cue.launcher.data.ha.HaIconSet
import app.cue.launcher.data.ha.HaIconTable
import app.cue.launcher.data.ha.haStateGlyphs
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.data.scenario.TriggerPayload
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HaGlyphRulesTest {

    private val table = HaIconTable(
        instance = "home",
        version = "2026.12.1",
        domains = mapOf(
            "lock" to mapOf(
                "_" to HaIconSet("mdi:lock", mapOf("unlocked" to "mdi:lock-open-variant", "locked" to "mdi:lock")),
            ),
            "cover" to mapOf(
                "_" to HaIconSet("mdi:window-open", mapOf("closed" to "mdi:window-closed")),
                "gate" to HaIconSet("mdi:gate-open", mapOf("closed" to "mdi:gate")),
                "door" to HaIconSet(states = mapOf("open" to "mdi:door-open")),
                "awning" to HaIconSet("mdi:awning-outline"),
            ),
            "sensor" to mapOf("_" to HaIconSet("mdi:eye")),
            "valve" to mapOf(
                "_" to HaIconSet("mdi:valve"),
                "water" to HaIconSet("mdi:pipe-valve"),
            ),
            "scene" to mapOf("_" to HaIconSet("mdi:palette")),
            "button" to mapOf("_" to HaIconSet("mdi:button-pointer")),
            "script" to mapOf("_" to HaIconSet("mdi:script-text")),
        ),
        asked = setOf("lock", "cover", "sensor", "valve", "scene", "button", "script"),
    )

    private val plain = HaIconAttributes()

    @Test
    fun `a glyph that changes with the state follows it`() {
        assertTrue(haGlyphFollowsState("lock.front_door", table, plain))
        assertTrue(haGlyphFollowsState("cover.gate", table, HaIconAttributes(deviceClass = "gate")))
    }

    @Test
    fun `a glyph no state changes is drawn at once`() {
        assertFalse(haGlyphFollowsState("scene.evening", table, plain))
        assertFalse(haGlyphFollowsState("button.doorbell", null, null)) { "it only runs, known or not" }
        assertFalse(haGlyphFollowsState("script.boiler", table, plain))
        assertFalse(haGlyphFollowsState("sensor.temperature", table, plain))
        assertFalse(haGlyphFollowsState("lock.front_door", table, HaIconAttributes(icon = "mdi:door")))
    }

    @Test
    fun `without the table or the attributes the glyph may follow the state`() {
        assertTrue(haGlyphFollowsState("sensor.temperature", null, plain))
        assertTrue(haGlyphFollowsState("light.kitchen", table, plain)) { "the table was not read for lights" }
        assertTrue(haGlyphFollowsState("sensor.temperature", table, null))
    }

    @Test
    fun `a device class decides on its own set`() {
        assertFalse(haGlyphFollowsState("valve.garden", table, HaIconAttributes(deviceClass = "water")))
        assertTrue(haGlyphFollowsState("cover.front_door", table, HaIconAttributes(deviceClass = "door")))
    }

    // The awning's own glyph is the same for every state, but where the bundled font lacks it the
    // plain set's stand-in is drawn, and that one changes when the awning closes.
    @Test
    fun `a state that changes only a stand-in glyph still follows`() {
        val awning = HaIconAttributes(deviceClass = "awning")

        assertEquals(
            haStateGlyphs(table, "cover.awning", "open", awning).first(),
            haStateGlyphs(table, "cover.awning", "closed", awning).first(),
        )
        assertTrue(haGlyphFollowsState("cover.awning", table, awning))
    }

    @Test
    fun `an item follows only an icon nobody chose`() {
        val icons = HaIconContext(mapOf("lock.front_door" to plain), table)

        assertTrue(haItemGlyphFollowsState(item("lock.front_door"), icons))
        assertFalse(haItemGlyphFollowsState(item("lock.front_door", icon = "mdi:door"), icons))
        assertFalse(haItemGlyphFollowsState(TemplateItem(actions = listOf(TapAction.DeepLink("app://x"))), icons))
    }

    @Test
    fun `an event's glyph on the item counts as the item's own`() {
        val resolved = resolveTemplateValues(
            content(item("lock.front_door")),
            TriggerPayload(icon = "mdi:bell-ring"),
            emptyMap(),
        ) as TileContent.Template

        assertFalse(haItemGlyphFollowsState(resolved.items.single(), HaIconContext(table = table)))
    }

    @Test
    fun `a glyph waits while its state is pending and goes neutral once the read settles without it`() {
        val tile = scenario(content(item("lock.front_door"), item("scene.evening")))
        val icons = HaIconContext(mapOf("lock.front_door" to plain, "scene.evening" to plain), table)

        val pending = entryOf(tile, icons, HaTileStates(pending = setOf("lock.front_door", "scene.evening")))
        val failed = entryOf(tile, icons, HaTileStates())

        assertEquals(setOf("lock.front_door"), pending.haPending)
        assertEquals(mapOf("scene.evening" to listOf("mdi:palette")), pending.haGlyphs)
        assertEquals(emptySet<String>(), failed.haPending)
        assertEquals(mapOf("scene.evening" to listOf("mdi:palette")), failed.haGlyphs)
    }

    @Test
    fun `a state that lands draws its own glyph and ends the wait`() {
        val tile = scenario(content(item("lock.front_door")))
        val icons = HaIconContext(mapOf("lock.front_door" to plain), table)

        val entry = entryOf(tile, icons, HaTileStates(values = mapOf("lock.front_door" to "unlocked")))

        assertEquals(emptySet<String>(), entry.haPending)
        assertEquals("mdi:lock-open-variant", entry.haGlyphs.getValue("lock.front_door").first())
        assertEquals(setOf("lock.front_door"), entry.accentedEntities)
    }

    @Test
    fun `an entity without a state draws what the table gives for it, greyed`() {
        val tile = scenario(content(item("cover.gate"), item("lock.front_door", icon = "mdi:door")))
        val icons = HaIconContext(mapOf("cover.gate" to HaIconAttributes(deviceClass = "gate")), table)
        val states = HaTileStates(
            unavailable = mapOf("cover.gate" to "unavailable", "lock.front_door" to "unknown"),
            pending = setOf("cover.gate"),
        )

        val entry = entryOf(tile, icons, states)

        assertEquals(emptySet<String>(), entry.haPending)
        assertEquals(listOf("mdi:gate-open", "mdi:window-open"), entry.haGlyphs.getValue("cover.gate"))
        assertEquals(setOf("cover.gate", "lock.front_door"), entry.haUnavailable)
    }

    private fun entryOf(tile: Scenario, icons: HaIconContext, states: HaTileStates): QueueEntry =
        sizeClassQueues(listOf(tile), emptyList(), 0L, states.values, icons, states).medium.entries.single()

    private fun item(entity: String, icon: String? = null) = TemplateItem(
        icon = icon,
        actions = listOf(TapAction.HaAction(service = "${entity.substringBefore('.')}.toggle", entity = entity)),
    )

    private fun content(vararg items: TemplateItem) =
        TileContent.Template(TemplateLayout.FOUR_ICONS, items = items.toList())

    private fun scenario(content: TileContent) = Scenario(
        id = "home",
        name = "Home",
        size = TileSize.GRID_2X2,
        content = content,
    )
}
