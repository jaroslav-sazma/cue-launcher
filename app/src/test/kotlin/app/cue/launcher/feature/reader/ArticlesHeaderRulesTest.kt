package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.db.FeedEntity
import app.cue.launcher.data.reader.db.FeedStatus
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.db.UnreadCount
import app.cue.launcher.data.reader.load.LoadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The articles' header: the view kept in the status filter and where Back leads, the subtitle, the
// source chips with their cap, the More chip and the pinned source, and the unread counts.
@OptIn(ExperimentalCoroutinesApi::class)
class ArticlesHeaderRulesTest {

    private val sources = (1L..20L).toList()

    @Test
    fun `the view is the stored status filter, and Back leads from Read today to unread and no further`() {
        assertEquals(ArticlesView.UNREAD, ArticlesView.of(PrefsEntity()))
        assertEquals(ArticlesView.READ_TODAY, ArticlesView.of(PrefsEntity(statusFilter = StatusFilter.READ)))
        assertEquals(ArticlesView.UNREAD, ArticlesView.READ_TODAY.back)
        assertNull(ArticlesView.UNREAD.back)
        assertTrue(ArticlesView.READ_TODAY.isArchive)
        assertFalse(ArticlesView.UNREAD.isArchive)
        assertEquals(StatusFilter.UNREAD, ArticlesView.READ_TODAY.back?.status)
    }

    @Test
    fun `the subtitle counts the selected source's unread, says when there are none, and Read today's own`() {
        assertEquals(HeaderSubtitle.Pending, HeaderSubtitle.of(ArticlesView.UNREAD, null, null))
        assertEquals(HeaderSubtitle.GoneAtMidnight, HeaderSubtitle.of(ArticlesView.READ_TODAY, null, null))
        val counts = UnreadCounts(all = 30, byFeed = mapOf(1L to 9, 2L to 0))

        assertEquals(HeaderSubtitle.Unread(30), HeaderSubtitle.of(ArticlesView.UNREAD, counts, null))
        assertEquals(HeaderSubtitle.Unread(9), HeaderSubtitle.of(ArticlesView.UNREAD, counts, 1L))
        assertEquals(HeaderSubtitle.NothingUnread, HeaderSubtitle.of(ArticlesView.UNREAD, counts, 2L))
        assertEquals(HeaderSubtitle.NothingUnread, HeaderSubtitle.of(ArticlesView.UNREAD, counts, 3L))
        assertEquals(HeaderSubtitle.GoneAtMidnight, HeaderSubtitle.of(ArticlesView.READ_TODAY, counts, 1L))
    }

    @Test
    fun `up to twelve sources are all chips in their order, without More`() {
        val twelve = sources.take(12)
        assertEquals(ChipRow(twelve, more = false), SourceChipRules.row(twelve, selected = 5L, pinned = null))
    }

    @Test
    fun `past twelve the row keeps the first twelve and ends with More`() {
        val first = ChipRow(sources.take(12), more = true)
        assertEquals(first, SourceChipRules.row(sources, selected = null, pinned = null))
        assertEquals(first, SourceChipRules.row(sources, selected = 12L, pinned = null))
    }

    @Test
    fun `a source picked past the chips comes right after All, in place of the last, and stays pinned`() {
        val picked = SourceChipRules.row(sources, selected = 17L, pinned = 17L)
        assertEquals(listOf(17L) + sources.take(11), picked.feedIds)
        assertTrue(picked.more)
        assertEquals(12, picked.feedIds.size)

        assertEquals(picked, SourceChipRules.row(sources, selected = null, pinned = 17L))
        assertEquals(picked, SourceChipRules.row(sources, selected = 3L, pinned = 17L))
        // A restored selection past the chips shows without a pick.
        val restored = SourceChipRules.row(sources, selected = 20L, pinned = null)
        assertEquals(listOf(20L) + sources.take(11), restored.feedIds)
        // A pinned source that went away is forgotten.
        assertEquals(sources.take(12), SourceChipRules.row(sources, selected = null, pinned = 99L).feedIds)
    }

    @Test
    fun `a pick lands right after All when it is pinned there or is the first source, so the row shows its start`() {
        assertTrue(SourceChipRules.leadsAfterPick(sources, 17L))
        assertTrue(SourceChipRules.leadsAfterPick(sources, 1L))
        assertFalse(SourceChipRules.leadsAfterPick(sources, 5L))
    }

    @Test
    fun `a chip shows its count up to 999, then 999+, and none for zero or in Read today`() {
        assertEquals(ShownCount(9, capped = false), SourceChipRules.shownCount(9))
        assertEquals(ShownCount(999, capped = false), SourceChipRules.shownCount(999))
        assertEquals(ShownCount(999, capped = true), SourceChipRules.shownCount(1000))
        assertNull(SourceChipRules.shownCount(0))
        assertNull(SourceChipRules.shownCount(null))
    }

