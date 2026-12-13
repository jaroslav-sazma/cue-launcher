package app.cue.launcher.system.watch

import android.os.SystemClock
import android.util.Log
import app.cue.launcher.data.ha.HaIconTable
import app.cue.launcher.data.ha.HaStateRead
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.engine.HaIconContext
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.watchLiveEntities
import app.cue.launcher.engine.watchLiveEntry
import app.cue.launcher.system.ha.HaIconReader
import app.cue.launcher.system.ha.HaStateReader
import app.cue.launcher.wearcontract.WatchHaCardState
import app.cue.launcher.wearcontract.WatchHaItemState
import app.cue.launcher.wearcontract.WatchHaLimits
import app.cue.launcher.wearcontract.WatchHaReply
import app.cue.launcher.wearcontract.WatchHaRequest
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

// WearPaths.HA_STATES: the states of what the watch app shows, read once per request through the
// same gateway, addresses and home-network rule as the phone's own tiles, never kept open. The
// watch names its entries and their items; the entities are the phone's own scenarios'. Logged
// without the entities or their states.
@SingleIn(AppScope::class)
class WatchHaStates internal constructor(
    private val entriesNow: suspend (Set<String>) -> Map<String, Pair<Scenario, WatchEntry>>,
    private val readStates: suspend (Set<String>) -> HaStateRead,
    private val iconTable: suspend (domains: Set<String>, budget: Long) -> HaIconTable?,
    private val clock: () -> Long,
    private val log: (String) -> Unit,
) {

    @Inject
    constructor(mirror: WatchMirror, reader: HaStateReader, icons: HaIconReader) : this(
        entriesNow = mirror::liveEntriesNow,
        readStates = { entities -> reader.read(entities, force = true) },
        iconTable = icons::tableWithin,
        clock = SystemClock::elapsedRealtime,
        log = { Log.i(WATCH_TAG, it) },
    )

    private val pace = WatchHaPace(clock)

    // Null for a request past the pace, which the watch takes as no answer.
    suspend fun answer(request: WatchHaRequest): WatchHaReply? {
        if (!pace.admit()) {
            log("Home Assistant states for the watch: refused, too many requests")
            return null
        }
        val wanted = request.cards.take(WatchHaLimits.MAX_CARDS)
            .associate { card -> card.scenarioId to card.itemKeys.take(WatchHaLimits.MAX_ITEMS).toSet() }
        val shown = entriesNow(wanted.keys).filterValues { (_, entry) -> entry.haLive }
        val entities = shown.values.flatMapTo(mutableSetOf()) { (scenario, entry) ->
            watchLiveEntities(scenario.content, entry.payload)
        }
        return if (entities.isEmpty()) WatchHaReply() else read(shown, wanted, entities)
    }

    private suspend fun read(
        shown: Map<String, Pair<Scenario, WatchEntry>>,
        wanted: Map<String, Set<String>>,
        entities: Set<String>,
    ): WatchHaReply {
        val startedAt = clock()
        val (read, table) = coroutineScope {
            val states = async { readStates(entities) }
            val icons = async { iconTable(entities.mapTo(mutableSetOf()) { it.substringBefore('.') }, ICON_WAIT_MS) }
            states.await() to icons.await()
        }
        val reply = watchHaReplyOf(shown, wanted, read.values, HaIconContext(read.attributes, table))
        log(
            "Home Assistant states for the watch: ${reply.cards.size} cards, ${read.values.size} of " +
                "${entities.size} states read in ${clock() - startedAt} ms",
        )
        return reply
    }

    private companion object {
        const val ICON_WAIT_MS = 1_000L
    }
}

fun watchHaReplyOf(
    shown: Map<String, Pair<Scenario, WatchEntry>>,
    wanted: Map<String, Set<String>>,
    states: Map<String, String>,
    icons: HaIconContext,
): WatchHaReply = WatchHaReply(
    cards = shown.mapNotNull { (id, shownEntry) ->
        val (scenario, entry) = shownEntry
        watchLiveEntry(scenario, entry, wanted[id].orEmpty(), states, icons)?.let { live ->
            WatchHaCardState(
                scenarioId = id,
                text = live.text,
                text2 = live.text2,
                items = live.items.map { item ->
                    WatchHaItemState(
                        index = item.index,
                        itemKey = item.itemKey,
                        glyphs = watchGlyphs(entry.items[item.index], item.stateGlyphs),
                        state = item.state,
                        active = item.active,
                        label = item.label,
                    )
                },
            )
        }
    },
)

// At most perSecond requests within any second: the watch asks every three seconds, every second
// after a tap and never within 600 ms of its last, yet the transport can bunch three of those into
// one second. Anything faster is no watch app of Cue:'s.
class WatchHaPace(private val clock: () -> Long, private val perSecond: Int = 3) {

    private val admitted = ArrayDeque<Long>()

    @Synchronized
    fun admit(): Boolean {
        val now = clock()
        while (admitted.isNotEmpty() && now - admitted.first() >= WINDOW_MILLIS) admitted.removeFirst()
        if (admitted.size >= perSecond) return false
        admitted.addLast(now)
        return true
    }

    private companion object {
        const val WINDOW_MILLIS = 1_000L
    }
}
