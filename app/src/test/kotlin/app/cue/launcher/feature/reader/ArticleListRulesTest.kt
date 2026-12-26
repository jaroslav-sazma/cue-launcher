package app.cue.launcher.feature.reader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import app.cue.launcher.data.reader.db.ArticleKey
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalTime
import java.time.ZoneOffset

class ArticleListRulesTest {

    private companion object {
        const val DAY = 86_400_000L
    }

    private val before = (1L..50L).toList()

    // One day, in the given order.
    private fun flat(ids: List<Long>): ArticleLayout =
        ArticleLayout.of(ids.map { ArticleKey(it, 0) }, now = DAY, zone = ZoneOffset.UTC, archive = false)

    @Test
    fun `articles added below the first visible card leave its index alone`() {
        val after = before.take(30) + (1000L..1010L) + before.drop(30)

        assertNull(ListAnchor.indexAfter(flat(before), flat(after), anchor = 10))
    }

    @Test
    fun `articles added above the first visible card move it down by as many`() {
        val after = (1000L..1004L).toList() + before

        assertEquals(15, ListAnchor.indexAfter(flat(before), flat(after), anchor = 10))
    }

    @Test
    fun `articles added both above and below count only those above`() {
        val after = listOf(1000L, 1001L) + before.take(20) + listOf(2000L) + before.drop(20)

        assertEquals(12, ListAnchor.indexAfter(flat(before), flat(after), anchor = 10))
    }

    @Test
    fun `a batch of more than a hundred above keeps the card, beyond the lazy list's own window`() {
        val batch = (10_000L until 10_150L).toList()
        val after = batch + before

        assertEquals(165, ListAnchor.indexAfter(flat(before), flat(after), anchor = 15))
    }

    @Test
    fun `when the first visible card goes, the next one still there takes its place`() {
        val after = before.filterNot { it in 11L..13L }

        // Card 11 sat at index 10; 14 is the next survivor, now at index 10 too.
        assertNull(ListAnchor.indexAfter(flat(before), flat(after), anchor = 10))
        val shifted = listOf(999L) + after
        assertEquals(11, ListAnchor.indexAfter(flat(before), flat(shifted), anchor = 10))
    }

    @Test
    fun `with every card below gone the nearest one above is kept`() {
        val after = listOf(500L) + before.take(5)

        assertEquals(5, ListAnchor.indexAfter(flat(before), flat(after), anchor = 20))
    }

    @Test
    fun `an empty list before has no anchor`() {
        assertNull(ListAnchor.indexAfter(flat(emptyList()), flat(before), anchor = 0))
    }

    // Three days of five: [h0, 1..5, h1, 6..10, h2, 11..15]. Article 8 (index 7) is item 9.
    private val days = listOf((1L..5L).toList(), (6L..10L).toList(), (11L..15L).toList())

    private val anchored = ListPlace(item = 9, offset = -40)

    @Test
    fun `the anchor is the first article the stuck header leaves in sight, never the header`() {
        val stuck = VisibleItem(index = 6, offset = 0, size = 48, header = true, article = false)
        val hidden = VisibleItem(index = 8, offset = -60, size = 100, header = false, article = true)
        val below = VisibleItem(index = 9, offset = 42, size = 100, header = false, article = true)

        assertEquals(ListPlace(9, -42), ListAnchor.placeOf(listOf(stuck, hidden, below)))
    }

    @Test
    fun `a header in its own place at the top leaves its first article as the anchor`() {
        val header = VisibleItem(index = 6, offset = 0, size = 48, header = true, article = false)
        val first = VisibleItem(index = 7, offset = 50, size = 100, header = false, article = true)
        val next = VisibleItem(index = 12, offset = 300, size = 48, header = true, article = false)

        assertEquals(ListPlace(7, -50), ListAnchor.placeOf(listOf(header, first, next)))
    }

    @Test
    fun `a header pushed up by the next day hides what is under it, not what it has left`() {
        val pushed = VisibleItem(index = 6, offset = -20, size = 48, header = true, article = false)
        val next = VisibleItem(index = 12, offset = 28, size = 48, header = true, article = false)
        val first = VisibleItem(index = 13, offset = 78, size = 100, header = false, article = true)
        val hidden = VisibleItem(index = 11, offset = -80, size = 100, header = false, article = true)
        val peeking = hidden.copy(offset = -60)

        assertEquals(ListPlace(13, -78), ListAnchor.placeOf(listOf(pushed, hidden, next, first)))
        assertEquals(ListPlace(11, 60), ListAnchor.placeOf(listOf(pushed, peeking, next, first)))
    }

