package app.cue.launcher.engine

import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.scenario.CALENDAR_EARLY_MAX_MINUTES
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.LauncherWidgetType
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TileContent

fun usesCalendar(scenarios: List<Scenario>): Boolean = scenarios.any { scenario ->
    scenario.conditions.any { it is Condition.CalendarEvent } || showsCalendarWidget(scenario)
}

private fun showsCalendarWidget(scenario: Scenario): Boolean {
    val content = scenario.content as? TileContent.LauncherWidget ?: return false
    return content.widget == LauncherWidgetType.CALENDAR
}

data class CalendarLead(val startEarlyMinutes: Int = 0, val endEarlyMinutes: Int = 0)

val Condition.CalendarEvent.lead: CalendarLead
    get() = CalendarLead(startEarlyMinutes, endEarlyMinutes)

// The plain lead is always there, since the live reading also says whether an event is on now.
fun calendarLeadsOf(scenarios: List<Scenario>): Set<CalendarLead> = scenarios
    .flatMap(Scenario::stateConditions)
    .filterIsInstance<Condition.CalendarEvent>()
    .mapTo(mutableSetOf(CalendarLead())) { it.lead }

fun calendarEventOngoing(events: List<CalendarEvent>, nowMillis: Long, lead: CalendarLead = CalendarLead()): Boolean =
    windowsOf(events, lead).any { (from, until) -> nowMillis in from..<until }

fun calendarEdges(events: List<CalendarEvent>, lead: CalendarLead = CalendarLead()): List<Long> =
    windowsOf(events, lead).flatMap { (from, until) -> listOf(from, until) }

fun calendarEdgeWaitMillis(
    events: List<CalendarEvent>,
    nowMillis: Long,
    leads: Set<CalendarLead> = setOf(CalendarLead()),
): Long? {
    val edge = leads.flatMap { calendarEdges(events, it) }
        .filter { it > nowMillis }
        .minOrNull() ?: return null
    return minOf(edge - nowMillis, MAX_CALENDAR_WAIT_MILLIS)
}

// A window the minutes shift to nothing, the end moved before the start, never holds.
private fun windowsOf(events: List<CalendarEvent>, lead: CalendarLead): List<Pair<Long, Long>> {
    val early = earlyMillis(lead.startEarlyMinutes)
    val endEarly = earlyMillis(lead.endEarlyMinutes)
    return events
        .filter { !it.allDay && it.endMillis > it.startMillis }
        .map { (it.startMillis - early) to (it.endMillis - endEarly) }
        .filter { (from, until) -> until > from }
}

private fun earlyMillis(minutes: Int): Long = minutes.coerceIn(0, CALENDAR_EARLY_MAX_MINUTES) * MILLIS_PER_MINUTE

private const val MILLIS_PER_MINUTE = 60_000L

private const val MAX_CALENDAR_WAIT_MILLIS = MAX_TIME_WAIT_MINUTES * MILLIS_PER_MINUTE
