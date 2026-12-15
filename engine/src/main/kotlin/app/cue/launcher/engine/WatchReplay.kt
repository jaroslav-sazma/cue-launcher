package app.cue.launcher.engine

import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.EndEvent
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TriggerPayload
import app.cue.launcher.wearcontract.WATCH_REPLAY_LOOKBACK_MILLIS
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// A week and a day: every weekly edge is met once behind now and once past the horizon, so a run
// that started before now keeps its start, and one that ends after the horizon keeps its end. The
// protocol's own constant, as the shown form on both sides takes a start there for the replay's.
internal const val WATCH_LOOKAROUND_MILLIS = WATCH_REPLAY_LOOKBACK_MILLIS

internal class WatchClock(
    val now: Long,
    val zone: ZoneId,
    val measured: SystemState,
    val calendar: List<CalendarEvent>?,
    val horizonEnd: Long,
) {
    val start: Long get() = watchReplayStart(now)

    val end: Long get() = horizonEnd + WATCH_LOOKAROUND_MILLIS
}

internal data class WatchSpan(
    val from: Long,
    val until: Long?,
    val since: Long = from,
    val payload: TriggerPayload = TriggerPayload.EMPTY,
    val isStatic: Boolean = false,
)

// Static content is always there. Anything else is the phone's own rules played over the clock from
// a week back to past the horizon: windows, calendar events and set times by their times, a
// signalled state at the value measured now throughout — every change of one makes the phone send a
// new projection — and an event the clock cannot know of as the phone's activation has it. A run the
// horizon cuts ends there; only a tile waiting for its end event lasts until the next projection.
// dismissedAt is when the user last closed the scenario's tile on the phone: a run the clock fired
// that was showing then ends there, as the phone's own did.
internal fun watchSpans(
    scenario: Scenario,
    activation: Activation?,
    clock: WatchClock,
    dismissedAt: Long? = null,
): List<WatchSpan> {
    if (scenario.isFallback) return listOf(WatchSpan(from = 0L, until = null, since = 0L, isStatic = true))
    val onClock = firesOnClock(scenario)
    val occurrences = if (onClock) timeInstantOccurrences(scenario, clock) else emptyMap()
    val fired = activation?.takeIf { !onClock && it.isEventHeld }
    return Replay(scenario, clock, occurrences, fired, dismissedAt).run()
        .map { span -> span.copy(until = span.until?.coerceAtMost(clock.horizonEnd)) }
        .filter { span -> span.until == null || span.until > span.from }
        .map { span -> span.copy(since = phoneSince(span, activation, clock.now)) }
}

// A set time fires by the clock, so its firings are played ahead — unless its tile waits for an end
// event, or a state the phone does not hear of decides whether it fires.
private fun firesOnClock(scenario: Scenario): Boolean =
    scenario.instantConditions.all { trigger ->
        trigger is Condition.TimeInstant && (trigger.until == null || trigger.until is EndEvent.AtTime)
    } && scenario.stateConditions.none { watchSignal(it) == WatchSignal.UNSIGNALLED }

// The phone starts an activation when it first sees it hold, so while one runs its start is the one
// the phone set.
private fun phoneSince(span: WatchSpan, activation: Activation?, now: Long): Long {
    val since = activation?.since ?: return span.since
    val current = span.from <= now && (span.until == null || span.until > now)
    return if (current && since in span.from..now) since else span.since
}

private data class Running(
    val since: Long,
    val expiresAt: Long?,
    val eventHeld: Boolean,
    val payload: TriggerPayload = TriggerPayload.EMPTY,
    val onClock: Boolean = false,
) {
    fun heldByState(): Running = copy(expiresAt = null, eventHeld = false, onClock = false)

    val awaitsEndEvent: Boolean get() = eventHeld && expiresAt == null
}

