package app.cue.launcher.data.reader.load

import app.cue.launcher.data.reader.FakeClock
import app.cue.launcher.data.reader.db.JdbcLoadDao
import app.cue.launcher.data.reader.db.JdbcTransactions
import app.cue.launcher.data.reader.db.ReaderSql
import app.cue.launcher.data.reader.db.ReaderSqlite
import app.cue.launcher.data.reader.db.long
import app.cue.launcher.data.reader.feed.FeedFormat
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.ParsedItem
import app.cue.launcher.data.reader.net.FetchError
import app.cue.launcher.data.reader.net.FetchOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class ReaderLoaderTest {

    private val db = ReaderSqlite()

    private val dao = JdbcLoadDao(db)

    private val store = ReaderStore(dao, JdbcTransactions(db))

    private val clock = FakeClock(1_798_027_200_000L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())

    @AfterEach
    fun close() {
        scope.cancel()
        db.close()
    }

    @Test
    fun `a load sweeps first, then asks every due feed, longest waiting first, and counts what came`() = runBlocking {
        val waited = feed("https://waited.example/", lastAttemptAt = clock.now - DAY)
        val never = feed("https://never.example/", lastAttemptAt = null)
        feed("https://recent.example/", lastAttemptAt = clock.now - MINUTE)
        val failing = feed("https://down.example/", lastAttemptAt = clock.now - 2 * DAY)
        val read = readArticle(waited)
        val loader = loader { url ->
            if (url.contains("down")) FetchOutcome.Failed(FetchError.UNREACHABLE) else fresh("new-$url")
        }

        assertTrue(loader.load(LoadKind.OPEN))
        val state = finished(loader)

        assertEquals(listOf("https://never.example/", "https://down.example/", "https://waited.example/"), asked)
        assertEquals(3, state.total)
        assertEquals(1, state.failed)
        assertEquals(2, state.added)
        assertFalse(state.unreachable)
        assertTrue(sweptAt(read) != null)
        assertTrue(listOf(never, failing, waited).all { dao.feed(it)?.lastAttemptAt == clock.now })
    }

    @Test
    fun `what a load stores is held back until its end`() = runBlocking {
        feed("https://quick.example/", lastAttemptAt = null)
        val read = readArticle(feed("https://slow.example/", lastAttemptAt = clock.now - DAY))
        val gate = CompletableDeferred<Unit>()
        val loader = loader { url ->
            if (url.contains("slow")) gate.await()
            fresh("new-$url")
        }

        loader.load(LoadKind.OPEN)
        val during = withTimeout(TIMEOUT) { loader.state.first { it.done == 1 } }
        assertTrue(during.waiting)
        assertEquals(read, during.shownUpTo)
        assertTrue(dao.newestArticleId() > read)

        gate.complete(Unit)
        val state = finished(loader)
        assertFalse(state.waiting)
        assertEquals(Long.MAX_VALUE, state.shownUpTo)
    }

    @Test
    fun `a slow source holds the others back only until the deadline, and its own come at the end`() = runBlocking {
        feed("https://quick.example/", lastAttemptAt = null)
        feed("https://slow.example/", lastAttemptAt = clock.now - DAY)
        val gate = CompletableDeferred<Unit>()
        val loader = loader(revealMillis = 1_000) { url ->
            if (url.contains("slow")) gate.await()
            fresh("new-$url")
        }

        loader.load(LoadKind.OPEN)
        val revealed = withTimeout(TIMEOUT) { loader.state.first { it.generation == 1 && !it.waiting } }
        assertTrue(revealed.running)
        assertEquals(1, revealed.done)
        assertEquals(dao.newestArticleId(), revealed.shownUpTo)

        // A source added now does not wait for the slow one.
        store.record(feed("https://added.example/", lastAttemptAt = null), fresh("added"), clock.now)
        assertTrue(dao.newestArticleId() > revealed.shownUpTo)
        loader.showAdded()
        assertEquals(dao.newestArticleId(), loader.state.value.shownUpTo)

        gate.complete(Unit)
        val state = finished(loader)
        assertEquals(2, state.added)
        assertEquals(Long.MAX_VALUE, state.shownUpTo)
    }

    @Test
    fun `an import sweeps nothing away, and when every feed is out of reach the load says so`() = runBlocking {
        val feed = feed("https://a.example/", lastAttemptAt = null)
        val read = readArticle(feed)
        val loader = loader { FetchOutcome.Failed(FetchError.UNREACHABLE) }

        loader.load(LoadKind.IMPORT)
        val state = finished(loader)

        assertNull(sweptAt(read))
        assertTrue(state.unreachable)
    }

    @Test
    fun `a cancelled load leaves the feeds it did not reach as they were`() = runBlocking {
        val first = feed("https://a.example/", lastAttemptAt = null)
        val never = CompletableDeferred<FetchOutcome>()
        val loader = loader { never.await() }

        loader.load(LoadKind.PULL)
        withTimeout(TIMEOUT) { while (asked.isEmpty()) delay(5) }
        loader.setStarted(false)
        val state = finished(loader)

        assertEquals(0, state.done)
        assertFalse(state.waiting)
        assertEquals(Long.MAX_VALUE, state.shownUpTo)
        assertNull(dao.feed(first)!!.lastAttemptAt)
    }

    @Test
    fun `a load asked for while the screen is stopped runs only at the next start`() = runBlocking {
        feed("https://a.example/", lastAttemptAt = null)
        val loader = loader(started = false) { fresh("a") }

        assertFalse(loader.load(LoadKind.IMPORT))
        delay(200)
        assertTrue(asked.isEmpty())
        assertEquals(0, loader.state.value.generation)

        loader.setStarted(true)
        val state = finished(loader)
        assertEquals(LoadKind.IMPORT, state.kind)
        assertEquals(listOf("https://a.example/"), asked)
    }

    @Test
    fun `an import cut short by a stop is owed to the next start`() = runBlocking {
        feed("https://a.example/", lastAttemptAt = null)
        val calls = AtomicInteger()
        val loader = loader { if (calls.incrementAndGet() == 1) awaitCancellation() else fresh("a") }

        loader.load(LoadKind.IMPORT)
        withTimeout(TIMEOUT) { while (asked.isEmpty()) delay(5) }
        loader.setStarted(false)
        finished(loader)
        loader.setStarted(true)

        val state = withTimeout(TIMEOUT) { loader.state.first { it.generation == 2 && !it.running } }
        assertEquals(LoadKind.IMPORT, state.kind)
        assertEquals(1, state.done)
    }

    @Test
    fun `a load started while the last one is still winding down owns the state`() = runBlocking {
        feed("https://a.example/", lastAttemptAt = null)
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val loader = loader {
            if (calls.incrementAndGet() == 1) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { delay(WINDING_DOWN) }
                }
            } else {
                gate.await()
                fresh("a")
            }
        }

        loader.load(LoadKind.PULL)
        withTimeout(TIMEOUT) { while (asked.isEmpty()) delay(5) }
        loader.setStarted(false)
        loader.setStarted(true)
        assertTrue(loader.load(LoadKind.PULL))
        delay(2 * WINDING_DOWN)

        assertTrue(loader.state.value.running) { "${loader.state.value}" }
        assertEquals(2, loader.state.value.generation)
        gate.complete(Unit)
        val state = withTimeout(TIMEOUT) { loader.state.first { it.generation == 2 && !it.running } }
        assertEquals(1, state.done)
        assertEquals(2, calls.get())
    }

    @Test
    fun `a stopped load winding down after a newer one started leaves the newer one's kind alone`() = runBlocking {
        feed("https://a.example/", lastAttemptAt = null)
        val calls = AtomicInteger()
        val loader = loader {
            when (calls.incrementAndGet()) {
                1 -> try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { delay(WINDING_DOWN) }
                }
                2 -> awaitCancellation()
                else -> fresh("a")
            }
        }

        loader.load(LoadKind.PULL)
        withTimeout(TIMEOUT) { while (calls.get() < 1) delay(5) }
        loader.setStarted(false)
        loader.setStarted(true)
        assertTrue(loader.load(LoadKind.IMPORT))
        // The first load's end runs before the import's own fetch is asked for.
        withTimeout(TIMEOUT) { while (calls.get() < 2) delay(5) }
        loader.setStarted(false)
        withTimeout(TIMEOUT) { loader.state.first { it.generation == 2 && !it.running } }
        loader.setStarted(true)

        val state = withTimeout(TIMEOUT) { loader.state.first { it.generation == 3 && !it.running } }
        assertEquals(LoadKind.IMPORT, state.kind)
        assertEquals(3, calls.get())
    }

    @Test
    fun `a pull made while the opening's load runs is answered by it, and the next load forgets it`() = runBlocking {
        feed("https://a.example/", lastAttemptAt = null)
        val gate = CompletableDeferred<Unit>()
        val loader = loader {
            gate.await()
            fresh("a")
        }

        loader.pulledMeanwhile()
        assertEquals(0, loader.state.value.generation)

        loader.load(LoadKind.OPEN)
        withTimeout(TIMEOUT) { while (asked.isEmpty()) delay(5) }
        loader.pulledMeanwhile()
        gate.complete(Unit)
        val state = finished(loader)
        assertEquals(LoadKind.OPEN, state.kind)
        assertTrue(state.pulled)

        withTimeout(TIMEOUT) { while (!loader.load(LoadKind.OPEN)) delay(5) }
        val next = withTimeout(TIMEOUT) { loader.state.first { it.generation == 2 && !it.running } }
        assertFalse(next.pulled)
    }

    @Test
    fun `a load that throws still clears its kind and starts the import owed after it`() = runBlocking {
        feed("https://a.example/", lastAttemptAt = null)
        val gate = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val failures = Collections.synchronizedList(ArrayList<Throwable>())
        val caught = CoroutineExceptionHandler { _, e -> failures += e }
        val quiet = CoroutineScope(SupervisorJob() + Dispatchers.Default + caught)
        val loader = loader(scope = quiet) {
            if (calls.incrementAndGet() == 1) {
                gate.await()
                error("store")
            }
            fresh("a")
        }

        try {
            loader.load(LoadKind.PULL)
            withTimeout(TIMEOUT) { while (asked.isEmpty()) delay(5) }
            assertFalse(loader.load(LoadKind.IMPORT))
            gate.complete(Unit)

            val state = withTimeout(TIMEOUT) { loader.state.first { it.generation == 2 && !it.running } }
            assertEquals(LoadKind.IMPORT, state.kind)
            assertEquals(1, state.done)
            assertTrue(failures.single() is IllegalStateException)
        } finally {
            quiet.cancel()
        }
    }

    private fun loader(
        started: Boolean = true,
        scope: CoroutineScope = this.scope,
        revealMillis: Long = TIMEOUT,
        answer: suspend (String) -> FetchOutcome,
    ) = ReaderLoader(
        dao,
        store,
        { request, _ ->
            asked.add(request.url)
            answer(request.url)
        },
        clock,
        { },
        scope,
        revealMillis,
    ).also { it.setStarted(started) }

    private suspend fun finished(loader: ReaderLoader): LoadState = withTimeout(TIMEOUT) {
        loader.state.first { it.generation > 0 && !it.running }
    }

    private suspend fun feed(url: String, lastAttemptAt: Long?): Long {
        val id = (store.add(NewSource(url, null, null), 0) as AddResult.Added).feedId
        dao.updateFeed(dao.feed(id)!!.copy(lastAttemptAt = lastAttemptAt, lastSuccessAt = lastAttemptAt))
        return id
    }

    private suspend fun readArticle(feed: Long): Long {
        store.record(feed, fresh("read-$feed"), clock.now - DAY)
        val id = db.query("SELECT id FROM article ORDER BY id DESC LIMIT 1") { it.getLong(1) }.single()
        db.execute(ReaderSql.SET_STATE, mapOf("id" to id, "readAt" to clock.now - MINUTE, "sweptAt" to null))
        return id
    }

    private fun sweptAt(article: Long): Long? =
        db.query("SELECT sweptAt FROM article WHERE id = :id", mapOf("id" to article)) { it.long("sweptAt") }.single()

    private fun fresh(key: String) = FetchOutcome.Fresh(
        ParsedFeed(
            FeedFormat.RSS,
            title = null,
            siteUrl = null,
            items = listOf(ParsedItem(key, null, null, key, null, null, null)),
            presentKeys = setOf(key),
            complete = true,
        ),
        etag = null,
        lastModified = null,
        fingerprint = null,
        movedTo = null,
    )

    private companion object {

        const val MINUTE = 60_000L

        const val DAY = 24 * 60 * MINUTE

        const val TIMEOUT = 5_000L

        const val WINDING_DOWN = 300L
    }
}
