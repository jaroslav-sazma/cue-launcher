package app.cue.launcher.system.watch

import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.TriggerPayload
import app.cue.launcher.engine.HaIconContext
import app.cue.launcher.engine.StateAspect
import app.cue.launcher.engine.StateNeeds
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.WatchProjection
import app.cue.launcher.engine.WatchWake
import app.cue.launcher.engine.latestSavedPlace
import app.cue.launcher.engine.savedPlaceOf
import app.cue.launcher.engine.watchBluetoothDevices
import app.cue.launcher.engine.watchCalendarRange
import app.cue.launcher.engine.watchLiveEntities
import app.cue.launcher.engine.watchProjection
import app.cue.launcher.engine.watchScenarios
import app.cue.launcher.engine.watchStateNeeds
import app.cue.launcher.engine.watchWakes
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.horizonRefreshDue
import app.cue.launcher.wearcontract.shownHash
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.security.MessageDigest
import java.time.ZoneId

// What a projection is made of, read once per publication.
interface WatchSources {

    suspend fun watchSeen(): Boolean

    suspend fun scenarios(): List<Scenario>

    suspend fun activations(): List<Activation>

    suspend fun measure(needs: StateNeeds): SystemState

    // null while the calendar cannot be read.
    suspend fun calendar(range: LongRange): List<CalendarEvent>?

    suspend fun dismissals(now: Long): Map<String, Long>

    // Home Assistant's icons as they are on disk, never read from the instance for a push.
    suspend fun haIcons(): HaIconContext = HaIconContext()

    fun now(): Long

    fun zone(): ZoneId
}

interface WatchSink {

    suspend fun put(content: ByteArray, urgent: Boolean): Boolean

    // Whether a reachable node runs Cue:; null when the Data Layer cannot say — a timeout, a failure
    // — which leaves the wakes as they are.
    suspend fun cueWatchReachable(): Boolean?
}

// devices narrows the Bluetooth wake to the devices the watch's conditions name; null is any device.
data class WatchArming(val wakes: Set<WatchWake> = emptySet(), val devices: Set<String>? = null)

interface WatchWakeSwitches {

    fun armed(): WatchArming

    fun arm(arming: WatchArming)
}

interface WatchPutMemory {

    fun last(): WatchPut?

    fun remember(put: WatchPut)
}

// inputs is what the content was made of, apart from the states measured for it; null when unknown.
// drawn is what the widget can draw of it (drawnPart), encoded; null when unknown.
data class WatchPut(val hash: String, val at: Long, val inputs: String? = null, val drawn: String? = null)

// put tells whether it was put at all, urgent whether urgently; reachable what a wake learnt of the
// watch, if it asked.
data class WatchPublication(
    val encoded: WatchEncoded? = null,
    val put: Boolean = false,
    val urgent: Boolean = false,
    val reachable: Boolean? = null,
) {
    val content: WatchContent? get() = encoded?.content
}

// What the home screen's session already follows, so its publication reads none of it again: the
// state was observed for watchStateNeeds(scenarios).
data class WatchFollowed(
    val scenarios: List<Scenario>,
    val activations: List<Activation>,
    val state: SystemState,
)

enum class WatchTrigger {

    // The home screen is started, and with it the session that arms the wakes.
    FOREGROUND,

    // A background step that may have changed what the watch shows: an event, the bridge's window.
    STEP,

    // A notification posted or removed: it changes activations alone, never a measured state.
    NOTIFICATION,

    // A wake armed for the watch alone whose signal is a measured state: Bluetooth, Do Not Disturb.
    WAKE,

    // The calendar's wake: the calendar changed, which no measured state shows.
    CALENDAR,

    // The watch asking, which is there to ask.
    REQUEST,
}

// The content as put: the bytes are what the size was checked on. Its hash is made once, for the put
// and the answer to the watch alike.
class WatchEncoded(val content: WatchContent, val bytes: ByteArray) {
    val shownHash: String by lazy { WatchPublisher.hashOf(content) }
}

