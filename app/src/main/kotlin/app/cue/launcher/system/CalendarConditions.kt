package app.cue.launcher.system

import app.cue.launcher.data.calendar.CalendarAccess
import app.cue.launcher.data.calendar.CalendarRead
import app.cue.launcher.engine.CalendarLead
import app.cue.launcher.engine.CalendarState
import app.cue.launcher.engine.ScenarioSource
import app.cue.launcher.engine.StateAspect
import app.cue.launcher.engine.StateProvider
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.WallClock
import app.cue.launcher.engine.calendarEdgeWaitMillis
import app.cue.launcher.engine.calendarLeadsOf
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

@SingleIn(AppScope::class)
@Inject
class CalendarConditions(
    private val calendar: CalendarRepository,
    private val scenarios: ScenarioSource,
    private val clock: WallClock,
) : StateProvider {

    override val aspect: StateAspect = StateAspect.CALENDAR

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observe(): Flow<SystemState> =
        combine(
            scenarios.observeScenarios().map(::calendarLeadsOf).distinctUntilChanged(),
            calendar.observeEvents(),
        ) { leads, read -> leads to read }
            .flatMapLatest { (leads, read) -> readings(read, leads) }

    private fun readings(read: CalendarRead, leads: Set<CalendarLead>): Flow<SystemState> = flow {
        while (true) {
            val now = clock.nowMillis()
            emit(stateOf(read, now))
            val wait = calendarEdgeWaitMillis(read.events, now, leads) ?: break
            delay(wait)
        }
    }

    private fun stateOf(read: CalendarRead, nowMillis: Long): SystemState = SystemState(
        calendar = when (read.access) {
            CalendarAccess.GRANTED -> CalendarState(read.events, nowMillis)
            CalendarAccess.DENIED, CalendarAccess.UNAVAILABLE -> null
        },
    )
}
