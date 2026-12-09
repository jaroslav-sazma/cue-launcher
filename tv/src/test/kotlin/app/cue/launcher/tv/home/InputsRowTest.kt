package app.cue.launcher.tv.home

import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.TvPayload
import app.cue.launcher.tv.R
import app.cue.launcher.tv.inputs.InputConnection
import app.cue.launcher.tv.inputs.InputKind
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.scenes.SceneState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The opt-in row of the TV's inputs: the switch, the TV's list, a scene's rows, focus and OK.
@OptIn(ExperimentalCoroutinesApi::class)
class InputsRowTest {

    @Test
    fun `with the switch off the TV's inputs are never asked for`() = runTest {
        var collected = 0
        val reports = collect(MutableStateFlow(false)) {
            flow {
                collected++
                emit(INPUTS)
            }
        }

        assertEquals(0, collected)
        assertEquals(listOf(InputsReport(on = false, inputs = null)), reports)
    }

    @Test
    fun `switched on, the inputs come only after a report of none read yet, and off ends the reading`() =
        runTest {
            val switch = MutableStateFlow(true)
            var closed = 0
            val reports = collect(switch) {
                callbackFlow {
                    trySend(INPUTS)
                    awaitClose { closed++ }
                }
            }
            assertEquals(
                listOf(InputsReport(on = true, inputs = null), InputsReport(on = true, inputs = INPUTS)),
                reports,
            )
            assertEquals(0, closed)

            switch.value = false
            runCurrent()

            assertEquals(1, closed)
            assertEquals(InputsReport(on = false, inputs = null), reports.last())
        }

