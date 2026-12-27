package app.cue.launcher.feature.reader

import android.content.Context
import androidx.compose.runtime.Stable
import app.cue.launcher.R
import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.SiteData
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.tabs.TabAdd
import app.cue.launcher.data.reader.tabs.TabEdit
import app.cue.launcher.data.reader.tabs.TabMove
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.system.reader.ReaderWebViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SiteDataNote { CLEARS, SHARED, KEPT }

// What an edit leaves of the old address: its page's WebView, its icon and perhaps its website's data.
// A new name alone leaves nothing.
data class EditLeftovers(val page: WebTarget, val address: String, val others: List<String>) {

    companion object {

        fun of(id: Long, result: TabEdit?): EditLeftovers? {
            val edited = (result as? TabEdit.Edited)?.takeIf { it.readdressed } ?: return null
            val others = edited.tabs.filter { it.id != id }.map { it.url }
            return EditLeftovers(WebTarget(id, edited.before.url), edited.after.url, others)
        }
    }
}

sealed interface TabNotice {

    data class Problem(val problem: ReaderAddressProblem) : TabNotice

    data object Known : TabNotice

    data object Full : TabNotice
}

// A removal and an edit run in the process's scope, on the main thread that WebView's calls need, so
// their website's data is cleared even if the sheet is closed or the activity rebuilt meanwhile, and
// only once the tab's WebView is gone, so no page of it is left to write any.
@Stable
@Suppress("TooManyFunctions", "LongParameterList")
class TabsController(
    private val graph: ReaderGraph,
    private val web: WebTabController?,
    private val opener: ArticleOpener?,
    private val flash: FlashState,
    private val scope: CoroutineScope,
    private val context: Context,
    private val selection: TabSelection,
) : TabBarActions {

    override fun onArticles() = selection.articles()

    override fun onTab(tab: WebTabUi) {
        if (selection.selected() == tab.id) web?.home() else selection.select(tab.id)
    }

    override fun onAdd() = selection.adding()

    override fun onReload(tab: WebTabUi) {
        if (selection.selected() == tab.id) web?.reload() else selection.select(tab.id)
    }

    override fun onOpenInBrowser(tab: WebTabUi) {
        openInBrowser(if (selection.selected() == tab.id) web?.address() ?: tab.url else tab.url)
    }

    override fun onEdit(tab: WebTabUi) = selection.editing(tab.id)

    override fun onMove(tab: WebTabUi, move: TabMove) {
        scope.launch { flash.write { graph.tabs.move(tab.id, move) } }
    }

    override fun onRemove(tab: WebTabUi) = selection.removing(tab.id)

    fun openInBrowser(url: String) {
        if (opener?.openInBrowser(url) == false) flash.show(R.string.reader_no_browser, error = true)
    }

    suspend fun add(input: String): TabAdd? {
        val result = flash.write { graph.tabs.add(input) } ?: return null
        when (result) {
            is TabAdd.Added -> selection.select(result.id)
            is TabAdd.Known -> selection.select(result.id)
            TabAdd.Full, is TabAdd.Invalid -> Unit
        }
        return result
    }

    suspend fun edit(id: Long, name: String, input: String): TabEdit? = graph.scope.async(Dispatchers.Main) {
        val result = flash.write { graph.tabs.edit(id, name, input) }
        val left = EditLeftovers.of(id, result)
        if (left != null) {
            graph.siteIcons.renew(IconOwner.Tab(id))
            dropSite(left.page) {
                SiteData.clearsOnEdit(left.page.url, left.address, left.others, graph.http::registrableDomain)
            }
        }
        result
    }.await()

    fun remove(id: Long) {
        if (selection.selected() == id) selection.articles()
        graph.scope.launch(Dispatchers.Main) {
            val removal = flash.write { graph.tabs.remove(id) } ?: return@launch
            dropSite(WebTarget(id, removal.removed.url)) {
                SiteData.clearsSite(removal.removed.url, removal.rest.map { it.url }, graph.http::registrableDomain)
            }
        }
    }

    private suspend fun dropSite(page: WebTarget, clears: () -> Boolean) {
        web?.forget(page)
        if (withContext(Dispatchers.Default) { clears() }) ReaderWebViews.clearSite(context, page.url)
    }

    suspend fun removalNote(id: Long): SiteDataNote {
        val tabs = graph.tabs.all()
        val tab = tabs.firstOrNull { it.id == id } ?: return SiteDataNote.CLEARS
        val shared = withContext(Dispatchers.Default) {
            !SiteData.clearsSite(tab.url, tabs.filter { it.id != id }.map { it.url }, graph.http::registrableDomain)
        }
        return when {
            shared -> SiteDataNote.SHARED
            !ReaderWebViews.deletesSites(context) -> SiteDataNote.KEPT
            else -> SiteDataNote.CLEARS
        }
    }

    fun clearAll() {
        ReaderWebViews.clearAll(context) { flash.show(R.string.reader_site_data_cleared) }
    }
}

interface TabSelection {

    fun selected(): Long?

    fun select(id: Long)

    fun articles()

    fun adding()

    fun editing(id: Long)

    fun removing(id: Long)
}
