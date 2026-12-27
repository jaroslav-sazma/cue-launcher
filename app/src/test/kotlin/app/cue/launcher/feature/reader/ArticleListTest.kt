package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.ArticleSource
import app.cue.launcher.data.reader.FakeClock
import app.cue.launcher.data.reader.db.ArticleKey
import app.cue.launcher.data.reader.db.ArticleRow
import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class ArticleListTest {

    private val zone = ZoneId.of("Europe/Prague")

    private val now = 1_798_027_200_000L

    @Test
    fun `while a load runs the list is redrawn at most every 250 ms, the first change and the end at once`() = runTest {
        val writes = MutableSharedFlow<Int>()
        val loads = MutableStateFlow(LoadState(running = true))
        val drawn = ArrayList<Pair<Long, Int>>()
        val job = launch {
            writes.batchedWhile(loads, { it.running }, 250).collect { drawn += testScheduler.currentTime to it }
        }
        runCurrent()
        // Three hundred feeds' writes, one every 10 ms.
        repeat(300) {
            writes.emit(it)
            advanceTimeBy(10)
        }
        runCurrent()
        loads.value = LoadState(running = false)
        runCurrent()
        writes.emit(1000)
        runCurrent()
        job.cancel()

        assertEquals(0L to 0, drawn.first())
        val during = drawn.filter { it.second < 1000 }
        assertTrue(during.size <= 3000 / 250 + 2) { "redrawn ${during.size} times: $during" }
        during.zipWithNext().forEach { (a, b) -> assertTrue(b.first - a.first >= 250) { "$a then $b" } }
        assertEquals(299, during.last().second)
        assertEquals(1000, drawn.last().second)
    }

    @Test
    fun `without a load every change is drawn at once`() = runTest {
        val writes = MutableSharedFlow<Int>()
        val loads = MutableStateFlow(LoadState(running = false))
        val drawn = ArrayList<Int>()
        val job = launch { writes.batchedWhile(loads, { it.running }, 250).collect { drawn += it } }
        runCurrent()
        repeat(5) {
            writes.emit(it)
            runCurrent()
        }
        job.cancel()

        assertEquals(listOf(0, 1, 2, 3, 4), drawn)
    }

    @Test
    fun `the first frame is a LIMIT query, then the whole list with the cards of its window`() = runTest {
        val source = FakeSource(count = 300)
        val model = modelOf(source)
        val shown = ArrayList<ArticleListUi>()
        val job = launch { model.ui.toList(shown) }
        advanceUntilIdle()

        val first = shown.first { it.loaded }
        assertFalse(first.complete)
        assertEquals(ArticleListModel.FIRST_SCREEN, first.ids.size)
        val whole = shown.last()
        assertTrue(whole.complete)
        assertEquals(300, whole.ids.size)
        assertEquals(whole.ids.take(first.ids.size), first.ids.toList())
        assertEquals(ArticleWindow.FIRST.toSet(), whole.ids.indices.filter { whole.ids[it] in whole.cards }.toSet())

        model.show(200, 208)
        advanceUntilIdle()
        val scrolled = model.ui.value
        val withCards = scrolled.ids.indices.filter { scrolled.ids[it] in scrolled.cards }.toSet()
        assertEquals(ArticleWindow.around(200, 208).toSet(), withCards)
        assertTrue(source.rowReads.last().size <= ArticleWindow.around(200, 208).count())
        job.cancel()
    }

    @Test
    fun `a write reads the window again, since a card's read state may have changed`() = runTest {
        val source = FakeSource(count = 30)
        val model = modelOf(source)
        val job = launch { model.ui.collect {} }
        advanceUntilIdle()
        assertFalse(model.ui.value.cards.getValue(5L).read)

        source.read += 5L
        source.changed()
        advanceUntilIdle()

        assertTrue(model.ui.value.cards.getValue(5L).read)
        job.cancel()
    }

    @Test
    fun `back on the same list it keeps the whole list, and another filter starts with a first screen`() = runTest {
        val source = FakeSource(count = 100)
        val model = modelOf(source)
        var job = launch { model.ui.collect {} }
        advanceUntilIdle()
        job.cancel()
        advanceUntilIdle()
        val firstScreens = source.firstScreens

        job = launch { model.ui.collect {} }
        advanceUntilIdle()
        assertEquals(firstScreens, source.firstScreens)

        source.prefs.value = PrefsEntity(sortOrder = SortOrder.NEWEST_FIRST)
        advanceUntilIdle()
        assertEquals(firstScreens + 1, source.firstScreens)
        assertEquals(SortOrder.NEWEST_FIRST, model.ui.value.prefs.sortOrder)
        job.cancel()
    }

    @Test
    fun `a new order's first cards stay cards, however deep the old list was scrolled`() = runTest {
        val source = FakeSource(count = 300)
        val model = modelOf(source)
        val shown = ArrayList<ArticleListUi>()
        val job = launch { model.ui.toList(shown) }
        advanceUntilIdle()
        model.show(200, 208)
        advanceUntilIdle()
        shown.clear()
        source.rowReads.clear()

        source.prefs.value = PrefsEntity(sortOrder = SortOrder.NEWEST_FIRST)
        advanceUntilIdle()

        val newest = shown.filter { it.loaded && it.prefs.sortOrder == SortOrder.NEWEST_FIRST }
        assertTrue(newest.isNotEmpty())
        newest.forEach { ui ->
            val top = ui.ids.take(ArticleListModel.FIRST_SCREEN)
            assertTrue(top.all { it in ui.cards }) { "placeholders at the top of ${ui.ids.take(3)}…" }
        }
        assertTrue(newest.last().complete)
        assertTrue(300L in source.rowReads.first()) { "read ${source.rowReads.first().take(3)}…" }
        job.cancel()
    }

    @Test
    fun `mark all is offered only while the unread list has something unread`() = runTest {
        val source = FakeSource(count = 3)
        val model = modelOf(source)
        val job = launch { model.ui.collect {} }
        advanceUntilIdle()
        assertTrue(model.ui.value.hasUnread)

        source.read += listOf(1L, 2L, 3L)
        source.changed()
        advanceUntilIdle()
        assertFalse(model.ui.value.hasUnread)

        source.read -= 2L
        source.prefs.value = PrefsEntity(statusFilter = StatusFilter.READ)
        advanceUntilIdle()
        assertFalse(model.ui.value.hasUnread)
        job.cancel()
    }

    @Test
    fun `a card takes its source's own name, then the feed's, then its host, and opens only http and https`() {
        val feed = FeedEntity(id = 1, url = "https://www.example.org/feed", addedAt = 0)
        assertEquals("example.org", SourceLabel.of(feed).name)
        assertEquals("E", SourceLabel.of(feed).monogram)
        assertEquals("Example", SourceLabel.of(feed.copy(title = "Example")).name)
        assertEquals("Mine", SourceLabel.of(feed.copy(title = "Example", name = "Mine")).name)
        assertEquals("site.example", SourceLabel.of(feed.copy(siteUrl = "https://site.example/")).host)

        val labels = mapOf(1L to SourceLabel.of(feed.copy(title = "Example")))
        val card = cardOf(row(7, url = "https://a.example/x"), labels, zone)
        assertEquals("Example", card.source)
        assertEquals("https://a.example/x", card.link)
        assertEquals(null, cardOf(row(8, url = "ftp://a.example/x"), labels, zone).link)
        assertEquals(null, cardOf(row(9, url = null), labels, zone).link)
        assertEquals("http://a.example/", cardOf(row(10, url = "http://a.example/"), labels, zone).link)
    }

    @Test
    fun `a plain host is read without OkHttp exactly as OkHttp reads it, and anything else is left to it`() {
        val plain = listOf(
            "https://www.example.cz/rss/clanky/",
            "http://example.org",
            "https://a-b.example.co.uk?x=1",
            "https://news.example.net#top",
            "https://example.org/a b",
        )
        plain.forEach { url ->
            assertEquals(url.toHttpUrlOrNull()?.host, PlainHost.of(url)) { url }
        }
        val other = listOf(
            "https://Example.org/",
            "https://example.org:8443/feed",
            "https://user@example.org/",
            "https://192.168.1.10/feed",
            "https://[::1]/feed",
            "https://xn--d1acufc.xn--p1ai/",
            "https://exa_mple.org/",
            "https://-example.org/",
            "https://example..org/",
            "https://example.org /",
            " https://example.org/",
            "HTTPS://example.org/",
            "ftp://example.org/",
            "https:///feed",
        )
        other.forEach { url -> assertEquals(null, PlainHost.of(url)) { url } }
        (plain + other).forEach { url ->
            assertEquals(url.toHttpUrlOrNull()?.host?.removePrefix("www."), SourceLabel.hostOf(url)) { url }
        }
    }

    @Test
    fun `a card shows the local hour and minute it was published, by the phone's 12 or 24 hours`() {
        val published = LocalDateTime.of(2026, 12, 24, 21, 5).atZone(zone).toInstant().toEpochMilli()
        val card = cardOf(row(1).copy(publishedAt = published), emptyMap(), zone)

        // The system's pattern generator is not on the JVM; these are its answers for the two skeletons.
        val asked = ArrayList<String>()
        val system = { _: Locale, skeleton: String ->
            asked += skeleton
            if (skeleton == "Hmm") "H:mm" else "h:mm a"
        }

        assertEquals(LocalTime.of(21, 5), card.time)
        assertEquals("21:05", articleTimeText(card.time!!, use24Hour = true, Locale.forLanguageTag("cs"), system))
        assertEquals("9:05 PM", articleTimeText(card.time, use24Hour = false, Locale.US, system))
        assertEquals("9:05", articleTimeText(LocalTime.of(9, 5), use24Hour = true, Locale.US, system))
        assertEquals(listOf("Hmm", "hmm", "Hmm"), asked)
        val tokyo = cardOf(row(1).copy(publishedAt = published), emptyMap(), ZoneId.of("Asia/Tokyo"))
        assertEquals(LocalTime.of(5, 5), tokyo.time)
    }

    @Test
    fun `a date alone shows no time, and among the read an article shows when it was read`() {
        fun at(hour: Int, minute: Int) =
            LocalDateTime.of(2026, 12, 24, hour, minute).atZone(zone).toInstant().toEpochMilli()

        val dated = row(1).copy(publishedAt = at(0, 0), readAt = at(18, 30))

        assertEquals(null, cardOf(dated, emptyMap(), zone).time)
        assertEquals(LocalTime.of(18, 30), cardOf(dated, emptyMap(), zone, archive = true).time)
    }

    @Test
    fun `the whole list's days come with it, the first screen's from its own rows`() = runTest {
        val source = FakeSource(count = 30)
        val model = modelOf(source)
        val shown = ArrayList<ArticleListUi>()
        val job = launch { model.ui.toList(shown) }
        advanceUntilIdle()

        val first = shown.first { it.loaded }
        val whole = shown.last()
        // Every article within the hour before now (13:00): all of them today.
        assertEquals(listOf(DayName.TODAY), first.layout.days.map { it.name })
        assertEquals(listOf(DayName.TODAY), whole.layout.days.map { it.name })
        assertEquals(30, whole.ids.size)
        job.cancel()
    }

    // Not the test's backgroundScope: advanceUntilIdle leaves its work alone.
    private fun TestScope.modelOf(source: FakeSource): ArticleListModel {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher).also(scopes::add)
        val labels = SourceItemsModel(source.feeds, scope, dispatcher).items
        return ArticleListModel(source, labels, FakeClock(now, zone), scope, dispatcher)
    }

    private val scopes = ArrayList<CoroutineScope>()

    @AfterEach
    fun close() = scopes.forEach { it.cancel() }

    private fun row(id: Long, url: String? = "https://a.example/$id", read: Boolean = false) = ArticleRow(
        id = id,
        url = url,
        title = "Article $id",
        summary = null,
        imageUrl = null,
        publishedAt = now - id * 60_000,
        readAt = if (read) now else null,
        sweptAt = null,
        feedId = 1,
    )

    private inner class FakeSource(count: Int) : ArticleSource {

        private val ids = (1L..count).toList()

        private val writes = MutableStateFlow(0)

        val read = HashSet<Long>()

        val rowReads = ArrayList<List<Long>>()

        var firstScreens = 0

        override val prefs = MutableStateFlow(PrefsEntity())

        val feeds: Flow<List<FeedEntity>> =
            MutableStateFlow(listOf(FeedEntity(id = 1, url = "https://a.example/feed", title = "A", addedAt = 0)))

        fun changed() {
            writes.value++
        }

        override fun keys(prefs: PrefsEntity): Flow<List<ArticleKey>> =
            writes.mapToKeys(if (prefs.sortOrder == SortOrder.OLDEST_FIRST) ids else ids.reversed())

        private fun MutableStateFlow<Int>.mapToKeys(order: List<Long>): Flow<List<ArticleKey>> =
            kotlinx.coroutines.flow.flow { collect { emit(order.map { ArticleKey(it, now - it) }) } }

        override suspend fun firstScreen(prefs: PrefsEntity, limit: Int): List<ArticleRow> {
            firstScreens++
            val order = if (prefs.sortOrder == SortOrder.OLDEST_FIRST) ids else ids.reversed()
            return order.take(limit).map { row(it, read = it in read) }
        }

        override suspend fun rows(ids: List<Long>): List<ArticleRow> {
            rowReads += ids
            return ids.map { row(it, read = it in read) }
        }

        override suspend fun hasUnread(feedId: Long?): Boolean = ids.any { it !in read }
    }
}
