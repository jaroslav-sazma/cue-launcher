package app.cue.launcher.system.watch

import app.cue.launcher.engine.WatchWake
import app.cue.launcher.wearcontract.PeerCompatibility
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchPacingTest {

    @Test
    fun `a phone known never to have seen a watch starts nothing for a request`() = runTest {
        val published = mutableListOf<WatchTrigger>()
        val queue = queue(this, ruledOut = { true }) { published += it; true }

        queue.request(WatchTrigger.NOTIFICATION, paced = false)
        advanceUntilIdle()

        assertTrue(published.isEmpty())
    }

    @Test
    fun `the seen flag is read once and turns false only by the removal`() = runTest {
        var reads = 0
        var stored = false
        val seen = WatchSeenCache(stored = { reads++; stored }, store = { stored = true }, clear = { stored = false })

        assertFalse(seen.ruledOut)
        assertFalse(seen.read())
        assertFalse(seen.read())
        assertTrue(seen.ruledOut)
        assertEquals(1, reads)

        seen.heard(false)
        assertTrue(seen.ruledOut)
        seen.mark()
        assertFalse(seen.ruledOut)
        assertTrue(seen.read())
        seen.heard(false)
        assertTrue(seen.read())
        assertEquals(1, reads)
        assertTrue(stored)
    }

    @Test
    fun `a watch already known is not written again, a failed write is tried again, a removed one is`() =
        runTest {
            var writes = 0
            var failing = true
            val seen = WatchSeenCache(
                stored = { false },
                store = {
                    writes++
                    check(!failing) { "disk full" }
                },
                clear = {},
            )

            runCatching { seen.mark() }
            assertFalse(seen.read())
            failing = false
            repeat(3) { seen.mark() }
            assertEquals(2, writes)

            seen.forget()
            seen.mark()
            assertEquals(3, writes)
            assertTrue(seen.read())
        }

    @Test
    fun `the watch's reach is remembered for a minute, its own word replaces it, no answer keeps it`() {
        var now = 0L
        val reach = WatchReachMemory { now }
        assertNull(reach.recent())

        reach.heard(true)
        now += WatchReachMemory.KEEP_MILLIS - 1
        assertNull(reach.answered(null, reach.asking()))
        assertEquals(true, reach.recent())
        reach.heard(false)
        now += WatchReachMemory.KEEP_MILLIS - 1
        assertEquals(false, reach.recent())
        now += 1
        assertNull(reach.recent())

        reach.heard(true)
        reach.forget()
        assertNull(reach.recent())
    }

    @Test
    fun `a slow answer gives way to the watch's own word that came while it was asked`() {
        var now = 0L
        val reach = WatchReachMemory { now }

        val asked = reach.asking()
        now += 3_000
        reach.heard(true)
        now += 1_000
        assertEquals(true, reach.answered(false, asked))
        assertEquals(true, reach.recent())

        val again = reach.asking()
        assertEquals(false, reach.answered(false, again))
        assertEquals(false, reach.recent())
    }

    @Test
    fun `an answer to a question asked before the removal is not remembered`() {
        val reach = WatchReachMemory { 0L }

        val asked = reach.asking()
        reach.forget()

        assertNull(reach.answered(true, asked))
        assertNull(reach.recent())
    }

    @Test
    fun `of two questions at once, the one asked first does not overrule the other's answer`() {
        val reach = WatchReachMemory { 0L }

        val first = reach.asking()
        val second = reach.asking()
        assertEquals(true, reach.answered(true, second))

        assertEquals(true, reach.answered(false, first))
        assertEquals(true, reach.recent())
    }

    @Test
    fun `a hello during the removal's write waits for it, and memory and disk agree after both`() = runTest {
        var stored = true
        val clearing = CompletableDeferred<Unit>()
        val seen = WatchSeenCache(
            stored = { stored },
            store = { stored = true },
            clear = { clearing.await(); stored = false },
        )
        assertTrue(seen.read())

        launch { seen.forget() }
        runCurrent()
        launch { seen.mark() }
        runCurrent()
        assertTrue(seen.ruledOut) { "the hello must wait for the removal's write" }

        clearing.complete(Unit)
        advanceUntilIdle()
        assertFalse(seen.ruledOut)
        assertTrue(stored)
    }

    @Test
    fun `a removal during a hello's write waits for it, and memory and disk agree after both`() = runTest {
        var stored = false
        val storing = CompletableDeferred<Unit>()
        val seen = WatchSeenCache(
            stored = { stored },
            store = { storing.await(); stored = true },
            clear = { stored = false },
        )

        launch { seen.mark() }
        runCurrent()
        launch { seen.forget() }
        runCurrent()
        assertFalse(seen.ruledOut) { "the removal must wait for the hello's write" }

        storing.complete(Unit)
        advanceUntilIdle()
        assertTrue(seen.ruledOut)
        assertFalse(stored)
    }

    @Test
    fun `a first read that races the removal cannot bring the watch back`() = runTest {
        var stored = true
        val reading = CompletableDeferred<Unit>()
        val seen = WatchSeenCache(
            stored = { reading.await(); stored },
            store = { stored = true },
            clear = { stored = false },
        )

        val read = async { seen.read() }
        runCurrent()
        launch { seen.forget() }
        runCurrent()

        reading.complete(Unit)
        advanceUntilIdle()
        assertTrue(read.await())
        assertTrue(seen.ruledOut)
        assertFalse(stored)
    }

    @Test
    fun `a burst of posts makes one publication`() = runTest {
        val published = mutableListOf<WatchTrigger>()
        val queue = queue(this) { published += it; false }

        repeat(5) { queue.request(WatchTrigger.NOTIFICATION, paced = it > 0) }
        queue.request(WatchTrigger.WAKE, paced = false)
        advanceUntilIdle()

        assertEquals(listOf(WatchTrigger.WAKE), published)
    }

    @Test
    fun `updates of a shown notification make one put in the spacing, and the last state still goes`() =
        runTest {
            val published = mutableListOf<Long>()
            val queue = queue(this) { published += currentTime; true }

            queue.request(WatchTrigger.NOTIFICATION, paced = false)
            advanceTimeBy(WatchRequestQueue.COALESCE_MILLIS + 1)
            repeat(25) {
                advanceTimeBy(1_000)
                queue.request(WatchTrigger.NOTIFICATION, paced = true)
            }
            advanceUntilIdle()

            val first = WatchRequestQueue.COALESCE_MILLIS
            val spacing = WatchRequestQueue.PUT_SPACING_MILLIS
            assertEquals(listOf(first, first + spacing, first + 2 * spacing, first + 3 * spacing), published)
        }

    @Test
    fun `a new notification right after an update goes at once and takes the waiting update along`() = runTest {
        val published = mutableListOf<Long>()
        val queue = queue(this) { published += currentTime; true }

        queue.request(WatchTrigger.NOTIFICATION, paced = false)
        advanceTimeBy(WatchRequestQueue.COALESCE_MILLIS + 1)
        queue.request(WatchTrigger.NOTIFICATION, paced = true)
        advanceTimeBy(1_000)
        queue.request(WatchTrigger.NOTIFICATION, paced = false)
        runCurrent()
        advanceUntilIdle()

        assertEquals(listOf(300L, 1_301L), published)
    }

    @Test
    fun `a removal during an update's wait goes at once, and the next update waits from it`() = runTest {
        val published = mutableListOf<Long>()
        val queue = queue(this) { published += currentTime; true }

        queue.request(WatchTrigger.NOTIFICATION, paced = false)
        advanceTimeBy(WatchRequestQueue.COALESCE_MILLIS + 1)
        queue.request(WatchTrigger.NOTIFICATION, paced = true)
        advanceTimeBy(3_000)
        queue.request(WatchTrigger.NOTIFICATION, paced = false)
        runCurrent()
        queue.request(WatchTrigger.NOTIFICATION, paced = true)
        advanceUntilIdle()

        assertEquals(listOf(300L, 3_301L, 3_301L + WatchRequestQueue.PUT_SPACING_MILLIS), published)
    }

    @Test
    fun `Do Not Disturb on and off within two seconds makes two puts, each at once`() = runTest {
        val published = mutableListOf<Pair<WatchTrigger, Long>>()
        val queue = queue(this) { published += it to currentTime; true }

        queue.request(WatchTrigger.WAKE, paced = false)
        advanceTimeBy(1_000)
        queue.request(WatchTrigger.WAKE, paced = false)
        advanceUntilIdle()

        assertEquals(listOf(WatchTrigger.WAKE to 300L, WatchTrigger.WAKE to 1_300L), published)
    }

    @Test
    fun `a publication that put nothing lets the next update go at once`() = runTest {
        val published = mutableListOf<Long>()
        val queue = queue(this) { published += currentTime; false }

        queue.request(WatchTrigger.NOTIFICATION, paced = false)
        advanceUntilIdle()
        queue.request(WatchTrigger.NOTIFICATION, paced = true)
        advanceUntilIdle()

        assertEquals(listOf(300L, 600L), published)
    }

    @Test
    fun `the listener released lets the waiting update go at once, with no timer left`() = runTest {
        val published = mutableListOf<Long>()
        val queue = queue(this) { published += currentTime; true }

        queue.request(WatchTrigger.NOTIFICATION, paced = false)
        advanceTimeBy(WatchRequestQueue.COALESCE_MILLIS + 1)
        queue.request(WatchTrigger.NOTIFICATION, paced = true)
        advanceTimeBy(2_000)
        queue.flush()
        runCurrent()

        assertEquals(listOf(300L, 2_301L), published)
        advanceUntilIdle()
        assertEquals(2, published.size)
    }

    @Test
    fun `a watch that asked anything within a minute is active, a hello is told apart for the arming`() {
        var now = 0L
        val activity = WatchActivity { now }
        assertFalse(activity.active())

        activity.asked()
        assertTrue(activity.active())
        assertFalse(activity.helloRecent())
        now += WatchActivity.ACTIVE_MILLIS - 1
        activity.hello()
        now += 1
        assertTrue(activity.active())
        assertTrue(activity.helloRecent())

        now += WatchActivity.ACTIVE_MILLIS
        assertFalse(activity.active())
        assertFalse(activity.helloRecent())
        activity.hello()
        activity.forget()
        assertFalse(activity.active())
        assertFalse(activity.helloRecent())
    }

    @Test
    fun `the watch is asked only while a wake is needed, and not again for the same wakes within the spacing`() {
        var now = 0L
        val probes = WatchProbes { now }
        val calendar = setOf(WatchWake.CALENDAR)

        assertFalse(probes.due(emptySet()))
        assertTrue(probes.due(calendar))
        probes.asked(calendar)
        now += WatchProbes.PROBE_SPACING_MILLIS - 1
        assertFalse(probes.due(calendar))
        assertTrue(probes.due(calendar + WatchWake.BLUETOOTH))
        now += 1
        assertTrue(probes.due(calendar))
    }

    @Test
    fun `a watch is gone only when none is connected or every one answered another protocol`() {
        assertEquals(false, reachabilityOf(connected = 0, replies = emptyList()))
        assertEquals(true, reachabilityOf(2, listOf(null, PeerCompatibility.COMPATIBLE)))
        assertNull(reachabilityOf(1, listOf(null)))
        assertNull(reachabilityOf(2, listOf(PeerCompatibility.PEER_OUTDATED, null)))
        assertEquals(false, reachabilityOf(1, listOf(PeerCompatibility.PEER_OUTDATED)))
    }

    @Test
    fun `the Bluetooth wake admits only the named devices, or any while none are named`() {
        val car = setOf("AA:BB:CC:DD:EE:FF")

        assertTrue(bluetoothAdmits(null, "11:22:33:44:55:66"))
        assertTrue(bluetoothAdmits(null, null))
        assertTrue(bluetoothAdmits(car, "aa:bb:cc:dd:ee:ff"))
        assertFalse(bluetoothAdmits(car, "11:22:33:44:55:66"))
        assertFalse(bluetoothAdmits(car, null))
    }

    @Test
    fun `the calendar job leaves its next trigger only while armed and allowed, and disarms without access`() {
        assertEquals(CalendarReschedule.NONE, calendarRescheduleOf(setOf(WatchWake.BLUETOOTH), granted = true))
        assertEquals(CalendarReschedule.SCHEDULE, calendarRescheduleOf(setOf(WatchWake.CALENDAR), granted = true))
        assertEquals(CalendarReschedule.DISARM, calendarRescheduleOf(setOf(WatchWake.CALENDAR), granted = false))
    }

    private fun queue(
        scope: TestScope,
        ruledOut: () -> Boolean = { false },
        publish: suspend (WatchTrigger) -> Boolean,
    ) = WatchRequestQueue(scope, { scope.currentTime }, ruledOut, publish)
}
