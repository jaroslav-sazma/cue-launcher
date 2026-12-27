package app.cue.launcher.feature.reader

import androidx.compose.runtime.saveable.SaverScope
import app.cue.launcher.data.reader.db.ArticleKey
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadKind
import app.cue.launcher.data.reader.load.LoadState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneOffset

class ArticleListRulesTest {

    private companion object {
        const val DAY = 86_400_000L
    }

    // Three days of five: [h0, 1..5, h1, 6..10, h2, 11..15]. Article 8 (index 7) is item 9.
    private val days = listOf((1L..5L).toList(), (6L..10L).toList(), (11L..15L).toList())

    // Each group is one day, the days a day apart in the list's order.
    private fun layoutOf(vararg groups: List<Long>): ArticleLayout {
        val keys = groups.flatMapIndexed { day, ids -> ids.map { ArticleKey(it, day * DAY + it) } }
        return ArticleLayout.of(keys, now = groups.size * DAY, zone = ZoneOffset.UTC, archive = false)
    }

    private fun listOfDays(vararg groups: List<Long>, prefs: PrefsEntity = PrefsEntity(), complete: Boolean = true) =
        ArticleListUi.EMPTY.copy(prefs = prefs, layout = layoutOf(*groups), loaded = true, complete = complete)

    private fun move(
        before: ArticleListUi,
        next: ArticleListUi,
        restoring: Boolean = false,
        atTop: Boolean = false,
        opensWithNew: Boolean = false,
    ) = ListMove.of(before, next, restoring, atTop, opensWithNew)

    private val shown = listOfDays(days[0], days[1])

    @Test
    fun `below its top the list keeps its place, whatever comes, goes or is marked`() {
        assertEquals(ListMove.KEEP, move(shown, listOfDays(days[0], days[1] + 100L)))
        assertEquals(ListMove.KEEP, move(shown, listOfDays(listOf(100L) + days[0], days[1])))
        assertEquals(ListMove.KEEP, move(shown, listOfDays(days[0].drop(1), days[1])))
        // A read mark redraws the same articles.
        assertEquals(ListMove.STAY, move(shown, listOfDays(days[0], days[1])))
    }

    @Test
    fun `at its very top the list stays there, asked to only when another day comes first`() {
        val below = listOfDays(listOf(100L) + days[0], days[1])
        val laterDay = ArticleLayout.of(days[1].map { ArticleKey(it, DAY + it) }, 2 * DAY, ZoneOffset.UTC, false)

        assertEquals(ListMove.STAY, move(shown, below, atTop = true))
        assertEquals(ListMove.TOP, move(shown.copy(layout = laterDay), shown, atTop = true))
    }

    @Test
    fun `a switch of the source, the view or the sort starts at the top`() {
        val others = listOf(
            PrefsEntity(sortOrder = SortOrder.NEWEST_FIRST),
            PrefsEntity(statusFilter = StatusFilter.READ),
            PrefsEntity(sourceFeedId = 3),
        )

        others.forEach { prefs ->
            assertEquals(ListMove.TOP, move(shown, shown.copy(prefs = prefs)))
            assertEquals(ListMove.TOP, move(shown, shown.copy(prefs = prefs, complete = false)))
        }
    }

    @Test
    fun `the first screen, and the whole list after it, move nothing, but a day that came above is shown`() {
        val firstScreen = listOfDays(days[0], complete = false)
        val later = ArticleLayout.of(days[1].map { ArticleKey(it, DAY + it) }, 2 * DAY, ZoneOffset.UTC, false)

        assertEquals(ListMove.STAY, move(ArticleListUi.EMPTY, firstScreen))
        assertEquals(ListMove.STAY, move(firstScreen, shown, atTop = true))
        assertEquals(ListMove.STAY, move(firstScreen, shown, atTop = true, opensWithNew = true))
        assertEquals(ListMove.TOP, move(firstScreen.copy(layout = later), shown, atTop = true))
    }

    @Test
    fun `opening with new articles starts at the top, but a restored place comes first`() {
        val next = listOfDays(days[0], days[1] + 100L)

        assertEquals(ListMove.TOP, move(shown, next, opensWithNew = true))
        assertEquals(ListMove.KEEP, move(ArticleListUi.EMPTY, next, restoring = true, opensWithNew = true))
        assertEquals(ListMove.STAY, move(shown, shown, opensWithNew = true))
    }

