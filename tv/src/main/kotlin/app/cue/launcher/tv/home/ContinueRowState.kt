package app.cue.launcher.tv.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.continuewatching.isHiddenBy
import app.cue.launcher.tv.continuewatching.keptKey

sealed interface ContinueRowContent {
    val keys: List<String>

    data object Loading : ContinueRowContent {
        override val keys: List<String> = emptyList()
    }

    data class Permission(val permanentlyDenied: Boolean) : ContinueRowContent {
        override val keys: List<String> = listOf(PERMISSION_KEY)
    }

    // access: Watch Next's request, a card after the titles other sources brought.
    data class Items(val items: List<ContinueItem>, val access: Permission? = null) : ContinueRowContent {
        override val keys: List<String> = items.map { it.key } + listOfNotNull(access?.let { PERMISSION_KEY })
    }

    companion object {
        const val PERMISSION_KEY = "permission"
    }
}

// A pinned-left row's memory: the key focus last stood on in it, which is also the header's anchor
// and what the hero describes. New data passes through moveKeys() while the old cards are still
// composed, so it still knows whether one of them holds focus; only then can a vanished card hand
// focus on. A Home row's filter card is never remembered (01-UX-CHOVANI.md §12): filterFocused only
// says that focus, or the header's anchor, is on it now.
@Suppress("TooManyFunctions") // one entry point per focus event of the row, its claim and its rewind
@Stable
abstract class KeyedRowState {

    val listState = LazyListState()

    var rememberedKey: String? by mutableStateOf(null)
        protected set

    var filterFocused: Boolean by mutableStateOf(false)
        private set

    var pendingFocus: PendingFocus? by mutableStateOf(null)
        protected set

    var hasFocus: Boolean = false

    // Set by every move to the row's start and kept until focus steps on to another card. In a row
    // that holdsStart a reload meanwhile keeps the row at its start, on whatever title is first now,
    // so Home and OK still pick up the last one watched when Watch Next reloads after the screen
    // comes back (01-UX-CHOVANI.md §10); any other row keeps the card focus stands on.
    var atStart: Boolean = false
        private set

    protected open val holdsStart: Boolean = false

    val filterRequester = FocusRequester()

    // The filter card in front of the cards, set by PinnedRow: it shifts the cards' list indices and
    // the column they are pinned to.
    internal var lead = RowLead.None

    abstract val cardKeys: List<String>

    private val requesters = HashMap<String, FocusRequester>()

    fun requesterFor(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun onFocused(key: String) {
        rememberedKey = key
        filterFocused = false
        if (key != cardKeys.firstOrNull()) atStart = false
    }

    fun onFilterFocused() {
        filterFocused = true
        atStart = false
    }

    // The list back at its start for focus on its way to the first card, which the filter card no
    // longer holds.
    fun scrollToStart() {
        filterFocused = false
        atStart = true
        listState.requestScrollToItem(0)
    }

    // The filter card hides once focus leaves its row for the header, so the anchor, and ↓ back from
    // there, move on to the first card.
    fun leaveFilterCard() {
        if (!filterFocused) return
        filterFocused = false
        rewind()
    }

    fun onPendingFocusHandled() {
        pendingFocus = null
    }

    // Back to the row's start, as a page's tab and Back's rewind do (01-UX-CHOVANI.md §4, §9).
    fun rewind(): FocusRequester? {
        val first = cardKeys.firstOrNull() ?: return null
        rememberedKey = first
        atStart = true
        listState.requestScrollToItem(0)
        return requesterFor(first)
    }

    fun forget() {
        rememberedKey = null
        filterFocused = false
        rewind()
    }

    // Trap: a panel opened from a card holds focus, so the row believes it has none and a card the
    // panel's action removes would hand focus nowhere. Called before such an action, it lets the
    // reconciliation below send focus to the neighbour as if it had never left.
    fun reclaimFocus() {
        hasFocus = true
    }

    // The other half of reclaimFocus, after the action. Trap: when the action changed nothing under
    // the claim — a refresh had already taken the title away — no pendingFocus follows, and a claim
    // left standing would make the next refresh pull focus back into the row. It is dropped, and
    // what it returns is where the caller sends focus: the remembered card, else the first one, else
    // away. Null while a pendingFocus is on its way.
    fun releaseClaim(): PendingFocus? {
        if (pendingFocus != null) return null
        hasFocus = false
        val keys = cardKeys
        val key = rememberedKey?.takeIf { it in keys } ?: keys.firstOrNull()
        return if (key == null) PendingFocus.Away else PendingFocus.Card(key)
    }

    // A pendingFocus whose target never took focus: the row does not hold it either, so the claim
    // goes, and a card that could not be reached hands on to where the row's away leads.
    fun onPendingFocusMissed(missed: PendingFocus) {
        hasFocus = false
        pendingFocus = if (missed is PendingFocus.Card) PendingFocus.Away else null
    }

    // Pinned-left: the card lands in the first column, after the filter card if there is one.
    protected fun scrollToCard(index: Int) {
        listState.requestScrollToItem(index + lead.items, -lead.offsetPx)
    }

    // A step toward the row's start walks off the composed cards: pinned-left disposed the previous
    // card, and the focus search would compose it inside the key's dispatch, a full remeasure per
    // card (~140 ms a step on a TV SoC, which queues held repeats into a freeze and a leap). Stepping
    // by index instead scrolls the card in through an ordinary frame and focuses it once composed.
    // A previous card still composed is left to the focus search, whose clamping at the row's start
    // is the behaviour the design asks for; the filter card is not a step back.
    internal fun stepToPrevious(): Boolean {
        if (filterFocused) return false
        val keys = cardKeys
        val index = rememberedKey?.let(keys::indexOf) ?: -1
        val offscreen = index > 0 &&
            listState.layoutInfo.visibleItemsInfo.none { it.index == index - 1 + lead.items }
        if (offscreen) {
            scrollToCard(index - 1)
            pendingFocus = PendingFocus.Card(keys[index - 1])
        }
        return offscreen
    }

    protected fun moveKeys(oldKeys: List<String>, newKeys: List<String>) {
        val previous = rememberedKey
        val start = holdsStart && atStart
        val kept = if (start) newKeys.firstOrNull() else keptKey(oldKeys, newKeys, previous)
        rememberedKey = kept
        requesters.keys.retainAll(newKeys.toSet())
        val index = newKeys.indexOf(kept)
        when {
            oldKeys == newKeys -> Unit
            start -> listState.requestScrollToItem(0)
            index >= 0 -> scrollToCard(index)
        }
        if (hasFocus && kept != previous) {
            pendingFocus = if (kept == null) PendingFocus.Away else PendingFocus.Card(kept)
        }
        // An emptied row leaves composition without reporting the focus it lost; a stale flag would
        // make the next data pull focus back from wherever it went.
        if (kept == null) hasFocus = false
    }

    // Another filter is another row, which starts at its first card, as the prototype's setFilter
    // does; focus in the row follows it there unless it is on the filter card, which stays put.
    protected fun refilter(oldKeys: List<String>, newKeys: List<String>) {
        val first = newKeys.firstOrNull()
        rememberedKey = first
        listState.requestScrollToItem(0)
        moveKeys(oldKeys, newKeys)
        if (hasFocus && !filterFocused && first != null) pendingFocus = PendingFocus.Card(first)
    }
}

internal data class RowLead(val items: Int, val offsetPx: Int) {
    companion object {
        val None = RowLead(0, 0)
    }
}

// The Continue row: Watch Next and YouTube less what was hidden here, through the session's filter.
@Stable
class ContinueRowState : KeyedRowState() {