    @Test
    fun `All counts the unread articles from the row without a source, not the sum of the sources`() {
        val counts = UnreadCounts.of(
            listOf(UnreadCount(1L, 5), UnreadCount(2L, 3), UnreadCount(null, 6)),
        )

        assertEquals(6, counts.all)
        assertEquals(6, counts.of(null))
        assertEquals(5, counts.of(1L))
        assertEquals(0, counts.of(3L))
        assertEquals(UnreadCounts.NONE, UnreadCounts.of(emptyList()))
    }

    @Test
    fun `the counts start unknown, follow every write without a load, and draw an unchanged one once`() = runTest {
        val rows = MutableSharedFlow<List<UnreadCount>>()
        val model = modelOf(rows, MutableStateFlow(LoadState()))
        assertNull(model.counts.value)
        val seen = ArrayList<UnreadCounts>()
        val job = launch { model.counts.filterNotNull().collect { seen += it } }
        runCurrent()
        listOf(
            listOf(UnreadCount(1L, 2), UnreadCount(null, 2)),
            listOf(UnreadCount(1L, 2), UnreadCount(null, 2)),
            listOf(UnreadCount(1L, 1), UnreadCount(null, 1)),
        ).forEach {
            rows.emit(it)
            runCurrent()
        }
        job.cancel()

        assertEquals(listOf(UnreadCounts(2, mapOf(1L to 2)), UnreadCounts(1, mapOf(1L to 1))), seen)
    }

    @Test
    fun `while a load runs the counts change at most every 250 ms, the first change and the end at once`() = runTest {
        val rows = MutableSharedFlow<List<UnreadCount>>()
        val loads = MutableStateFlow(LoadState(running = true))
        val model = modelOf(rows, loads)
        val seen = ArrayList<Pair<Long, Int>>()
        val job = launch { model.counts.filterNotNull().collect { seen += testScheduler.currentTime to it.all } }
        runCurrent()
        // Three hundred feeds' writes, one every 10 ms.
        repeat(300) {
            rows.emit(listOf(UnreadCount(null, it + 1)))
            advanceTimeBy(10)
        }
        runCurrent()
        loads.value = LoadState(running = false)
        runCurrent()
        rows.emit(listOf(UnreadCount(null, 1000)))
        runCurrent()
        job.cancel()

        assertEquals(0L to 1, seen.first())
        val during = seen.filter { it.second < 1000 }
        assertTrue(during.size <= 3000 / 250 + 2) { "redrawn ${during.size} times: $during" }
        during.zipWithNext().forEach { (a, b) -> assertTrue(b.first - a.first >= 250) { "$a then $b" } }
        assertEquals(300, during.last().second)
        assertEquals(1000, seen.last().second)
    }

    @Test
    fun `a load writing a feed's status neither parses the labels again nor sends them again`() = runTest {
        val feed = FeedEntity(id = 1, url = "https://www.reviews.example/rss/", title = "Example Reviews", addedAt = 0)
        val feeds = MutableStateFlow(listOf(feed, FeedEntity(id = 2, url = "https://tech.example/rss", addedAt = 0)))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher).also(scopes::add)
        var parsed = 0
        val model = SourceItemsModel(feeds, scope, dispatcher) {
            parsed++
            SourceLabel.of(it)
        }
        val seen = ArrayList<List<SourceItem>>()
        val job = launch { model.items.filterNotNull().collect { seen += it } }
        runCurrent()

        feeds.value = feeds.value.map {
            it.copy(status = FeedStatus.OK, etag = "\"v2\"", lastAttemptAt = 5, lastSuccessAt = 5, completedAt = 5)
        }
        runCurrent()
        assertEquals(1, seen.size)
        assertEquals(2, parsed)

        feeds.value = feeds.value.map { if (it.id == 1L) it.copy(name = "Reviews") else it }
        runCurrent()
        job.cancel()

        assertEquals(listOf("Example Reviews", "tech.example"), seen.first().map { it.label.name })
        assertEquals(listOf("Reviews", "tech.example"), seen.last().map { it.label.name })
        assertEquals(2, seen.size)
    }

    // Not the test's backgroundScope: advanceUntilIdle leaves its work alone.
    private fun TestScope.modelOf(
        rows: Flow<List<UnreadCount>>,
        loads: MutableStateFlow<LoadState>,
    ): UnreadCountsModel {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher).also(scopes::add)
        return UnreadCountsModel(rows, loads, scope, dispatcher)
    }

    private val scopes = ArrayList<CoroutineScope>()

    @AfterEach
    fun close() = scopes.forEach { it.cancel() }
}
