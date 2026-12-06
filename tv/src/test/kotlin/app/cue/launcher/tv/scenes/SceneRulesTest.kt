package app.cue.launcher.tv.scenes

import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.TvPayload
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDateTime
import java.time.ZoneId

class SceneRulesTest {

    @ParameterizedTest(name = "{0} at {1}: {2}")
    @CsvSource(
        // A window across midnight belongs to the day it starts on, Friday 22:00 to Saturday 02:00.
        "FRIDAY, 22:30, true",
        "SATURDAY, 01:59, true",
        "SATURDAY, 02:00, false",
        "SATURDAY, 22:30, false",
        "THURSDAY, 23:00, false",
        "FRIDAY, 21:59, false",
    )
    fun `a window across midnight holds into the next day`(day: String, time: String, active: Boolean) {
        val scene = scene("late", window("22:00", "02:00", days = listOf(FRIDAY)))

        assertEquals(active, winnerAt(listOf(scene), at(day, time)) == scene)
    }

    @Test
    fun `a window holds only on its days`() {
        val weekdays = scene("work", window("08:00", "17:00", days = (1..5).toList()))

        assertEquals(weekdays, winnerAt(listOf(weekdays), at("WEDNESDAY", "12:00")))
        assertNull(winnerAt(listOf(weekdays), at("SUNDAY", "12:00")))
    }

    @Test
    fun `with no scene active the launcher wears its own look`() {
        val state = sceneStateOf(listOf(scene("a", window("08:00", "09:00"))), null, at("MONDAY", "12:00"), ZONE)

        assertNull(state.winner)
        assertNull(state.look)
        assertFalse(state.scenes.single().active)
    }

    @Test
    fun `the highest priority wins and a tie goes to the id that sorts first`() {
        val always = window("00:00", "23:59")
        val low = scene("a-low", always, priority = 1)
        val tiedB = scene("b", always, priority = 5)
        val tiedC = scene("c", always, priority = 5)

        val state = sceneStateOf(listOf(tiedC, low, tiedB), null, at("MONDAY", "12:00"), ZONE)

        assertEquals(tiedB, state.winner)
        assertEquals(listOf("b", "c", "a-low"), state.scenes.map { it.scene.id })
        assertTrue(state.scenes.all { it.active })
    }

    @Test
    fun `a manual scene is active while its activation runs and not after it ended`() {
        val movie = scene("movie", Condition.Manual)
        val now = at("MONDAY", "20:00")
        val manual = Activation("movie", since = now, expiresAt = now + HOUR)

        assertEquals(movie, winnerAt(listOf(movie), now, manual))
        assertEquals(movie, winnerAt(listOf(movie), now + HOUR - 1, manual))
        assertNull(winnerAt(listOf(movie), now + HOUR, manual))
    }

    @Test
    fun `an activation without an end runs until it is switched off`() {
        val movie = scene("movie", Condition.Manual)
        val now = at("MONDAY", "20:00")

        assertEquals(movie, winnerAt(listOf(movie), now + 1000 * HOUR, Activation("movie", since = now)))
    }

    @Test
    fun `an activation of another scene, or of a scene without the manual switch, does nothing`() {
        val movie = scene("movie", Condition.Manual)
        val timed = scene("timed", window("08:00", "09:00"))
        val now = at("MONDAY", "20:00")

        assertNull(winnerAt(listOf(movie, timed), now, Activation("other", since = now)))
        assertNull(winnerAt(listOf(movie, timed), now, Activation("timed", since = now)))
    }

    @Test
    fun `a scene switched on by hand wins over a time scene only by priority`() {
        val now = at("FRIDAY", "21:00")
        val evening = scene("evening", window("18:00", "23:00"), priority = 10)
        val manual = Activation("movie", since = now)

        val higher = scene("movie", Condition.Manual, priority = 20)
        val lower = scene("movie", Condition.Manual, priority = 5)

        assertEquals(higher, winnerAt(listOf(evening, higher), now, manual))
        assertEquals(evening, winnerAt(listOf(evening, lower), now, manual))
    }