    @Test
    fun `only other articles of the same list wait for a scroll to end`() {
        val next = listOfDays(days[0], days[1] + 100L)

        assertTrue(ListMove.waits(shown, next))
        assertTrue(ListMove.waits(shown, listOfDays(days[0].drop(1), days[1])))
        assertFalse(ListMove.waits(shown, listOfDays(days[0], days[1])))
        assertFalse(ListMove.waits(shown, next.copy(prefs = PrefsEntity(sortOrder = SortOrder.NEWEST_FIRST))))
        assertFalse(ListMove.waits(listOfDays(days[0], complete = false), next))
        assertFalse(ListMove.waits(listOfDays(), next))
    }

    @Test
    fun `new is what came after the newest article seen, in either order`() {
        val oldestFirst = layoutOf(listOf(1L, 8L, 3L), listOf(4L, 9L, 7L))
        val newestFirst = layoutOf(listOf(7L, 9L, 4L), listOf(3L, 8L, 1L))

        for (layout in listOf(oldestFirst, newestFirst)) {
            assertEquals(3, NewArticles.count(layout, seenUpTo = 6))
            assertTrue(NewArticles.any(layout, seenUpTo = 6))
            assertEquals(0, NewArticles.count(layout, seenUpTo = 9))
            assertFalse(NewArticles.any(layout, seenUpTo = 9))
        }
    }

    @Test
    fun `nothing is new before the first whole list, nor in an empty one`() {
        assertEquals(0, NewArticles.count(layoutOf(days[0]), seenUpTo = null))
        assertFalse(NewArticles.any(layoutOf(days[0]), seenUpTo = null))
        assertEquals(0, NewArticles.count(ArticleLayout.EMPTY, seenUpTo = 3))
        assertFalse(NewArticles.any(ArticleLayout.EMPTY, seenUpTo = 3))
    }

    @Test
    fun `what was seen stays seen, as in a list of one source with older articles only`() {
        val notices = ReaderNotices()
        notices.seen(null)
        assertNull(notices.seenUpTo)

        notices.seen(40)
        notices.seen(12)
        notices.seen(null)
        assertEquals(40L, notices.seenUpTo)
        notices.seen(41)
        assertEquals(41L, notices.seenUpTo)
    }

    @Test
    fun `only an opening's new articles, in a list not touched since, open at the top`() {
        val list = layoutOf(days[0])
        val opening = LoadState(running = true, kind = LoadKind.OPEN, added = 1, generation = 2)
        val notices = ReaderNotices()
        assertFalse(notices.opensWithNew(opening, list))

        notices.seen(3)
        notices.touchedLoad = 1
        assertTrue(notices.opensWithNew(opening, list))
        assertFalse(notices.opensWithNew(opening.copy(kind = LoadKind.PULL), list))
        // The end of an oldest-first list was not looked at yet: what waits there came earlier.
        assertFalse(notices.opensWithNew(opening.copy(added = 0), list))

        // Touched during the load, it stays put after its end too; the next opening may move it again.
        notices.touchedLoad = 2
        assertFalse(notices.opensWithNew(opening.copy(running = false), list))
        assertTrue(notices.opensWithNew(opening.copy(generation = 3), list))

        notices.seen(5)
        assertFalse(notices.opensWithNew(opening.copy(generation = 3), list))
    }

    @Test
    fun `the anchor is the first article the stuck header leaves in sight, never the header`() {
        val stuck = header(offset = 0)
        val hidden = card(id = 7, offset = -60)
        val below = card(id = 8, offset = 42)

        assertEquals(below, ListAnchor.anchorOf(listOf(stuck, hidden, below)))
        assertNull(ListAnchor.anchorOf(listOf(stuck)))
        assertNull(ListAnchor.anchorOf(emptyList()))
    }

    @Test
    fun `a header in its own place at the top leaves its first article as the anchor`() {
        val first = card(id = 6, offset = 50)

        assertEquals(first, ListAnchor.anchorOf(listOf(header(offset = 0), first, header(offset = 300))))
    }