    @Test
    fun `the window starts at the first article on screen, not at the start of the stuck header's day`() {
        val layout = layoutOf(*days.toTypedArray())
        val stuck = VisibleItem(index = 6, offset = 0, size = 48, header = true, article = false)
        val visible = listOf(
            stuck,
            VisibleItem(index = 10, offset = -60, size = 100, header = false, article = true),
            VisibleItem(index = 11, offset = 42, size = 100, header = false, article = true),
            VisibleItem(index = 12, offset = 150, size = 48, header = true, article = false),
            VisibleItem(index = 13, offset = 200, size = 100, header = false, article = true),
        )

        assertEquals(8 to 10, ListWindow.of(layout, visible))
        // A header in its own place below the top starts its day's articles.
        val inPlace = listOf(
            VisibleItem(index = 12, offset = 10, size = 48, header = true, article = false),
            VisibleItem(index = 13, offset = 60, size = 100, header = false, article = true),
        )
        assertEquals(10 to 10, ListWindow.of(layout, inPlace))
        assertNull(ListWindow.of(layout, emptyList()))
    }

    @Test
    fun `at the end of a long day the window stays at the end of it`() {
        val long = (100L until 400L).toList()
        val layout = layoutOf(days[0], long)
        // Day 1's header is item 6 and its articles items 7 to 306; the last ones are on screen.
        val stuck = VisibleItem(index = 6, offset = 0, size = 48, header = true, article = false)
        val visible = listOf(stuck) + (300..306).map {
            VisibleItem(it, offset = (it - 300) * 100 - 30, size = 100, header = false, article = true)
        }

        val (first, last) = ListWindow.of(layout, visible)!!

        assertEquals(298 to 304, first to last)
        assertEquals(240 until 360, ArticleWindow.around(first, last))
    }

    @Test
    fun `the pill measures against the anchor, so an article under the stuck header counts as above`() {
        val layout = layoutOf(*days.toTypedArray())
        val visible = listOf(
            VisibleItem(index = 6, offset = 0, size = 48, header = true, article = false),
            VisibleItem(index = 10, offset = -60, size = 100, header = false, article = true),
            VisibleItem(index = 11, offset = 42, size = 100, header = false, article = true),
        )

        assertEquals(NewArticlesPlace.ABOVE, NewArticlesPlace.of(target = 8, layout = layout, visible = visible))
        assertEquals(NewArticlesPlace.BELOW, NewArticlesPlace.of(target = 9, layout = layout, visible = visible))
        assertEquals(NewArticlesPlace.BELOW, NewArticlesPlace.of(target = 12, layout = layout, visible = visible))
        assertEquals(NewArticlesPlace.ABOVE, NewArticlesPlace.of(target = 4, layout = layout, visible = visible))
    }

    @Test
    fun `the pill's tap brings a day's first article with its header, any other under the stuck one`() {
        val layout = layoutOf(*days.toTypedArray())

        assertEquals(ListPlace(12, 0), ListAnchor.scrollTargetOf(layout, article = 10, stuckHeader = 48))
        assertEquals(ListPlace(10, -48), ListAnchor.scrollTargetOf(layout, article = 8, stuckHeader = 48))
        assertEquals(ListPlace(0, 0), ListAnchor.scrollTargetOf(layout, article = 0, stuckHeader = 48))
    }

    @Test
    fun `a new width brings the saved article back under the stuck header, or a day's first with its header`() {
        val layout = layoutOf(*days.toTypedArray())

        assertEquals(ListPlace(9, -48), ListAnchor.resizedPlace(layout, SavedPlace(8, DAY + 8, offset = 300), 48))
        assertEquals(ListPlace(6, 0), ListAnchor.resizedPlace(layout, SavedPlace(6, DAY + 6, offset = 300), 48))
        assertEquals(null, ListAnchor.resizedPlace(layout, SavedPlace(99, DAY + 99, offset = 0), 48))
    }

    @Test
    fun `a new process finds the saved article and maps it to its item past the headers`() {
        val layout = layoutOf(*days.toTypedArray())
        val saved = SavedPlace(id = 8, publishedAt = DAY + 8, offset = -48)

        val article = ListAnchor.restoredArticle(layout, saved, newestFirst = false)

        assertEquals(7, article)
        assertEquals(9, layout.itemOf(article!!))
    }