    override val holdsStart: Boolean = true

    var content: ContinueRowContent by mutableStateOf(ContinueRowContent.Loading)
        private set

    var filter: ContinueFilter by mutableStateOf(ContinueFilter.All)
        private set

    // The titles the filter chooses from: all of them but the hidden ones.
    var unfiltered: List<ContinueItem> by mutableStateOf(emptyList())
        private set

    // The filter panel's lines over unfiltered, derived with it rather than on every read.
    var filterOptions: List<FilterOption<ContinueFilter>> by mutableStateOf(continueFilterOptions(emptyList()))
        private set

    private var source: ContinueState = ContinueState.Loading
    private var shownOnHome = true
    private var permanentlyDenied = false
    private var storedHidden: Map<String, Long> = emptyMap()
    private val hiddenNow = HashMap<String, Long>()

    override val cardKeys: List<String> get() = (content as? ContinueRowContent.Items)?.keys.orEmpty()

    val rememberedItem: ContinueItem?
        get() = (content as? ContinueRowContent.Items)?.items?.firstOrNull { it.key == rememberedKey }

    val hasCards: Boolean get() = cardKeys.isNotEmpty()

    // hidden maps a hidden title's key to its last engagement when it was hidden.
    fun accept(state: ContinueState, permanentlyDenied: Boolean, hidden: Map<String, Long> = storedHidden) {
        source = state
        this.permanentlyDenied = permanentlyDenied
        storedHidden = hidden
        val oldKeys = content.keys
        derive()
        moveKeys(oldKeys, content.keys)
    }

    // A row a scene hides holds nothing, so it hands focus on like a row that emptied.
    fun showOnHome(shown: Boolean) {
        if (shown == shownOnHome) return
        shownOnHome = shown
        val oldKeys = content.keys
        derive(rebase = false)
        moveKeys(oldKeys, content.keys)
    }

    // Hidden at once, before the store has it, so the card leaves in the same frame as the panel.
    fun hide(key: String) {
        val item = (source as? ContinueState.Items)?.items?.firstOrNull { it.key == key }
        if (item != null) hiddenNow[key] = item.lastEngagementMillis
        accept(source, permanentlyDenied)
    }

    fun applyFilter(next: ContinueFilter) {
        if (next == filter) return
        val oldKeys = content.keys
        filter = next
        derive(rebase = false)
        refilter(oldKeys, content.keys)
    }

    // A filter whose last title went away would leave a row with nothing to focus and no filter card
    // to clear it from, so it falls back to all titles. Another filter over the same titles (rebase
    // false) keeps what was derived from them.
    private fun derive(rebase: Boolean = true) {
        val derived = when (val state = source) {
            ContinueState.Loading -> ContinueRowContent.Loading
            ContinueState.NeedsPermission -> ContinueRowContent.Permission(permanentlyDenied)
            is ContinueState.Items -> {
                if (rebase) {
                    unfiltered = state.items.filterNot { it.isHiddenBy(storedHidden) || it.isHiddenBy(hiddenNow) }
                    filterOptions = continueFilterOptions(unfiltered)
                }
                val visible = unfiltered
                if (visible.none(filter::matches)) filter = ContinueFilter.All
                val access = ContinueRowContent.Permission(permanentlyDenied).takeIf { state.access }
                if (visible.isEmpty() && access != null) {
                    access
                } else {
                    ContinueRowContent.Items(visible.filter(filter::matches), access)
                }
            }
        }
        content = if (shownOnHome) derived else ContinueRowContent.Items(emptyList())
    }
}

sealed interface PendingFocus {
    data class Card(val key: String) : PendingFocus

    // The row emptied under focus, which goes to where the row's ↑ leads.
    data object Away : PendingFocus
}