    private fun TestScope.collect(switch: Flow<Boolean>, source: () -> Flow<List<TvInput>>): List<InputsReport> {
        val reports = mutableListOf<InputsReport>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            inputsWhileOn(switch, source).collect { reports += it }
        }
        return reports
    }

    @Test
    fun `with the switch off the source sends nothing and there is no row`() {
        val home = LauncherHome()

        home.state.inputs.accept(emptyList())

        assertTrue(home.state.inputs.items.isEmpty())
        assertFalse(home.state.inputsMode)
    }

    @Test
    fun `switched on, the TV's inputs fill the row and the hero speaks of the one in focus`() {
        val home = withInputs()
        home.focusInput("hdmi2")

        assertEquals(listOf("tuner", "hdmi1", "hdmi2"), home.state.inputs.cardKeys)
        assertTrue(home.state.inputsMode)
        val hero = requireNotNull(heroContentOf(home.state, permanentlyDenied = false, home.actions))
        val text = home.actions
        assertEquals(text.string(R.string.tv_inputs_kicker), hero.kicker)
        assertEquals("HDMI 2", hero.title)
        val meta = listOf(text.string(R.string.tv_inputs_kind_hdmi), text.string(R.string.tv_inputs_disconnected))
        assertEquals(meta, hero.meta)
        assertEquals(false, homeCollapsedOf(home.state, permanentlyDenied = false, home.actions))
    }

    @Test
    fun `on with nothing reported leaves no row, and the settings can tell that from not read yet`() {
        val home = LauncherHome()
        home.state.inputs.switch(true)
        assertNull(home.state.inputs.reported)

        home.state.inputs.accept(emptyList())

        assertEquals(emptyList<TvInput>(), home.state.inputs.reported)
        assertTrue(home.state.inputs.items.isEmpty())
    }

    @Test
    fun `the settings' row switches the row on and off`() {
        val home = LauncherHome()

        home.state.inputs.switch(false)
        home.state.toggleInputsRow()
        home.state.inputs.switch(true)
        home.state.toggleInputsRow()

        assertEquals(listOf(true, false), home.actions.inputsRow)
    }

    @Test
    fun `a scene that does not list inputs hides the row, and one that lists them keeps it`() {
        val home = withInputs()

        home.scene(TvPayload(rows = listOf("continue", "news")))
        assertTrue(home.state.inputs.items.isEmpty())
        assertEquals(3, home.state.inputs.reported?.size)

        home.scene(TvPayload(rows = listOf("inputs")))
        assertEquals(3, home.state.inputs.items.size)

        home.scene(null)
        assertEquals(3, home.state.inputs.items.size)
    }

    @Test
    fun `a scene hiding the row under focus hands focus on`() {
        val home = withInputs()
        home.focusInput("hdmi1")

        home.scene(TvPayload(rows = listOf("news")))

        assertEquals(PendingFocus.Away, home.state.inputs.pendingFocus)
    }

    @Test
    fun `an input that went away under focus hands it to the one now at its place`() {
        val home = withInputs()
        home.focusInput("hdmi1")

        home.state.inputs.accept(INPUTS.filter { it.id != "hdmi1" })

        assertEquals(PendingFocus.Card("hdmi2"), home.state.inputs.pendingFocus)
    }

    @Test
    fun `OK switches to the input, and 2x Home switches to it again`() {
        val home = withInputs()
        home.focusInput("hdmi1")

        home.state.openInput(INPUTS[1])
        home.state.onStop(interactive = true)
        home.state.onHomeIntent(atMillis = 0L, returning = true)
        val second = home.state.onHomeIntent(atMillis = 100L, returning = true)

        assertEquals(listOf("hdmi1"), home.actions.launched)
        assertEquals(HomeOutcome.Relaunched, second)
        assertEquals(listOf("hdmi1"), home.actions.relaunched)
    }

    @Test
    fun `an input nothing answers says so, and leaves 2x Home as it was`() {
        val home = withInputs()
        home.actions.inputLaunchWorks = false

        home.state.openInput(INPUTS[0])

        assertEquals(home.actions.string(R.string.tv_toast_input_failed), home.state.toast.message?.text)
        assertNull(home.state.launches.last)
    }

    @Test
    fun `holding OK on an input says there is nothing more`() {
        val home = withInputs()

        home.state.showInputHint()

        assertEquals(home.actions.string(R.string.tv_toast_no_options), home.state.toast.message?.text)
    }

    @Test
    fun `Back goes to the row's first input, then to Home's start`() {
        val home = withInputs()
        home.focusInput("hdmi2")

        assertEquals(BackStep.ToRowStart, home.state.onBack())
        assertSame(home.state.inputs.requesterFor("tuner"), home.state.focus.pending?.requester)
        home.land()

        assertEquals(BackStep.ToSectionStart, home.state.onBack())
        home.land()
        assertEquals(HomeArea.Continue, home.state.homeArea)
    }

    @Test
    fun `from the header the anchor is the input, and the other rows dim`() {
        val home = withInputs()
        home.focusInput("hdmi1")

        home.state.headerHasFocus = true

        assertEquals(Anchor(AnchorArea.Inputs, "hdmi1"), home.state.ghost)
        assertFalse(homeRowDimmed(HomeArea.Inputs, home.state.homeArea, home.state.ghost, null))
        assertTrue(homeRowDimmed(HomeArea.News, home.state.homeArea, home.state.ghost, null))
        assertEquals(BackStep.ToAnchor, home.state.onBack())
        assertSame(home.state.inputs.requesterFor("hdmi1"), home.state.focus.pending?.requester)
    }

    private fun withInputs(): LauncherHome = LauncherHome().apply {
        state.inputs.switch(true)
        state.inputs.accept(INPUTS)
    }

    private fun LauncherHome.scene(look: TvPayload?) {
        val winner = look?.let { Scene(id = "s", name = "S", tv = it) }
        this.look.value = HomeLook(scenes = SceneState(emptyList(), winner = winner))
        state.applyRows()
    }

    private companion object {
        val INPUTS = listOf(
            TvInput("tuner", "Anténa", InputKind.Tuner, passthrough = false, packageName = "tv.tuner"),
            TvInput("hdmi1", "HDMI 1", InputKind.Hdmi, passthrough = true, packageName = "tv.input"),
            TvInput(
                "hdmi2",
                "HDMI 2",
                InputKind.Hdmi,
                passthrough = true,
                packageName = "tv.input",
                connection = InputConnection.Disconnected,
            ),
        )
    }
}
