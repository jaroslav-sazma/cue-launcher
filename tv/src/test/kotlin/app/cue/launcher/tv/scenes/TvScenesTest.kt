package app.cue.launcher.tv.scenes

import androidx.datastore.core.DataStoreFactory
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.ScenarioFormat
import app.cue.launcher.data.scenario.TvPayload
import app.cue.launcher.engine.WallClock
import app.cue.launcher.tv.settings.ManualScene
import app.cue.launcher.tv.settings.TvSettingsRepository
import app.cue.launcher.tv.settings.TvSettingsSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class TvScenesTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `a scene switched on by hand is still on after a restart, until it ends`() = runTest {
        val clock = FakeClock(NOW)
        val first = Graph(dir, clock)
        first.scenes.insert(ScenarioFormat.encodeScene(MOVIE))
        first.scenes.switchOn("movie", ManualChoice.OneHour)
        first.close()

        val again = Graph(dir, clock)
        assertEquals(ManualScene("movie", since = NOW, until = NOW + HOUR), again.settings.manualScene.first())
        assertEquals(MOVIE, again.scenes.state(flowOf(Unit)).first().winner)

        clock.now = NOW + HOUR
        assertNull(again.scenes.state(flowOf(Unit)).first().winner)
        again.close()
    }

    @Test
    fun `a switch its window ended while the screen was away is cleared at the next start`() = runTest {
        val clock = FakeClock(NOW)
        val graph = Graph(dir, clock)
        graph.scenes.insert(ScenarioFormat.encodeScene(LUNCH))
        graph.scenes.switchOn("lunch", ManualChoice.UntilOff)
        assertEquals(LUNCH, graph.scenes.state(flowOf(Unit)).first().winner)

        clock.now = NOW + 2 * HOUR
        assertNull(graph.scenes.state(flowOf(Unit)).first().winner)
        assertNull(graph.settings.manualScene.first())
        graph.close()
    }

    @Test
    fun `switching off and deleting clear the switch`() = runTest {
        val graph = Graph(dir, FakeClock(NOW))
        graph.scenes.insert(ScenarioFormat.encodeScene(MOVIE))
        graph.scenes.switchOn("movie", ManualChoice.UntilOff)
        graph.scenes.switchOff("other")
        assertEquals("movie", graph.settings.manualScene.first()?.sceneId)

        graph.scenes.switchOff("movie")
        assertNull(graph.settings.manualScene.first())

        graph.scenes.switchOn("movie", ManualChoice.UntilMidnight)
        graph.scenes.delete("movie")
        assertNull(graph.settings.manualScene.first())
        assertEquals(emptyList<SceneStatus>(), graph.scenes.state(flowOf(Unit)).first().scenes)
        graph.close()
    }

    @Test
    fun `the winner follows the ticks, the store and the end of a switch while collected`() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val clock = FakeClock(NOW)
            val graph = Graph(dir, clock)
            graph.scenes.insert(ScenarioFormat.encodeScene(MOVIE))
            val ticks = MutableStateFlow(0)
            val seen = mutableListOf<String?>()
            val job = launch(dispatcher) { graph.scenes.state(ticks).collect { seen += it.winner?.id } }
            settle()

            withContext(Dispatchers.Default) { graph.scenes.switchOn("movie", ManualChoice.OneHour) }
            settle()
            clock.now = NOW + HOUR
            advanceTimeBy(HOUR + 1)
            runCurrent()
            settle()

            withContext(Dispatchers.Default) { graph.scenes.insert(ScenarioFormat.encodeScene(EVENING)) }
            settle()
            ticks.value = 1
            settle()

            assertEquals(listOf(null, "movie", null, "evening"), seen)
            job.cancelAndJoin()
            graph.close()
        }
    }

    // The store and the settings do their work on real dispatchers; the test waits for it to land.
    private suspend fun kotlinx.coroutines.test.TestScope.settle() {
        repeat(SETTLE_ROUNDS) {
            withContext(Dispatchers.Default) { Thread.sleep(SETTLE_MILLIS) }
            runCurrent()
        }
    }

    private class Graph(dir: File, clock: WallClock) {
        private val job = Job()
        val settings = TvSettingsRepository(
            DataStoreFactory.create(
                serializer = TvSettingsSerializer,
                scope = CoroutineScope(Dispatchers.IO + job),
                produceFile = { File(dir, "tv_settings.json") },
            ),
        )
        val scenes = TvScenes(SceneStore(SceneFiles(File(dir, SCENES_DIR))), settings, clock)

        suspend fun close() = job.cancelAndJoin()
    }

    private class FakeClock(var now: Long) : WallClock {
        override fun nowMillis(): Long = now

        override fun zone(): ZoneId = ZONE
    }

    private companion object {
        val ZONE: ZoneId = ZoneId.of("Europe/Prague")

        // Monday 7 December 2026, 12:00 in Prague.
        const val NOW = 1_796_641_200_000L
        const val HOUR = 3_600_000L
        const val SETTLE_ROUNDS = 5
        const val SETTLE_MILLIS = 20L

        val MOVIE = Scene(
            id = "movie",
            name = "Movie",
            priority = 9,
            conditions = listOf(Condition.Manual),
            tv = TvPayload(),
        )
        val LUNCH = Scene(
            id = "lunch",
            name = "Lunch",
            conditions = listOf(Condition.TimeWindow(from = "11:00", to = "13:00"), Condition.Manual),
            tv = TvPayload(),
        )
        val EVENING = Scene(
            id = "evening",
            name = "Evening",
            conditions = listOf(Condition.TimeWindow(from = "12:00", to = "18:00")),
            tv = TvPayload(),
        )
    }
}
