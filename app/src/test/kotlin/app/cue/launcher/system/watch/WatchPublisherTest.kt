package app.cue.launcher.system.watch

import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.RingerModeState
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.Surface
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.engine.BluetoothState
import app.cue.launcher.engine.SavedPlace
import app.cue.launcher.engine.placePayload
import app.cue.launcher.engine.StateAspect
import app.cue.launcher.engine.StateNeeds
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.WATCH_HORIZON_MILLIS
import app.cue.launcher.engine.WatchWake
import app.cue.launcher.engine.fallback
import app.cue.launcher.engine.scenario
import app.cue.launcher.engine.watchReplayStart
import app.cue.launcher.wearcontract.WATCH_CLOCK_MARGIN_MILLIS
import app.cue.launcher.wearcontract.WATCH_HORIZON_KEPT_MILLIS
import app.cue.launcher.wearcontract.WATCH_HORIZON_REFRESH_MILLIS
import app.cue.launcher.wearcontract.WATCH_REPLAY_LOOKBACK_MILLIS
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentRead
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.keepsStoredHorizon
import app.cue.launcher.wearcontract.readWatchContent
import app.cue.launcher.wearcontract.showsSameAs
import app.cue.launcher.wearcontract.shownHash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class WatchPublisherTest {

    private val sources = FakeSources()
    private val sink = FakeSink()
    private val wakes = FakeWakes()
    private val memory = FakeMemory()
    private var watchActive = false
    private val publisher = WatchPublisher(sources, sink, wakes, memory, watchActive = { watchActive })

    @Test
    fun `a phone that never saw a watch reads nothing else and puts nothing`() = runTest {
        sources.seen = false
        sources.scenarios = listOf(onWatch(fallback("static")))

        assertNull(publisher.publish(WatchTrigger.STEP).content)
        publisher.armFor(reachable = true)

        assertEquals(listOf("watchSeen", "watchSeen"), sources.reads)
        assertTrue(sink.puts.isEmpty())
        assertTrue(wakes.calls.isEmpty())
        assertEquals(0, sink.connectionChecks)
    }

    @Test
    fun `with no scenario for the watch and nothing sent before, nothing is measured or put`() = runTest {
        sources.scenarios = listOf(fallback("phone only"))

        assertNull(publisher.publish(WatchTrigger.STEP).content)

        assertEquals(listOf("watchSeen", "scenarios"), sources.reads)
        assertTrue(sink.puts.isEmpty())
    }

    @Test
    fun `static content is put urgently once, and not again while it stays the same`() = runTest {
        sources.scenarios = listOf(onWatch(fallback("static")))

        val content = publisher.publish(WatchTrigger.FOREGROUND).content
        sources.now += 60_000
        publisher.publish(WatchTrigger.STEP)

        assertEquals(listOf("static"), content?.entries?.map { it.scenarioId })
        assertEquals(1, sink.puts.size)
        assertTrue(sink.puts.single().urgent)
        val read = readWatchContent(sink.puts.single().bytes) as WatchContentRead.Current
        assertEquals(content, read.content)
    }

    @Test
    fun `a content that only moved its horizon is put again, not urgently, only once the watch would take it`() =
        runTest {
            sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
            sources.state = SystemState(bluetooth = BluetoothState(setOf(CAR)))
            val start = sources.now

            publisher.publish(WatchTrigger.FOREGROUND)
            val first = (readWatchContent(sink.puts.single().bytes) as WatchContentRead.Current).content
            val due = first.horizonEnd - WATCH_HORIZON_KEPT_MILLIS + WATCH_CLOCK_MARGIN_MILLIS
            listOf(start + 10 * 60_000, start + 3_600_000, due - 60_000).forEach { at ->
                sources.now = at
                publisher.publish(WatchTrigger.STEP)
            }
            assertEquals(1, sink.puts.size)
            sources.now = due
            publisher.publish(WatchTrigger.STEP)

            assertEquals(listOf(true, false), sink.puts.map { it.urgent })
            val last = (readWatchContent(sink.puts.last().bytes) as WatchContentRead.Current).content
            assertEquals(sources.now + WATCH_HORIZON_MILLIS, last.entries.single().validUntil)
            assertFalse(keepsStoredHorizon(first.horizonEnd, due))
            assertFalse(keepsStoredHorizon(first.horizonEnd, due - 3 * 3_600_000L, last.horizonEnd)) {
                "a watch whose clock is hours behind takes it all the same"
            }
            assertEquals(WATCH_HORIZON_MILLIS, WATCH_HORIZON_KEPT_MILLIS + WATCH_HORIZON_REFRESH_MILLIS) {
                "the refresh, half a day after the put, moves the horizon on by a whole refresh"
            }
            assertTrue(first.showsSameAs(last))
            assertEquals(last.shownHash(), memory.last()?.hash)
        }

    @Test
    fun `a change only of a card's text is put without urgency, a change the widget draws urgently`() = runTest {
        fun gate(text: String, name: String = "Gate") = onWatch(
            scenario("gate", size = TileSize.GRID_2X2, conditions = emptyList(), content = gateContent(text)),
        ).copy(name = name)
        sources.scenarios = listOf(gate("Closed"))
        publisher.publish(WatchTrigger.FOREGROUND)

        sources.scenarios = listOf(gate("Open"))
        publisher.publish(WatchTrigger.STEP)
        sources.scenarios = listOf(gate("Open", name = "Front gate"))
        publisher.publish(WatchTrigger.STEP)
        watchActive = true
        sources.scenarios = listOf(gate("Closing", name = "Front gate"))
        publisher.publish(WatchTrigger.STEP)

        assertEquals(listOf(true, false, true, true), sink.puts.map { it.urgent })
    }

    @Test
    fun `the answer to the watch's request is put, when changed, without urgency, even with the watch active`() =
        runTest {
            watchActive = true
            sources.scenarios = listOf(onWatch(fallback("static")))

            val publication = publisher.publish(WatchTrigger.REQUEST)
            val again = publisher.publish(WatchTrigger.REQUEST)

            assertTrue(publication.put)
            assertFalse(publication.urgent)
            assertFalse(again.put)
            assertEquals(listOf(false), sink.puts.map { it.urgent })
        }

    @Test
    fun `a change of a signalled state is put at once`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
        sources.state = SystemState(bluetooth = BluetoothState(setOf(CAR)))
        publisher.publish(WatchTrigger.FOREGROUND)

        sources.state = SystemState(bluetooth = BluetoothState(emptySet()))
        val content = publisher.publish(WatchTrigger.WAKE).content

        assertEquals(emptyList<String>(), content?.entries?.map { it.scenarioId })
        assertEquals(listOf(true, true), sink.puts.map { it.urgent })
        assertEquals(StateNeeds(setOf(StateAspect.BLUETOOTH)), sources.measured.last())
    }

    @Test
    fun `the last scenario leaving the watch clears it once`() = runTest {
        sources.scenarios = listOf(onWatch(fallback("static")))
        publisher.publish(WatchTrigger.FOREGROUND)

        sources.scenarios = emptyList()
        val cleared = publisher.publish(WatchTrigger.FOREGROUND).content
        val after = publisher.publish(WatchTrigger.FOREGROUND).content

        assertEquals(emptyList<Any>(), cleared?.entries)
        assertNull(after)
        assertEquals(2, sink.puts.size)
    }

    @Test
    fun `the calendar is read only for a calendar scenario, over the watch's range`() = runTest {
        sources.scenarios = listOf(onWatch(fallback("static")))
        publisher.publish(WatchTrigger.FOREGROUND)
        assertTrue(sources.calendarRanges.isEmpty())

        sources.scenarios = listOf(onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent()))))
        sources.calendar = listOf(
            CalendarEvent(
                eventId = 1,
                title = "Standup",
                location = null,
                startMillis = sources.now + HOUR,
                endMillis = sources.now + 2 * HOUR,
                allDay = false,
            ),
        )
        val content = publisher.publish(WatchTrigger.FOREGROUND).content

        val now = sources.now
        assertEquals(now - 8 * DAY..now + WATCH_HORIZON_MILLIS + 8 * DAY, sources.calendarRanges.single())
        val meeting = content?.entries?.single()
        assertEquals(now + HOUR to now + 2 * HOUR, meeting?.let { it.validFrom to it.validUntil })
    }

    @Test
    fun `a set time closed on the phone does not come back on the watch`() = runTest {
        sources.now = at(12, 0)
        val at1130 = Condition.TimeInstant(at = "11:30", durationSec = 3600)
        val lunch = onWatch(scenario("lunch", conditions = listOf(at1130)))
        sources.scenarios = listOf(lunch)

        val before = publisher.publish(WatchTrigger.FOREGROUND).content
        sources.dismissals = mapOf("lunch" to at(11, 50))
        val after = publisher.publish(WatchTrigger.FOREGROUND).content

        assertTrue(before!!.entries.any { it.isValidAt(sources.now) })
        assertFalse(after!!.entries.any { it.isValidAt(sources.now) })
        assertEquals(2, sink.puts.size)
    }

    @Test
    fun `wakes are armed for a reachable watch, kept for an unknown one, switched off for one gone`() = runTest {
        sources.scenarios = listOf(
            onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))),
            onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent()))),
        )

        publisher.armFor(reachable = true)
        assertEquals(WatchArming(setOf(WatchWake.BLUETOOTH, WatchWake.CALENDAR), setOf(CAR)), wakes.armed())

        publisher.armFor(reachable = null)
        assertEquals(setOf(WatchWake.BLUETOOTH, WatchWake.CALENDAR), wakes.armed().wakes)

        publisher.armFor(reachable = false)
        assertEquals(WatchArming(), wakes.armed())
    }

    @Test
    fun `a wake that finds no watch disarms everything before the put, other publications do not ask`() =
        runTest {
            sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
            publisher.armFor(reachable = true)
            sink.connected = false

            publisher.publish(WatchTrigger.FOREGROUND)
            publisher.publish(WatchTrigger.STEP)
            publisher.publish(WatchTrigger.REQUEST)
            assertEquals(0, sink.connectionChecks)
            assertEquals(setOf(WatchWake.BLUETOOTH), wakes.armed().wakes)

            sources.state = SystemState(bluetooth = BluetoothState(setOf(CAR)))
            sink.onPut = { assertEquals(WatchArming(), wakes.armed()) }
            val publication = publisher.publish(WatchTrigger.WAKE)
            assertEquals(1, sink.connectionChecks)
            assertEquals(false, publication.reachable)
            assertEquals(WatchArming(), wakes.armed())
            assertFalse(sink.puts.last().urgent)
        }

    @Test
    fun `a watch that cannot be told about leaves the wakes as they are`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
        publisher.armFor(reachable = true)
        sink.connected = null

        publisher.publish(WatchTrigger.WAKE)

        assertEquals(setOf(WatchWake.BLUETOOTH), wakes.armed().wakes)
    }

    @Test
    fun `a put cancelled on the way remembers nothing, and the next step puts again`() = runTest {
        sources.scenarios = listOf(onWatch(fallback("static")))
        sink.onPut = { throw CancellationException("budget") }

        assertThrows(CancellationException::class.java) { runBlocking { publisher.publish(WatchTrigger.STEP) } }
        assertEquals(0, memory.remembered)

        sink.onPut = {}
        publisher.publish(WatchTrigger.STEP)
        assertEquals(1, memory.remembered)
    }

    @Test
    fun `a notification that changed nothing the content is made of builds nothing`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
        publisher.publish(WatchTrigger.NOTIFICATION)
        val measuredBefore = sources.measured.size

        val skipped = publisher.publish(WatchTrigger.NOTIFICATION)
        assertNull(skipped.content)
        assertEquals(measuredBefore, sources.measured.size)
        assertEquals(1, sink.puts.size)

        sources.activations = listOf(Activation(scenarioId = "car", since = sources.now))
        assertNotNull(publisher.publish(WatchTrigger.NOTIFICATION).content)
        assertEquals(measuredBefore + 1, sources.measured.size)

        sources.activations += Activation(scenarioId = "elsewhere", since = sources.now)
        assertNull(publisher.publish(WatchTrigger.NOTIFICATION).content)
    }

    @Test
    fun `a failed put makes the next notification build again`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
        publisher.publish(WatchTrigger.FOREGROUND)
        sources.state = SystemState(bluetooth = BluetoothState(setOf(CAR)))
        sink.accepts = false
        publisher.publish(WatchTrigger.WAKE)

        sink.accepts = true
        publisher.publish(WatchTrigger.NOTIFICATION)

        assertEquals(3, sink.puts.size)
        val last = (readWatchContent(sink.puts.last().bytes) as WatchContentRead.Current).content
        assertEquals(listOf("car"), last.entries.map { it.scenarioId })
    }

    @Test
    fun `content that measures what the caller cannot wait for is left to the next step`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))

        val publication = publisher.publish(WatchTrigger.STEP, unmeasurable = setOf(StateAspect.BLUETOOTH))

        assertNull(publication.content)
        assertTrue(sources.measured.isEmpty())
        assertTrue(sink.puts.isEmpty())
    }

    @Test
    fun `an edited device re-arms the Bluetooth wake for it`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
        publisher.armFor(reachable = true)

        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected()))))
        publisher.publish(WatchTrigger.STEP)

        assertEquals(WatchArming(setOf(WatchWake.BLUETOOTH), devices = null), wakes.armed())
    }

    @Test
    fun `nothing armed means no question about the watch`() = runTest {
        sources.scenarios = listOf(onWatch(fallback("static")))
        sink.connected = false

        publisher.publish(WatchTrigger.WAKE)

        assertEquals(0, sink.connectionChecks)
    }

    @Test
    fun `a wake no scenario needs any more is switched off by the next step`() = runTest {
        sources.scenarios = listOf(
            onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))),
            onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent()))),
        )
        publisher.armFor(reachable = true)

        sources.scenarios = listOf(onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent()))))
        publisher.publish(WatchTrigger.STEP)

        assertEquals(WatchArming(setOf(WatchWake.CALENDAR)), wakes.armed())
    }

    @Test
    fun `a failed put is tried again by the next step`() = runTest {
        sources.scenarios = listOf(onWatch(fallback("static")))
        sink.accepts = false
        publisher.publish(WatchTrigger.STEP)

        sink.accepts = true
        publisher.publish(WatchTrigger.STEP)

        assertEquals(2, sink.puts.size)
        assertEquals(1, memory.remembered)
    }

    @Test
    fun `the hash ignores when the content was made and a horizon that moved`() {
        val one = WatchContent(generatedAt = 1, horizonEnd = 10)
        val two = WatchContent(generatedAt = 5, horizonEnd = 20)

        assertEquals(WatchPublisher.hashOf(one), WatchPublisher.hashOf(two))
    }

    @Test
    fun `a state holding throughout hashes alike, a start that only passed now changes nothing`() {
        val now = at(12, 0)
        val later = now + 10 * 60_000
        fun throughout(at: Long) =
            content(at, entry(validFrom = watchReplayStart(at), validUntil = at + WATCH_HORIZON_MILLIS))
        fun window(at: Long) = content(at, entry(validFrom = now + 5 * 60_000, validUntil = now + HOUR))

        assertEquals(WatchPublisher.hashOf(throughout(now)), WatchPublisher.hashOf(throughout(later)))
        assertEquals(WatchPublisher.hashOf(window(now)), WatchPublisher.hashOf(window(later)))
        assertEquals(now - WATCH_REPLAY_LOOKBACK_MILLIS, watchReplayStart(now))
        assertEquals(throughout(later).shownHash(), WatchPublisher.hashOf(throughout(now)))
    }

    @Test
    fun `content over the limit keeps its first entries and its envelope`() {
        val entries = (0 until 5).map { entry(validFrom = it.toLong(), validUntil = null).copy(scenarioId = "s$it") }
        val full = WatchContent(generatedAt = 7, horizonEnd = 9, entries = entries)
        val twoEntries = WearCodec.encode(WatchContent.serializer(), full.copy(entries = entries.take(2))).size

        val capped = WatchPublisher.capped(full, limit = twoEntries)

        assertEquals(listOf("s0", "s1"), capped.content.entries.map { it.scenarioId })
        assertEquals(full.copy(entries = capped.content.entries), capped.content)
        assertEquals(capped.content, (readWatchContent(capped.bytes) as WatchContentRead.Current).content)
        assertEquals(full, WatchPublisher.capped(full).content)
    }

    @Test
    fun `the session's own reading is used as it is, nothing is read again`() = runTest {
        val car = onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR))))
        val running = listOf(Activation(scenarioId = "car", since = sources.now))
        val followed = WatchFollowed(listOf(car), running, SystemState(bluetooth = BluetoothState(setOf(CAR))))

        val content = publisher.publish(WatchTrigger.FOREGROUND, followed = followed).content

        assertEquals(listOf("watchSeen"), sources.reads)
        assertTrue(sources.measured.isEmpty())
        assertEquals(listOf("car"), content?.entries?.map { it.scenarioId })
    }

    @Test
    fun `the session follows the activations the content shows and those holding a place, no other`() {
        val car = Activation(scenarioId = "car", since = 1L)
        val other = Activation(scenarioId = "other", since = 2L)
        val parked = Activation(
            scenarioId = "parking",
            since = 3L,
            payload = placePayload(SavedPlace(50.08, 14.42, savedAt = 3L)),
        )

        assertEquals(listOf(car, parked), WatchPublisher.watchActivations(listOf(car, other, parked), setOf("car")))
    }

    @Test
    fun `a wake that measures what the last one did within a minute builds nothing`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
        sources.state = SystemState(bluetooth = BluetoothState(setOf(CAR)))
        assertNotNull(publisher.publish(WatchTrigger.WAKE).content)

        sources.now += 1_000
        assertNull(publisher.publish(WatchTrigger.WAKE).content)

        sources.state = SystemState(bluetooth = BluetoothState(emptySet()))
        assertNotNull(publisher.publish(WatchTrigger.WAKE).content)
        sources.now += WatchPublisher.SAME_WAKE_MILLIS
        assertNotNull(publisher.publish(WatchTrigger.WAKE).content)
        assertEquals(listOf(true, true), sink.puts.map { it.urgent })
        sources.activations = listOf(Activation(scenarioId = "car", since = sources.now))
        assertNotNull(publisher.publish(WatchTrigger.WAKE).content)
    }

    @Test
    fun `a wake after a failed put builds again, and the calendar's wake always builds`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent()))))
        sink.accepts = false
        publisher.publish(WatchTrigger.WAKE)
        sink.accepts = true
        assertNotNull(publisher.publish(WatchTrigger.WAKE).content)

        publisher.publish(WatchTrigger.CALENDAR)
        assertNotNull(publisher.publish(WatchTrigger.CALENDAR).content)
        assertEquals(4, sources.calendarRanges.size)
    }

    @Test
    fun `what a notification reads is kept only once a notification asked for it`() = runTest {
        sources.scenarios = listOf(onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))))
        publisher.publish(WatchTrigger.STEP)
        assertNull(memory.last()?.inputs)

        assertNotNull(publisher.publish(WatchTrigger.NOTIFICATION).content)
        assertNotNull(memory.last()?.inputs)
        assertNull(publisher.publish(WatchTrigger.NOTIFICATION).content)

        sources.activations = listOf(Activation(scenarioId = "car", since = sources.now))
        publisher.publish(WatchTrigger.STEP)
        assertNull(publisher.publish(WatchTrigger.NOTIFICATION).content)
    }

    @Test
    fun `the watch app's states read only what may show one, and the calendar at most every half minute`() =
        runTest {
            val gate = onWatch(
                scenario(
                    "gate",
                    size = TileSize.GRID_2X2,
                    conditions = listOf(Condition.CalendarEvent()),
                    content = TileContent.Template(
                        TemplateLayout.TEXT_TWO_ICONS,
                        text = "Gate",
                        items = listOf(
                            TemplateItem(
                                label = "Gate",
                                actions = listOf(
                                    TapAction.HaAction("cover.open_cover", "cover.gate", JsonObject(emptyMap())),
                                ),
                            ),
                        ),
                    ),
                ),
            )
            val car = onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR))))
            sources.scenarios = listOf(gate, car)
            sources.calendar = listOf(
                CalendarEvent(
                    eventId = 1,
                    title = "Standup",
                    location = null,
                    startMillis = sources.now - 60_000,
                    endMillis = sources.now + HOUR,
                    allDay = false,
                ),
            )

            assertEquals(setOf("gate"), publisher.entriesNow(setOf("gate", "car"), live = true).keys)
            sources.now += 10_000
            assertEquals(setOf("gate"), publisher.entriesNow(setOf("gate", "car"), live = true).keys)
            assertTrue(sources.measured.isEmpty())
            assertEquals(1, sources.calendarRanges.size)

            sources.now += WatchPublisher.LIVE_CALENDAR_MILLIS
            publisher.entriesNow(setOf("gate"), live = true)
            assertEquals(2, sources.calendarRanges.size)
            publisher.entriesNow(setOf("gate", "car"))
            assertEquals(3, sources.calendarRanges.size)
            assertEquals(listOf(StateNeeds(setOf(StateAspect.BLUETOOTH))), sources.measured)
        }

    @Test
    fun `a step cancelled on its way does not let the next wake take a changed calendar for nothing new`() =
        runTest {
            sources.scenarios = listOf(
                onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))),
                onWatch(scenario("meeting", conditions = listOf(Condition.CalendarEvent()))),
            )
            sources.state = SystemState(bluetooth = BluetoothState(setOf(CAR)))
            assertNotNull(publisher.publish(WatchTrigger.WAKE).content)

            sources.calendar = listOf(standup(sources.now - 60_000))
            sink.onPut = { throw CancellationException("budget") }
            assertThrows(CancellationException::class.java) { runBlocking { publisher.publish(WatchTrigger.CALENDAR) } }

            sink.onPut = {}
            sources.now += 1_000
            val content = publisher.publish(WatchTrigger.WAKE).content
            assertEquals(setOf("car", "meeting"), content?.entries?.mapTo(mutableSetOf()) { it.scenarioId })
            assertEquals(3, sink.puts.size)
        }

    @Test
    fun `the watch app's states read the calendar a publication has just read, not an older one`() = runTest {
        val gate = scenario(
            "gate",
            size = TileSize.GRID_2X2,
            conditions = listOf(Condition.CalendarEvent()),
            content = gateContent(),
        )
        sources.scenarios = listOf(onWatch(gate))
        sources.calendar = listOf(standup(sources.now - 60_000))
        assertEquals(setOf("gate"), publisher.entriesNow(setOf("gate"), live = true).keys)

        sources.calendar = emptyList()
        publisher.publish(WatchTrigger.CALENDAR)
        sources.now += 1_000

        assertEquals(emptySet<String>(), publisher.entriesNow(setOf("gate"), live = true).keys)
        assertEquals(2, sources.calendarRanges.size)
    }

    @Test
    fun `the watch app's states are answered from one projection while nothing it is made of changed`() = runTest {
        val gate = onWatch(
            scenario(
                "gate",
                size = TileSize.GRID_2X2,
                conditions = listOf(Condition.BtConnected(CAR)),
                content = gateContent(),
            ),
        )
        sources.scenarios = listOf(gate)
        sources.state = SystemState(bluetooth = BluetoothState(setOf(CAR)))
        suspend fun ask() = publisher.entriesNow(setOf("gate"), live = true).keys

        assertEquals(setOf("gate"), ask())
        sources.now += 10_000
        sources.state = SystemState(bluetooth = BluetoothState(emptySet()))
        assertEquals(setOf("gate"), ask())
        assertEquals(1, sources.measured.size)

        sources.activations = listOf(Activation(scenarioId = "gate", since = sources.now))
        ask()
        sources.dismissals = mapOf("gate" to sources.now)
        ask()
        sources.now += WatchPublisher.LIVE_ENTRIES_MILLIS
        ask()
        assertEquals(4, sources.measured.size)

        publisher.publish(WatchTrigger.STEP)
        ask()
        assertEquals(6, sources.measured.size)
        ask()
        publisher.entriesNow(setOf("gate"))
        assertEquals(7, sources.measured.size)
    }

    @Test
    fun `a wake whose permission was taken away is dropped by the next step`() = runTest {
        sources.scenarios = listOf(
            onWatch(scenario("quiet", conditions = listOf(Condition.RingerMode(RingerModeState.DND)))),
            onWatch(scenario("car", conditions = listOf(Condition.BtConnected(CAR)))),
        )
        publisher.armFor(reachable = true)
        assertEquals(setOf(WatchWake.BLUETOOTH, WatchWake.DO_NOT_DISTURB), wakes.armed().wakes)

        wakes.denied = setOf(WatchWake.DO_NOT_DISTURB)
        publisher.publish(WatchTrigger.STEP)

        assertEquals(WatchArming(setOf(WatchWake.BLUETOOTH), setOf(CAR)), wakes.armed())
    }

    private fun standup(start: Long) = CalendarEvent(
        eventId = 1,
        title = "Standup",
        location = null,
        startMillis = start,
        endMillis = start + HOUR,
        allDay = false,
    )

    private fun gateContent(text: String = "Gate") = TileContent.Template(
        TemplateLayout.TEXT_TWO_ICONS,
        text = text,
        items = listOf(
            TemplateItem(
                label = "Gate",
                actions = listOf(TapAction.HaAction("cover.open_cover", "cover.gate", JsonObject(emptyMap()))),
            ),
        ),
    )

    private fun onWatch(scenario: Scenario): Scenario = scenario.copy(surfaces = listOf(Surface.PHONE, Surface.WATCH))

    private fun content(at: Long, entry: WatchContentEntry) =
        WatchContent(generatedAt = at, horizonEnd = at + WATCH_HORIZON_MILLIS, entries = listOf(entry))

    private fun entry(validFrom: Long, validUntil: Long?) = WatchContentEntry(
        scenarioId = "s",
        order = 0,
        name = "S",
        validFrom = validFrom,
        validUntil = validUntil,
        layout = WatchLayout.TEXT_ONLY,
    )

    private class FakeSources : WatchSources {
        var seen = true
        var scenarios: List<Scenario> = emptyList()
        var activations: List<Activation> = emptyList()
        var state = SystemState()
        var calendar: List<CalendarEvent>? = emptyList()
        var dismissals: Map<String, Long> = emptyMap()
        var now = at(12, 0)
        val reads = mutableListOf<String>()
        val measured = mutableListOf<StateNeeds>()
        val calendarRanges = mutableListOf<LongRange>()

        override suspend fun watchSeen(): Boolean = seen.also { reads += "watchSeen" }

        override suspend fun scenarios(): List<Scenario> = scenarios.also { reads += "scenarios" }

        override suspend fun activations(): List<Activation> = activations.also { reads += "activations" }

        override suspend fun measure(needs: StateNeeds): SystemState = state.also { measured += needs }

        override suspend fun calendar(range: LongRange): List<CalendarEvent>? =
            calendar.also { calendarRanges += range }

        override suspend fun dismissals(now: Long): Map<String, Long> = dismissals

        override fun now(): Long = now

        override fun zone(): ZoneId = PRAGUE
    }

    private class Put(val bytes: ByteArray, val urgent: Boolean)

    private class FakeSink : WatchSink {
        val puts = mutableListOf<Put>()
        var accepts = true
        var connected: Boolean? = true
        var connectionChecks = 0
        var onPut: () -> Unit = {}

        override suspend fun put(content: ByteArray, urgent: Boolean): Boolean {
            puts += Put(content, urgent)
            onPut()
            return accepts
        }

        override suspend fun cueWatchReachable(): Boolean? = connected.also { connectionChecks++ }
    }

    private class FakeWakes : WatchWakeSwitches {
        private var current = WatchArming()
        val calls = mutableListOf<WatchArming>()

        // Wakes whose permission is missing, which the switches leave off as WatchWakes does.
        var denied: Set<WatchWake> = emptySet()

        override fun armed(): WatchArming = current

        override fun arm(arming: WatchArming) {
            calls += arming
            val allowed = arming.wakes - denied
            current = WatchArming(allowed, arming.devices.takeIf { WatchWake.BLUETOOTH in allowed })
        }
    }

    private class FakeMemory : WatchPutMemory {
        private var last: WatchPut? = null
        var remembered = 0

        override fun last(): WatchPut? = last

        override fun remember(put: WatchPut) {
            last = put
            remembered++
        }
    }

    private companion object {
        const val CAR = "AA:BB:CC:DD:EE:FF"
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
        val PRAGUE: ZoneId = ZoneId.of("Europe/Prague")

        fun at(hour: Int, minute: Int): Long =
            ZonedDateTime.of(2026, 10, 19, hour, minute, 0, 0, PRAGUE).toInstant().toEpochMilli()
    }
}
