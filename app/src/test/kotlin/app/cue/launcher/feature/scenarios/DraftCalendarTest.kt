package app.cue.launcher.feature.scenarios

import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.engine.CalendarLead
import app.cue.launcher.engine.CalendarState
import app.cue.launcher.engine.SystemState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DraftCalendarTest {

    private val hour = 3_600_000L
    private val minute = 60_000L
    private val meeting = listOf(
        CalendarEvent(1, title = null, location = null, startMillis = hour, endMillis = 2 * hour, allDay = false),
    )

    @Test
    fun `a draft's minutes are read again at their own edges, not only at the saved ones`() = runTest {
        val draft = Condition.CalendarEvent(startEarlyMinutes = 15)
        val stale = CalendarState(meeting, atMillis = 0)
        val clock = { testScheduler.currentTime }

        val readings = draftCalendarReadings(stale, draftCalendarLeads(listOf(draft)), clock).take(3).toList()

        assertEquals(listOf(0L, hour - 15 * minute, hour), readings.map { it?.atMillis })
        assertEquals(
            NowKey.CALENDAR_SOON,
            liveReading(draft, SystemState(calendar = readings[1])).now,
        )
    }

    @Test
    fun `a draft without a calendar condition adds no edges`() = runTest {
        val stale = CalendarState(meeting, atMillis = 0)

        assertEquals(setOf<CalendarLead>(), draftCalendarLeads(listOf(Condition.Charging())))
        assertEquals(listOf(stale), draftCalendarReadings(stale, emptySet(), { testScheduler.currentTime }).toList())
    }
}
