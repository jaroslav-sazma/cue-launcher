package app.cue.launcher.feature.reader

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadState
import kotlin.math.abs

// The list keeps its place itself, in both orders: articles may come in anywhere, and the lazy
// list's own key lookup searches only a window around the old position, so a batch of more than a
// hundred above the first card would lose it. The anchor is always an article, never a day's header:
// the first one the stuck header leaves in sight, kept at its own offset.
object ListAnchor {

    // Null when the article keeps its index.
    fun indexAfter(before: ArticleLayout, after: ArticleLayout, anchor: Int): Int? =
        targetOf(before, after, anchor)?.takeIf { it != anchor }

    // The anchor's item in the new layout, or null when it keeps its item: a day that comes or goes
    // above it moves it as surely as articles do.
    fun itemAfter(before: ArticleLayout, after: ArticleLayout, place: ListPlace): Int? =
        before.articleAt(place.item)
            ?.let { targetOf(before, after, it) }
            ?.let(after::itemOf)
            ?.takeIf { it != place.item }

    fun placeOf(visible: List<VisibleItem>): ListPlace? {
        val stuck = visible.filter { it.header }.minByOrNull { it.offset }?.takeIf { it.offset <= 0 }
        val below = stuck?.let { it.offset + it.size } ?: Int.MIN_VALUE
        val articles = visible.filter { it.article }.sortedBy { it.offset }
        val anchor = articles.firstOrNull { it.offset + it.size > below } ?: articles.firstOrNull() ?: return null
        return ListPlace(anchor.index, -anchor.offset)
    }

    // A new process sweeps what was read, so the saved article may be gone: the first one at or after
    // its place in the order stands in for it, as when it goes while the list is shown.
    fun restoredArticle(layout: ArticleLayout, saved: SavedPlace, newestFirst: Boolean): Int? {
        val ids = layout.ids
        if (ids.isEmpty()) return null
        val after = layout.indexOf(saved.id).takeIf { it >= 0 } ?: ids.indices.firstOrNull { article ->
            val time = layout.publishedAt(article)
            val id = ids[article]
            if (newestFirst) {
                time < saved.publishedAt || (time == saved.publishedAt && id < saved.id)
            } else {
                time > saved.publishedAt || (time == saved.publishedAt && id > saved.id)
            }
        }
        return after ?: ids.lastIndex
    }

    // A day's first article goes there with its header; any other stops just under the stuck header.
    fun scrollTargetOf(layout: ArticleLayout, article: Int, stuckHeader: Int): ListPlace {
        val day = layout.dayOf(article)
        return if (article == layout.dayStart(day)) {
            ListPlace(layout.headerItem(day), 0)
        } else {
            ListPlace(layout.itemOf(article), -stuckHeader)
        }
    }

    // Trap: a new width (a rotation) keeps the lazy list's first item and its offset in pixels while the
    // cards change height with the width, so a card half under the stuck header slides out of sight. The
    // article the place was saved at goes back under the header, whole, instead.
    fun resizedPlace(layout: ArticleLayout, saved: SavedPlace, stuckHeader: Int): ListPlace? =
        layout.indexOf(saved.id).takeIf { it >= 0 }?.let { scrollTargetOf(layout, it, stuckHeader) }

    // Where the lazy list's own lookup takes its first item, an article or a day's header, by its key;
    // null when the key is gone, and the lazy list keeps the index.
    fun keptItem(before: ArticleLayout, after: ArticleLayout, item: Int): Int? {
        if (item !in 0 until before.itemCount) return null
        val article = before.articleAt(item)
        return if (article != null) {
            after.indexOf(before.ids[article]).takeIf { it >= 0 }?.let(after::itemOf)
        } else {
            val date = before.days[before.dayOf(before.articleFrom(item))].date
            after.days.indexOfFirst { it.date == date }.takeIf { it >= 0 }?.let(after::headerItem)
        }
    }

    // After a measure of the new list, none of the cards in sight before is in sight any more: the
    // lazy list lost its first item's key and kept the index, a jump no fling's frame makes.
    fun lost(before: Set<Long>, shown: List<Long>): Boolean =
        before.isNotEmpty() && shown.isNotEmpty() && shown.none { it in before }

    private fun targetOf(before: ArticleLayout, after: ArticleLayout, anchor: Int): Int? {
        val key = before.ids.getOrNull(anchor)?.takeIf { after.ids.isNotEmpty() } ?: return null
        return after.indexOf(key).takeIf { it >= 0 } ?: survivorOf(before.ids, after, anchor)
    }

    // The card at the top went (archived, or pushed out by the limit): the next one below it that is
    // still there takes its place, or else the nearest above it.
    private fun survivorOf(before: LongArray, after: ArticleLayout, gone: Int): Int =
        ((gone + 1 until before.size).asSequence() + (gone - 1 downTo 0).asSequence())
            .map { after.indexOf(before[it]) }
            .firstOrNull { it >= 0 } ?: 0
}