    @Test
    fun `when the saved article was read and swept, the next one in the order takes its place`() {
        val saved = SavedPlace(id = 8, publishedAt = DAY + 8, offset = -48)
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
        val saved = SavedPlace(id = 8, publishedAt = DAY + 8, offset = 0)

        assertEquals(7L, layout.ids[ListAnchor.restoredArticle(layout, saved, newestFirst = true)!!])
    }

    @Test
    fun `the same time is ordered by id, as the query orders it`() {
        val keys = listOf(ArticleKey(1, 100), ArticleKey(3, 100), ArticleKey(4, 100))
        val layout = ArticleLayout.of(keys, now = DAY, zone = ZoneOffset.UTC, archive = false)

        assertEquals(1, ListAnchor.restoredArticle(layout, SavedPlace(2, 100, 0), newestFirst = false))
    }

    @Test
    fun `from the first screen to the whole list the anchor keeps its item`() {
        val whole = layoutOf(*days.toTypedArray())
        // The first screen is the start of the whole list, here twelve articles: its last day is cut.
        val firstScreen = layoutOf(days[0], days[1], days[2].take(2))

        assertNull(ListAnchor.itemAfter(firstScreen, whole, anchored))
        assertNull(ListAnchor.itemAfter(firstScreen, whole, ListPlace(item = 14, offset = 0)))
        assertEquals(whole.ids[whole.articleAt(14)!!], firstScreen.ids[firstScreen.articleAt(14)!!])
    }