// The phone's own rules (reevaluationPlan, dueTimeInstants, activationOf) applied at every moment
// the clock could change something: an edge of a window or an event, a shift of the zone's clock, a
// set time, an event the phone fired, an expiry.
private class Replay(
    private val scenario: Scenario,
    private val clock: WatchClock,
    private val occurrences: Map<Long, Condition.TimeInstant>,
    fired: Activation?,
    private val dismissedAt: Long?,
) {
    private val spans = mutableListOf<WatchSpan>()
    private var running: Running? = null
    private val fired = fired?.let { Running(it.since, it.expiresAt, eventHeld = true, payload = it.payload) }

    fun run(): List<WatchSpan> {
        val start = clock.start
        val end = clock.end
        if (fired != null && fired.since < start) running = fired
        val firedAt = fired?.since?.takeIf { it >= start }
        val moments = stateEdges(start, end) + zoneTransitions(start, end, clock.zone) + occurrences.keys +
            listOfNotNull(firedAt, dismissedAt) + start
        moments.filter { it in start..end }.distinct().sorted().forEach { moment ->
            expireBefore(moment)
            if (moment == dismissedAt) dismiss(moment)
            reevaluate(moment)
            occurrences[moment]?.let { fire(moment, it) }
            if (moment == firedAt) takeFired(moment, fired)
        }
        expireBefore(end)
        running?.let { last ->
            val until = end.takeUnless { last.awaitsEndEvent }
            spans += WatchSpan(from = last.since, until = until, payload = last.payload)
        }
        return spans
    }

    private fun expireBefore(moment: Long) {
        val expiresAt = running?.expiresAt ?: return
        if (expiresAt <= moment) stop(expiresAt)
    }

    // Only a run the clock fired: the phone offers to close an event's tile alone, and one an event
    // fired is gone from its activations once closed.
    private fun dismiss(moment: Long) {
        if (running?.onClock == true) stop(moment)
    }

    private fun reevaluate(moment: Long) {
        val gate = gate(moment)
        val current = running
        when {
            scenario.match == ConditionMatch.ANY -> when {
                gate == ConditionOutcome.HOLDS && current == null -> running = Running(moment, null, eventHeld = false)
                gate == ConditionOutcome.HOLDS -> running = current?.heldByState()
                current?.eventHeld == true -> Unit
                current != null -> stop(moment)
            }

            scenario.instantCondition != null -> if (current != null && gate == ConditionOutcome.FAILS) stop(moment)

            gate == ConditionOutcome.HOLDS -> if (current == null) running = Running(moment, null, eventHeld = false)
            current != null -> stop(moment)
        }
    }

    private fun fire(moment: Long, trigger: Condition.TimeInstant) {
        if (running != null) return
        if (scenario.match == ConditionMatch.ALL && gate(moment) != ConditionOutcome.HOLDS) return
        val expiresAt = instantEndOf(trigger, moment, clock.zone).expiresAt
        running = Running(moment, expiresAt, eventHeld = true, onClock = true)
    }

    // The phone checked the gate when the event fired; a signalled state that turned since ends it.
    private fun takeFired(moment: Long, fired: Running) {
        if (running != null) return
        running = fired
        reevaluate(moment)
    }

    private fun stop(at: Long) {
        running?.let { spans += WatchSpan(from = it.since, until = at, payload = it.payload) }
        running = null
    }

    // An unsignalled state only ever gates an event the phone fired after reading it, and the tile
    // ends within WATCH_GATE_MAX_MILLIS, so it counts as holding for as long as that tile shows.
    private fun gate(moment: Long): ConditionOutcome {
        val local = Instant.ofEpochMilli(moment).atZone(clock.zone)
        val state = clock.measured.copy(
            clock = ClockState(local.dayOfWeek.value, local.hour * MINUTES_PER_HOUR + local.minute),
            calendar = clock.calendar?.let { CalendarState(it, moment) },
        )
        val outcomes = scenario.stateConditions.map { condition ->
            if (watchSignal(condition) == WatchSignal.UNSIGNALLED) {
                ConditionOutcome.HOLDS
            } else {
                stateConditionOutcome(condition, state)
            }
        }
        return conditionMatchOutcome(outcomes, scenario.match)
    }

    private fun stateEdges(start: Long, end: Long): List<Long> = scenario.stateConditions.flatMap { condition ->
        when (condition) {
            is Condition.TimeWindow -> timeWindowEdges(condition, start, end, clock.zone)
            is Condition.CalendarEvent -> calendarEdges(clock.calendar.orEmpty(), condition.lead)

            else -> emptyList()
        }
    }
}

private fun timeInstantOccurrences(scenario: Scenario, clock: WatchClock): Map<Long, Condition.TimeInstant> =
    scenario.instantConditions.filterIsInstance<Condition.TimeInstant>()
        .flatMap { instant ->
            timeInstantOccurrences(instant, clock.start, clock.end, clock.zone).map { it to instant }
        }
        .toMap()

private fun timeWindowEdges(window: Condition.TimeWindow, start: Long, end: Long, zone: ZoneId): List<Long> {
    val span = timeSpanOf(window) ?: return emptyList()
    val from = LocalTime.of(span.from / MINUTES_PER_HOUR, span.from % MINUTES_PER_HOUR)
    return daysBetween(start, end, zone)
        .filter { it.dayOfWeek.value in window.days }
        .flatMap { day ->
            val opens = day.atTime(from)
            listOf(opens, opens.plusMinutes(span.length.toLong())).flatMap { edgeInstantsOf(it, zone) }
        }
}

// The phone fires a set time when its clock shows that minute: never in a gap the clock skips, twice
// in an hour it repeats.
private fun timeInstantOccurrences(instant: Condition.TimeInstant, start: Long, end: Long, zone: ZoneId): List<Long> {
    val minute = minuteOfDayOf(instant.at) ?: return emptyList()
    val at = LocalTime.of(minute / MINUTES_PER_HOUR, minute % MINUTES_PER_HOUR)
    return daysBetween(start, end, zone)
        .filter { it.dayOfWeek.value in instant.days }
        .flatMap { instantsOf(it.atTime(at), zone) }
}

private fun instantsOf(local: LocalDateTime, zone: ZoneId): List<Long> =
    zone.rules.getValidOffsets(local).map { local.toInstant(it).toEpochMilli() }

// An edge in a gap moves forward by the gap, as java.time resolves it; the shift itself is a moment
// of its own, at which the window opens when the clock jumps into it.
private fun edgeInstantsOf(local: LocalDateTime, zone: ZoneId): List<Long> =
    instantsOf(local, zone).ifEmpty { listOf(ZonedDateTime.of(local, zone).toInstant().toEpochMilli()) }

private fun zoneTransitions(start: Long, end: Long, zone: ZoneId): List<Long> =
    generateSequence(zone.rules.nextTransition(Instant.ofEpochMilli(start))) { zone.rules.nextTransition(it.instant) }
        .map { it.instant.toEpochMilli() }
        .takeWhile { it <= end }
        .toList()

// One day either side, for a window that opened the day before and an edge a zone shift moves.
private fun daysBetween(start: Long, end: Long, zone: ZoneId): List<LocalDate> {
    val first = Instant.ofEpochMilli(start).atZone(zone).toLocalDate().minusDays(1)
    val last = Instant.ofEpochMilli(end).atZone(zone).toLocalDate().plusDays(1)
    return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
}