    @Test
    fun `a header pushed up by the next day hides what is under it, not what it has left`() {
        val pushed = header(offset = -20)
        val next = header(offset = 28)
        val first = card(id = 11, offset = 78)
        val hidden = card(id = 10, offset = -80)
        val peeking = hidden.copy(offset = -60)

        assertEquals(first, ListAnchor.anchorOf(listOf(pushed, hidden, next, first)))
        assertEquals(peeking, ListAnchor.anchorOf(listOf(pushed, peeking, next, first)))
    }

    private fun header(offset: Int) = VisibleItem(offset, size = 48, header = true, id = null)

    private fun card(id: Long, offset: Int) = VisibleItem(offset, size = 100, header = false, id = id)

    @Test
    fun `a new width brings the saved article back under the stuck header, or a day's first with its header`() {
        val layout = layoutOf(*days.toTypedArray())

        assertEquals(ListPlace(9, -48), ListAnchor.resizedPlace(layout, SavedPlace(8, DAY + 8, offset = 300), 48))
        assertEquals(ListPlace(6, 0), ListAnchor.resizedPlace(layout, SavedPlace(6, DAY + 6, offset = 300), 48))
        assertEquals(null, ListAnchor.resizedPlace(layout, SavedPlace(99, DAY + 99, offset = 0), 48))
    }

    @Test
    fun `the saved article is found past the headers, however many came above it`() {
        val saved = SavedPlace(id = 8, time = DAY + 8, offset = -48)
        val layout = layoutOf(*days.toTypedArray())
        val longer = layoutOf((10_000L until 10_150L).toList() + days[0], days[1], days[2])

        val article = ListAnchor.restoredArticle(layout, saved, newestFirst = false)
        assertEquals(7, article)
        assertEquals(9, layout.itemOf(article!!))
        assertEquals(159, longer.itemOf(ListAnchor.restoredArticle(longer, saved, newestFirst = false)!!))
    }

    @Test
    fun `when the saved article was read and swept, the next one in the order takes its place`() {
        val saved = SavedPlace(id = 8, time = DAY + 8, offset = -48)
        val swept = layoutOf(days[0], days[1].filterNot { it in 7L..9L }, days[2])

        assertEquals(6, ListAnchor.restoredArticle(swept, saved, newestFirst = false))
        assertEquals(swept.ids.indexOf(10L), ListAnchor.restoredArticle(swept, saved, newestFirst = false))
        // The whole rest of its day went: the next day's first article, under that day's header.
        val dayGone = layoutOf(days[0], days[1].take(2), days[2])
        val next = ListAnchor.restoredArticle(dayGone, saved, newestFirst = false)!!
        assertEquals(11L, dayGone.ids[next])
        assertEquals(dayGone.headerItem(2) + 1, dayGone.itemOf(next))
        // Nothing after it is left: the last article.
        val tail = layoutOf(days[0], days[1].take(2))
        assertEquals(tail.ids.lastIndex, ListAnchor.restoredArticle(tail, saved, newestFirst = false))
        assertNull(ListAnchor.restoredArticle(ArticleLayout.EMPTY, saved, newestFirst = false))
    }

    @Test
    fun `newest first, the next one in the order is the older one`() {
        val keys = days.flatMapIndexed { day, ids -> ids.map { ArticleKey(it, day * DAY + it) } }
            .filterNot { it.id == 8L }
            .reversed()
        val layout = ArticleLayout.of(keys, now = days.size * DAY, zone = ZoneOffset.UTC, archive = false)
        val saved = SavedPlace(id = 8, time = DAY + 8, offset = 0)

        assertEquals(7L, layout.ids[ListAnchor.restoredArticle(layout, saved, newestFirst = true)!!])
    }

    @Test
    fun `the same time is ordered by id, as the query orders it`() {
        val keys = listOf(ArticleKey(1, 100), ArticleKey(3, 100), ArticleKey(4, 100))
        val layout = ArticleLayout.of(keys, now = DAY, zone = ZoneOffset.UTC, archive = false)

        assertEquals(1, ListAnchor.restoredArticle(layout, SavedPlace(2, 100, 0), newestFirst = false))
    }

