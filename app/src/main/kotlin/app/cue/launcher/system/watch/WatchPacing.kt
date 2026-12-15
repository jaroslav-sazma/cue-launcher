package app.cue.launcher.system.watch

import app.cue.launcher.engine.WatchWake
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

// Whether a watch with Cue: was ever seen, held in memory once read: every background step asks it
// first, and on a phone without a watch the answer must cost nothing past the first read. It turns
// false again only by forget(), the watch's removal. A read, a mark and a forget each change memory
// and disk under one lock, so a hello racing a removal cannot leave the two disagreeing.
open class WatchSeenCache(
    private val stored: suspend () -> Boolean,
    private val store: suspend () -> Unit,
    private val clear: suspend () -> Unit,
) {

    private val writing = Mutex()

    @Volatile
    private var known: Boolean? = null

    // Set by forget() until the stored flag is heard false: a true heard in between was read before
    // the removal and must not bring the watch back.
    @Volatile
    private var forgetting = false

    // Known, without reading anything, to have never seen a watch.
    val ruledOut: Boolean get() = known == false

    suspend fun read(): Boolean = known ?: writing.withLock { known ?: settle(stored()) }

    // Written only while not known yet: the watch app asks every few seconds while it is open. Memory
    // follows the disk, so a write that failed is tried again by the next mark.
    suspend fun mark() {
        if (marked()) return
        writing.withLock {
            if (marked()) return@withLock
            store()
            synchronized(this) {
                forgetting = false
                settle(true)
            }
        }
    }

    private fun marked(): Boolean = known == true && !forgetting

    @Synchronized
    fun heard(seen: Boolean) {
        if (forgetting) {
            if (!seen) forgetting = false
            return
        }
        settle(seen)
    }

    suspend fun forget() = writing.withLock {
        synchronized(this) {
            known = false
            forgetting = true
        }
        clear()
    }

    @Synchronized
    private fun settle(seen: Boolean): Boolean {
        val now = known == true || seen
        known = now
        return now
    }
}

// The notification listener's requests. A burst makes one publication after COALESCE_MILLIS. Only
// updates of a notification already shown are paced: after a put, urgent or not, they wait until
// PUT_SPACING_MILLIS have passed, so a notification that updates every second costs one put in ten
// seconds, and the last state still goes out at the end of the wait. Anything else — a new
// notification, a removal, Do Not Disturb, the replay — ends the wait at once and takes the waiting
// update along. The wait lives only while the listener is bound: once it is released, flush() lets
// whatever waits go at once, so no timer outlives the binding.
internal class WatchRequestQueue(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val ruledOut: () -> Boolean,
    private val publish: suspend (WatchTrigger) -> Boolean,
) {

    private val lock = Any()

    private var pending: WatchTrigger? = null

    private var onlyUpdates = false

    private var released = false

    private var worker: Job? = null

    // Only wakes the worker, which then looks again, so a stale wakeup costs nothing but the look.
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var lastPut: Long? = null

    fun request(trigger: WatchTrigger, paced: Boolean) {
        if (ruledOut()) return
        synchronized(lock) {
            onlyUpdates = (pending == null || onlyUpdates) && paced
            pending = pending?.let { stronger(it, trigger) } ?: trigger
            if (!paced) wakeups.trySend(Unit)
            if (worker?.isActive == true) return
            released = false
            worker = scope.launch { work() }
        }
    }

    fun flush() {
        synchronized(lock) { released = true }
        wakeups.trySend(Unit)
    }

    private suspend fun work() {
        delay(COALESCE_MILLIS)
        while (true) {
            val wait = synchronized(lock) { if (onlyUpdates && !released) lastPut else null }
                ?.let { it + PUT_SPACING_MILLIS - clock() } ?: 0L
            if (wait > 0) {
                withTimeoutOrNull(wait) { wakeups.receive() }
                continue
            }
            val trigger = synchronized(lock) {
                val next = pending
                pending = null
                onlyUpdates = false
                if (next == null) worker = null
                next
            } ?: return
            if (publish(trigger)) lastPut = clock()
        }
    }

    // A wake asks after the watch as well; a notification may skip the work when nothing changed.
    private fun stronger(one: WatchTrigger, other: WatchTrigger): WatchTrigger =
        if (one == WatchTrigger.WAKE || other == WatchTrigger.WAKE) WatchTrigger.WAKE else one

    companion object {
        const val COALESCE_MILLIS = 300L
        const val PUT_SPACING_MILLIS = 10_000L
    }
}

// When the watch last asked the phone anything — a hello, a content, a tap, Home Assistant states —
// and when it last said a compatible hello, in this process only: a watch that asked within
// ACTIVE_MILLIS probably has its app open, and a content request right after a hello finds the wakes
// armed by it.
internal class WatchActivity(private val clock: () -> Long) {

    @Volatile
    private var askedAt: Long? = null

    @Volatile
    private var helloAt: Long? = null

    fun asked() {
        askedAt = clock()
    }

    fun hello() {
        helloAt = clock()
        asked()
    }

    fun active(): Boolean = askedAt.isRecent()

    fun helloRecent(): Boolean = helloAt.isRecent()

    fun forget() {
        askedAt = null
        helloAt = null
    }

    private fun Long?.isRecent(): Boolean = this != null && clock() - this in 0 until ACTIVE_MILLIS

    companion object {
        const val ACTIVE_MILLIS = 60_000L
    }
}

// What the Data Layer last said of a watch with Cue:, held in memory for KEEP_MILLIS: a device's
// connect wakes the phone three or four times, and each wake would ask again. A hello or a capability
// is the watch's own word and replaces it; an answer that did not come replaces nothing, and neither
// does one to a question asked before the memory last changed: a slow "gone" must not overrule the
// hello that came while it was on its way, and gives way to it.
internal class WatchReachMemory(private val clock: () -> Long) {

    private var known: Pair<Boolean, Long>? = null

    private var version = 0L

    @Synchronized
    fun recent(): Boolean? = known?.takeIf { (_, at) -> clock() - at in 0 until KEEP_MILLIS }?.first

    // Taken before a question to the Data Layer and handed back with its answer.
    @Synchronized
    fun asking(): Long = version

    @Synchronized
    fun heard(reachable: Boolean) {
        known = reachable to clock()
        version++
    }

    @Synchronized
    fun answered(reachable: Boolean?, askedAt: Long): Boolean? {
        if (version != askedAt) return recent()
        if (reachable != null) heard(reachable)
        return reachable
    }

    @Synchronized
    fun forget() {
        known = null
        version++
    }

    companion object {
        const val KEEP_MILLIS = 60_000L
    }
}

// When the home screen's session asks after the watch: only while a watch scenario needs a wake, and
// for the same wakes not again within PROBE_SPACING_MILLIS — the session starts many times an hour.
internal class WatchProbes(private val clock: () -> Long) {

    private var last: Pair<Set<WatchWake>, Long>? = null

    @Synchronized
    fun due(needed: Set<WatchWake>): Boolean {
        val asked = last
        return needed.isNotEmpty() &&
            (asked == null || asked.first != needed || clock() - asked.second >= PROBE_SPACING_MILLIS)
    }

    @Synchronized
    fun asked(needed: Set<WatchWake>) {
        last = needed to clock()
    }

    companion object {
        const val PROBE_SPACING_MILLIS = 15 * 60_000L
    }
}
