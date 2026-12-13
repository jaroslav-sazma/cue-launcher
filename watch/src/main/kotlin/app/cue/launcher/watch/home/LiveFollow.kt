package app.cue.launcher.watch.home

import app.cue.launcher.watch.stack.LIVE_FAST_INTERVAL_MILLIS
import app.cue.launcher.watch.stack.LIVE_INTERVAL_MILLIS
import app.cue.launcher.watch.stack.LIVE_MAX_AGE_MILLIS
import app.cue.launcher.watch.stack.LIVE_MIN_GAP_MILLIS
import app.cue.launcher.watch.stack.LiveStates
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaReply
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// The states of the cards on screen, asked for every few seconds and, until fastUntil, every
// second; a new fastUntil cuts the wait short. Collected while the screen is started only, so every
// request ends with onStop. An answer is dropped once maxAge old, and nothing else replaces it.
internal class LiveFollow(
    private val clock: () -> Long,
    private val interval: Long = LIVE_INTERVAL_MILLIS,
    private val fastInterval: Long = LIVE_FAST_INTERVAL_MILLIS,
    private val maxAge: Long = LIVE_MAX_AGE_MILLIS,
    private val minGap: Long = LIVE_MIN_GAP_MILLIS,
) {

    suspend fun follow(
        read: suspend (List<WatchHaCard>) -> WatchHaReply?,
        request: List<WatchHaCard>,
        live: MutableStateFlow<LiveStates?>,
        fastUntil: StateFlow<Long>,
    ) {
        coroutineScope {
            launch {
                live.collectLatest { states ->
                    if (states != null) {
                        delay(states.at + maxAge - clock())
                        live.compareAndSet(states, null)
                    }
                }
            }
            while (true) {
                val askedAt = clock()
                read(request)?.let { reply -> live.value = LiveStates(clock(), reply.cards) }
                val seen = fastUntil.value
                val wait = if (clock() < seen) fastInterval else interval
                withTimeoutOrNull(wait) { fastUntil.first { it != seen } }
                // A tap and its answer come within moments; the phone takes three requests a second at most.
                delay(askedAt + minGap - clock())
            }
        }
    }
}
