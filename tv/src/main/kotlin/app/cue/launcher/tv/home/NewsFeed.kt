package app.cue.launcher.tv.home

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cue.launcher.tv.news.GenreChoice
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.discoverRowsOf
import app.cue.launcher.tv.news.effectiveGenre
import app.cue.launcher.tv.news.genreChoicesOf
import app.cue.launcher.tv.news.inGenre

// What the News cache and the profile's store say: the titles the screen may show, the default genre
// chosen in the settings (null until one is), whether the profile is a child's, the hidden titles,
// and the genre the scene in force puts over the default, if it does.
@Immutable
data class NewsInput(
    val items: List<NewsItem> = emptyList(),
    val storedGenre: String? = null,
    val kid: Boolean = false,
    val hidden: Set<String> = emptySet(),
    val sceneGenre: String? = null,
)

// The titles behind Home's News row and Discover, less the hidden ones, and the genre the row shows:
// the row's own choice over the profile's default (01-UX-CHOVANI.md §5.3, §5.4). Everything is
// derived here at once, so a choice made in the filter panel refilters the row in the same frame.
@Stable
internal class NewsFeed(private val row: NewsRowState, private val discover: DiscoverState) {

    var genres by mutableStateOf(NewsGenres())
        private set

    // Null follows the default genre, see appliedGenre.
    var choice: String? by mutableStateOf(null)
        private set

    var visible: List<NewsItem> by mutableStateOf(emptyList())
        private set

    // The filter panel's lines, derived with the titles rather than on every read.
    var options: List<FilterOption<String>> by mutableStateOf(newsFilterOptions(0, emptyList(), null))
        private set

    private var input = NewsInput()
    private var shownOnHome = true
    private val hiddenNow = HashSet<String>()
    private var choices: List<GenreChoice> = emptyList()
    private var present: Set<String> = emptySet()
    private var default: String? = null
    private var baseDefault: String? = null

    // A choice other than the default tints the filter card and is what Back clears.
    val active: Boolean get() = genres.applied != genres.default

    val sceneGenre: String? get() = input.sceneGenre

    fun accept(next: NewsInput) {
        input = next
        rebase()
        apply()
    }

    // Home's row only; Discover keeps every title.
    fun showOnHome(shown: Boolean) {
        if (shown == shownOnHome) return
        shownOnHome = shown
        apply()
    }

    // Another genre filters the same titles again; what was derived from them stays.
    fun choose(next: String?) {
        if (next == choice) return
        choice = next
        apply()
    }

    // Hidden at once, before the store has it, so the card leaves in the same frame as the panel.
    fun hide(key: String) {
        hiddenNow += key
        rebase()
        apply()
    }

    // What follows from the titles alone, once per change of them rather than per choice.
    private fun rebase() {
        val items = input.items.filterNot { it.key in input.hidden || it.key in hiddenNow }
        choices = genreChoicesOf(items)
        present = choices.mapTo(HashSet()) { it.id }
        default = effectiveGenre(input.sceneGenre ?: input.storedGenre, input.kid, present)
        baseDefault = effectiveGenre(input.storedGenre, input.kid, present)
        options = newsFilterOptions(items.size, choices, default)
        if (items != visible) discover.accept(discoverRowsOf(items))
        visible = items
    }

    private fun apply() {
        val applied = appliedGenre(choice, default, present)
        genres = NewsGenres(choices, input.storedGenre, applied, visible.size, default, baseDefault)
        row.accept(if (shownOnHome) visible.inGenre(applied) else emptyList(), applied)
    }
}
