package app.cue.launcher.data.reader.load

import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.ReaderLoadDao
import app.cue.launcher.data.reader.net.FeedRequest
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.FetchOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

data class LoadState(
    val running: Boolean = false,
    val kind: LoadKind? = null,
    val total: Int = 0,
    val done: Int = 0,
    // A partial document is not counted.
    val failed: Int = 0,
    // Every feed that was tried failed to reach its server: most likely no connection at all.
    val unreachable: Boolean = false,
    val added: Int = 0,
    // Set at the end: a pull asked for it, before it started or while it ran.
    val pulled: Boolean = false,
    // The load's articles are held back, to be shown at once.
    val waiting: Boolean = false,
    // The newest article any list or count may show. The feeds are stored as they answer, so a stop
    // loses none; what is above this only waits.
    val shownUpTo: Long = Long.MAX_VALUE,
    val generation: Int = 0,
)

fun interface FeedSource {
    suspend fun fetch(request: FeedRequest, now: Long): FetchOutcome
}

fun interface ImageEviction {
    fun evict(urls: List<String>)
}

// Runs only while the reader's screen is started, which the screen tells it: a load asked for while
// it is not only waits for the next start, and a stop cancels the running one. A feed it did not reach
// is no error and is fetched next time, first. Concurrency is the HTTP client's dispatcher's: every
// feed's call is queued at once, longest waiting first, and the dispatcher lets six run, two per host.
@Suppress("LongParameterList")
class ReaderLoader(
    private val dao: ReaderLoadDao,
    private val store: ReaderStore,
    private val feeds: FeedSource,
    private val clock: ReaderClock,
    private val images: ImageEviction,
    private val scope: CoroutineScope,
    private val revealMillis: Long = ReaderRules.REVEAL_MILLIS,
) {

    private val mutableState = MutableStateFlow(LoadState())

    val state: StateFlow<LoadState> = mutableState.asStateFlow()

    private val lock = Any()

    private var started = false

    private var pending: LoadKind? = null

    private var job: Job? = null

    private var running: LoadKind? = null

    private var importAfter = false

    @Volatile
    private var pulled = false

    // The start's own load, if it asks for one, joins the owed one as their stronger kind: an import
    // the last stop cut short must not turn an open into a load that sweeps nothing.
    fun setStarted(started: Boolean, kind: LoadKind? = null) {
        synchronized(lock) {
            this.started = started
            if (started) {
                val next = kind?.let { strongest(pending, it) } ?: pending
                pending = null
                next?.let(::load)
            } else {
                // What an import added was in no load yet; the next start takes it, short absence or not.
                if (running == LoadKind.IMPORT || importAfter) pending = LoadKind.IMPORT
                importAfter = false
                job?.cancel()
            }
        }
    }

    // False when the load does not start now: the screen is stopped, or a load is running already,
    // whose result stands for this request. An import's sources were not in that load's list, though,
    // so an import waits for it and follows.
    fun load(kind: LoadKind): Boolean = synchronized(lock) {
        val live = job?.isActive == true
        when {
            !started -> pending = strongest(pending, kind)
            live && kind == LoadKind.IMPORT -> importAfter = true
            live && kind == LoadKind.PULL -> pulled = true
            !live -> start(kind)
        }
        started && !live
    }

    // A pull the running load answers; unlike load(), it never starts one.
    fun pulledMeanwhile() {
        synchronized(lock) { if (job?.isActive == true) pulled = true }
    }

    // A source added while slow feeds still run past the reveal is shown now, not at the load's end.
    suspend fun showAdded() {
        val newest = dao.newestArticleId()
        mutableState.update { if (it.running && !it.waiting) it.copy(shownUpTo = newest) else it }
    }

    private fun start(kind: LoadKind) {
        // A stop's cancellation may still be winding the last load down; this one waits for it, so
        // the two never write the state at once.
        val previous = job
        running = kind
        pulled = kind == LoadKind.PULL
        // Lazy, so the job is the loader's before its body can reach followUp.
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                previous?.join()
                run(kind)
            } finally {
                followUp(coroutineContext.job)
            }
        }
        job = next
        next.start()
    }

    // A cancelled load winds down after a newer one has started, and the state is the newer one's.
    private fun followUp(self: Job) {
        synchronized(lock) {
            if (job !== self) return
            running = null
            if (importAfter && started) {
                importAfter = false
                start(LoadKind.IMPORT)
            }
        }
    }

    private suspend fun run(kind: LoadKind) {
        val now = clock.now()
        if (kind != LoadKind.IMPORT) images.evict(store.sweep(now, clock.zone()))
        val due = ReaderRules.due(dao.feeds(), kind, now)
        val newest = dao.newestArticleId()
        val generation = mutableState.updateAndGet {
            LoadState(
                running = true,
                kind = kind,
                total = due.size,
                waiting = true,
                shownUpTo = newest,
                generation = it.generation + 1,
            )
        }.generation
        val unreachable = AtomicInteger()
        try {
            coroutineScope {
                // Shows what has come by then, once; what comes later is shown at the load's end.
                val reveal = launch {
                    delay(revealMillis)
                    val upTo = dao.newestArticleId()
                    updateOwn(generation) { it.copy(waiting = false, shownUpTo = upTo) }
                }
                due.map { feed ->
                    // Undispatched, so each call is queued in this order before the next is made.
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        val outcome = feeds.fetch(requestOf(feed), clock.now())
                        val result = store.record(feed.id, outcome, clock.now())
                        images.evict(result.removedImages)
                        val failed = outcome is FetchOutcome.Failed || outcome is FetchOutcome.Gone ||
                            outcome is FetchOutcome.RetryLater
                        val offline = (outcome as? FetchOutcome.Failed)?.error == FetchError.UNREACHABLE
                        if (offline) unreachable.incrementAndGet()
                        updateOwn(generation) { state ->
                            state.copy(
                                done = state.done + 1,
                                failed = state.failed + if (failed) 1 else 0,
                                added = state.added + result.addedArticles.size,
                            )
                        }
                    }
                }.joinAll()
                reveal.cancel()
            }
        } finally {
            updateOwn(generation) {
                it.copy(
                    running = false,
                    waiting = false,
                    shownUpTo = Long.MAX_VALUE,
                    unreachable = it.done > 0 && unreachable.get() == it.done,
                    pulled = pulled,
                )
            }
        }
    }

    private inline fun updateOwn(generation: Int, change: (LoadState) -> LoadState) {
        mutableState.update { if (it.generation == generation) change(it) else it }
    }

    private fun requestOf(feed: FeedEntity) = FeedRequest(feed.url, feed.etag, feed.lastModified, feed.fingerprint)

    private companion object {

        fun strongest(pending: LoadKind?, kind: LoadKind): LoadKind =
            listOfNotNull(pending, kind).maxBy { STRENGTH.indexOf(it) }

        // An open covers an import's sources, never sweeping less, and a pull covers both.
        val STRENGTH = listOf(LoadKind.IMPORT, LoadKind.OPEN, LoadKind.PULL)
    }
}