// WAIT anchors the list and takes it to its top once the card a finger or a menu holds is let go.
enum class ListFollow {
    RESTORE,
    TOP,
    WAIT,
    ANCHOR,
    NONE,
    ;

    companion object {
        // Trap: a requested scroll stops a fling and resets the cards' item animations, so a list that
        // comes while a finger or a fling moves the list leaves it to the lazy list's own keys wherever
        // they hold (whileScrolling); a switch of lists, which starts at the top, and a restore place
        // it. A load's new articles wait for the scroll's end instead, and win over a restore; a card
        // being swiped or holding its menu (held) would leave the screen under the finger, so they wait
        // for it too.
        fun of(restoring: Boolean, switched: Boolean, scrolling: Boolean, top: LoadTop, held: Boolean): ListFollow {
            val toTop = if (held) WAIT else TOP
            return when {
                switched -> TOP
                scrolling -> if (restoring) RESTORE else NONE
                top == LoadTop.BRINGS -> toTop
                restoring -> RESTORE
                top == LoadTop.STAYS -> toTop
                else -> ANCHOR
            }
        }

        // Trap: the lazy list moves its first item by the item's key, which it looks for only near the
        // old index (foundation 1.13.1: a window of 30 and 100 more on each side), and keeps the index
        // when the key is not there. Where that would move the anchor otherwise than the new list does,
        // a batch far above it or articles coming in under a day's header that is the first item, the
        // place is asked for: the fling stops, but the content stays still. A requested scroll not yet
        // measured goes by its index, not by a key, so then any move of the anchor asks again.
        fun whileScrolling(
            before: ArticleLayout,
            after: ArticleLayout,
            place: ListPlace,
            first: Int,
            requested: Boolean,
        ): ListPlace? {
            val moved = ListAnchor.itemAfter(before, after, place) ?: place.item
            val kept = if (requested) {
                0
            } else {
                ListAnchor.keptItem(before, after, first)?.minus(first)?.takeIf { abs(it) <= KEY_WINDOW } ?: 0
            }
            return ListPlace(moved, place.offset).takeIf { kept != moved - place.item }
        }

        // Where the anchor's article goes, or the place as it is while pinned holds, else null.
        fun anchored(before: ArticleLayout, after: ArticleLayout, place: ListPlace, pinned: () -> Boolean): ListPlace? =
            ListAnchor.itemAfter(before, after, place)?.let { ListPlace(it, place.offset) } ?: place.takeIf { pinned() }

        // Below the lazy list's smallest reach, which is 100 items.
        const val KEY_WINDOW = 90
    }
}

// The list keeps its place until a load brings articles into it: once per load, the first list that
// holds any of the load's new ones starts at its very top, in either order, and from then until the
// next load a list still at the very top stays there, as its last batch may come after it has ended;
// nothing else puts articles above the top. A load that only takes read articles away keeps the place.
// topped is the last load that took the list to its top, 0 for none.
enum class LoadTop {
    BRINGS,
    STAYS,
    NONE,
    ;

    companion object {
        fun of(load: LoadState, topped: Int, layout: ArticleLayout, atTop: Boolean): LoadTop = when {
            load.generation > topped && load.added.any { it in layout } -> BRINGS
            topped > 0 && load.generation == topped && atTop -> STAYS
            else -> NONE
        }
    }
}

// The load that last took the list to its top is the process's, so a rebuilt activity does not again.
internal class LoadTops(private val load: State<LoadState>, private val notices: ReaderNotices) {

    fun follow(next: ArticleLayout, atTop: Boolean, decide: (LoadTop) -> ListFollow): ListFollow {
        val load = load.value
        val top = LoadTop.of(load, notices.toppedLoad, next, atTop)
        val follow = decide(top)
        if (follow == ListFollow.TOP && top == LoadTop.BRINGS) notices.toppedLoad = load.generation
        return follow
    }

    // True once per load, for a list that holds its new articles and was not taken to its top yet.
    fun brought(layout: ArticleLayout): Boolean {
        val load = load.value
        val brings = LoadTop.of(load, notices.toppedLoad, layout, atTop = false) == LoadTop.BRINGS
        if (brings) notices.toppedLoad = load.generation
        return brings
    }
}

// The very top is item 0 at offset 0. A requested scroll not yet measured goes by its index, so while
// one is pending the list is where it leads.
object ListTop {

    val PLACE = ListPlace(0, 0)

    // first is the lazy list's first item with its offset.
    fun at(pending: ListPlace?, first: ListPlace): Boolean = (pending ?: first) == PLACE

