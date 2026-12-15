package app.cue.launcher.watch.home

import app.cue.launcher.watch.stack.LiveStates
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaCardState
import app.cue.launcher.wearcontract.WatchHaItemState
import app.cue.launcher.wearcontract.WatchHaReply
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveFollowTest {

    private val gate = listOf(WatchHaCard("gate", listOf("k0")))

    private fun reply(state: String = "open") = WatchHaReply(
        cards = listOf(WatchHaCardState("gate", items = listOf(WatchHaItemState(0, "k0", state = state)))),
    )

    private val asked = mutableListOf<Long>()

    private val live = MutableStateFlow<LiveStates?>(null)

    private val fastUntil = MutableStateFlow(0L)

    private val onScreen = MutableStateFlow(gate)

    private fun TestScope.follow(read: suspend (List<WatchHaCard>) -> WatchHaReply? = { reply() }) = launch {
        LiveFollow({ currentTime }).follow(
            { cards ->
                asked += currentTime
                read(cards)
            },
            onScreen,
            live,
            fastUntil,
        )
    }

    @Test
    fun `it asks after three seconds, waits twice as long while nothing changes, and not once it ended`() = runTest {
        val following = follow()

        advanceTimeBy(45_001L)
        assertEquals(listOf(0L, 3_000L, 9_000L, 21_000L, 33_000L, 45_000L), asked) { "3, 6, then 12 s at most" }

        following.cancelAndJoin()
        asked.clear()
        advanceTimeBy(30_000L)
        assertEquals(emptyList<Long>(), asked)
    }

    @Test
    fun `an answer that changed brings the three seconds back`() = runTest {
        var state = "closed"
        val following = follow { reply(state) }

        advanceTimeBy(9_001L)
        assertEquals(listOf(0L, 3_000L, 9_000L), asked)
        state = "open"
        advanceTimeBy(12_000L)
        state = "opening"
        advanceTimeBy(3_000L)
        assertEquals(listOf(0L, 3_000L, 9_000L, 21_000L, 24_000L), asked)
        following.cancelAndJoin()
    }

    @Test
    fun `a tap asks every second for ten, then after three seconds again`() = runTest {
        val following = follow()
        advanceTimeBy(9_001L)
        asked.clear()

        fastUntil.value = currentTime + 10_000L
        advanceTimeBy(11_000L)
        assertEquals((0..10).map { 9_600L + it * 1_000L }, asked)

        asked.clear()
        advanceTimeBy(9_000L)
        assertEquals(listOf(22_600L, 28_600L), asked)
        following.cancelAndJoin()
    }

    // A tap and then its answer each cut the wait short, within moments of each other.
    @Test
    fun `no two requests are ever closer than 600 ms`() = runTest {
        val following = follow()
        runCurrent()

        advanceTimeBy(100L)
        fastUntil.value = currentTime + 10_000L
        advanceTimeBy(100L)
        fastUntil.value = currentTime + 10_000L
        advanceTimeBy(700L)
        fastUntil.value = currentTime + 10_000L
        advanceTimeBy(2_000L)

        assertEquals(listOf(0L, 600L, 1_200L, 2_200L), asked)
        following.cancelAndJoin()
    }

    @Test
    fun `nothing on screen asks nothing, and a card that scrolls into view is asked for once the list holds still`() =
        runTest {
            onScreen.value = emptyList()
            val following = follow()

            advanceTimeBy(10_000L)
            assertEquals(emptyList<Long>(), asked)

            onScreen.value = gate
            runCurrent()
            assertEquals(listOf(10_000L), asked)
            assertEquals(setOf("gate"), live.value?.asked)

            advanceTimeBy(5_000L)
            val boiler = gate + WatchHaCard("boiler", listOf("b0"))
            onScreen.value = boiler
            advanceTimeBy(301L)
            assertEquals(listOf(10_000L, 13_000L, 15_300L), asked)
            following.cancelAndJoin()
        }

    @Test
    fun `an answer goes once it is too old, and a request that fails puts nothing in its place`() = runTest {
        var answered = false
        val following = follow { if (answered) null else reply().also { answered = true } }

        runCurrent()
        assertEquals(reply().cards, live.value?.cards)
        advanceTimeBy(9_999L)
        assertEquals(reply().cards, live.value?.cards)
        advanceTimeBy(2L)
        assertEquals(emptyList<WatchHaCardState>(), live.value?.cards)
        following.cancelAndJoin()
    }

    @Test
    fun `an answer lasts as much longer as the wait for the next one has grown`() = runTest {
        var calls = 0
        val following = follow { if (++calls <= 3) reply() else null }

        advanceTimeBy(9_001L)
        assertEquals(listOf(0L, 3_000L, 9_000L), asked)
        advanceTimeBy(12_000L + 7_000L - 2L)
        assertEquals(reply().cards, live.value?.cards) { "the third answer, with 12 s to wait, lasts 19 s" }
        advanceTimeBy(2L)
        assertEquals(emptyList<WatchHaCardState>(), live.value?.cards)
        following.cancelAndJoin()
    }

    @Test
    fun `a first request that fails ends the wait, so the cards show the content's dash`() = runTest {
        val following = follow { null }

        assertNull(live.value)
        runCurrent()
        assertEquals(emptyList<WatchHaCardState>(), live.value?.cards)
        following.cancelAndJoin()
    }

    @Test
    fun `a later request that fails ends the wait for the card it asked for, the last answer kept`() = runTest {
        val following = follow { cards -> if (cards.size == 1) reply() else null }
        runCurrent()
        val answered = live.value

        advanceTimeBy(1_000L)
        onScreen.value = gate + WatchHaCard("boiler", listOf("b0"))
        advanceTimeBy(301L)

        assertEquals(setOf("gate", "boiler"), live.value?.asked)
        assertEquals(reply().cards, live.value?.cards)
        assertEquals(answered?.expiresAt, live.value?.expiresAt) { "the answer ages as it did" }
        following.cancelAndJoin()
    }

    // The phone answers a slow Home Assistant in time, but the transport may still hold an answer.
    @Test
    fun `an answer that has not come within three seconds ends the wait, and still lands when it comes`() = runTest {
        val following = follow {
            delay(5_000L)
            reply()
        }

        advanceTimeBy(2_999L)
        assertNull(live.value)
        advanceTimeBy(2L)
        assertEquals(setOf("gate"), live.value?.asked)
        assertEquals(emptyList<WatchHaCardState>(), live.value?.cards)
        advanceTimeBy(2_000L)
        assertEquals(reply().cards, live.value?.cards)
        following.cancelAndJoin()
    }

    // Each answer restarts its age, though the screen sees only a change of what it shows.
    @Test
    fun `an answer that repeats the last one keeps the states from ageing out`() = runTest {
        val following = follow()

        advanceTimeBy(9_001L)
        val seen = live.value
        advanceTimeBy(12_000L)
        assertEquals(reply().cards, live.value?.cards)
        assertNotSame(seen, live.value)
        following.cancelAndJoin()
    }
}
