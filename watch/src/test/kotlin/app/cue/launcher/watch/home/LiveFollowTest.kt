package app.cue.launcher.watch.home

import app.cue.launcher.watch.stack.LiveStates
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaCardState
import app.cue.launcher.wearcontract.WatchHaItemState
import app.cue.launcher.wearcontract.WatchHaReply
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveFollowTest {

    private val request = listOf(WatchHaCard("gate", listOf("k0")))

    private val reply = WatchHaReply(
        cards = listOf(WatchHaCardState("gate", items = listOf(WatchHaItemState(0, "k0", state = "open")))),
    )

    private val asked = mutableListOf<Long>()

    private val live = MutableStateFlow<LiveStates?>(null)

    private val fastUntil = MutableStateFlow(0L)

    private fun TestScope.follow(read: suspend (List<WatchHaCard>) -> WatchHaReply? = { reply }) = launch {
        LiveFollow({ currentTime }).follow(
            { cards ->
                asked += currentTime
                read(cards)
            },
            request,
            live,
            fastUntil,
        )
    }

    @Test
    fun `it asks every three seconds, every second for ten after a tap, and not once it ended`() = runTest {
        val following = follow()

        advanceTimeBy(9_001L)
        assertEquals(listOf(0L, 3_000L, 6_000L, 9_000L), asked)
        assertNotNull(live.value)

        asked.clear()
        fastUntil.value = currentTime + 10_000L
        advanceTimeBy(11_000L)
        assertEquals((0..10).map { 9_600L + it * 1_000L }, asked)

        asked.clear()
        advanceTimeBy(6_000L)
        assertEquals(listOf(22_600L, 25_600L), asked)

        following.cancelAndJoin()
        asked.clear()
        advanceTimeBy(30_000L)
        assertEquals(emptyList<Long>(), asked)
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
    fun `an answer goes once it is too old, and a request that fails puts nothing in its place`() = runTest {
        var answered = false
        val following = follow { if (answered) null else reply.also { answered = true } }

        runCurrent()
        assertNotNull(live.value)
        advanceTimeBy(9_999L)
        assertNotNull(live.value)
        advanceTimeBy(2L)
        assertNull(live.value)
        following.cancelAndJoin()
    }
}
