package app.cue.launcher.engine

import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class WatchItemKeyTest {

    private val gate = WatchItem(
        label = "Gate",
        icon = "gate",
        actions = listOf(TapAction.HaAction(service = "cover.open_cover", entity = "cover.gate")),
        run = WatchRun.ON_PHONE,
    )

    @Test
    fun `the key is short, stable and URL-safe`() {
        val key = watchItemKey("door", gate)

        assertEquals(16, key.length)
        assertEquals(key, watchItemKey("door", gate.copy()))
        assertEquals(true, key.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun `another label, other actions or another scenario make another key`() {
        val key = watchItemKey("door", gate)
        val garage = TapAction.HaAction(service = "cover.open_cover", entity = "cover.garage")
        val torch = TapAction.SystemAction(SystemActionType.FLASHLIGHT)

        assertNotEquals(key, watchItemKey("door", gate.copy(label = "Garage")))
        assertNotEquals(key, watchItemKey("door", gate.copy(label = null)))
        assertNotEquals(key, watchItemKey("door", gate.copy(actions = listOf(garage))))
        assertNotEquals(key, watchItemKey("door", gate.copy(actions = gate.actions + torch)))
        assertNotEquals(key, watchItemKey("garage", gate))
    }

    @Test
    fun `what only shows an item's state leaves its key alone`() {
        val key = watchItemKey("door", gate)

        assertEquals(key, watchItemKey("door", gate.copy(icon = "gate-open", enabled = false, macLocked = true)))
        assertEquals(key, watchItemKey("door", gate.copy(haGlyphs = listOf("gate-open"), protected = true)))
    }
}
