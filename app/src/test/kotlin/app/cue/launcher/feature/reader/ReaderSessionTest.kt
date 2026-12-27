package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.FakeClock
import app.cue.launcher.data.reader.db.IconEntity
import app.cue.launcher.data.reader.db.JdbcLoadDao
import app.cue.launcher.data.reader.db.JdbcTransactions
import app.cue.launcher.data.reader.db.ReaderSql
import app.cue.launcher.data.reader.db.ReaderSqlite
import app.cue.launcher.data.reader.db.long
import app.cue.launcher.data.reader.feed.FeedFormat
import app.cue.launcher.data.reader.feed.ParsedFeed
import app.cue.launcher.data.reader.feed.ParsedItem
import app.cue.launcher.data.reader.icons.IconFetcher
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.icons.IconStore
import app.cue.launcher.data.reader.load.AddResult
import app.cue.launcher.data.reader.load.LoadKind
import app.cue.launcher.data.reader.load.LoadState
import app.cue.launcher.data.reader.load.NewSource
import app.cue.launcher.data.reader.load.ReaderLoader
import app.cue.launcher.data.reader.load.ReaderStore
import app.cue.launcher.data.reader.net.FetchOutcome
import app.cue.launcher.data.reader.net.ReaderCalls
import app.cue.launcher.data.reader.net.ScreenBoundClient
import app.cue.launcher.data.reader.net.readerHttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections

class ReaderSessionTest {

    private val db = ReaderSqlite()

    private val dao = JdbcLoadDao(db)

    private val store = ReaderStore(dao, JdbcTransactions(db))

    private val clock = FakeClock(1_798_027_200_000L)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val asked: MutableList<String> = Collections.synchronizedList(ArrayList())

    private var online = true

    @Volatile
    private var answer: suspend (String) -> FetchOutcome = { fresh(it) }

    private val loader = ReaderLoader(
        dao,
        store,
        { request, _ ->
            asked.add(request.url)
            answer(request.url)
        },
        clock,
        { },
        scope,
    )

    private val iconStore = CountingIcons()

    private val icons = IconFetcher(ReaderCalls { readerHttpClient("Cue/test") }, iconStore, { it }, clock, scope)

    private val session = ReaderSession(ScreenBoundClient(), loader, icons, { online }, scope)

    @AfterEach
    fun close() {
        scope.cancel()
        db.close()
    }

    @Test
    fun `an open without a network sweeps and fetches nothing, and says so once per attempt`() = runBlocking {
        feed("https://a.example/")
        val read = readArticle(feed("https://b.example/"))
        online = false

        session.start(load = true)
        delay(SETTLE)

        assertTrue(asked.isEmpty())
        assertNull(sweptAt(read))
        assertEquals(1, session.offline.value)
        assertFalse(session.load(LoadKind.PULL))
        assertEquals(2, session.offline.value)
    }

    @Test
    fun `an open with a network loads, and a stop cancels what the user started`() = runBlocking {
        feed("https://a.example/")
        session.start(load = true)
        assertEquals(LoadKind.OPEN, finished().kind)

        val started = CompletableDeferred<Unit>()
        val job = session.onScreen {
            started.complete(Unit)
            awaitCancellation()
        }
        assertNotNull(job)
        withTimeout(TIMEOUT) { started.await() }
        session.stop()

        withTimeout(TIMEOUT) { job!!.join() }
        assertTrue(job!!.isCancelled)
        assertNull(session.onScreen { })
    }

    @Test
    fun `the next instance's start after a rotation keeps the work, and the later stop ends it`() = runBlocking {
        session.start(load = false)
        val started = CompletableDeferred<Unit>()
        val job = session.onScreen {
            started.complete(Unit)
            awaitCancellation()
        }!!
        withTimeout(TIMEOUT) { started.await() }

        session.start(load = false)

        assertTrue(job.isActive)
        assertEquals(1, session.starts.value)
        session.stop()
        withTimeout(TIMEOUT) { job.join() }
        session.start(load = false)
        assertEquals(2, session.starts.value)
    }

    @Test
    fun `an import a stop cut short makes the next open no less than an open, sweep included`() = runBlocking {
        feed("https://a.example/")
        val read = readArticle(feed("https://b.example/"))
        val first = CompletableDeferred<Unit>()
        answer = { url -> if (first.isActive) awaitCancellation() else fresh(url) }
        session.start(load = false)

        loader.load(LoadKind.IMPORT)
        withTimeout(TIMEOUT) { while (asked.isEmpty()) delay(5) }
        first.complete(Unit)
        session.stop()
        finished()
        session.start(load = true)

        val state = withTimeout(TIMEOUT) { loader.state.first { it.generation == 2 && !it.running } }
        assertEquals(LoadKind.OPEN, state.kind)
        assertNotNull(sweptAt(read))
    }

    @Test
    fun `without a network no icon is asked for, and nothing is said about it`() = runBlocking {
        session.start(load = false)
        online = false
        assertFalse(session.requestIcon(IconOwner.Feed(1)))
        assertFalse(session.renewIcon(IconOwner.Tab(2)))
        delay(SETTLE)
        assertTrue(iconStore.asked.isEmpty())
        assertEquals(0, session.offline.value)

        online = true
        assertTrue(session.requestIcon(IconOwner.Feed(1)))

        withTimeout(TIMEOUT) { while (iconStore.asked.isEmpty()) delay(5) }
    }

    private suspend fun finished(): LoadState = withTimeout(TIMEOUT) {
        loader.state.first { it.generation > 0 && !it.running }
    }

    private suspend fun feed(url: String): Long {
        val id = (store.add(NewSource(url, null, null), 0) as AddResult.Added).feedId
        dao.updateFeed(dao.feed(id)!!.copy(lastAttemptAt = clock.now - DAY, lastSuccessAt = clock.now - DAY))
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

    // Knows no page, so a request gets no further than here.
    private class CountingIcons : IconStore {
        val asked: MutableList<IconOwner> = Collections.synchronizedList(ArrayList())

        override suspend fun pageOf(owner: IconOwner): String? {
            asked.add(owner)
            return null
        }

        override suspend fun iconOf(owner: IconOwner): IconEntity? = null

        override suspend fun save(owner: IconOwner, icon: IconEntity, page: String) = Unit

        override suspend fun retitle(owner: IconOwner, title: String?, page: String) = Unit
    }

    private companion object {

        const val MINUTE = 60_000L

        const val DAY = 24 * 60 * MINUTE

        const val TIMEOUT = 5_000L

        const val SETTLE = 200L
    }
}