    @Test
    fun `a load is told once, when it ends, and offline before failures`() {
        val failed = LoadState(running = false, total = 3, done = 3, failed = 2, generation = 4)

        assertEquals(LoadNotice.Failed(2), LoadNotices.after(failed, told = 3))
        assertNull(LoadNotices.after(failed, told = 4))
        assertNull(LoadNotices.after(failed.copy(running = true), told = 3))
        assertNull(LoadNotices.after(failed.copy(failed = 0), told = 3))
        assertEquals(LoadNotice.Offline, LoadNotices.after(failed.copy(unreachable = true), told = 3))
    }

    @Test
    fun `only a pull that asked every source and brought nothing says there is nothing new`() {
        val pull = LoadState(kind = LoadKind.OPEN, pulled = true, total = 3, done = 3, generation = 4)

        assertEquals(LoadNotice.NothingNew, LoadNotices.after(pull, told = 3))
        assertNull(LoadNotices.after(pull, told = 4))
        assertNull(LoadNotices.after(pull.copy(pulled = false), told = 3))
        assertNull(LoadNotices.after(pull.copy(added = 1), told = 3))
        assertNull(LoadNotices.after(pull.copy(done = 2), told = 3))
        assertEquals(LoadNotice.Failed(1), LoadNotices.after(pull.copy(failed = 1), told = 3))
        assertEquals(LoadNotice.Offline, LoadNotices.after(pull.copy(failed = 3, unreachable = true), told = 3))
    }

    @Test
    fun `a list that goes to its top forgets the place, and what waited to be restored`() {
        val anchor = SavedAnchor()
        anchor.keep(ListKey.of(PrefsEntity()), SavedPlace(id = 42, time = 1_000, offset = -30))
        anchor.pending = true

        anchor.forget()

        assertNull(anchor.place)
        assertNull(anchor.list)
        assertFalse(anchor.pending)
    }

    @Test
    fun `the saved place keeps its list across a process death`() {
        val list = ListKey(SortOrder.NEWEST_FIRST, StatusFilter.READ, sourceFeedId = 3)
        val place = SavedPlace(id = 42, time = 1_000, offset = -30)
        val scope = SaverScope { true }

        for (key in listOf(list, ListKey.of(PrefsEntity()))) {
            val anchor = SavedAnchor().apply { keep(key, place) }
            val saved = with(SavedAnchor.SAVER) { scope.save(anchor) }!!
            val restored = SavedAnchor.SAVER.restore(saved)!!
            assertEquals(place, restored.place)
            assertEquals(key, restored.list)
            assertTrue(restored.pending)
        }
        assertNull(with(SavedAnchor.SAVER) { scope.save(SavedAnchor(place)) })
        assertNull(SavedAnchor.SAVER.restore(listOf(42L, 1_000L, -30L))!!.place)
    }

    @Test
    fun `a restore takes the first screen when the saved card is in it, else waits for the whole list`() {
        val firstScreen = listOfDays((1L..12L).toList(), complete = false)
        val whole = listOfDays((1L..50L).toList())
        val list = ListKey.of(firstScreen.prefs)
        val other = firstScreen.copy(prefs = PrefsEntity(sortOrder = SortOrder.NEWEST_FIRST))

        assertTrue(SavedAnchor(SavedPlace(5, 5, 0), pending = true, list = list).restorableFrom(firstScreen))
        assertFalse(SavedAnchor(SavedPlace(30, 30, 0), pending = true, list = list).restorableFrom(firstScreen))
        assertTrue(SavedAnchor(SavedPlace(30, 30, 0), pending = true, list = list).restorableFrom(whole))
        assertTrue(SavedAnchor(SavedPlace(30, 30, 0), pending = false, list = list).restorableFrom(firstScreen))
        // Another list has nothing to wait for.
        assertTrue(SavedAnchor(SavedPlace(30, 30, 0), pending = true, list = list).restorableFrom(other))
    }

    @Test
    fun `windows are whole chunks around the screen`() {
        assertEquals(0 until 40, ArticleWindow.around(0, 8))
        assertEquals(0 until 80, ArticleWindow.around(15, 25))
        assertEquals(40 until 120, ArticleWindow.around(70, 79))
        assertEquals(ArticleWindow.around(61, 66), ArticleWindow.around(62, 67))
    }
}
