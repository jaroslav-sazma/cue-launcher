package app.cue.launcher.system.watch

import android.app.Application
import android.os.SystemClock
import android.util.Log
import app.cue.launcher.data.calendar.CalendarAccess
import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.settings.SettingsRepository
import app.cue.launcher.engine.ActivationStore
import app.cue.launcher.engine.HaIconContext
import app.cue.launcher.engine.ScenarioSource
import app.cue.launcher.engine.StateAspect
import app.cue.launcher.engine.StateNeeds
import app.cue.launcher.engine.SystemState
import app.cue.launcher.engine.SystemStateSource
import app.cue.launcher.engine.WallClock
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.watchScenarios
import app.cue.launcher.engine.watchStateNeeds
import app.cue.launcher.engine.watchWakes
import app.cue.launcher.system.CalendarRepository
import app.cue.launcher.system.ha.HaIconAttributeStore
import app.cue.launcher.system.ha.HaIconReader
import app.cue.launcher.system.logUnexpected
import app.cue.launcher.wearcontract.PeerCompatibility
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentRequest
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import app.cue.launcher.wearcontract.compatibilityWith
import app.cue.launcher.wearcontract.watchContentAnswer
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

// The phone's side of what the watch shows. A phone that never saw a watch stops at a flag held in
// memory, after one read of its settings per process. The home screen's session follows what the
// content is made of and puts it on every change; in the background every step that may change it
// — an event, a wake armed for the watch, the bridge's window, the watch's own request — puts it
// again as its last part, within the step's own lifetime.
@Suppress("LongParameterList", "TooManyFunctions")
@SingleIn(AppScope::class)
@Inject
class WatchMirror(
    application: Application,
    processScope: CoroutineScope,
    private val settings: SettingsRepository,
    private val seen: WatchSeen,
    private val scenarios: ScenarioSource,
    private val activations: ActivationStore,
    private val systemState: SystemStateSource,
    private val calendar: CalendarRepository,
    private val clock: WallClock,
    private val dismissals: WatchDismissals,
    private val haIcons: HaIconReader,
    private val haAttributes: HaIconAttributeStore,
    wakes: WatchWakes,
    memory: WatchPutFile,
) {

    private val peers = WatchPeers(application)

    private val sources = object : WatchSources {
        override suspend fun watchSeen(): Boolean = seen.read()

        override suspend fun scenarios(): List<Scenario> = this@WatchMirror.scenarios.observeScenarios().first()

        override suspend fun activations(): List<Activation> = this@WatchMirror.activations.activations()

        override suspend fun measure(needs: StateNeeds): SystemState = systemState.measure(needs)

        override suspend fun calendar(range: LongRange): List<CalendarEvent>? =
            this@WatchMirror.calendar.read(range.first, range.last)
                .takeIf { it.access == CalendarAccess.GRANTED }
                ?.events

        override suspend fun dismissals(now: Long): Map<String, Long> = this@WatchMirror.dismissals.recent(now)

        override suspend fun haIcons(): HaIconContext = HaIconContext(haAttributes.stored(), haIcons.stored())

        override fun now(): Long = clock.nowMillis()

        override fun zone(): ZoneId = clock.zone()
    }

    private val reach = WatchReachMemory(SystemClock::elapsedRealtime)

    private val activity = WatchActivity(SystemClock::elapsedRealtime)

    private val publisher = WatchPublisher(
        sources = sources,
        sink = WatchDataChannel(application, peers, reach),
        wakes = wakes,
        memory = memory,
        watchActive = activity::active,
    ) { Log.i(WATCH_TAG, it) }

    private val publishing = Mutex()

    private val requests = WatchRequestQueue(
        scope = processScope,
        clock = SystemClock::elapsedRealtime,
        ruledOut = { seen.ruledOut },
        publish = { trigger -> publish(trigger).put },
    )

    private val probes = WatchProbes(SystemClock::elapsedRealtime)

    // The last word on the watch: a hello, a capability, a wake that asked. Kept between sessions,
    // as the session does not ask again within WatchProbes' spacing.
    private val reachable = MutableStateFlow<Boolean?>(null)

    private val following = AtomicBoolean(false)

    suspend fun publish(
        trigger: WatchTrigger,
        unmeasurable: Set<StateAspect> = emptySet(),
        followed: WatchFollowed? = null,
    ): WatchPublication {
        if (seen.ruledOut) return WatchPublication()
        val publication = publishing.withLock { guarded { publisher.publish(trigger, unmeasurable, followed) } }
        publication?.reachable?.let { reachable.value = it }
        return publication ?: WatchPublication()
    }

    // The watch's removal runs under the lock every publication takes, so none that started before it
    // puts the content back after it; the ones after it find no watch seen.
    suspend fun <T> removing(block: suspend () -> T): T = publishing.withLock {
        try {
            block()
        } finally {
            reachable.value = null
            reach.forget()
            activity.forget()
        }
    }

    // For the notification listener, which must not wait: see WatchRequestQueue.
    fun requestPublish(trigger: WatchTrigger, paced: Boolean = false) {
        requests.request(trigger, paced)
    }

    fun listenerReleased() {
        requests.flush()
    }

    // For the companion window's close, which has to be done before its service is: on the thread it
    // blocks, the main one, where Bluetooth's profiles answer, so a content that measures Bluetooth
    // is left to the next step. CLOSE_BUDGET_MS leaves room for a whole put (PUT_TIMEOUT_MILLIS) after
    // the content is made; a step that overruns it is left to the next one. The home screen's session
    // follows the Mac itself.
    fun publishBeforeClose() {
        if (seen.ruledOut || following.get()) return
        runBlocking {
            withTimeoutOrNull(CLOSE_BUDGET_MS) { publish(WatchTrigger.STEP, setOf(StateAspect.BLUETOOTH)) }
        }
    }

    // The watch's list screen asks for a fresh content; it gets one even when nothing is to be put, or
    // that it is the one the watch holds (watchContentAnswer). A compatible request arms the wakes as a
    // hello does, unless the hello it follows just did, so a watch would not need the hello first.
    suspend fun answerRequest(request: WatchContentRequest?): ByteArray {
        seen.mark()
        activity.asked()
        val compatible = request != null && compatibilityWith(request.protocolVersion) == PeerCompatibility.COMPATIBLE
        if (compatible && !activity.helloRecent()) heardFromWatch()
        val now = clock.nowMillis()
        val publication = publish(WatchTrigger.REQUEST)
        val encoded = publication.encoded ?: WatchContent(generatedAt = now, horizonEnd = now).let { empty ->
            WatchEncoded(empty, WearCodec.encode(WatchContent.serializer(), empty))
        }
        if (request?.shown == encoded.shownHash) Log.i(WATCH_TAG, "Content request answered: unchanged")
        return watchContentAnswer(request, encoded.shownHash, encoded.bytes)
    }

    // The entry a tap on the watch names, as the watch would show it now; null when it does not show,
    // or when that cannot be told.
    suspend fun entryNow(scenarioId: String): WatchEntry? = entriesNow(setOf(scenarioId))[scenarioId]?.second

    suspend fun entriesNow(scenarioIds: Set<String>): Map<String, Pair<Scenario, WatchEntry>> {
        seen.mark()
        activity.asked()
        return guarded { publisher.entriesNow(scenarioIds) }.orEmpty()
    }

    // The entries the watch app shows that may show a Home Assistant state, for those states; empty
    // when that cannot be told.
    suspend fun liveEntriesNow(scenarioIds: Set<String>): Map<String, Pair<Scenario, WatchEntry>> {
        seen.mark()
        activity.asked()
        return guarded { publisher.entriesNow(scenarioIds, live = true) }.orEmpty()
    }

    // The watch's own hello, which its content request follows: only the wakes are armed here.
    suspend fun watchHello(compatible: Boolean) {
        seen.mark()
        activity.asked()
        if (!compatible) return
        activity.hello()
        heardFromWatch()
    }

    private suspend fun heardFromWatch() {
        reachable.value = true
        reach.heard(true)
        arm(true)
    }

    // The watch app's capability came or went.
    suspend fun watchReachable(reachable: Boolean) {
        if (reachable) seen.mark()
        this.reachable.value = reachable
        reach.heard(reachable)
        arm(reachable)
        if (reachable) publish(WatchTrigger.STEP)
    }

    suspend fun runForeground() {
        settings.watchSeen.collectLatest { watchSeen ->
            seen.heard(watchSeen)
            if (watchSeen) followForeground()
        }
    }

    private suspend fun followForeground() = coroutineScope {
        following.set(true)
        try {
            val definitions = scenarios.observeScenarios().shareIn(this, SharingStarted.WhileSubscribed(), replay = 1)
            launch { followWakes(definitions) }
            changes(definitions).collectLatest { followed ->
                delay(WatchRequestQueue.COALESCE_MILLIS)
                publish(WatchTrigger.FOREGROUND, followed = followed)
            }
        } finally {
            following.set(false)
        }
    }

    // The watch is asked only while a watch scenario needs a wake, and not again within the spacing;
    // an answer that does not come leaves the wakes as they are.
    private suspend fun followWakes(definitions: Flow<List<Scenario>>) {
        definitions.map(::watchWakes).distinctUntilChanged().collectLatest { needed ->
            if (probes.due(needed)) {
                val askedAt = reach.asking()
                val answer = reach.answered(peers.cueWatchReachable(), askedAt)
                probes.asked(needed)
                Log.i(WATCH_TAG, "Watch with Cue: reachable: ${answer ?: "unknown"}")
                if (answer != null) reachable.value = answer
            }
            reachable.collect { known -> arm(known) }
        }
    }

    private suspend fun arm(reachable: Boolean?) {
        publishing.withLock { guarded { publisher.armFor(reachable) } }
    }

    // Whatever the content is made of, followed only while the home screen is started; of the
    // activations only those the content can show.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun changes(definitions: Flow<List<Scenario>>): Flow<WatchFollowed> = definitions.flatMapLatest { all ->
        val shown = watchScenarios(all)
        val shownIds = shown.mapTo(mutableSetOf(), Scenario::id)
        val readsCalendar = shown.any { scenario -> scenario.stateConditions.any { it is Condition.CalendarEvent } }
        combine(
            activations.observeActivations().distinctUntilChangedBy { WatchPublisher.watchActivations(it, shownIds) },
            dismissals.changes,
            systemState.observeState(watchStateNeeds(all).aspects),
            if (readsCalendar) calendar.observeEvents() else flowOf(Unit),
        ) { running, _, state, _ -> WatchFollowed(all, running, state) }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (cause: CancellationException) {
        throw cause
    } catch (cause: Exception) {
        logUnexpected(WATCH_TAG, "The watch's content could not be made", cause)
        null
    }

    private companion object {
        const val CLOSE_BUDGET_MS = 3_000L
    }
}

