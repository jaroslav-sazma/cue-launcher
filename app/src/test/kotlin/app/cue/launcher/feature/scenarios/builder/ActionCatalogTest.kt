package app.cue.launcher.feature.scenarios.builder

import app.cue.launcher.data.scenario.SystemActionType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ActionCatalogTest {

    @Test
    fun `the catalog has five choices in wireframe order`() {
        assertEquals(
            listOf(
                ActionChoice.OPEN_APP,
                ActionChoice.IN_APP,
                ActionChoice.SYSTEM,
                ActionChoice.HA,
                ActionChoice.URI,
            ),
            ACTION_CATALOG,
        )
    }

    @Test
    fun `the catalog offers every choice exactly once`() {
        assertEquals(ActionChoice.entries.toSet(), ACTION_CATALOG.toSet())
        assertEquals(ACTION_CATALOG.size, ACTION_CATALOG.distinct().size)
    }

    @Test
    fun `the system action catalog knows the whole format enum`() {
        assertEquals(SystemActionType.entries.toSet(), SYSTEM_ACTION_CATALOG.toSet())
        assertEquals(SYSTEM_ACTION_CATALOG.size, SYSTEM_ACTION_CATALOG.distinct().size)
    }

    @Test
    fun `sections are in wireframe order and nothing drops out`() {
        val sections = systemActionSections()

        assertEquals(
            listOf(
                SystemActionSection.SOUND,
                SystemActionSection.DEVICE,
                SystemActionSection.PLACE,
                SystemActionSection.MAC,
                SystemActionSection.VAULT,
                SystemActionSection.READER,
                SystemActionSection.PANELS,
            ),
            sections.map { it.section },
        )
        assertEquals(SYSTEM_ACTION_CATALOG, sections.flatMap { it.actions })
    }

    @Test
    fun `the vault's actions are always offered, in a section of their own, the toggle first`() {
        val unpaired = systemActionSections(unavailable = unpairedSystemActions(bridgePaired = false))

        assertEquals(
            listOf(SystemActionType.VAULT_TOGGLE, SystemActionType.VAULT_UNLOCK, SystemActionType.VAULT_LOCK),
            unpaired.single { it.section == SystemActionSection.VAULT }.actions,
        )
    }

    @Test
    fun `sound holds both sides of the toggle`() {
        val sound = systemActionSections().first { it.section == SystemActionSection.SOUND }

        assertTrue(SystemActionType.DND_OFF in sound.actions)
        assertTrue(SystemActionType.RINGER_NORMAL in sound.actions)
    }

    @Test
    fun `an empty section is not produced`() {
        val sections = systemActionSections(listOf(SystemActionType.FLASHLIGHT))

        assertEquals(listOf(SystemActionSection.DEVICE), sections.map { it.section })
    }

    @Test
    fun `the TV remote sits beside the flashlight while Google TV can open it`() {
        val device = systemActionSections().first { it.section == SystemActionSection.DEVICE }

        assertEquals(listOf(SystemActionType.FLASHLIGHT, SystemActionType.TV_REMOTE), device.actions)
    }

    @Test
    fun `an action the phone cannot run is not offered, and the rest stays`() {
        val sections = systemActionSections(unavailable = setOf(SystemActionType.TV_REMOTE))

        assertFalse(sections.any { SystemActionType.TV_REMOTE in it.actions })
        assertEquals(SYSTEM_ACTION_CATALOG - SystemActionType.TV_REMOTE, sections.flatMap { it.actions })
    }

    @Test
    fun `Lock the Mac is offered only with a Mac paired, in a section of its own`() {
        val unpaired = systemActionSections(unavailable = unpairedSystemActions(bridgePaired = false))
        val paired = systemActionSections(unavailable = unpairedSystemActions(bridgePaired = true))

        assertFalse(unpaired.any { it.section == SystemActionSection.MAC })
        assertEquals(SYSTEM_ACTION_CATALOG - SystemActionType.MAC_LOCK, unpaired.flatMap { it.actions })
        assertEquals(listOf(SystemActionType.MAC_LOCK), paired.single { it.section == SystemActionSection.MAC }.actions)
    }

    @Test
    fun `Open the reader is offered only while the reader is on, in a section of its own`() {
        val off = systemActionSections(unavailable = setOf(SystemActionType.OPEN_READER))
        val on = systemActionSections()

        assertFalse(off.any { it.section == SystemActionSection.READER })
        assertEquals(SYSTEM_ACTION_CATALOG - SystemActionType.OPEN_READER, off.flatMap { it.actions })
        val section = on.single { it.section == SystemActionSection.READER }
        assertEquals(listOf(SystemActionType.OPEN_READER), section.actions)
    }

    @Test
    fun `special access is only needed for Do Not Disturb`() {
        val needing = SYSTEM_ACTION_CATALOG.filter(::systemActionNeedsDndAccess)

        assertEquals(listOf(SystemActionType.DND_ON, SystemActionType.DND_OFF), needing)
        assertFalse(systemActionNeedsDndAccess(SystemActionType.RINGER_SILENT))
    }
}