    @Test
    fun `under any the window and the switch each switch the scene on`() {
        val both = scene("both", window("20:00", "22:00"), Condition.Manual, match = ConditionMatch.ANY)
        val evening = at("MONDAY", "21:00")
        val noon = at("MONDAY", "12:00")

        assertEquals(both, winnerAt(listOf(both), evening))
        assertNull(winnerAt(listOf(both), noon))
        assertEquals(both, winnerAt(listOf(both), noon, Activation("both", since = noon)))
    }

    @Test
    fun `under all the switch takes only inside the window, and only an activation from inside it counts`() {
        val gated = scene("gated", window("20:00", "22:00"), Condition.Manual)
        val noon = at("MONDAY", "12:00")
        val evening = at("MONDAY", "21:00")

        assertNull(winnerAt(listOf(gated), evening))
        assertNull(winnerAt(listOf(gated), noon, Activation("gated", since = noon)))
        assertNull(winnerAt(listOf(gated), evening, Activation("gated", since = noon)))
        assertEquals(gated, winnerAt(listOf(gated), evening, Activation("gated", since = evening)))
        assertFalse(canSwitchOn(gated, tvSystemState(clockStateAt(noon, ZONE))))
        assertTrue(canSwitchOn(gated, tvSystemState(clockStateAt(evening, ZONE))))
    }

    @Test
    fun `under all the window's edge ends a switch that was to last until switched off`() {
        val friday = scene("friday", window("20:00", "23:00", days = listOf(FRIDAY)), Condition.Manual)
        val manual = Activation("friday", since = at("FRIDAY", "21:00"))

        assertEquals(friday, winnerAt(listOf(friday), at("FRIDAY", "22:59"), manual))
        val after = sceneStateOf(listOf(friday), manual, at("FRIDAY", "23:00"), ZONE).scenes.single()
        assertFalse(after.active)
        assertFalse(after.manualOn)
        assertNull(after.manualUntil)
    }

    @Test
    fun `the window opening again does not bring an ended switch back`() {
        val weekend = scene("weekend", window("20:00", "23:00", days = listOf(FRIDAY, SATURDAY)), Condition.Manual)
        val manual = Activation("weekend", since = at("FRIDAY", "21:00"))

        val saturday = sceneStateOf(listOf(weekend), manual, at("SATURDAY", "21:00"), ZONE)

        assertNull(saturday.winner)
        assertFalse(saturday.scenes.single().manualOn)
        assertTrue(saturday.scenes.single().switchable)
    }

    @Test
    fun `only an activation its window ended is handed over for clearing`() {
        val weekend = scene("weekend", window("20:00", "23:00", days = listOf(FRIDAY, SATURDAY)), Condition.Manual)
        val both = scene("both", window("20:00", "23:00"), Condition.Manual, match = ConditionMatch.ANY)
        val since = at("FRIDAY", "21:00")
        val stale = Activation("weekend", since = since)

        assertEquals(stale, brokenActivation(listOf(weekend), stale, at("SATURDAY", "21:00"), ZONE))
        assertNull(brokenActivation(listOf(weekend), stale, at("FRIDAY", "22:00"), ZONE))
        val ended = Activation("weekend", since, expiresAt = since + HOUR)
        assertNull(brokenActivation(listOf(weekend), ended, since + 3 * HOUR, ZONE))
        assertNull(brokenActivation(listOf(both), Activation("both", since), at("SATURDAY", "12:00"), ZONE))
        assertNull(brokenActivation(listOf(both), stale, at("SATURDAY", "21:00"), ZONE))
    }

    @Test
    fun `a condition the TV cannot measure neither lets the switch take nor ends one running`() {
        val gated = scene("gated", Condition.Charging(), Condition.Manual)
        val now = at("MONDAY", "12:00")
        val manual = Activation("gated", since = now)

        assertFalse(canSwitchOn(gated, tvSystemState(clockStateAt(now, ZONE))))
        assertEquals(gated, winnerAt(listOf(gated), now + 30 * HOUR, manual))
        assertNull(brokenActivation(listOf(gated), manual, now + 30 * HOUR, ZONE))
    }

