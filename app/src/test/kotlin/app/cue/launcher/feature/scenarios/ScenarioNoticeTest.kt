package app.cue.launcher.feature.scenarios

import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.WifiMode
import app.cue.launcher.engine.StateAspect
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.SystemStateSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScenarioNoticeTest {

    private val source = RecordingStateSource()

    @Test
    fun `a saved notice reads its own scenario's aspects, and only once`() = runTest {
        val saved = scenario(conditions = listOf(Condition.Charging(), Condition.Wifi(WifiMode.SSID, ssid = "Home")))

        val read = savedNoticeState(ScenarioNotice.Saved(saved), source).toList()

        assertEquals(listOf(setOf(StateAspect.POWER, StateAspect.WIFI)), source.asked)
        assertEquals(1, read.size)
    }

    @Test
    fun `a saved scenario without state conditions asks for no aspect`() = runTest {
        val read = savedNoticeState(ScenarioNotice.Saved(scenario(conditions = listOf(Condition.Manual))), source)
            .toList()

        assertEquals(listOf(emptySet<StateAspect>()), source.asked)
        assertEquals(listOf(SystemState()), read)
    }

    @Test
    fun `no other notice reads the state`() = runTest {
        val others = listOf(
            null,
            ScenarioNotice.Deleted(scenario(conditions = listOf(Condition.Charging()))),
            ScenarioNotice.Message("Exported"),
        )

        others.forEach { assertEquals(emptyList<SystemState>(), savedNoticeState(it, source).toList()) }
        assertEquals(emptyList<Set<StateAspect>>(), source.asked)
    }

    @Test
    fun `a first reading the scenario cannot be measured in gives way to the next one`() = runTest {
        val measured = SystemState(charging = true)
        val source = RecordingStateSource(
            flow {
                emit(SystemState())
                delay(100)
                emit(measured)
                awaitCancellation()
            },
        )

        val read = savedNoticeState(ScenarioNotice.Saved(scenario(conditions = listOf(Condition.Charging()))), source)
            .toList()

        assertEquals(listOf(measured), read)
        assertEquals(100, currentTime)
    }

    @Test
    fun `a reading that never settles is taken as it stands after the wait`() = runTest {
        val unmeasured = SystemState(audioOutput = true)
        val source = RecordingStateSource(
            flow {
                emit(SystemState())
                delay(100)
                emit(unmeasured)
                awaitCancellation()
            },
        )

        val read = savedNoticeState(ScenarioNotice.Saved(scenario(conditions = listOf(Condition.Charging()))), source)
            .toList()

        assertEquals(listOf(unmeasured), read)
        assertEquals(500, currentTime)
    }
}

private class RecordingStateSource(
    private val states: Flow<SystemState> = flowOf(SystemState(), SystemState(charging = true)),
) : SystemStateSource {

    val asked = mutableListOf<Set<StateAspect>>()

    override fun observeState(): Flow<SystemState> = error("the whole state is never read for a notice")

    override fun observeState(aspects: Set<StateAspect>): Flow<SystemState> {
        asked += aspects
        return states
    }
}
