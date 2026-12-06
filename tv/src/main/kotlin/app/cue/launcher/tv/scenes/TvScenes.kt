package app.cue.launcher.tv.scenes

import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.engine.WallClock
import app.cue.launcher.tv.settings.ManualScene
import app.cue.launcher.tv.settings.TvSettingsRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

// The scenes and which of them the launcher wears. Nothing here runs on its own: the winner is worked
// out while the caller collects state(), which the home screen does only while it is started, on
// every minute tick it passes in, every change of the store and every switch by hand; a manual
// activation that ran out while the screen was away is simply found ended at the next start, and one
// whose time window closed meanwhile is found broken then and cleared.
@SingleIn(AppScope::class)
@Inject
class TvScenes(
    private val store: SceneStore,
    private val settings: TvSettingsRepository,
    private val clock: WallClock,
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    fun state(ticks: Flow<*>): Flow<SceneState> =
        combine(store.scenes, settings.manualScene, ticks) { scenes, manual, _ -> SceneInput(scenes, manual) }
            .transformLatest { input ->
                val activation = input.manual?.toActivation()
                // The end of a manual activation falls between two minute ticks; it is waited for
                // exactly, and only as long as the collection lasts.
                while (true) {
                    val now = clock.nowMillis()
                    brokenActivation(input.scenes, activation, now, clock.zone())?.let {
                        settings.clearManualScene(it.scenarioId)
                    }
                    emit(sceneStateOf(input.scenes, activation, now, clock.zone()))
                    val end = nextManualEnd(activation, now) ?: break
                    delay(end - now)
                }
            }
            .distinctUntilChanged()

    suspend fun switchOn(sceneId: String, choice: ManualChoice) {
        val now = clock.nowMillis()
        settings.setManualScene(ManualScene(sceneId, since = now, until = manualExpiry(choice, now, clock.zone())))
    }

    suspend fun switchOff(sceneId: String) {
        settings.clearManualScene(sceneId)
    }

    suspend fun insert(document: String): SceneInsert = store.insert(document).also { inserted ->
        if (inserted is SceneInsert.Stored) settings.bumpConfigVersion()
    }

    suspend fun delete(sceneId: String) {
        if (store.delete(sceneId)) settings.bumpConfigVersion()
        settings.clearManualScene(sceneId)
    }
}

private data class SceneInput(val scenes: List<Scene>, val manual: ManualScene?)

fun ManualScene.toActivation(): Activation = Activation(scenarioId = sceneId, since = since, expiresAt = until)

// The moment the manual activation runs out, while it is still ahead; a time window's edge needs no
// such moment, the minute ticks reach it.
fun nextManualEnd(manual: Activation?, now: Long): Long? = manual?.expiresAt?.takeIf { it > now }