    @Test
    fun `a condition the TV cannot measure never switches a scene on`() {
        val charging = scene("charging", Condition.Charging())
        val negated = scene("not-charging", Condition.Charging(negate = true))

        assertNull(winnerAt(listOf(charging, negated), at("MONDAY", "12:00")))
    }

    @Test
    fun `a fallback stands in only while no conditioned scene is active`() {
        val base = scene("base", priority = 100)
        val evening = scene("evening", window("18:00", "23:00"), priority = 1)

        assertEquals(base, winnerAt(listOf(base, evening), at("MONDAY", "12:00")))
        assertEquals(evening, winnerAt(listOf(base, evening), at("MONDAY", "19:00")))
    }

    @Test
    fun `a disabled scene is never active and cannot be switched on`() {
        val off = scene("off", window("00:00", "23:59"), Condition.Manual, match = ConditionMatch.ANY)
            .copy(enabled = false)
        val now = at("MONDAY", "12:00")
        val state = sceneStateOf(listOf(off), Activation("off", since = now), now, ZONE)

        assertNull(state.winner)
        assertFalse(state.scenes.single().switchable)
    }

    @Test
    fun `the status says how long a scene stays on by hand`() {
        val movie = scene("movie", Condition.Manual)
        val now = at("MONDAY", "20:00")

        val timed = sceneStateOf(listOf(movie), Activation("movie", now, now + HOUR), now, ZONE).scenes.single()
        val open = sceneStateOf(listOf(movie), Activation("movie", now), now, ZONE).scenes.single()
        val off = sceneStateOf(listOf(movie), null, now, ZONE).scenes.single()

        assertTrue(timed.manualOn)
        assertEquals(now + HOUR, timed.manualUntil)
        assertTrue(open.manualOn)
        assertNull(open.manualUntil)
        assertFalse(off.manualOn)
        assertTrue(off.manual && off.switchable)
    }

    @Test
    fun `the choices end an hour, three hours, at midnight or never`() {
        val now = at("MONDAY", "20:15")

        assertEquals(now + HOUR, manualExpiry(ManualChoice.OneHour, now, ZONE))
        assertEquals(now + 3 * HOUR, manualExpiry(ManualChoice.ThreeHours, now, ZONE))
        assertEquals(at("TUESDAY", "00:00"), manualExpiry(ManualChoice.UntilMidnight, now, ZONE))
        assertNull(manualExpiry(ManualChoice.UntilOff, now, ZONE))
    }

    @Test
    fun `only an end still ahead is waited for`() {
        val now = at("MONDAY", "20:00")

        assertEquals(now + HOUR, nextManualEnd(Activation("m", now, now + HOUR), now))
        assertNull(nextManualEnd(Activation("m", now, now), now))
        assertNull(nextManualEnd(Activation("m", now), now))
        assertNull(nextManualEnd(null, now))
    }

    private fun winnerAt(scenes: List<Scene>, now: Long, manual: Activation? = null): Scene? =
        sceneStateOf(scenes, manual, now, ZONE).winner

    private companion object {
        val ZONE: ZoneId = ZoneId.of("Europe/Prague")
        const val HOUR = 3_600_000L
        const val FRIDAY = 5
        const val SATURDAY = 6

        // The week of 7 December 2026, which starts on a Monday.
        fun at(day: String, time: String): Long {
            val offset = java.time.DayOfWeek.valueOf(day).value - 1L
            val (hours, minutes) = time.split(':').map(String::toInt)
            val local = LocalDateTime.of(2026, 12, 7, hours, minutes).plusDays(offset)
            return local.atZone(ZONE).toInstant().toEpochMilli()
        }

        fun window(from: String, to: String, days: List<Int> = (1..7).toList()) =
            Condition.TimeWindow(from = from, to = to, days = days)

        fun scene(
            id: String,
            vararg conditions: Condition,
            priority: Int = 0,
            match: ConditionMatch = ConditionMatch.ALL,
        ) = Scene(id, name = id, priority = priority, match = match, conditions = conditions.toList(), tv = TvPayload())
    }
}
