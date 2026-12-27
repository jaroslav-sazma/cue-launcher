package app.cue.launcher.feature.reader

import android.content.res.Resources
import androidx.compose.runtime.Stable
import app.cue.launcher.R
import app.cue.launcher.data.reader.ReaderRepository
import app.cue.launcher.data.reader.db.SortOrder
import app.cue.launcher.data.reader.load.LoadKind
import app.cue.launcher.designsystem.Flash
import app.cue.launcher.designsystem.FlashState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

interface ArticleActions {

    fun open(card: ArticleCardUi)

    fun toggleRead(card: ArticleCardUi)

    fun share(card: ArticleCardUi)

    fun copyLink(card: ArticleCardUi)

    fun openInBrowser(card: ArticleCardUi)
}

// The article is marked read before it opens, so the list is right when the reader comes back.
@Stable
@Suppress("TooManyFunctions")
class ArticlesController(
    private val graph: ReaderGraph,
    private val opener: ArticleOpener?,
    private val flash: FlashState,
    private val scope: CoroutineScope,
    private val resources: Resources,
) : ArticleActions {

    private val repository: ReaderRepository get() = graph.repository

    override fun open(card: ArticleCardUi) {
        val link = card.link ?: return
        if (opener?.claim() == false) return
        touched()
        scope.launch {
            flash.write { repository.markRead(card.id) }
            if (opener?.open(link) == false) flash.show(R.string.reader_no_browser, error = true)
        }
    }

    // Only Read lets go of the card, so only there is Undo offered: in the list the same swipe takes it back.
    override fun toggleRead(card: ArticleCardUi) {
        touched()
        val leaves = ArticlesView.of(graph.articles.ui.value.prefs).isArchive
        scope.launch {
            val toggle = flash.write { repository.toggleRead(card.id) } ?: return@launch
            if (leaves) offerUndo(resources.getString(R.string.reader_marked_unread)) { repository.undo(toggle) }
        }
    }

    override fun share(card: ArticleCardUi) {
        card.link?.let { opener?.share(it, card.title) }
    }

    override fun copyLink(card: ArticleCardUi) {
        card.link?.let { opener?.copy(it, card.title) }
    }

    override fun openInBrowser(card: ArticleCardUi) {
        val link = card.link ?: return
        if (opener?.openInBrowser(link) == false) flash.show(R.string.reader_no_browser, error = true)
    }

    // Every unread article the source filter shows, not only the part of the list read in so far.
    fun markAll(feedId: Long?) {
        scope.launch {
            val batch = flash.write { repository.markAllRead(feedId) } ?: return@launch
            if (batch.count > 0) {
                val message = resources.getQuantityString(R.plurals.reader_marked_all, batch.count, batch.count)
                offerUndo(message) { repository.undo(batch) }
            }
        }
    }

    fun markDay(feedId: Long?, day: DayHeader) {
        touched()
        scope.launch {
            val batch = flash.write { repository.markDayRead(feedId, day.from, day.to) } ?: return@launch
            if (batch.count > 0) offerUndo(resources.getString(R.string.reader_day_marked)) { repository.undo(batch) }
        }
    }

    fun setView(view: ArticlesView) = write { repository.setStatusFilter(view.status) }

    fun setSource(feedId: Long?) = write { repository.setSourceFilter(feedId) }

    fun toggleSort(current: SortOrder) = write {
        val oldest = current == SortOrder.OLDEST_FIRST
        repository.setSortOrder(if (oldest) SortOrder.NEWEST_FIRST else SortOrder.OLDEST_FIRST)
    }

    fun refresh(): Boolean = graph.session.load(LoadKind.PULL)

    fun pulledMeanwhile() = graph.loader.pulledMeanwhile()

    // At the tap: the write, and the article opening over the list, take long enough for a load's
    // articles to come in between.
    private fun touched() {
        graph.notices.touchedLoad = graph.loader.state.value.generation
    }

    private fun offerUndo(message: String, undo: suspend () -> Unit) {
        flash.show(Flash(message, action = resources.getString(R.string.reader_undo))) { acted ->
            if (acted) write(undo)
        }
    }

    private fun write(block: suspend () -> Unit) {
        scope.launch { flash.write(block = block) }
    }
}
