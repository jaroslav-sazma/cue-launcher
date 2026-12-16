package app.cue.launcher.system.watch

import app.cue.launcher.data.scenario.SemanticStyle
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileProgress
import app.cue.launcher.data.scenario.TileProgressSegment
import app.cue.launcher.engine.SavedPlace
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.WatchItem
import app.cue.launcher.engine.WatchProjection
import app.cue.launcher.engine.WatchRun
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WatchProgressMark
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.WatchSemantic
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchContentMappingTest {

    @Test
    fun `entries keep the projection's order, times and texts`() {
        val content = watchContentOf(
            WatchProjection(
                generatedAt = 10,
                horizonEnd = 20,
                entries = listOf(entry("a", validUntil = 15), entry("b", isStatic = true, validFrom = 0)),
            ),
            place = null,
        )

        assertEquals(10L to 20L, content.generatedAt to content.horizonEnd)
        assertEquals(listOf("a" to 0, "b" to 1), content.entries.map { it.scenarioId to it.order })
        val first = content.entries.first()
        assertEquals(WatchLayout.TEXT_TWO_ICONS, first.layout)
        assertEquals(WatchSemantic.CAUTION, first.semantic)
        assertEquals("Door" to "Front", first.text to first.text2)
        assertEquals(5L to 15L, first.validFrom to first.validUntil)
        assertEquals(listOf(WatchProgressMark(3, WatchSemantic.SAFE)), first.progress?.segments)
        assertNull(content.entries.last().validUntil)
    }

    @Test
    fun `an app opens on the watch by its package and shows its icon`() {
        val item = mapped(WatchItem(label = "Maps", icon = null, actions = listOf(APP), run = WatchRun.WATCH_FIRST))

        assertEquals(WatchRunClass.TRY_WATCH, item.run)
        assertEquals(WatchOpenHint(packageName = "com.example.maps"), item.open)
        assertEquals("com.example.maps", item.appPackage)
        assertEquals(emptyList<String>(), item.glyphs)
    }

    @Test
    fun `a link opens by its address, the saved place by its coordinates, and none without a place`() {
        val web = TapAction.DeepLink("https://example.org")
        val link = mapped(WatchItem(null, "mdi:web", actions = listOf(web), run = WatchRun.WATCH_FIRST))
        val showPlace = listOf(system(SystemActionType.SHOW_PLACE))
        val place = WatchItem(null, null, actions = showPlace, run = WatchRun.WATCH_FIRST)

        assertEquals(WatchOpenHint(uri = "https://example.org"), link.open)
        assertEquals(listOf("web"), link.glyphs)
        assertEquals(
            WatchOpenHint(
                uri = "geo:50.087000,14.421000?q=50.087000,14.421000",
                walkUri = "google.navigation:q=50.087000,14.421000&mode=w",
            ),
            mapped(place, SavedPlace(50.087, 14.421, savedAt = 1)).open,
        )
        assertNull(mapped(place).open)
        assertEquals(listOf("map-marker"), mapped(place).glyphs)
    }

    @Test
    fun `a link the phone refuses is not handed to the watch to open`() {
        val spoof = TapAction.DeepLink("https://evil.example\\@bank.example/")
        val item = mapped(WatchItem(null, "mdi:web", actions = listOf(spoof), run = WatchRun.WATCH_FIRST))

        assertNull(item.open)
    }

    @Test
    fun `an item that remembers the place reads it on the watch, unless something in it needs the phone`() {
        val remember = system(SystemActionType.REMEMBER_PLACE)
        val alone = WatchItem(null, null, actions = listOf(remember), run = WatchRun.PHONE_SCREEN)
        val withSettings = alone.copy(actions = listOf(remember, system(SystemActionType.OPEN_SETTINGS)))

        assertTrue(mapped(alone).readsPlace)
        assertEquals(WatchRunClass.PHONE_SCREEN, mapped(alone).run) { "what a watch without it does" }
        assertFalse(mapped(withSettings).readsPlace)
        val torch = alone.copy(actions = listOf(system(SystemActionType.FLASHLIGHT)), run = WatchRun.ON_PHONE)
        assertFalse(mapped(torch).readsPlace)
    }

    @Test
    fun `what runs on the phone carries no hint, and its glyphs fall back as on the phone`() {
        val open = TapAction.HaAction("cover.open_cover", "cover.gate", JsonObject(emptyMap()), confirm = true)
        val ha = mapped(
            WatchItem(
                label = "Gate",
                icon = null,
                haGlyphs = listOf("gate"),
                actions = listOf(open),
                run = WatchRun.ON_PHONE,
                protected = true,
            ),
        )

        assertEquals(WatchRunClass.PHONE, ha.run)
        assertNull(ha.open)
        assertEquals(true, ha.protected)
        assertEquals(listOf("gate", "home-assistant"), ha.glyphs)
    }

    @Test
    fun `the Mac's lock button shows its state and is enabled only while the Mac is unlocked`() {
        val lock = WatchItem(null, null, actions = listOf(system(SystemActionType.MAC_LOCK)), run = WatchRun.ON_PHONE)

        val locked = mapped(lock.copy(macLocked = true, enabled = false))
        val away = mapped(lock.copy(macLocked = null, enabled = false))
        val unlocked = mapped(lock.copy(macLocked = false, enabled = true))

        assertEquals(listOf("lock", "laptop"), locked.glyphs)
        assertEquals(listOf("laptop-off", "laptop"), away.glyphs)
        assertEquals(listOf("laptop"), unlocked.glyphs)
        assertEquals(listOf(false, false, true), listOf(locked, away, unlocked).map { it.enabled })
        assertEquals(listOf(true, null, false), listOf(locked, away, unlocked).map { it.macLocked })
    }

    @Test
    fun `each item keeps its index for the tap, and every run has its class`() {
        val runs = WatchRun.entries.map { run -> WatchItem(null, null, actions = listOf(APP), run = run) }
        val content = watchContentOf(
            WatchProjection(0, 0, listOf(entry("a").copy(items = runs))),
            place = null,
        )

        val items = content.entries.single().items
        assertEquals(listOf(0, 1, 2, 3), items.map { it.index })
        assertEquals(
            listOf(WatchRunClass.PHONE, WatchRunClass.PHONE_SCREEN, WatchRunClass.TRY_WATCH, WatchRunClass.NEVER),
            items.map { it.run },
        )
    }

    private fun mapped(item: WatchItem, place: SavedPlace? = null): WatchContentItem =
        watchContentOf(WatchProjection(0, 0, listOf(entry("a").copy(items = listOf(item)))), place)
            .entries.single().items.single()

    private fun entry(
        id: String,
        isStatic: Boolean = false,
        validFrom: Long = 5,
        validUntil: Long? = null,
    ) = WatchEntry(
        scenarioId = id,
        name = id,
        priority = 0,
        isStatic = isStatic,
        layout = TemplateLayout.TEXT_TWO_ICONS,
        text = "Door",
        text2 = "Front",
        items = emptyList(),
        progress = TileProgress(value = 1, max = 3, segments = listOf(TileProgressSegment(3, SemanticStyle.SAFE))),
        semantic = SemanticStyle.CAUTION,
        since = validFrom,
        validFrom = validFrom,
        validUntil = validUntil,
    )

    private fun system(type: SystemActionType) = TapAction.SystemAction(type)

    private companion object {
        val APP = TapAction.App("com.example.maps")
    }
}
