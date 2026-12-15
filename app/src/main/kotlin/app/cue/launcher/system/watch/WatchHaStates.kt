package app.cue.launcher.system.watch

import android.os.SystemClock
import android.util.Log
import app.cue.launcher.data.ha.HaIconAttributes
import app.cue.launcher.data.ha.HaIconTable
import app.cue.launcher.data.ha.HaStateRead
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.engine.HaIconContext
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.haGlyphEntities
import app.cue.launcher.engine.watchLiveEntities
import app.cue.launcher.engine.watchLiveEntry
import app.cue.launcher.system.ha.HaIconAttributeStore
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

// WearPaths.HA_STATES: the states of what the watch app shows, read once per request through the
// same gateway, addresses and home-network rule as the phone's own tiles, never kept open. The
// watch names its entries and their items; the entities are the phone's own scenarios'. Logged
// without the entities or their states.
//
// The answer never waits for a slow Home Assistant past readWait, well inside the watch's own wait:
// what the read has not brought by then goes as the reads of the last half minute left it (known),
// or without a state, which the watch shows as the neutral glyph and the content's dash. The read
// itself goes on in scope for readLimit at most, so its states are what the next request, a few
// seconds later, answers with; a request while it is still on waits for it rather than starting
// another.
@Suppress("LongParameterList")
@SingleIn(AppScope::class)
class WatchHaStates internal constructor(
    private val entriesNow: suspend (Set<String>) -> Map<String, Pair<Scenario, WatchEntry>>,
    // The entities to read, and those of them whose icon attributes are kept (HaStateReader.read).
    private val readStates: suspend (Set<String>, Set<String>) -> HaStateRead,
    private val iconTable: suspend (domains: Set<String>, budget: Long) -> HaIconTable?,
    private val clock: () -> Long,
    private val log: (String) -> Unit,
    private val scope: CoroutineScope,
    private val known: (Set<String>) -> HaStateRead = { HaStateRead.NONE },
    private val storedAttributes: suspend () -> Map<String, HaIconAttributes> = { emptyMap() },
    private val readWait: Long = READ_WAIT_MS,
    private val readLimit: Long = READ_LIMIT_MS,
) {

    @Inject
    constructor(
        mirror: WatchMirror,
        reader: HaStateReader,
        icons: HaIconReader,
        attributes: HaIconAttributeStore,
        scope: CoroutineScope,
    ) : this(
        entriesNow = mirror::liveEntriesNow,
        readStates = { entities, icons -> reader.read(entities, force = true, iconEntities = icons) },
        iconTable = icons::tableWithin,
        clock = SystemClock::elapsedRealtime,
        log = { Log.i(WATCH_TAG, it) },
        scope = scope,
        known = reader::known,
        storedAttributes = attributes::stored,
    )

    private val pace = WatchHaPace(clock)

    private var reading: Pair<Set<String>, Deferred<HaStateRead?>>? = null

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
        val glyphs = shown.values.flatMapTo(mutableSetOf()) { (scenario, _) -> haGlyphEntities(scenario.content) }
        // The domains of the glyphs no state changes too, a scene's, so the next content pushes them.
        val domains = (entities + glyphs).mapTo(mutableSetOf()) { it.substringBefore('.') }
        val states = readingOf(entities, glyphs)
        val (read, table) = coroutineScope {
            val icons = async { iconTable(domains, ICON_WAIT_MS) }
            withTimeoutOrNull(readWait) { states.await() } to icons.await()
        }
        val answered = read ?: known(entities)
        val icons = HaIconContext(storedAttributes() + answered.attributes, table)
        val reply = watchHaReplyOf(shown, wanted, answered.values, icons, answered.unavailable)
        val how = if (read == null) "known, the read still on" else "read"
        log(
            "Home Assistant states for the watch: ${reply.cards.size} cards, ${answered.values.size} of " +
                "${entities.size} states $how, in ${clock() - startedAt} ms",
        )
        return reply
    }

    // Null for a read that outlived readLimit, which leaves nothing behind.
    @Synchronized
    private fun readingOf(entities: Set<String>, glyphs: Set<String>): Deferred<HaStateRead?> {
        reading?.let { (read, deferred) -> if (read == entities && deferred.isActive) return deferred }
        return scope.async { withTimeoutOrNull(readLimit) { readStates(entities, glyphs) } }
            .also { reading = entities to it }
    }

    private companion object {
        const val ICON_WAIT_MS = 1_000L

        // Inside WatchLinkService's budget of two and a half seconds.
        const val READ_WAIT_MS = 2_000L

        // As long as the content request's step may take.
        const val READ_LIMIT_MS = 8_000L
    }
}

fun watchHaReplyOf(
    shown: Map<String, Pair<Scenario, WatchEntry>>,
    wanted: Map<String, Set<String>>,
    states: Map<String, String>,
    icons: HaIconContext,
    unavailable: Map<String, String> = emptyMap(),
): WatchHaReply = WatchHaReply(
    cards = shown.mapNotNull { (id, shownEntry) ->
        val (scenario, entry) = shownEntry
        watchLiveEntry(scenario, entry, wanted[id].orEmpty(), states, icons, unavailable)?.let { live ->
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
                        unavailable = item.unavailable,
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
