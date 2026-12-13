package app.cue.launcher.feature.scenarios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.engine.CalendarLead
import app.cue.launcher.engine.CalendarState
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.calendarEdgeWaitMillis
import app.cue.launcher.engine.lead
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

// The calendar's provider emits only at the edges of the saved scenarios' minutes, so a draft's own
// minutes would be read against a stale instant; this re-reads it at the draft's edges too.
@Composable
internal fun rememberDraftCalendar(state: SystemState, conditions: List<Condition>): SystemState {
    val leads = remember(conditions) { draftCalendarLeads(conditions) }
    val calendar by remember(state.calendar, leads) {
        draftCalendarReadings(state.calendar, leads, System::currentTimeMillis)
    }.collectAsStateWithLifecycle(initialValue = state.calendar)
    return if (calendar == state.calendar) state else state.copy(calendar = calendar)
}

internal fun draftCalendarLeads(conditions: List<Condition>): Set<CalendarLead> = conditions
    .filterIsInstance<Condition.CalendarEvent>()
    .mapTo(mutableSetOf()) { it.lead }
    .let { if (it.isEmpty()) it else it + CalendarLead() }

internal fun draftCalendarReadings(
    calendar: CalendarState?,
    leads: Set<CalendarLead>,
    now: () -> Long,
): Flow<CalendarState?> = flow {
    if (calendar == null || leads.isEmpty()) {
        emit(calendar)
        return@flow
    }
    while (true) {
        val at = now()
        emit(calendar.copy(atMillis = at))
        delay(calendarEdgeWaitMillis(calendar.events, at, leads) ?: break)
    }
}