// Every call into Play services catches whatever it throws: without the Wear OS app the Wearable API
// itself is unavailable, and that must leave the watch unreached, never fail the step around it. The
// deadlines are short, as a broadcast's step of eight seconds also measures and builds.
@Suppress("TooGenericExceptionCaught")
private class WatchDataChannel(
    private val application: Application,
    private val peers: WatchPeers,
    private val reach: WatchReachMemory,
) : WatchSink {

    override suspend fun put(content: ByteArray, urgent: Boolean): Boolean = try {
        val request = PutDataRequest.create(WearPaths.CONTENT).setData(content)
        if (urgent) request.setUrgent()
        val put = withTimeoutOrNull(PUT_TIMEOUT_MILLIS) {
            Wearable.getDataClient(application).putDataItem(request).await()
        }
        if (put != null) {
            Log.i(WATCH_TAG, "Content put, ${content.size} bytes, ${if (urgent) "urgent" else "with the next sync"}")
        }
        put != null
    } catch (cause: CancellationException) {
        throw cause
    } catch (cause: Exception) {
        Log.i(WATCH_TAG, "The content was not put: ${cause.javaClass.simpleName}")
        false
    }

    override suspend fun cueWatchReachable(): Boolean? {
        reach.recent()?.let { return it }
        val askedAt = reach.asking()
        val answer = withTimeoutOrNull(REACHABLE_TIMEOUT_MILLIS) { peers.cueWatchReachable() }
        return reach.answered(answer, askedAt).also {
            Log.i(WATCH_TAG, "Watch with Cue: reachable: ${it ?: "unknown"}")
        }
    }

    private companion object {
        const val PUT_TIMEOUT_MILLIS = 2_000L
        const val REACHABLE_TIMEOUT_MILLIS = 4_000L
    }
}
