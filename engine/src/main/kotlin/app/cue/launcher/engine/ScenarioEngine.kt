package app.cue.launcher.engine

import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TriggerPayload
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

@SingleIn(AppScope::class)
@Inject
class ScenarioEngine(
    private val scenarios: ScenarioSource,
    private val activations: ActivationStore,
    private val clock: WallClock,
    private val haStates: HaStateSource,
    private val macLock: MacLockSource,
) {

    // The states are followed for as long as the set of followed entities stays the same: an
    // activation that changes no entity must not restart the Home Assistant connection.
    val queues: Flow<BentoQueues> =
        combine(scenarios.observeScenarios(), activations.observeActivations(), ::EngineInput)
            .distinctUntilChanged()
            .map { input ->
                val now = clock.nowMillis()
                EngineFrame(
                    input = input,
                    follows = EngineFollows(
                        refs = haStateRefs(input.scenarios, input.activations, now),
                        glyphRefs = haGlyphRefs(input.scenarios, input.activations, now),
                        macLock = macLockShown(input.scenarios, input.activations, now),
                    ),
                )
            }
            .flatMapLatestBy(EngineFrame::follows) { follows, frames ->
                val glyphRefs = follows.glyphRefs
                combine(
                    haStates.observeTileStates(follows.refs, glyphRefs),
                    haStates.observeAttributes(glyphRefs),
                    haStates.observeIcons(glyphRefs.mapTo(mutableSetOf()) { it.substringBefore('.') }),
                    if (follows.macLock) macLock.observeLocked() else flowOf(null),
                    frames,
                ) { states, attributes, icons, macLocked, frame ->
                    val context = HaIconContext(attributes, icons)
                    val at = clock.nowMillis()
                    val input = frame.input
                    sizeClassQueues(input.scenarios, input.activations, at, states.values, context, states)
                        .withMacLocked(macLocked)
                }
            }
            .distinctUntilChanged()

    suspend fun activate(
        scenario: Scenario,
        payload: TriggerPayload = TriggerPayload.EMPTY,
        trigger: Condition.InstantCondition? = null,
        firedAt: Long? = null,
    ): Activation? {
        val now = clock.nowMillis()
        // An expired row the prune has not reached yet is no previous one: the tile starts afresh.
        val previous = activations.activation(scenario.id)?.takeUnless { it.isExpired(now) }
        val at = Instant.ofEpochMilli(firedAt ?: now).atZone(clock.zone())
        val activation = activationOf(scenario, at, previous, payload, trigger) ?: return null
        activations.activate(activation)
        return activation
    }

    suspend fun deactivate(scenarioId: String): Boolean = activations.deactivate(scenarioId)

    suspend fun deactivateIfUnchanged(activation: Activation): Boolean =
        activations.deactivateIfUnchanged(activation)

    suspend fun pruneExpired(): Int = activations.pruneExpired(clock.nowMillis())

    suspend fun runForeground() {
        pruneExpired()
        haStates.refresh()
        activations.observeActivations()
            .map { running -> running.mapNotNull(Activation::expiresAt).minOrNull() }
            .distinctUntilChanged()

            .collectLatest { soonest ->
                if (soonest == null) return@collectLatest
                val wait = soonest - clock.nowMillis()
                if (wait > 0) delay(wait)

                pruneExpired()
            }
    }
}

private data class EngineInput(
    val scenarios: List<Scenario>,
    val activations: List<Activation>,
)

private data class EngineFollows(
    val refs: Set<String>,
    val glyphRefs: Set<String>,
    val macLock: Boolean,
)

private data class EngineFrame(val input: EngineInput, val follows: EngineFollows)

// flatMapLatest that restarts only when the key changes: values under the same key go to the
// running transform as its latest value, where flatMapLatest would cancel it and start anew. It
// never completes, unlike flatMapLatest: a transform's values are a StateFlow, which never ends.
internal fun <T, K, R> Flow<T>.flatMapLatestBy(
    key: (T) -> K,
    transform: (key: K, values: Flow<T>) -> Flow<R>,
): Flow<R> = channelFlow {
    var latest: MutableStateFlow<T>? = null
    var running: Job? = null
    var runningKey: K? = null
    collect { value ->
        val valueKey = key(value)
        val current = latest
        if (current != null && valueKey == runningKey) {
            current.value = value
        } else {
            running?.cancelAndJoin()
            val values = MutableStateFlow(value)
            latest = values
            runningKey = valueKey
            running = launch { transform(valueKey, values).collect { send(it) } }
        }
    }
}
