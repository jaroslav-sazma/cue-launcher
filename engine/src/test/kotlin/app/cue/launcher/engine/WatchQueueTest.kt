package app.cue.launcher.engine

import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.EndEvent
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.Surface
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.data.scenario.TriggerPayload
import app.cue.launcher.data.scenario.WifiMode
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class WatchQueueTest {

    // Monday 19 October 2026, noon in Prague.
    private val now = at(19, 12, 0)

    @Test
    fun `static content is always there and comes after what conditions brought`() {
        val queue = queue(
            listOf(onWatch(fallback("static", priority = 100)), onWatch(scenario("event", conditions = doorbell))),
            activations = listOf(ring("event", since = now - 1_000)),
        )

        assertEquals(listOf("event", "static"), queue.map { it.scenarioId })
        val static = queue.last()
        assertTrue(static.isStatic)
        assertEquals(0L, static.since)
        assertNull(static.validUntil)
        assertTrue(static.isValidAt(now + WATCH_HORIZON_MILLIS * 10))
    }

    @Test
    fun `the order is the phone's queue order`() {
        val queue = queue(
            listOf(
                onWatch(scenario("low", priority = 1, conditions = doorbell)),
                onWatch(scenario("high-old", priority = 5, conditions = doorbell)),
                onWatch(scenario("high-new", priority = 5, conditions = doorbell)),
            ),
            activations = listOf(
                ring("low", since = now - 1_000),
                ring("high-old", since = now - 5_000),
                ring("high-new", since = now - 2_000),
            ),
        )

        assertEquals(listOf("high-new", "high-old", "low"), queue.map { it.scenarioId })
    }

    @Test
    fun `the projection carries when it was made and how far it reaches`() {
        val projection = watchProjection(emptyList(), emptyList(), now, PRAGUE)

        assertEquals(now, projection.generatedAt)
        assertEquals(now + WATCH_HORIZON_MILLIS, projection.horizonEnd)
    }

    @Test
    fun `only scenarios meant for the watch go there, and only those for the phone go to its home screen`() {
        val phone = scenario("phone", conditions = emptyList())
        val both = onWatch(scenario("both", conditions = emptyList()))
        val watchOnly = scenario("watch", conditions = emptyList()).copy(surfaces = listOf(Surface.WATCH))

        val watch = queue(listOf(phone, both, watchOnly))
        val home = sizeClassQueues(listOf(phone, both, watchOnly), activations = emptyList(), now = now)

        assertEquals(setOf("both", "watch"), watch.map { it.scenarioId }.toSet())
        assertEquals(setOf("phone", "both"), home.small.entries.map { it.scenario.id }.toSet())
    }

    @Test
    fun `a watch only scenario reads no Home Assistant state and no Mac for the phone`() {
        val gate = TemplateItem(
            label = "Gate {ha:light.porch}",
            actions = listOf(TapAction.SystemAction(SystemActionType.MAC_LOCK)),
        )
        val watchOnly = scenario("watch", conditions = emptyList()).copy(
            surfaces = listOf(Surface.WATCH),
            content = TileContent.Template(TemplateLayout.ICON_TEXT, items = listOf(gate)),
        )

        assertEquals(emptySet<String>(), haStateRefs(listOf(watchOnly), emptyList(), now))
        assertFalse(macLockShown(listOf(watchOnly), emptyList(), now))
    }

    @Test
    fun `what the watch cannot keep current is left out, disabled or not`() {
        val wifi = onWatch(scenario("wifi", conditions = listOf(Condition.Wifi(WifiMode.ANY))))

        assertEquals(emptyList<WatchEntry>(), queue(listOf(wifi), listOf(Activation("wifi", since = now - 1))))
        assertEquals(emptyList<WatchEntry>(), queue(listOf(onWatch(fallback("off")).copy(enabled = false))))
    }

    @Test
    fun `an event shows until its expiry`() {
        val queue = queue(
            listOf(onWatch(scenario("door", conditions = doorbell))),
            listOf(Activation("door", since = now - 10_000, expiresAt = now + 50_000)),
        )

        val entry = queue.single()
        assertEquals(now - 10_000, entry.validFrom)
        assertEquals(now + 50_000, entry.validUntil)
    }

    @Test
    fun `an expired activation is not sent`() {
        val queue = queue(
            listOf(onWatch(scenario("door", conditions = doorbell))),
            listOf(Activation("door", since = now - 70_000, expiresAt = now - 10_000)),
        )

        assertEquals(emptyList<WatchEntry>(), queue)
    }

    @Test
    fun `an event waiting for its end event shows until the phone says otherwise, past the horizon too`() {
        val until = Condition.HaEvent("doorbell", until = EndEvent.HaEvent("door_closed"))
        val queue = queue(
            listOf(onWatch(scenario("door", conditions = listOf(until)))),
            listOf(Activation("door", since = now - 1_000, payload = TriggerPayload(until = until.until))),
        )

        assertNull(queue.single().validUntil)
    }

    @Test
    fun `a time window gating an event ends it when it closes`() {
        val gated = listOf(Condition.TimeWindow(from = "11:00", to = "12:30"), Condition.HaEvent("doorbell"))
        val queue = queue(
            listOf(onWatch(scenario("door", conditions = gated))),
            listOf(Activation("door", since = now - 1_000, expiresAt = now + 3_600_000)),
        )

        assertEquals(at(19, 12, 30), queue.single().validUntil)
    }

    @Test
    fun `an activation whose window already closed is not sent`() {
        val gated = listOf(Condition.TimeWindow(from = "10:00", to = "11:00"), Condition.HaEvent("doorbell"))
        val queue = queue(
            listOf(onWatch(scenario("door", conditions = gated))),
            listOf(Activation("door", since = at(19, 10, 30), expiresAt = now + 3_600_000)),
        )

        assertEquals(emptyList<WatchEntry>(), queue)
    }

    @Test
    fun `an unsignalled gate counts as holding until the tile ends`() {
        val gated = listOf(Condition.Charging(), Condition.HaEvent("doorbell"))
        val queue = queue(
            listOf(onWatch(scenario("door", conditions = gated))),
            listOf(Activation("door", since = now - 1_000, expiresAt = now + 60_000)),
        )

        assertEquals(now + 60_000, queue.single().validUntil)
    }

    @Test
    fun `a signalled gate is the state measured now`() {
        val gated = listOf(Condition.BtConnected(), Condition.HaEvent("doorbell"))
        val door = onWatch(scenario("door", conditions = gated))
        val ring = listOf(Activation("door", since = now - 1_000, expiresAt = now + 60_000))

        assertEquals(now + 60_000, queue(listOf(door), ring, measured = car(connected = true)).single().validUntil)
        assertEquals(emptyList<WatchEntry>(), queue(listOf(door), ring, measured = car(connected = false)))
    }

    @Test
    fun `under any a window beside a signalled state ends when neither holds`() {
        val either = onWatch(
            scenario("either", conditions = listOf(Condition.BtConnected(), Condition.TimeWindow("11:00", "13:00"))),
        ).copy(match = ConditionMatch.ANY)
        val running = listOf(Activation("either", since = at(19, 11, 0)))

        val apart = queue(listOf(either), running, measured = car(connected = false))
        val unknown = queue(listOf(either), running, measured = SystemState())
        val together = queue(listOf(either), running, measured = car(connected = true))

        assertEquals(at(19, 11, 0) to at(19, 13, 0), spans(apart).first())
        assertEquals(spans(apart), spans(unknown))
        assertEquals(now + WATCH_HORIZON_MILLIS, together.single().validUntil)
        assertEquals(at(19, 11, 0), together.single().since)
    }

    @Test
    fun `a set time gated by a signalled state is scheduled while the state holds`() {
        val gated = onWatch(
            scenario(
                "car",
                conditions = listOf(Condition.TimeInstant(at = "13:00", durationSec = 600), Condition.BtConnected()),
            ),
        )

        assertEquals(
            listOf(at(19, 13, 0) to at(19, 13, 10), at(20, 13, 0) to at(20, 13, 10)),
            spans(queue(listOf(gated), measured = car(connected = true))),
        )
        assertEquals(emptyList<WatchEntry>(), queue(listOf(gated), measured = car(connected = false)))
        assertEquals(emptyList<WatchEntry>(), queue(listOf(gated), measured = SystemState()))
    }

    @Test
    fun `a set time whose tile waits for an end event is only what the phone fired`() {
        listOf(null, 600).forEach { cap ->
            val parcel = onWatch(
                scenario(
                    "parcel",
                    conditions = listOf(
                        Condition.TimeInstant(at = "13:00", durationSec = cap, until = EndEvent.HaEvent("collected")),
                    ),
                ),
            )
            val fired = Activation(
                "parcel",
                since = now - 1_000,
                expiresAt = cap?.let { now - 1_000 + it * 1_000L },
                payload = TriggerPayload(until = EndEvent.HaEvent("collected")),
            )

            assertEquals(emptyList<WatchEntry>(), queue(listOf(parcel)), "cap $cap")
            val shown = spans(queue(listOf(parcel), listOf(fired)))
            assertEquals(listOf(now - 1_000 to fired.expiresAt), shown, "cap $cap")
        }
    }

    @Test
    fun `a time window is sent ahead up to the horizon`() {
        val evening = window("evening", from = "18:00", to = "23:00")

        val queue = queue(listOf(evening))

        assertEquals(listOf(at(19, 18, 0) to at(19, 23, 0), at(20, 18, 0) to at(20, 23, 0)), spans(queue))
    }

    @Test
    fun `the horizon decides how far ahead, and nothing scheduled reaches past it`() {
        val evening = window("evening", from = "18:00", to = "23:00")

        val projection = watchProjection(listOf(evening), emptyList(), now, PRAGUE, horizonMillis = 8 * HOUR)

        assertEquals(listOf(at(19, 18, 0) to at(19, 20, 0)), spans(projection.entries))
        assertEquals(at(19, 20, 0), projection.horizonEnd)
    }

    @Test
    fun `a window open now keeps its start, even from the day before, and ignores what the phone has running`() {
        val night = onWatch(scenario("night", conditions = listOf(Condition.TimeWindow(from = "22:00", to = "13:00"))))

        val queue = queue(listOf(night), activations = emptyList())

        val current = queue.minBy { it.validFrom }
        assertEquals(at(18, 22, 0), current.validFrom)
        assertEquals(at(19, 13, 0), current.validUntil)
        assertEquals(at(18, 22, 0), current.since)
        assertTrue(current.isValidAt(now))
    }

    @Test
    fun `a window the phone saw open later starts in the queue order when the phone saw it`() {
        val noon = window("noon", from = "11:00", to = "13:00")

        val entry = queue(listOf(noon), listOf(Activation("noon", since = at(19, 11, 40)))).minBy { it.validFrom }

        assertEquals(at(19, 11, 0), entry.validFrom)
        assertEquals(at(19, 11, 40), entry.since)
    }

    @Test
    fun `a negated window holds outside it`() {
        val day = onWatch(
            scenario("not-night", conditions = listOf(Condition.TimeWindow("22:00", "06:00", negate = true))),
        )

        val queue = queue(listOf(day)).sortedBy { it.validFrom }

        assertEquals(at(19, 6, 0) to at(19, 22, 0), queue.first().validFrom to queue.first().validUntil)
        assertEquals(at(20, 6, 0) to at(20, 22, 0), queue[1].validFrom to queue[1].validUntil)
    }

    @Test
    fun `days limit the window`() {
        val tuesday = onWatch(
            scenario("tuesday", conditions = listOf(Condition.TimeWindow("18:00", "23:00", days = listOf(2)))),
        )

        assertEquals(listOf(at(20, 18, 0)), queue(listOf(tuesday)).map { it.validFrom })
    }

    @Test
    fun `two windows under any that overlap make one stretch`() {
        val either = onWatch(
            scenario(
                "either",
                conditions = listOf(
                    Condition.TimeWindow(from = "14:00", to = "16:00", days = listOf(1)),
                    Condition.TimeWindow(from = "15:00", to = "17:00", days = listOf(1)),
                ),
            ),
        ).copy(match = ConditionMatch.ANY)

        assertEquals(listOf(at(19, 14, 0) to at(19, 17, 0)), spans(queue(listOf(either))))
    }

    @Test
    fun `a window that always holds lasts to the horizon`() {
        val always = window("always", from = "00:00", to = "00:00")

        val entry = queue(listOf(always)).single()
        assertTrue(entry.isValidAt(now))
        assertEquals(now + WATCH_HORIZON_MILLIS, entry.validUntil)
    }

    @Test
    fun `a set time shows for its duration at every time within the horizon`() {
        val morning = setTime("morning", at = "07:00", durationSec = 1800)

        assertEquals(
            listOf(at(20, 7, 0) to at(20, 7, 30), at(21, 7, 0) to at(21, 7, 30)),
            spans(queue(listOf(morning))),
        )
    }

    @Test
    fun `a set time that fired before now still shows until it ends`() {
        val lunch = setTime("lunch", at = "11:30", durationSec = 3600)

        val current = queue(listOf(lunch)).minBy { it.validFrom }

        assertEquals(at(19, 11, 30) to at(19, 12, 30), current.validFrom to current.validUntil)
    }

    @Test
    fun `a set time closed on the phone ends there on the watch, and the next one fires as usual`() {
        val lunch = setTime("lunch", at = "11:30", durationSec = 3600)
        val closedAt = now - 10 * 60_000

        val queue = watchProjection(listOf(lunch), emptyList(), now, PRAGUE, dismissed = mapOf("lunch" to closedAt))

        assertEquals(
            listOf(at(20, 11, 30) to at(20, 12, 30), at(21, 11, 30) to now + WATCH_HORIZON_MILLIS),
            spans(queue.entries),
        )
    }

    @Test
    fun `a closed tile is closed again by no later projection`() {
        val lunch = setTime("lunch", at = "11:30", durationSec = 3600)
        val closedAt = now - 10 * 60_000

        val later = now + 5 * 60_000

        val queue = watchProjection(listOf(lunch), emptyList(), later, PRAGUE, dismissed = mapOf("lunch" to closedAt))

        assertTrue(queue.entries.none { it.isValidAt(later) })
    }

    @Test
    fun `closing reaches only the run that showed then, never one a state holds`() {
        val lunch = setTime("lunch", at = "11:30", durationSec = 3600)
        val evening = window("evening", from = "11:00", to = "13:00")
        val before = at(19, 11, 0)

        val queue = watchProjection(
            listOf(lunch, evening),
            emptyList(),
            now,
            PRAGUE,
            dismissed = mapOf("lunch" to before, "evening" to now - 1_000),
        ).entries

        val lunchNow = queue.filter { it.scenarioId == "lunch" }.minBy { it.validFrom }
        val eveningNow = queue.filter { it.scenarioId == "evening" }.minBy { it.validFrom }
        assertEquals(at(19, 11, 30) to at(19, 12, 30), lunchNow.validFrom to lunchNow.validUntil)
        assertEquals(at(19, 11, 0) to at(19, 13, 0), eveningNow.validFrom to eveningNow.validUntil)
    }

    @Test
    fun `a set time ending at a set time ends there`() {
        val parcel = onWatch(
            scenario(
                "parcel",
                conditions = listOf(Condition.TimeInstant("13:00", days = listOf(1), until = EndEvent.AtTime("15:00"))),
            ),
        )

        assertEquals(listOf(at(19, 13, 0) to at(19, 15, 0)), spans(queue(listOf(parcel))))
    }

    @Test
    fun `a set time does not fire again while its tile still shows`() {
        val long = setTime("long", at = "13:00", durationSec = 30 * 3600)

        val queue = queue(listOf(long))

        // The tile of the 19th outlasts the 20th's 13:00, so that one never fires.
        assertEquals(listOf(at(19, 13, 0) to at(20, 19, 0)), queue.map { it.validFrom to it.validUntil })
    }

    @Test
    fun `under all a set time fires only inside its window and ends with it`() {
        val gated = onWatch(
            scenario(
                "gated",
                conditions = listOf(
                    Condition.TimeWindow(from = "13:00", to = "13:20", days = listOf(1)),
                    Condition.TimeInstant(at = "13:10", durationSec = 3600),
                ),
            ),
        )

        assertEquals(listOf(at(19, 13, 10) to at(19, 13, 20)), spans(queue(listOf(gated))))
    }

    @Test
    fun `under any a window that opens during a set time's tile takes it over and ends it`() {
        val either = onWatch(
            scenario(
                "either",
                conditions = listOf(
                    Condition.TimeWindow(from = "13:30", to = "13:40", days = listOf(1)),
                    Condition.TimeInstant(at = "13:00", days = listOf(1), durationSec = 3600),
                ),
            ),
        ).copy(match = ConditionMatch.ANY)

        assertEquals(listOf(at(19, 13, 0) to at(19, 13, 40)), spans(queue(listOf(either))))
    }

    @Test
    fun `a window the clock jumps into opens at the jump, and a set time in the gap never fires`() {
        // Saturday 27 March 2027; on Sunday at 02:00 the clock jumps to 03:00.
        val saturday = ZonedDateTime.of(2027, 3, 27, 12, 0, 0, 0, PRAGUE).toInstant().toEpochMilli()
        val night = alone("night", Condition.TimeWindow("02:30", "04:00", days = listOf(7)))
        val early = alone("early", Condition.TimeInstant("02:30", days = listOf(7)))

        val queue = watchProjection(listOf(night, early), emptyList(), saturday, PRAGUE).entries

        assertEquals(
            listOf(utc("2027-03-28T01:00:00Z") to utc("2027-03-28T02:00:00Z")),
            spans(queue.filter { it.scenarioId == "night" }),
        )
        assertEquals(emptyList<WatchEntry>(), queue.filter { it.scenarioId == "early" })
    }

    @Test
    fun `an hour the clock repeats opens a window and fires a set time in both passes`() {
        // Saturday 24 October 2026; on Sunday at 03:00 the clock goes back to 02:00.
        val saturday = ZonedDateTime.of(2026, 10, 24, 12, 0, 0, 0, PRAGUE).toInstant().toEpochMilli()
        val night = alone("night", Condition.TimeWindow("02:00", "02:30", days = listOf(7)))
        val early = alone("early", Condition.TimeInstant("02:15", days = listOf(7)))

        val queue = watchProjection(listOf(night, early), emptyList(), saturday, PRAGUE).entries

        assertEquals(
            listOf(
                utc("2026-10-25T00:00:00Z") to utc("2026-10-25T00:30:00Z"),
                utc("2026-10-25T01:00:00Z") to utc("2026-10-25T01:30:00Z"),
            ),
            spans(queue.filter { it.scenarioId == "night" }),
        )
        assertEquals(
            listOf(utc("2026-10-25T00:15:00Z"), utc("2026-10-25T01:15:00Z")),
            queue.filter { it.scenarioId == "early" }.map { it.validFrom }.sorted(),
        )
    }

    @Test
    fun `a calendar event shows for as long as it lasts`() {
        val meeting = onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent())))
        val events = listOf(event(1, at(19, 14, 0), at(19, 15, 0)), event(2, at(20, 9, 0), at(20, 10, 0)))

        val queue = queue(listOf(meeting), calendar = events)

        assertEquals(listOf(at(19, 14, 0) to at(19, 15, 0), at(20, 9, 0) to at(20, 10, 0)), spans(queue))
    }

    @Test
    fun `back to back calendar events make one stretch, an all day one none`() {
        val meeting = onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent())))
        val events = listOf(
            event(1, at(19, 14, 0), at(19, 15, 0)),
            event(2, at(19, 15, 0), at(19, 16, 0)),
            event(3, at(20, 0, 0), at(21, 0, 0), allDay = true),
        )

        val queue = queue(listOf(meeting), calendar = events)

        assertEquals(listOf(at(19, 14, 0) to at(19, 16, 0)), spans(queue))
    }

    @Test
    fun `the watch switches at the times the minutes before the start and the end move to`() {
        val ahead = Condition.CalendarEvent(startEarlyMinutes = 15, endEarlyMinutes = 10)
        val meeting = onWatch(scenario("meeting", conditions = listOf(ahead)))
        val events = listOf(event(1, at(19, 14, 0), at(19, 15, 0)))

        val queue = queue(listOf(meeting), calendar = events)

        assertEquals(listOf(at(19, 13, 45) to at(19, 14, 50)), spans(queue))
    }

    @Test
    fun `a calendar window the minutes shift to nothing never shows on the watch`() {
        val gone = Condition.CalendarEvent(endEarlyMinutes = 60)
        val meeting = onWatch(scenario("meeting", conditions = listOf(gone)))

        val queue = queue(listOf(meeting), calendar = listOf(event(1, at(19, 14, 0), at(19, 15, 0))))

        assertEquals(emptyList<WatchEntry>(), queue)
    }

    @Test
    fun `without the calendar a calendar condition is unknown, as on the phone, and shows nothing`() {
        val meeting = onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent())))

        assertEquals(emptyList<WatchEntry>(), queue(listOf(meeting), listOf(Activation("meeting", since = now - 1))))
    }

    @Test
    fun `the calendar is read over the whole replay`() {
        val range = watchCalendarRange(now)

        assertEquals(now - 8 * 24 * HOUR, range.first)
        assertEquals(now + WATCH_HORIZON_MILLIS + 8 * 24 * HOUR, range.last)
    }

    @Test
    fun `texts are filled from the activation and a missing value leaves the entry out`() {
        val parcel = onWatch(scenario("parcel", conditions = listOf(Condition.NotificationFrom("cz.example"))))
            .copy(
                size = TileSize.GRID_2X2,
                content = TileContent.Template(
                    TemplateLayout.TEXT_ONLY,
                    text = "Code {notif:code}",
                    items = listOf(TemplateItem(actions = listOf(TapAction.App("cz.example")))),
                ),
            )
        val code = TriggerPayload(fields = mapOf("notif:code" to "482 913"))
        val with = Activation("parcel", since = now - 1, expiresAt = now + 1_000, payload = code)
        val without = with.copy(payload = TriggerPayload.EMPTY)

        assertEquals("Code 482 913", queue(listOf(parcel), listOf(with)).single().text)
        assertEquals(emptyList<WatchEntry>(), queue(listOf(parcel), listOf(without)))
    }

    @Test
    fun `items carry where they run, protection and the Mac's state, and the vault's buttons only lock`() {
        val vaultLock = TapAction.SystemAction(SystemActionType.VAULT_LOCK)
        val items = listOf(
            TemplateItem(label = "Camera", actions = listOf(TapAction.DeepLink("app://camera"))),
            TemplateItem(
                label = "Gate",
                actions = listOf(TapAction.HaAction("cover.open_cover", "cover.gate", EMPTY_DATA, confirm = true)),
            ),
            TemplateItem(label = "Mac", actions = listOf(TapAction.SystemAction(SystemActionType.MAC_LOCK))),
            TemplateItem(label = "Vault", actions = listOf(TapAction.SystemAction(SystemActionType.VAULT_TOGGLE))),
            TemplateItem(label = "Lock", actions = listOf(vaultLock)),
        )
        val panel = onWatch(fallback("panel", size = TileSize.GRID_2X2)).copy(
            content = TileContent.Template(TemplateLayout.FOUR_ICONS, items = items),
        )

        val unlocked = queue(listOf(panel), measured = SystemState(macLock = MacLockState.UNLOCKED)).single()
        val locked = queue(listOf(panel), measured = SystemState(macLock = MacLockState.LOCKED)).single()

        assertEquals(
            listOf(WatchRun.WATCH_FIRST, WatchRun.ON_PHONE, WatchRun.ON_PHONE, WatchRun.ON_PHONE, WatchRun.ON_PHONE),
            unlocked.items.map { it.run },
        )
        assertEquals(listOf(false, true, false, false, false), unlocked.items.map { it.protected })
        assertEquals(listOf(true, true, true, true, true), unlocked.items.map { it.enabled })
        assertEquals(listOf(true, true, false, true, true), locked.items.map { it.enabled })
        assertEquals(listOf(null, null, false, null, null), unlocked.items.map { it.macLocked })
        assertEquals(listOf(vaultLock), unlocked.items[3].actions)
        assertEquals(listOf(vaultLock), unlocked.items[4].actions)
    }

    @Test
    fun `entries of one scenario never overlap`() {
        val evening = window("evening", from = "18:00", to = "23:00")
        val morning = onWatch(scenario("morning", conditions = listOf(Condition.TimeInstant(at = "07:00"))))

        val queue = queue(listOf(evening, morning))

        queue.groupBy { it.scenarioId }.values.forEach { entries ->
            entries.sortedBy { it.validFrom }.zipWithNext().forEach { (first, second) ->
                assertTrue((first.validUntil ?: Long.MAX_VALUE) <= second.validFrom, "$first overlaps $second")
            }
        }
    }

    private val doorbell = listOf(Condition.HaEvent("doorbell"))

    private fun ring(id: String, since: Long) = Activation(id, since = since, expiresAt = since + 60_000)

    private fun car(connected: Boolean) = SystemState(
        bluetooth = BluetoothState(if (connected) setOf("AA:BB:CC:DD:EE:FF") else emptySet()),
    )

    private fun queue(
        scenarios: List<Scenario>,
        activations: List<Activation> = emptyList(),
        measured: SystemState = SystemState(),
        calendar: List<CalendarEvent>? = null,
    ) = watchProjection(scenarios, activations, now, PRAGUE, measured = measured, calendar = calendar).entries

    private fun onWatch(scenario: Scenario): Scenario = scenario.copy(surfaces = listOf(Surface.PHONE, Surface.WATCH))

    private fun window(id: String, from: String, to: String): Scenario =
        onWatch(scenario(id, conditions = listOf(Condition.TimeWindow(from = from, to = to))))

    private fun alone(id: String, condition: Condition): Scenario =
        onWatch(scenario(id, conditions = listOf(condition)))

    private fun setTime(id: String, at: String, durationSec: Int): Scenario =
        onWatch(scenario(id, conditions = listOf(Condition.TimeInstant(at = at, durationSec = durationSec))))

    private fun spans(queue: List<WatchEntry>): List<Pair<Long, Long?>> =
        queue.sortedBy { it.validFrom }.map { it.validFrom to it.validUntil }

    private fun event(id: Long, start: Long, end: Long, allDay: Boolean = false) = CalendarEvent(
        eventId = id,
        title = "Meeting",
        location = null,
        startMillis = start,
        endMillis = end,
        allDay = allDay,
    )

    private companion object {
        val PRAGUE: ZoneId = ZoneId.of("Europe/Prague")
        const val HOUR = 3_600_000L
        val EMPTY_DATA = JsonObject(emptyMap())

        fun at(day: Int, hour: Int, minute: Int): Long =
            ZonedDateTime.of(2026, 10, day, hour, minute, 0, 0, PRAGUE).toInstant().toEpochMilli()

        fun utc(instant: String): Long = Instant.parse(instant).toEpochMilli()
    }
}