    @Test
    fun `with headers, articles added below the anchor leave its item alone`() {
        val after = layoutOf(days[0], days[1].take(3) + listOf(100L, 101L) + days[1].drop(3), days[2])

        assertNull(ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `with headers, articles added above the anchor in its own day move it down by as many`() {
        val after = layoutOf(days[0], listOf(100L, 101L) + days[1], days[2])

        assertEquals(11, ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `with headers, articles added around the anchor count only those above`() {
        val after = layoutOf(listOf(100L) + days[0], days[1].take(2) + listOf(101L) + days[1].drop(2), days[2] + 102L)

        assertEquals(11, ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `with headers, a batch of more than a hundred above keeps the anchor`() {
        val after = layoutOf((10_000L until 10_150L).toList() + days[0], days[1], days[2])

        assertEquals(159, ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `a new day above the anchor moves it by its articles and its header`() {
        val after = layoutOf(listOf(100L, 101L, 102L), days[0], days[1], days[2])

        assertEquals(13, ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `a new day below the anchor leaves it alone`() {
        val after = layoutOf(days[0], days[1], days[2], listOf(100L, 101L))

        assertNull(ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `a day gone above the anchor moves it up by its articles and its header`() {
        val after = layoutOf(days[1], days[2])

        assertEquals(3, ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `when the anchor's whole day goes, the first article below it takes its place`() {
        val after = layoutOf(days[0], days[2])

        // Article 11 heads the last day, which now follows the first: item 7.
        assertEquals(7, ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), after, anchored))
    }

    @Test
    fun `a header is no anchor to move`() {
        assertNull(ListAnchor.itemAfter(layoutOf(*days.toTypedArray()), layoutOf(days[2]), ListPlace(6, 0)))
    }

    @Test
    fun `the pill counts what a load added and is not seen, in the list's order`() {
        val ids = listOf(1L, 8L, 3L, 4L, 9L, 7L)
        val added = setOf(7L, 8L, 9L)
        var pill = NewArticles().onLoad(generation = 3, minId = ids.min(), before = 6)

        assertEquals(listOf(8L, 9L, 7L), pill.pending(ids::indexOf, added))

        pill = pill.onSeen(listOf(1L, 8L, 3L), added)
        assertEquals(listOf(9L, 7L), pill.pending(ids::indexOf, added))

        assertTrue(pill.dismiss().pending(ids::indexOf, added).isEmpty())
        assertEquals(listOf(9L), pill.pending(listOf(1L, 9L)::indexOf, added))
    }

    @Test
    fun `a load the screen saw before its list came, as after a process died, is decided by that list`() {
        val ids = listOf(1L, 2L, 3L, 7L, 8L)
        val added = setOf(7L, 8L)
        val undecided = NewArticles().onLoad(generation = 1, minId = null, before = 6)

        assertTrue(undecided.pending(ids::indexOf, added).isEmpty())
        assertEquals(listOf(7L, 8L), undecided.onList(ids.min()).pending(ids::indexOf, added))
        // Decided once: a later list does not change it, and a list of only the load's own is no count.
        assertEquals(listOf(7L, 8L), undecided.onList(ids.min()).onList(7L).pending(ids::indexOf, added))
        assertTrue(undecided.onList(7L).onList(1L).pending(ids::indexOf, added).isEmpty())
        assertEquals(undecided, undecided.onList(null))
    }

    @Test
    fun `newest first, a load at the top of the list puts the new articles above it`() {
        val added = (1000L..1004L).toList()
        val after = added + before
        val firstVisible = ListAnchor.indexAfter(flat(before), flat(after), anchor = 0) ?: 0
        val pending = NewArticles().onLoad(1, after.min(), before = before.max()).pending(after::indexOf, added.toSet())

        assertEquals(NewArticlesPlace.ABOVE, NewArticlesPlace.of(after.indexOf(pending.first()), firstVisible))
    }

    @Test
    fun `oldest first, the new articles come below the first visible card`() {
        val added = (1000L..1004L).toList()
        val after = before + added
        val firstVisible = ListAnchor.indexAfter(flat(before), flat(after), anchor = 20) ?: 20
        val pending = NewArticles().onLoad(1, after.min(), before = before.max()).pending(after::indexOf, added.toSet())

        assertEquals(NewArticlesPlace.BELOW, NewArticlesPlace.of(after.indexOf(pending.first()), firstVisible))
    }

    @Test
    fun `the pill points at the first new article, wherever the others are`() {
        assertEquals(NewArticlesPlace.ABOVE, NewArticlesPlace.of(target = 0, firstVisible = 1))
        assertEquals(NewArticlesPlace.BELOW, NewArticlesPlace.of(target = 31, firstVisible = 30))
        assertEquals(NewArticlesPlace.BELOW, NewArticlesPlace.of(target = 30, firstVisible = 30))
    }

    @Test
    fun `a load into an empty list shows no pill, and the next load starts afresh`() {
        val ids = listOf(1L, 2L)
        val empty = NewArticles().onLoad(generation = 1, minId = null, before = 0)
        assertTrue(empty.pending(ids::indexOf, setOf(1L, 2L)).isEmpty())
        assertTrue(empty.onList(ids.min()).pending(ids::indexOf, setOf(1L, 2L)).isEmpty())

        val dismissed = NewArticles().onLoad(1, ids.min(), before = 1).dismiss()
        assertTrue(dismissed.onLoad(1, ids.min(), before = 1).pending(ids::indexOf, setOf(2L)).isEmpty())
        assertEquals(listOf(2L), dismissed.onLoad(2, ids.min(), before = 1).pending(ids::indexOf, setOf(2L)))
    }

    @Test
    fun `a list that holds only what the load added, noticed late, shows no pill either`() {
        // The screen came back, or the first articles were already in, when the load was first noticed.
        val ids = (1L..97L).toList()
        val first = NewArticles().onLoad(generation = 1, minId = ids.min(), before = 0)

        assertTrue(first.pending(ids::indexOf, ids.toSet()).isEmpty())
        // Its own visible articles change nothing: nothing was there before them to have seen.
        assertTrue(first.onSeen(ids.take(5), ids.toSet()).pending(ids::indexOf, ids.toSet()).isEmpty())
        val longer = ids + 98L
        val next = first.onLoad(generation = 2, minId = longer.min(), before = 97)
        assertEquals(listOf(98L), next.pending(longer::indexOf, setOf(98L)))
    }

    @Test
    fun `the list before the load decides, though the first feed's articles show before the load names them`() {
        // Up to 100 were read and are in the archive, not in this list; the load's first feed wrote 101 to 110.
        val firstFeed = (101L..110L).toList()
        val intoEmpty = NewArticles().onLoad(generation = 1, minId = firstFeed.min(), before = 100)
        assertTrue(intoEmpty.pending(firstFeed::indexOf, firstFeed.toSet()).isEmpty())

        val ids = listOf(5L) + firstFeed
        val counting = NewArticles().onLoad(generation = 1, minId = ids.min(), before = 100)
        assertTrue(counting.pending(ids::indexOf, emptySet()).isEmpty())
        assertEquals(firstFeed, counting.pending(ids::indexOf, firstFeed.toSet()))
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
    fun `the pull's indicator waits fifteen seconds at most`() {
        assertEquals(RefreshIndicator.MAX_MILLIS, RefreshIndicator.remaining(startedAt = 1000, now = 1000))
        assertEquals(5_000, RefreshIndicator.remaining(startedAt = 0, now = 10_000))
        assertEquals(0, RefreshIndicator.remaining(startedAt = 0, now = 60_000))
    }

    // Each group is one day, the days a day apart in the list's order.
    private fun layoutOf(vararg groups: List<Long>): ArticleLayout {
        val keys = groups.flatMapIndexed { day, ids -> ids.map { ArticleKey(it, day * DAY + it) } }
        return ArticleLayout.of(keys, now = groups.size * DAY, zone = ZoneOffset.UTC, archive = false)
    }

    @Test
    fun `any switch of lists forgets the place, back from Read today too`() {
        val unread = PrefsEntity()
        val read = PrefsEntity(statusFilter = StatusFilter.READ)
        val anchor = SavedAnchor()
        anchor.keep(ListKey.of(unread), SavedPlace(id = 42, publishedAt = 1_000, offset = -30))

        anchor.listChanged()
        assertNull(anchor.place)
        // An empty Read today records no place, so nothing of the unread list is left to restore.
        anchor.listChanged()
        assertNull(anchor.place)
        assertFalse(anchor.pending)

        anchor.keep(ListKey.of(read), SavedPlace(id = 7, publishedAt = 10, offset = 0))
        anchor.pending = true
        anchor.listChanged()
        assertFalse(anchor.pending)
        val back = ArticleListUi.EMPTY.copy(prefs = unread, layout = layoutOf(listOf(7L)), loaded = true)
        assertNull(anchor.restore(back))
    }

    @Test
    fun `a saved place is restored only into the list it was saved in`() {
        val unread = PrefsEntity()
        val list = ArticleListUi.EMPTY.copy(prefs = unread, layout = layoutOf((1L..12L).toList()), loaded = true)
        val other = list.copy(prefs = unread.copy(sortOrder = SortOrder.NEWEST_FIRST))

        val key = ListKey.of(unread)
        assertEquals(ListPlace(5, -30), SavedAnchor(SavedPlace(5, 5, -30), pending = true, list = key).restore(list))
        val stale = SavedAnchor(SavedPlace(30, 30, -30), pending = true, list = key)
        assertTrue(stale.restorableFrom(other))
        assertNull(stale.restore(other))
        assertFalse(stale.pending)
    }

    @Test
    fun `the saved place keeps its list across a process death`() {
        val list = ListKey(SortOrder.NEWEST_FIRST, StatusFilter.READ, sourceFeedId = 3)
        val place = SavedPlace(id = 42, publishedAt = 1_000, offset = -30)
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
        val firstScreen = ArticleListUi.EMPTY.copy(layout = layoutOf((1L..12L).toList()), loaded = true)
        val whole = firstScreen.copy(layout = layoutOf((1L..50L).toList()), complete = true)
        val list = ListKey.of(firstScreen.prefs)

        assertTrue(SavedAnchor(SavedPlace(5, 5, 0), pending = true, list = list).restorableFrom(firstScreen))
        assertFalse(SavedAnchor(SavedPlace(30, 30, 0), pending = true, list = list).restorableFrom(firstScreen))
        assertTrue(SavedAnchor(SavedPlace(30, 30, 0), pending = true, list = list).restorableFrom(whole))
        assertTrue(SavedAnchor(SavedPlace(30, 30, 0), pending = false, list = list).restorableFrom(firstScreen))
    }

    @Test
    fun `a restore pins its card up to and with the list that brings the card, and a switch ends it`() {
        val list = ArticleListUi.EMPTY.copy(layout = layoutOf((1L..50L).toList()), loaded = true, complete = true)
        val card = ArticleCardUi(30, "Title", null, null, null, 1, "Source", "S", LocalTime.NOON, read = false)
        val anchor = SavedAnchor()

        val shown = listOf<Any>("day-0", 29L, 30L, 31L)
        assertFalse(anchor.pinsRestored(list, shown))
        anchor.settling = 30
        assertTrue(anchor.pinsRestored(list, null))
        assertTrue(anchor.pinsRestored(list, shown))
        assertTrue(anchor.pinsRestored(list.copy(cards = mapOf(30L to card)), shown))
        assertFalse(anchor.pinsRestored(list.copy(cards = mapOf(30L to card)), shown))

        anchor.settling = 30
        anchor.listChanged()
        assertFalse(anchor.pinsRestored(list, shown))
    }

    @Test
    fun `a restored card the user scrolled out of sight is pinned no longer`() {
        val list = ArticleListUi.EMPTY.copy(layout = layoutOf((1L..50L).toList()), loaded = true, complete = true)
        val anchor = SavedAnchor()
        anchor.settling = 30

        assertTrue(anchor.pinsRestored(list, listOf<Any>(30L, 31L)))
        assertFalse(anchor.pinsRestored(list, listOf<Any>(40L, 41L)))
        assertNull(anchor.settling)
        assertFalse(anchor.pinsRestored(list, listOf<Any>(30L, 31L)))
    }

    @Test
    fun `a list that comes during a fling leaves the scroll alone, but a restore and a switch place it`() {
        fun of(restoring: Boolean, switched: Boolean, scrolling: Boolean) =
            ListFollow.of(restoring, switched, scrolling, LoadTop.NONE, held = false)

        assertEquals(ListFollow.ANCHOR, of(restoring = false, switched = false, scrolling = false))
        assertEquals(ListFollow.NONE, of(restoring = false, switched = false, scrolling = true))
        assertEquals(ListFollow.RESTORE, of(restoring = true, switched = false, scrolling = true))
        assertEquals(ListFollow.TOP, of(restoring = true, switched = true, scrolling = false))
        assertEquals(ListFollow.TOP, of(restoring = false, switched = true, scrolling = true))
    }

    @Test
    fun `a load's new articles take the list to its top, after a scroll's end and over a restore`() {
        fun of(restoring: Boolean = false, scrolling: Boolean = false, top: LoadTop) =
            ListFollow.of(restoring, switched = false, scrolling = scrolling, top = top, held = false)

        assertEquals(ListFollow.TOP, of(top = LoadTop.BRINGS))
        assertEquals(ListFollow.TOP, of(restoring = true, top = LoadTop.BRINGS))
        assertEquals(ListFollow.NONE, of(scrolling = true, top = LoadTop.BRINGS))
        assertEquals(ListFollow.RESTORE, of(restoring = true, scrolling = true, top = LoadTop.BRINGS))
        assertEquals(ListFollow.TOP, of(top = LoadTop.STAYS))
        assertEquals(ListFollow.RESTORE, of(restoring = true, top = LoadTop.STAYS))
        assertEquals(ListFollow.NONE, of(scrolling = true, top = LoadTop.STAYS))
        assertEquals(ListFollow.ANCHOR, of(top = LoadTop.NONE))
    }

    @Test
    fun `a card held by a swipe or its menu keeps the list in place until it is let go`() {
        fun of(top: LoadTop, scrolling: Boolean = false, switched: Boolean = false) =
            ListFollow.of(restoring = false, switched = switched, scrolling = scrolling, top = top, held = true)

        assertEquals(ListFollow.WAIT, of(LoadTop.BRINGS))
        assertEquals(ListFollow.WAIT, of(LoadTop.STAYS))
        assertEquals(ListFollow.ANCHOR, of(LoadTop.NONE))
        assertEquals(ListFollow.NONE, of(LoadTop.BRINGS, scrolling = true))
        assertEquals(ListFollow.TOP, of(LoadTop.BRINGS, switched = true))
    }

    @Test
    fun `the load that took the list to its top is told once per process, not while it waits`() {
        val notices = ReaderNotices()
        val load = mutableStateOf(LoadState(running = true, added = setOf(30L), before = 50, generation = 4))
        val tops = LoadTops(load, notices)
        val list = flat(before)
        fun follow(atTop: Boolean = false, scrolling: Boolean = false, held: Boolean = false) =
            tops.follow(list, atTop) { ListFollow.of(restoring = false, switched = false, scrolling, it, held) }

        assertEquals(ListFollow.WAIT, follow(held = true))
        assertEquals(ListFollow.NONE, follow(scrolling = true))
        assertEquals(0, notices.toppedLoad)
        assertEquals(ListFollow.TOP, follow())
        assertEquals(4, notices.toppedLoad)
        assertEquals(ListFollow.ANCHOR, follow())
        assertEquals(ListFollow.TOP, follow(atTop = true))
        assertFalse(tops.brought(list))

        // At rest, a list that came during a scroll takes the next load's articles to the top once.
        load.value = LoadState(running = false, added = setOf(31L), before = 50, generation = 5)
        assertTrue(tops.brought(list))
        assertEquals(5, notices.toppedLoad)
        assertFalse(tops.brought(list))
        // A rebuilt activity shares the process's notices.
        assertFalse(LoadTops(load, notices).brought(list))
        assertFalse(LoadTops(mutableStateOf(LoadState(added = setOf(1000L), generation = 6)), notices).brought(list))
    }

    @Test
    fun `the very top is item 0 at offset 0, or a requested top not yet measured`() {
        assertTrue(ListTop.at(pending = null, first = ListPlace(0, 0)))
        assertFalse(ListTop.at(pending = null, first = ListPlace(0, 12)))
        assertFalse(ListTop.at(pending = null, first = ListPlace(1, 0)))
        assertTrue(ListTop.at(pending = ListTop.PLACE, first = ListPlace(7, 30)))
        assertFalse(ListTop.at(pending = ListPlace(5, 0), first = ListPlace(0, 0)))
    }

    @Test
    fun `a list at its top whose first item stays first is left to the lazy list, any other goes up`() {
        val before = layoutOf(*days.toTypedArray())
        val under = layoutOf(listOf(1000L, 1001L) + days[0], days[1], days[2])
        val atEnd = layoutOf(days[0], days[1], days[2] + 1000L)
        fun keysAt(day: Int, ids: List<Long>) = ids.map { ArticleKey(it, day * DAY + it) }
        val later = ArticleLayout.of(keysAt(1, days[1]) + keysAt(2, days[2]), 3 * DAY, ZoneOffset.UTC, archive = false)
        val newDay = ArticleLayout.of(
            keysAt(0, listOf(1000L)) + keysAt(1, days[1]) + keysAt(2, days[2]),
            3 * DAY,
            ZoneOffset.UTC,
            archive = false,
        )

        assertNull(ListTop.scrollTo(before, under, pending = null, first = ListPlace(0, 0)))
        assertNull(ListTop.scrollTo(before, atEnd, pending = null, first = ListPlace(0, 0)))
        assertNull(ListTop.scrollTo(atEnd, atEnd, pending = null, first = ListPlace(0, 0)))
        // A day that comes above the first header pushes it down by its key.
        assertEquals(ListTop.PLACE, ListTop.scrollTo(later, newDay, pending = null, first = ListPlace(0, 0)))
        assertEquals(ListTop.PLACE, ListTop.scrollTo(before, under, pending = null, first = ListPlace(0, 12)))
        assertEquals(ListTop.PLACE, ListTop.scrollTo(before, under, pending = null, first = ListPlace(4, 0)))
        assertNull(ListTop.scrollTo(before, newDay, pending = ListTop.PLACE, first = ListPlace(9, 30)))
        // Trap: another requested scroll not yet measured leads below the top, however the lazy list stands.
        val elsewhere = ListPlace(5, -20)
        assertEquals(ListTop.PLACE, ListTop.scrollTo(before, under, pending = elsewhere, first = ListPlace(0, 0)))
    }

    @Test
    fun `the anchor's article is followed, else the place is kept only while the restored card is pinned`() {
        val list = flat(before)
        val place = ListPlace(item = 11, offset = -5)

        assertEquals(ListPlace(12, -5), ListFollow.anchored(list, flat(listOf(1000L) + before), place) { false })
        assertEquals(place, ListFollow.anchored(list, list, place) { true })
        assertNull(ListFollow.anchored(list, list, place) { false })
    }

    @Test
    fun `the first list of a load that holds its new articles brings the list to its top, once`() {
        val list = flat(before)
        val load = LoadState(running = true, added = setOf(30L, 1000L), before = 50, generation = 4)

        assertEquals(LoadTop.BRINGS, LoadTop.of(load, topped = 3, layout = list, atTop = false))
        assertEquals(LoadTop.BRINGS, LoadTop.of(load.copy(running = false), topped = 0, layout = list, atTop = true))
        // Once it did, a later list of the same load does not again, wherever the user scrolled.
        assertEquals(LoadTop.NONE, LoadTop.of(load, topped = 4, layout = list, atTop = false))
        // New articles of another source, or a load that only took read ones away, keep the place.
        assertEquals(LoadTop.NONE, LoadTop.of(load.copy(added = setOf(1000L)), topped = 3, layout = list, atTop = true))
        assertEquals(LoadTop.NONE, LoadTop.of(load.copy(added = emptySet()), topped = 3, layout = list, atTop = true))
    }

    @Test
    fun `while the load that took the list to its top goes on, a list still there stays there`() {
        val list = flat(before)
        val load = LoadState(running = true, added = setOf(30L), before = 50, generation = 4)

        assertEquals(LoadTop.STAYS, LoadTop.of(load, topped = 4, layout = list, atTop = true))
        // Its last batch may come after it ended.
        assertEquals(LoadTop.STAYS, LoadTop.of(load.copy(running = false), topped = 4, layout = list, atTop = true))
        assertEquals(LoadTop.NONE, LoadTop.of(load.copy(added = emptySet()), topped = 4, layout = list, atTop = false))
        // Before any load did, the top is no different from any other place.
        assertEquals(LoadTop.NONE, LoadTop.of(LoadState(), topped = 0, layout = list, atTop = true))
        // A load that took the list nowhere leaves the top to the anchor, as an older one's would.
        assertEquals(LoadTop.NONE, LoadTop.of(load.copy(added = emptySet(), generation = 5), 4, list, atTop = true))
    }

    @Test
    fun `during a fling a batch within the lazy list's reach is left to it, a farther one is placed`() {
        val long = (1L..300L).toList()
        // The first item is article 150, the anchor the one under it.
        val place = ListPlace(item = 151, offset = 40)
        fun after(batch: Int) = flat((10_000L until 10_000L + batch).toList() + long)

        assertNull(ListFollow.whileScrolling(flat(long), after(50), place, first = 150, requested = false))
        assertNull(ListFollow.whileScrolling(flat(long), after(90), place, first = 150, requested = false))
        assertEquals(
            ListPlace(item = 271, offset = 40),
            ListFollow.whileScrolling(flat(long), after(120), place, first = 150, requested = false),
        )
        // Articles below the screen move nothing.
        val below = flat(long + (10_000L until 10_200L))
        assertNull(ListFollow.whileScrolling(flat(long), below, place, first = 150, requested = false))
    }

    @Test
    fun `during a fling articles that come under a day's header that is the first item are placed`() {
        // [h0, 1..5, h1, 6..10, h2, 11..15]: the header of the second day is the first item, article 6 the anchor.
        val before = layoutOf(*days.toTypedArray())
        val place = ListPlace(item = 7, offset = -30)
        val under = layoutOf(days[0], listOf(1000L, 1001L) + days[1], days[2])
        val above = layoutOf(days[0] + listOf(1000L, 1001L), days[1], days[2])

        assertEquals(ListPlace(9, -30), ListFollow.whileScrolling(before, under, place, first = 6, requested = false))
        // Above the header the lazy list moves the header and the anchor alike.
        assertNull(ListFollow.whileScrolling(before, above, place, first = 6, requested = false))
        // A requested scroll not yet measured goes by its index, so any move asks again.
        assertEquals(ListPlace(9, -30), ListFollow.whileScrolling(before, above, place, first = 6, requested = true))
        assertNull(ListFollow.whileScrolling(before, before, place, first = 6, requested = true))
    }

    @Test
    fun `the lazy list's first item is followed by its key, an article's or a day's`() {
        val before = layoutOf(*days.toTypedArray())
        val shifted = layoutOf(listOf(1000L) + days[0], days[1], days[2])

        assertEquals(8, ListAnchor.keptItem(before, shifted, item = 7))
        assertEquals(7, ListAnchor.keptItem(before, shifted, item = 6))
        assertNull(ListAnchor.keptItem(before, layoutOf(days[0], days[1].drop(1), days[2]), item = 7))
        assertNull(ListAnchor.keptItem(before, layoutOf(days[0]), item = 6))
        assertNull(ListAnchor.keptItem(before, shifted, item = before.itemCount))
    }

    @Test
    fun `a measure that shows none of the cards in sight before lost the key`() {
        assertTrue(ListAnchor.lost(setOf(1L, 2L, 3L), listOf(200L, 201L)))
        assertFalse(ListAnchor.lost(setOf(1L, 2L, 3L), listOf(3L, 4L)))
        assertFalse(ListAnchor.lost(setOf(1L, 2L, 3L), emptyList()))
        assertFalse(ListAnchor.lost(emptySet(), listOf(200L)))
    }

    @Test
    fun `windows are whole chunks around the screen`() {
        assertEquals(0 until 40, ArticleWindow.around(0, 8))
        assertEquals(0 until 80, ArticleWindow.around(15, 25))
        assertEquals(40 until 120, ArticleWindow.around(70, 79))
        assertEquals(ArticleWindow.around(61, 66), ArticleWindow.around(62, 67))
    }
}
