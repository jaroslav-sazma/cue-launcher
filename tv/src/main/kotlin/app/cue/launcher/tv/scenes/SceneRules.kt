package app.cue.launcher.tv.scenes

import androidx.compose.runtime.Immutable
import app.cue.launcher.data.scenario.ALL_WEEK_DAYS
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.TvPayload
import app.cue.launcher.engine.ClockState
import app.cue.launcher.engine.ConditionOutcome
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.instantTriggerAllowed
import app.cue.launcher.engine.nextOccurrenceMillis
import app.cue.launcher.engine.stateGateOutcome
import java.time.Instant
import java.time.ZoneId

// How long a scene switched on by hand stays on, as the scenes page offers it.
enum class ManualChoice { OneHour, ThreeHours, UntilMidnight, UntilOff }

// manualUntil is set while the scene's own manual activation runs: the moment it ends, or null when
// it runs until it is switched off. switchable says whether switching it on by hand would take now.
@Immutable
data class SceneStatus(
    val scene: Scene,
    val active: Boolean,
    val manual: Boolean,
    val manualOn: Boolean = false,
    val manualUntil: Long? = null,
    val switchable: Boolean = false,
)

// The scenes in the order the winner is picked by, and the one whose look the launcher wears.
@Immutable
data class SceneState(val scenes: List<SceneStatus> = emptyList(), val winner: Scene? = null) {
    val look: TvPayload? get() = winner?.tv

    fun status(id: String): SceneStatus? = scenes.firstOrNull { it.scene.id == id }

    companion object {
        val None = SceneState()
    }
}

// The TV measures nothing but the clock: every other state condition is unknown here, as it is on a
// phone without the permission, and so holds neither plain nor negated.
fun tvSystemState(clock: ClockState): SystemState = SystemState(clock = clock)

fun clockStateAt(now: Long, zone: ZoneId): ClockState {
    val local = Instant.ofEpochMilli(now).atZone(zone)
    return ClockState(isoDayOfWeek = local.dayOfWeek.value, minuteOfDay = local.hour * MINUTES_PER_HOUR + local.minute)
}

// The engine's verdict for a scenario held up by an event, with the scene's manual activation as
// the event: under ANY a state condition that holds is enough, and so is the activation; under ALL
// only the activation counts, while it lasts (see manualCounts); without a manual condition the
// state conditions alone decide. A scene with no condition at all is a fallback, never active by
// itself.
fun isSceneActive(scene: Scene, manual: Activation?, now: Long, zone: ZoneId): Boolean {
    if (!scene.enabled || scene.isFallback) return false
    val gate = stateGateOutcome(scene, tvSystemState(clockStateAt(now, zone)))
    return when {
        scene.match == ConditionMatch.ANY ->
            gate == ConditionOutcome.HOLDS || manualCounts(scene, manual, now, zone)
        scene.instantCondition != null -> manualCounts(scene, manual, now, zone)
        else -> gate == ConditionOutcome.HOLDS
    }
}

// The scene's own activation, while it runs. Under ALL, as the phone's reevaluation cancels an
// activation whose state conditions fail, it counts only while they have not failed at any moment
// since it was switched on: a time window that closed in between ends it for good, and the window
// opening again does not bring it back. The switch takes only where the conditions hold (see
// canSwitchOn); a condition the TV cannot measure is unknown, so it never lets the switch take and
// never ends an activation already running.
fun manualCounts(scene: Scene, manual: Activation?, now: Long, zone: ZoneId): Boolean =
    manual != null &&
        manualHolds(scene, manual, now) &&
        (scene.match == ConditionMatch.ANY || gateHeldSince(scene, manual.since, now, zone))

// A stored activation its scene's conditions ended (see manualCounts), which is cleared rather than
// left for a later window to find.
fun brokenActivation(scenes: List<Scene>, manual: Activation?, now: Long, zone: ZoneId): Activation? =
    manual?.takeIf { running ->
        scenes.any { manualHolds(it, running, now) && !manualCounts(it, running, now, zone) }
    }

// The highest priority wins; a tie goes to the id that sorts first, so the same scenes always give
// the same winner. With none active, the fallbacks — enabled scenes without a condition — compete
// the same way, and with none of them either the launcher wears its own look.
fun sceneStateOf(scenes: List<Scene>, manual: Activation?, now: Long, zone: ZoneId): SceneState {
    val state = tvSystemState(clockStateAt(now, zone))
    val ordered = scenes.sortedWith(sceneOrder)
    val statuses = ordered.map { scene ->
        val on = manualCounts(scene, manual, now, zone)
        SceneStatus(
            scene = scene,
            active = isSceneActive(scene, manual, now, zone),
            manual = scene.hasManual,
            manualOn = on,
            manualUntil = manual?.expiresAt?.takeIf { on },
            switchable = canSwitchOn(scene, state),
        )
    }
    val winner = statuses.firstOrNull { it.active }?.scene
        ?: ordered.firstOrNull { it.enabled && it.isFallback }
    return SceneState(statuses, winner)
}

// Switching on is the manual condition's event, so it takes only where the engine would let an event
// fire: always under ANY, under ALL only while the state conditions hold.
fun canSwitchOn(scene: Scene, state: SystemState): Boolean =
    scene.enabled && scene.hasManual && instantTriggerAllowed(scene, state)

// Null is until it is switched off.
fun manualExpiry(choice: ManualChoice, now: Long, zone: ZoneId): Long? = when (choice) {
    ManualChoice.OneHour -> now + MILLIS_PER_HOUR
    ManualChoice.ThreeHours -> now + THREE_HOURS * MILLIS_PER_HOUR
    ManualChoice.UntilMidnight -> nextOccurrenceMillis(MIDNIGHT, ALL_WEEK_DAYS, now, zone)
    ManualChoice.UntilOff -> null
}

val Scene.hasManual: Boolean get() = conditions.any { it is Condition.Manual }

private fun manualHolds(scene: Scene, manual: Activation, now: Long): Boolean =
    scene.hasManual && manual.scenarioId == scene.id && !manual.isExpired(now)

// Only a time window can fail on a TV, and only at one of its edges, so the gate is read at the
// moment of switching on and at every edge since, up to now.
private fun gateHeldSince(scene: Scene, since: Long, now: Long, zone: ZoneId): Boolean {
    val edges = scene.stateConditions
        .filterIsInstance<Condition.TimeWindow>()
        .flatMap { listOf(it.from, it.to) }
        .distinct()
    var at: Long? = since
    while (at != null && at <= now) {
        if (stateGateOutcome(scene, tvSystemState(clockStateAt(at, zone))) == ConditionOutcome.FAILS) return false
        val after = at
        at = edges.mapNotNull { nextOccurrenceMillis(it, ALL_WEEK_DAYS, after, zone) }.minOrNull()
    }
    return true
}

private val sceneOrder = compareByDescending<Scene> { it.priority }.thenBy { it.id }

private const val MINUTES_PER_HOUR = 60
private const val MILLIS_PER_HOUR = 3_600_000L
private const val THREE_HOURS = 3
private const val MIDNIGHT = "00:00"