// The phone evaluates, the watch only shows: one DataItem, put again only when what it holds
// changed. A projection that differs from the last put only by a horizon that moved on is put again,
// not urgently, only once the watch would take it (horizonRefreshDue), so the watch's horizon keeps
// up without a put on every event. A put is urgent only when the widget draws something else of the
// plan, or something else within WatchUrgency.DETAIL_MILLIS, or when the watch asked anything within the
// last minute (watchActive), its app probably open; the rest the Data Layer delivers with its next
// sync, and the app asks for the content as it opens anyway.
class WatchPublisher(
    private val sources: WatchSources,
    private val sink: WatchSink,
    private val wakes: WatchWakeSwitches,
    private val memory: WatchPutMemory,
    private val watchActive: () -> Boolean = { false },
    private val log: (String) -> Unit = {},
) {

    // The last wake that reached the watch, in this process only: a device's connect sends three or
    // four broadcasts, each delivered once the one before it is done.
    @Volatile
    private var lastWake: WakeMark? = null

    private val liveCalendar = RecentCalendar { now -> sources.calendar(watchCalendarRange(now)) }

    // The projection the last requests for Home Assistant states were answered from, kept for
    // LIVE_ENTRIES_MILLIS while what it was made of stays (inputsOf) and no publication came since.
    @Volatile
    private var liveKept: LiveKept? = null

    // content is null when nothing was read: no watch was ever seen, no scenario is meant for one and
    // none was sent before, a notification changed nothing the content is made of, a wake measured
    // what the last one did, or it would measure one of the aspects the caller cannot wait for.
    suspend fun publish(
        trigger: WatchTrigger,
        unmeasurable: Set<StateAspect> = emptySet(),
        followed: WatchFollowed? = null,
    ): WatchPublication {
        // Before anything can wait: a step cancelled on its way may have changed what the content is
        // made of without a put, which the next wake must not take for nothing new.
        if (trigger != WatchTrigger.WAKE) lastWake = null
        if (!sources.watchSeen()) return NOTHING
        val all = followed?.scenarios ?: sources.scenarios()
        narrowWakes(all)
        val shown = watchScenarios(all)
        val last = memory.last()
        val needs = watchStateNeeds(all)
        val idle = when {
            shown.isEmpty() && (last == null || last.hash == EMPTY_HASH) -> true
            needs.aspects.none { it in unmeasurable } -> false
            else -> true.also { log("Content left to the next step: it measures ${needs.aspects}") }
        }
        return if (idle) NOTHING else publish(trigger, Made(shown, needs, last), followed)
    }

    private suspend fun publish(trigger: WatchTrigger, made: Made, followed: WatchFollowed?): WatchPublication {
        val now = sources.now()
        val activations = followed?.activations ?: sources.activations()
        val dismissed = sources.dismissals(now)
        val last = made.last
        val inputs = if (keepsInputs(trigger, last)) inputsOf(made.shown, activations, dismissed, now) else null
        if (trigger == WatchTrigger.NOTIFICATION && last?.inputs == inputs) return NOTHING
        // A wake asks after the watch while the content is made, and acts on the answer before the
        // put: cancelled anywhere, nothing is left half done.
        return coroutineScope {
            val asking = if (asksAfterWatch(trigger)) async { sink.cueWatchReachable() } else null
            val measured = followed?.state ?: measured(made.needs)
            val wake = WakeMark(inputs, measured, now, last?.hash).takeIf { trigger == WatchTrigger.WAKE }
            if (lastWake?.repeatedBy(wake) == true) {
                asking?.cancel()
                log("Wake left: it measured what the last one did")
                return@coroutineScope NOTHING
            }
            liveKept = null
            val calendar = if (readsCalendar(made.shown)) liveCalendar.fresh(now) else null
            val projection = watchProjection(
                made.shown, activations, now, sources.zone(), measured, calendar,
                haIcons = sources.haIcons(), dismissed = dismissed,
            )
            val encoded = capped(watchContentOf(projection, latestSavedPlace(activations, now)), log = log)
            val reachable = asking?.await()
            if (reachable == false) wakes.arm(WatchArming())
            // The answer to the watch's request carries the content already.
            val put = put(encoded, last, inputs, mayHurry = trigger != WatchTrigger.REQUEST && reachable != false)
            lastWake = put.hash?.let { hash -> wake?.copy(hash = hash) }
            WatchPublication(encoded, put.put, put.urgent, reachable)
        }
    }

    // Armed only for a watch known to be there: one that answered the home screen's hello, sent its
    // own, or whose capability came back. A watch known to be gone, or no wake needed, switches them
    // off; an unknown watch leaves them as they are. The switches are asked every time, as they also
    // drop a wake whose permission was taken away.
    suspend fun armFor(reachable: Boolean?) {
        if (!sources.watchSeen()) return
        val all = sources.scenarios()
        when {
            reachable == true -> wakes.arm(armingFor(watchWakes(all), all))
            reachable == false || watchWakes(all).isEmpty() -> wakes.arm(WatchArming())
        }
    }

    private fun asksAfterWatch(trigger: WatchTrigger): Boolean =
        (trigger == WatchTrigger.WAKE || trigger == WatchTrigger.CALENDAR) && wakes.armed().wakes.isNotEmpty()

    // Through the switches even when nothing changed here: they drop a wake whose permission is gone.
    private fun narrowWakes(all: List<Scenario>) {
        val armed = wakes.armed()
        if (armed.wakes.isEmpty()) return
        wakes.arm(armingFor(armed.wakes intersect watchWakes(all), all))
    }

    private fun armingFor(armed: Set<WatchWake>, all: List<Scenario>): WatchArming =
        WatchArming(armed, if (WatchWake.BLUETOOTH in armed) watchBluetoothDevices(all) else null)

    // The entries of the scenarios a tap or the watch app names, as the watch would show them now, each
    // with its scenario: made of those scenarios alone, in one projection measuring only what they
    // need; a scenario that does not show now has none. Nothing is put. live keeps only the scenarios
    // that may show a Home Assistant state, for the watch app's requests every few seconds, reads the
    // calendar at most every LIVE_CALENDAR_MILLIS for them, and keeps the projection (liveKept).
    suspend fun entriesNow(scenarioIds: Set<String>, live: Boolean = false): Map<String, Pair<Scenario, WatchEntry>> {
        val shown = watchScenarios(sources.scenarios())
            .filter { it.id in scenarioIds && (!live || mayShowLive(it)) }
        if (shown.isEmpty()) return emptyMap()
        val now = sources.now()
        val activations = sources.activations()
        val dismissed = sources.dismissals(now)
        val key = if (live) inputsOf(shown, activations, dismissed, now) else null
        val projection = liveKept?.takeIf { it.key == key && now - it.at in 0 until LIVE_ENTRIES_MILLIS }?.projection
            ?: project(shown, activations, dismissed, now, live).also { made ->
                if (key != null) {
                    liveKept = LiveKept(key, now, made)
                    log("Entries for Home Assistant states made afresh")
                }
            }
        val byId = shown.associateBy(Scenario::id)
        return projection.entries
            .filter { it.isValidAt(now) }
            .distinctBy(WatchEntry::scenarioId)
            .mapNotNull { entry -> byId[entry.scenarioId]?.let { entry.scenarioId to (it to entry) } }
            .toMap()
    }

    private suspend fun project(
        shown: List<Scenario>,
        activations: List<Activation>,
        dismissed: Map<String, Long>,
        now: Long,
        live: Boolean,
    ): WatchProjection {
        val calendar = when {
            !readsCalendar(shown) -> null
            live -> liveCalendar.read(now)
            else -> liveCalendar.fresh(now)
        }
        val measured = measured(watchStateNeeds(shown))
        return watchProjection(
            shown, activations, now, sources.zone(), measured, calendar,
            haIcons = sources.haIcons(), dismissed = dismissed,
        )
    }

    private suspend fun measured(needs: StateNeeds): SystemState =
        if (needs.aspects.isEmpty()) SystemState() else sources.measure(needs)

    // A content the watch already holds keeps the last put and only learns what it was made of; a
    // failed put forgets that, so the next notification builds again. hash is the content's, null
    // when the watch may not hold it.
    private suspend fun put(encoded: WatchEncoded, last: WatchPut?, inputs: String?, mayHurry: Boolean): Put {
        val content = encoded.content
        val hash = encoded.shownHash
        val changed = hash != last?.hash
        if (last != null && !changed && !refreshDue(last, content)) {
            if (last.inputs != inputs) memory.remember(last.copy(inputs = inputs))
            return Put(put = false, urgent = false, hash = hash)
        }
        val urgent = changed && mayHurry && (watchActive() || WatchUrgency.drawsAnew(content, last))
        val accepted = sink.put(encoded.bytes, urgent)
        when {
            accepted -> memory.remember(WatchPut(hash, content.generatedAt, inputs, WatchUrgency.encodedDrawn(content)))
            last?.inputs != null -> memory.remember(last.copy(inputs = null))
        }
        return Put(put = accepted, urgent = accepted && urgent, hash = hash.takeIf { accepted })
    }

    private class Made(val shown: List<Scenario>, val needs: StateNeeds, val last: WatchPut?)

    private class Put(val put: Boolean, val urgent: Boolean, val hash: String?)

    private class LiveKept(val key: String, val at: Long, val projection: WatchProjection)

    // A wake that finds the inputs and the measured states of the last one, within a minute and with
    // its content still the one put, has nothing new to put.
    private data class WakeMark(val inputs: String?, val measured: SystemState, val at: Long, val hash: String?) {
        fun repeatedBy(next: WakeMark?): Boolean =
            next != null && inputs == next.inputs && measured == next.measured && hash != null && hash == next.hash &&
                next.at - at in 0 until SAME_WAKE_MILLIS
    }

    // Only whether an entry holds now is read for the watch app's states, which a calendar half a
    // minute old still tells. Every fresh read is kept as well, so the states never disagree with a
    // content just put.
    private class RecentCalendar(private val read: suspend (Long) -> List<CalendarEvent>?) {

        @Volatile
        private var last: Pair<Long, List<CalendarEvent>?>? = null

        suspend fun read(now: Long): List<CalendarEvent>? {
            val kept = last?.takeIf { (at, _) -> now - at in 0 until LIVE_CALENDAR_MILLIS }
            return if (kept != null) kept.second else fresh(now)
        }

        suspend fun fresh(now: Long): List<CalendarEvent>? = read.invoke(now).also { last = now to it }
    }

    companion object {
        // A DataItem holds 100 KB at most.
        const val MAX_CONTENT_BYTES = 90_000

        const val SAME_WAKE_MILLIS = 60_000L

        const val LIVE_CALENDAR_MILLIS = 30_000L

        const val LIVE_ENTRIES_MILLIS = 20_000L

        private val NOTHING = WatchPublication()

        private val EMPTY_HASH = hashOf(WatchContent(generatedAt = 0L, horizonEnd = 0L))

        // The watch's own notion of the same content, so the two sides agree on what is unchanged.
        fun hashOf(content: WatchContent): String = content.shownHash()

        // The last put's horizon, as far ahead of it as this content's is of this one.
        internal fun refreshDue(last: WatchPut, content: WatchContent): Boolean =
            horizonRefreshDue(last.at + (content.horizonEnd - content.generatedAt), content.generatedAt)

        // The entries come in the queue's order, so the ones dropped are the last the watch would show.
        fun capped(content: WatchContent, limit: Int = MAX_CONTENT_BYTES, log: (String) -> Unit = {}): WatchEncoded {
            var kept = content
            var bytes = WearCodec.encode(WatchContent.serializer(), kept)
            while (kept.entries.isNotEmpty() && bytes.size > limit) {
                kept = kept.copy(entries = kept.entries.dropLast(1))
                bytes = WearCodec.encode(WatchContent.serializer(), kept)
            }
            if (kept.entries.size < content.entries.size) {
                log("Content over $limit bytes: ${content.entries.size - kept.entries.size} entries left out")
            }
            return WatchEncoded(kept, bytes)
        }

        // What a notification can change, read without measuring anything: which scenarios the watch
        // shows and how, their activations, the closes, and the place a tile holds.
        internal fun inputsOf(
            shown: List<Scenario>,
            activations: List<Activation>,
            dismissed: Map<String, Long>,
            now: Long,
        ): String {
            val ids = shown.mapTo(mutableSetOf(), Scenario::id)
            val text = buildString {
                shown.forEach { append(it).append('\n') }
                activations.filter { it.scenarioId in ids }.sortedBy(Activation::scenarioId)
                    .forEach { append(it).append('\n') }
                dismissed.filterKeys { it in ids }.toSortedMap()
                    .forEach { (id, at) -> append(id).append('=').append(at).append('\n') }
                append(latestSavedPlace(activations, now))
            }
            return sha256(text.toByteArray())
        }

        // The activations a content can show: those of the scenarios it shows, and every one holding
        // a place, as the latest place is shown whichever scenario saved it.
        fun watchActivations(activations: List<Activation>, shownIds: Set<String>): List<Activation> =
            activations.filter { it.scenarioId in shownIds || savedPlaceOf(it.payload) != null }

        // Only kept up where it is read: by a notification, by a wake, and while the memory holds it.
        private fun keepsInputs(trigger: WatchTrigger, last: WatchPut?): Boolean =
            trigger == WatchTrigger.NOTIFICATION || trigger == WatchTrigger.WAKE || last?.inputs != null

        // The event's payload only takes entities away, so a scenario without any here shows none.
        internal fun mayShowLive(scenario: Scenario): Boolean =
            watchLiveEntities(scenario.content, TriggerPayload.EMPTY).isNotEmpty()

        private fun readsCalendar(shown: List<Scenario>): Boolean =
            shown.any { scenario -> scenario.stateConditions.any { it is Condition.CalendarEvent } }

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
