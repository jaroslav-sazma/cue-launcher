package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.db.PrefsEntity
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.db.StatusFilter
import app.cue.launcher.data.reader.load.LoadState

// Every list starts at its top and runs down; the sort only turns the order over. A new list goes to its
// top when it is another list, or when opensWithNew: the reader was opened, the list was not touched
// since, and the opening's load brought new articles. Otherwise it never moves by itself: at its
// very top it stays there, elsewhere the article in sight stays where it is.
enum class ListMove {
    STAY,
    TOP,
    KEEP,
    ;

    companion object {
        fun of(
            before: ArticleListUi,
            next: ArticleListUi,
            restoring: Boolean,
            atTop: Boolean,
            opensWithNew: Boolean,
        ): ListMove = when {
            restoring -> KEEP
            !before.loaded -> STAY
            before.key != next.key -> TOP
            before.ids.contentEquals(next.ids) -> STAY
            // The lazy list keeps its first item by its key, so another day above it has to be asked for.
            atTop -> if (firstDay(before) == firstDay(next)) STAY else TOP
            opensWithNew -> TOP
            else -> KEEP
        }

        // Whether next has to wait for the list to rest. A requested scroll stops a fling and takes a held
        // card from under the finger; without other articles in the list there is nothing to ask for.
        fun waits(before: ArticleListUi, next: ArticleListUi): Boolean =
            before.complete && before.ids.isNotEmpty() && before.key == next.key &&
                !before.ids.contentEquals(next.ids)

        private fun firstDay(list: ArticleListUi) = list.layout.days.firstOrNull()?.date
    }
}

// The list keeps its place itself: the lazy list's own key lookup searches only a window around the old
// position, so a batch of more than a hundred above the first card would lose it. The anchor is always
// an article, never a day's header: the first one the stuck header leaves in sight, kept at its own
// offset.
object ListAnchor {

    fun anchorOf(visible: List<VisibleItem>): VisibleItem? {
        val stuck = visible.filter { it.header }.minByOrNull { it.offset }?.takeIf { it.offset <= 0 }
        val below = stuck?.let { it.offset + it.size } ?: Int.MIN_VALUE
        val articles = visible.filter { it.id != null }.sortedBy { it.offset }
        return articles.firstOrNull { it.offset + it.size > below } ?: articles.firstOrNull()
    }

    // The saved article may be gone (read and swept, or pushed out by the limit): the first one at or
    // after its place in the order stands in for it.
    fun restoredArticle(layout: ArticleLayout, saved: SavedPlace, newestFirst: Boolean): Int? {
        val ids = layout.ids
        if (ids.isEmpty()) return null
        val after = layout.indexOf(saved.id).takeIf { it >= 0 } ?: ids.indices.firstOrNull { article ->
            val time = layout.timeOf(article)
            val id = ids[article]
            if (newestFirst) {
                time < saved.time || (time == saved.time && id < saved.id)
            } else {
                time > saved.time || (time == saved.time && id > saved.id)
            }
        }
        return after ?: ids.lastIndex
    }

    // Trap: a new width (a rotation) keeps the lazy list's first item and its offset in pixels while the
    // cards change height with the width, so a card half under the stuck header slides out of sight. The
    // article the place was saved at goes back whole instead: a day's first one with its header, any
    // other just under the stuck header.
    fun resizedPlace(layout: ArticleLayout, saved: SavedPlace, stuckHeader: Int): ListPlace? {
        val article = layout.indexOf(saved.id).takeIf { it >= 0 } ?: return null
        val day = layout.dayOf(article)
        return if (article == layout.dayStart(day)) {
            ListPlace(layout.headerItem(day), 0)
        } else {
            ListPlace(layout.itemOf(article), -stuckHeader)
        }
    }
}

// What makes one list another: a switch of it starts at the top, and a saved place belongs to it.
data class ListKey(val sortOrder: SortOrder, val statusFilter: StatusFilter, val sourceFeedId: Long?) {

    companion object {
        fun of(prefs: PrefsEntity): ListKey = ListKey(prefs.sortOrder, prefs.statusFilter, prefs.sourceFeedId)
    }
}

data class SavedPlace(val id: Long, val time: Long, val offset: Int)

// The id is an article's, null for a day's header and the rest.
data class VisibleItem(val offset: Int, val size: Int, val header: Boolean, val id: Long?)

data class ListPlace(val item: Int, val offset: Int)

// New is what came after seenUpTo (ReaderNotices): ids only rise. Without it no whole list has come yet,
// and nothing is new.
object NewArticles {

    fun any(layout: ArticleLayout, seenUpTo: Long?): Boolean {
        val newest = layout.newestId ?: return false
        return seenUpTo != null && newest > seenUpTo
    }

    fun count(layout: ArticleLayout, seenUpTo: Long?): Int =
        if (seenUpTo != null && any(layout, seenUpTo)) layout.ids.count { it > seenUpTo } else 0
}

sealed interface LoadNotice {

    data object Offline : LoadNotice

    data class Failed(val count: Int) : LoadNotice

    data object NothingNew : LoadNotice
}

// Each load is told once, and only once it has ended. That there is nothing new answers a pull alone,
// and only one that asked every source it was to ask.
object LoadNotices {

    fun after(state: LoadState, told: Int): LoadNotice? = when {
        state.running || state.generation <= told -> null
        state.unreachable -> LoadNotice.Offline
        state.failed > 0 -> LoadNotice.Failed(state.failed)
        state.pulled && state.added == 0 && state.done == state.total -> LoadNotice.NothingNew
        else -> null
    }
}