    // Null when the list gets to its very top by itself: a requested top not yet measured, or a list at
    // its top whose first item the lazy list keeps first by its key, so the cards coming in under it keep
    // their animations. Any other requested scroll not yet measured would lead elsewhere, so the top is
    // asked for over it. first is the lazy list's, in the layout from.
    fun scrollTo(from: ArticleLayout, next: ArticleLayout, pending: ListPlace?, first: ListPlace): ListPlace? {
        val kept = if (pending != null) {
            pending == PLACE
        } else {
            first.offset == 0 && ListAnchor.keptItem(from, next, first.item) == 0
        }
        return PLACE.takeUnless { kept }
    }
}

// What makes one list another: a switch of it starts at the top, and a saved place belongs to it.
data class ListKey(val sortOrder: SortOrder, val statusFilter: StatusFilter, val sourceFeedId: Long?) {

    companion object {
        fun of(prefs: PrefsEntity): ListKey = ListKey(prefs.sortOrder, prefs.statusFilter, prefs.sourceFeedId)
    }
}

// The window is of articles, not of the list's items. The stuck header comes first among what the
// lazy list laid out, but its day may have begun far above, so the window starts at the first item in
// its own place.
object ListWindow {

    fun of(layout: ArticleLayout, visible: List<VisibleItem>): Pair<Int, Int>? {
        val first = visible.filter { !it.header || it.offset > 0 }.minByOrNull { it.offset } ?: return null
        return layout.articleFrom(first.index) to layout.articleFrom(visible.maxOf { it.index })
    }
}

data class SavedPlace(val id: Long, val publishedAt: Long, val offset: Int)

data class VisibleItem(val index: Int, val offset: Int, val size: Int, val header: Boolean, val article: Boolean)

data class ListPlace(val item: Int, val offset: Int)

// A load into an empty list counts nothing: everything in it is new. Whether it was empty is told by
// the articles that were there before the load began, not by when the load was first noticed: a
// screen that comes back after the load, or a list that already shows the first feed's articles before
// the load's state names them, holds nothing older. Before the list has come, as on the start after a
// process died, nothing is decided yet: the first list that comes decides.
@Immutable
data class NewArticles(
    val generation: Int = -1,
    val before: Long = 0,
    val counting: Boolean? = null,
    val seen: Set<Long> = emptySet(),
    val dismissed: Boolean = false,
) {

    // minId is the list's lowest id, null for an empty list.
    fun onLoad(generation: Int, minId: Long?, before: Long): NewArticles = if (generation == this.generation) {
        this
    } else {
        NewArticles(generation, before).onList(minId)
    }

    fun onList(minId: Long?): NewArticles =
        if (counting != null || minId == null) this else copy(counting = minId <= before)

    fun onSeen(visible: Collection<Long>, added: Set<Long>): NewArticles {
        val fresh = visible.filter { it in added && it !in seen }
        return if (fresh.isEmpty()) this else copy(seen = seen + fresh)
    }

    fun dismiss(): NewArticles = copy(dismissed = true)

    // In the list's order, so a tap goes to the first of them; positionOf is -1 for one not in the list.
    fun pending(positionOf: (Long) -> Int, added: Set<Long>): List<Long> = if (counting != true || dismissed) {
        emptyList()
    } else {
        added.filter { it !in seen && positionOf(it) >= 0 }.sortedBy(positionOf)
    }
}

// Where the pill's tap goes, against the list as the anchor left it: a card in view counts as seen.
enum class NewArticlesPlace {
    ABOVE,
    BELOW,
    ;

    companion object {
        fun of(target: Int, firstVisible: Int): NewArticlesPlace = if (target < firstVisible) ABOVE else BELOW

        // Against the anchor, not the article hidden under the stuck header.
        fun of(target: Int, layout: ArticleLayout, visible: List<VisibleItem>): NewArticlesPlace =
            of(target, ListAnchor.placeOf(visible)?.item?.let(layout::articleAt) ?: 0)
    }
}

sealed interface LoadNotice {

    data object Offline : LoadNotice

    data class Failed(val count: Int) : LoadNotice
}

// Each load is told once, and only once it has ended.
object LoadNotices {

    fun after(state: LoadState, told: Int): LoadNotice? = when {
        state.running || state.generation <= told -> null
        state.unreachable -> LoadNotice.Offline
        state.failed > 0 -> LoadNotice.Failed(state.failed)
        else -> null
    }
}

// The pull's indicator shows while a load that fetches anything runs, and no longer than this: what has
// not come by then goes on quietly, the articles arriving as they come.
object RefreshIndicator {

    const val MAX_MILLIS = 15_000L

    fun remaining(startedAt: Long, now: Long): Long = (MAX_MILLIS - (now - startedAt)).coerceIn(0, MAX_MILLIS)
}
