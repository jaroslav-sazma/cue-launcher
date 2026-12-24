package app.cue.launcher.data.reader.tabs

import app.cue.launcher.data.reader.ReaderAddress
import app.cue.launcher.data.reader.ReaderAddressProblem
import app.cue.launcher.data.reader.ReaderAddressResult
import app.cue.launcher.data.reader.ReaderLimits
import app.cue.launcher.data.reader.ReaderUrls
import app.cue.launcher.data.reader.db.ReaderTabDao
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.data.reader.load.ReaderTransactions
import app.cue.launcher.data.reader.text.ownName
import app.cue.launcher.data.reader.text.withoutHalfPair
import kotlinx.coroutines.flow.Flow

enum class TabMove { LEFT, RIGHT }

object TabRules {

    const val MAX_TABS = ReaderLimits.MAX_TABS

    const val NAME_MAX = ReaderLimits.TITLE_MAX

    fun canAdd(count: Int): Boolean = count < MAX_TABS

    // The order of the website tabs only: Articles is always first and never moves, so the first
    // website tab does not move left and the last one does not move right.
    fun moved(order: List<Long>, id: Long, move: TabMove): List<Long>? {
        val index = order.indexOf(id)
        val target = when (move) {
            TabMove.LEFT -> index - 1
            TabMove.RIGHT -> index + 1
        }
        if (index < 0 || target !in order.indices) return null
        return order.toMutableList().apply {
            this[index] = order[target]
            this[target] = id
        }
    }

    // The same rule as a source's address: https only, http becomes https, no user name or password.
    fun addressOf(input: String): String? = ReaderUrls.source(input)?.toString()

    fun problemOf(input: String): ReaderAddressProblem =
        (ReaderAddress.normalize(input) as? ReaderAddressResult.Invalid)?.problem ?: ReaderAddressProblem.HOST

    fun nameOf(input: String?): String? = ownName(input)

    fun fieldOf(input: String): String = withoutHalfPair(input.take(NAME_MAX))
}

sealed interface TabAdd {

    data class Added(val id: Long) : TabAdd

    data class Known(val id: Long) : TabAdd

    data object Full : TabAdd

    data class Invalid(val problem: ReaderAddressProblem) : TabAdd
}

sealed interface TabEdit {

    data class Edited(val before: TabEntity, val after: TabEntity, val tabs: List<TabEntity>) : TabEdit {
        val readdressed: Boolean get() = before.url != after.url
    }

    data object Unchanged : TabEdit

    data object Known : TabEdit

    data object Missing : TabEdit

    data class Invalid(val problem: ReaderAddressProblem) : TabEdit
}

data class TabRemoval(val removed: TabEntity, val rest: List<TabEntity>)

class ReaderTabs(private val dao: ReaderTabDao, private val transactions: ReaderTransactions) {

    val tabs: Flow<List<TabEntity>> = dao.observeTabs()

    suspend fun all(): List<TabEntity> = dao.tabs()

    suspend fun add(input: String): TabAdd {
        val url = TabRules.addressOf(input) ?: return TabAdd.Invalid(TabRules.problemOf(input))
        return transactions.run {
            val known = dao.tabByUrl(url)
            when {
                known != null -> TabAdd.Known(known.id)
                !TabRules.canAdd(dao.tabCount()) -> TabAdd.Full
                else -> TabAdd.Added(dao.insertTab(TabEntity(url = url, position = dao.nextTabPosition())))
            }
        }
    }

    // The icon and the page's title go with the old address, so both are read from the new page; the
    // user's own name stays.
    suspend fun edit(id: Long, name: String?, input: String): TabEdit {
        val url = TabRules.addressOf(input) ?: return TabEdit.Invalid(TabRules.problemOf(input))
        val custom = TabRules.nameOf(name)
        return transactions.run {
            val before = dao.tab(id)
            val known = dao.tabByUrl(url)
            when {
                before == null -> TabEdit.Missing
                known != null && known.id != id -> TabEdit.Known
                before.url == url && before.name == custom -> TabEdit.Unchanged
                else -> {
                    val readdressed = before.url != url
                    if (readdressed) {
                        dao.readdressTab(id, url)
                        dao.deleteTabIcon(id)
                    }
                    if (before.name != custom) dao.renameTab(id, custom)
                    val after = if (readdressed) before.copy(url = url, title = null) else before
                    TabEdit.Edited(before, after.copy(name = custom), dao.tabs())
                }
            }
        }
    }

    suspend fun move(id: Long, move: TabMove): Boolean = transactions.run {
        val order = TabRules.moved(dao.tabs().map { it.id }, id, move)
        order?.forEachIndexed { position, tab -> dao.setTabPosition(tab, position) }
        order != null
    }

    suspend fun remove(id: Long): TabRemoval? = transactions.run {
        val removed = dao.tab(id)
        if (removed != null) dao.deleteTab(id)
        removed?.let { TabRemoval(it, dao.tabs()) }
    }
}
