package app.cue.launcher.watch.home

import app.cue.launcher.watch.stack.LIVE_FAST_INTERVAL_MILLIS
import app.cue.launcher.watch.stack.LIVE_INTERVAL_MILLIS
import app.cue.launcher.watch.stack.LIVE_LONGEST_INTERVAL_MILLIS
import app.cue.launcher.watch.stack.LIVE_MAX_AGE_MILLIS
import app.cue.launcher.watch.stack.LIVE_MIN_GAP_MILLIS
import app.cue.launcher.watch.stack.LIVE_PENDING_MILLIS
import app.cue.launcher.watch.stack.LIVE_SETTLE_MILLIS
import app.cue.launcher.watch.stack.LiveStates
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaReply
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class LiveTiming(
    val interval: Long = LIVE_INTERVAL_MILLIS,
    val longest: Long = LIVE_LONGEST_INTERVAL_MILLIS,
    val fast: Long = LIVE_FAST_INTERVAL_MILLIS,
    val maxAge: Long = LIVE_MAX_AGE_MILLIS,
    val minGap: Long = LIVE_MIN_GAP_MILLIS,
    val settle: Long = LIVE_SETTLE_MILLIS,
)

// The states of the cards on screen (requests: none on screen asks nothing), asked for every few
// seconds, the wait doubling up to the longest while the answers stay the same, and, until
// fastUntil, every second. A tap (a new fastUntil), a card that scrolls into view or an answer that
// changed brings the shortest wait back, and the first two cut the wait short. Collected while the
// screen is started and on only, so every request ends with onStop or the screen going off. An
// answer is emptied once it outlived its wait by maxAge less the shortest wait, and nothing else
// replaces it. A request that failed, or has not come back within LIVE_PENDING_MILLIS, ends the
// wait for its cards all the same — they show the neutral glyph and the content's dash, the last
// answer kept — and an answer that comes later still takes their place.
internal class LiveFollow(private val clock: () -> Long, private val timing: LiveTiming = LiveTiming()) {

    suspend fun follow(
        read: suspend (List<WatchHaCard>) -> WatchHaReply?,
        requests: Flow<List<WatchHaCard>>,
        live: MutableStateFlow<LiveStates?>,
        fastUntil: StateFlow<Long>,
    ) {
        coroutineScope {
            val request = requests.distinctUntilChanged().stateIn(this)
            launch { expire(live) }
            var interval = timing.interval
            var steady = true
            while (true) {
                val asked = request.first { it.isNotEmpty() }
                val askedAt = clock()
                val fast = askedAt < fastUntil.value
                val ids = asked.mapTo(HashSet(), WatchHaCard::scenarioId)
                val overdue = launch {
                    delay(LIVE_PENDING_MILLIS)
                    unanswered(ids, live)
                }
                val reply = read(asked)
                overdue.cancel()
                interval = take(reply, ids, live, interval, backOff = steady && !fast)
                steady = !fast
                val seen = fastUntil.value
                val wait = if (clock() < seen) timing.fast else interval
                val woken = withTimeoutOrNull(wait) {
                    merge(
                        fastUntil.filter { it != seen }.map { Wake.TAP },
                        request.filter { it != asked }.map { Wake.SCROLL },
                    ).first()
                }
                if (woken != null) interval = timing.interval
                if (woken == Wake.SCROLL) delay(timing.settle)
                // A tap and its answer come within moments; the phone takes three requests a second at most.
                delay(askedAt + timing.minGap - clock())
            }
        }
    }

    // The next wait. Only an answer like the last, both asked at the usual pace, lengthens it.
    private fun take(
        reply: WatchHaReply?,
        ids: Set<String>,
        live: MutableStateFlow<LiveStates?>,
        interval: Long,
        backOff: Boolean,
    ): Long {
        if (reply == null) {
            unanswered(ids, live)
            return interval
        }
        val last = live.value
        val same = last != null && last.cards == reply.cards && last.asked == ids
        val next = if (same && backOff) (interval * 2).coerceAtMost(timing.longest) else timing.interval
        live.value = LiveStates(reply.cards, ids, clock() + next + timing.maxAge - timing.interval)
        return next
    }

    // The cards asked for count as asked, with the last answer and its age as they were.
    private fun unanswered(ids: Set<String>, live: MutableStateFlow<LiveStates?>) {
        live.update { last ->
            when {
                last == null -> LiveStates(emptyList(), ids, clock())
                last.asked.containsAll(ids) -> last
                else -> LiveStates(last.cards, last.asked + ids, last.expiresAt)
            }
        }
    }

    private suspend fun expire(live: MutableStateFlow<LiveStates?>) {
        live.collectLatest { states ->
            if (states != null && states.cards.isNotEmpty()) {
                delay(states.expiresAt - clock())
                live.compareAndSet(states, states.expired())
            }
        }
    }

    private enum class Wake { TAP, SCROLL }
}
