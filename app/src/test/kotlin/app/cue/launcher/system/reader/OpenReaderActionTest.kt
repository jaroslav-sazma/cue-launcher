package app.cue.launcher.system.reader

import app.cue.launcher.data.aichat.GroundingProblem
import app.cue.launcher.data.aichat.InventorySnapshot
import app.cue.launcher.data.aichat.description
import app.cue.launcher.data.aichat.groundingProblems
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.system.ActionOutcome
import app.cue.launcher.system.ActionRoute
import app.cue.launcher.system.ReaderOpened
import app.cue.launcher.system.readerOutcome
import app.cue.launcher.system.systemActionRoute
import app.cue.launcher.system.unavailableSystemActions
import app.cue.launcher.system.watch.tapResultOf
import app.cue.launcher.wearcontract.WatchTapResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OpenReaderActionTest {

    @Test
    fun `open_reader goes to the reader, says so when it is off, and fails when it cannot start`() {
        assertEquals(ActionRoute.OpenReader, systemActionRoute(SystemActionType.OPEN_READER))
        assertEquals(ActionOutcome.DONE, readerOutcome(ReaderOpened.OPENED))
        assertEquals(ActionOutcome.READER_OFF, readerOutcome(ReaderOpened.OFF))
        assertEquals(ActionOutcome.FAILED, readerOutcome(ReaderOpened.FAILED))
        assertEquals(WatchTapResult.TARGET_MISSING, tapResultOf(ActionOutcome.READER_OFF))
    }

    @Test
    fun `open_reader is unavailable exactly while the reader is off`() {
        assertEquals(emptySet<SystemActionType>(), unavailableSystemActions(tvRemoteResolves = true, readerOn = true))
        assertEquals(
            setOf(SystemActionType.OPEN_READER),
            unavailableSystemActions(tvRemoteResolves = true, readerOn = false),
        )
        assertEquals(
            setOf(SystemActionType.TV_REMOTE, SystemActionType.OPEN_READER),
            unavailableSystemActions(tvRemoteResolves = false, readerOn = false),
        )
    }

    @Test
    fun `an AI chat draft with open_reader is held back while the reader is off`() {
        val draft = Scenario(
            id = "draft",
            name = "Draft",
            size = TileSize.GRID_1X1,
            content = TileContent.Template(
                TemplateLayout.ICON_TEXT,
                items = listOf(TemplateItem(actions = listOf(TapAction.SystemAction(SystemActionType.OPEN_READER)))),
            ),
        )
        val on = InventorySnapshot()
        val off = InventorySnapshot(unavailableSystemActions = setOf(SystemActionType.OPEN_READER))

        assertEquals(
            listOf(GroundingProblem.UnavailableSystemAction(SystemActionType.OPEN_READER)),
            groundingProblems(draft, off),
        )
        assertEquals(emptyList<GroundingProblem>(), groundingProblems(draft, on))
    }

    @Test
    fun `the chat is told the reader is switched off, not that the phone lacks it`() {
        val text = GroundingProblem.UnavailableSystemAction(SystemActionType.OPEN_READER).description()

        assertTrue("switched off in Launcher settings" in text) { text }
        assertFalse("not available on this phone" in text) { text }
    }
}
