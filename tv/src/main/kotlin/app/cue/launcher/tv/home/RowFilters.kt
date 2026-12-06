package app.cue.launcher.tv.home

import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueKind
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.news.GenreChoice
import app.cue.launcher.tv.news.NewsItem
import app.cue.launcher.tv.news.genreChoicesOf
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES

// The Continue row's filter (01-UX-CHOVANI.md §5.3). It lives for the session only: Home resets it.
sealed interface ContinueFilter {
    data object All : ContinueFilter

    data class Service(val packageName: String) : ContinueFilter

    data object Short : ContinueFilter

    data object Series : ContinueFilter

    data object Movies : ContinueFilter
}

// Short is what the hero would say has at most half an hour left; it rounds up to whole minutes,
// so 30 min 20 s reads 31 min and stays out.
fun ContinueFilter.matches(item: ContinueItem): Boolean = when (this) {
    ContinueFilter.All -> true
    is ContinueFilter.Service -> item.packageName == packageName
    ContinueFilter.Short -> item.remainingMillis?.let { it <= SHORT_MILLIS } == true
    ContinueFilter.Series -> item.kind == ContinueKind.Series
    ContinueFilter.Movies -> item.kind == ContinueKind.Movie
}

enum class FilterGroup { Service, Time }

// A line of the filter panel. label is the service's or the genre's own name; the fixed choices
// leave it null and are named by the screen. The group heads the first option of each group.
data class FilterOption<F>(
    val filter: F,
    val count: Int,
    val label: String? = null,
    val group: FilterGroup? = null,
    val isDefault: Boolean = false,
)

// All, then only the services that are in the row, the commonest first, then the time choices that
// match anything (01-UX-CHOVANI.md §5.3). items are the row's titles without the hidden ones.
fun continueFilterOptions(items: List<ContinueItem>): List<FilterOption<ContinueFilter>> {
    val services = items.groupBy { it.packageName }.entries
        .sortedByDescending { it.value.size }
        .map { (packageName, same) ->
            FilterOption<ContinueFilter>(
                ContinueFilter.Service(packageName),
                same.size,
                label = same.first().serviceLabel ?: packageName,
                group = FilterGroup.Service,
            )
        }
    val times = listOf(ContinueFilter.Short, ContinueFilter.Series, ContinueFilter.Movies)
        .map { filter -> FilterOption<ContinueFilter>(filter, items.count(filter::matches), group = FilterGroup.Time) }
        .filter { it.count > 0 }
    return listOf(FilterOption<ContinueFilter>(ContinueFilter.All, items.size)) + services + times
}

// The service's name as the row's badges show it; null for the fixed choices.
fun continueFilterLabel(filter: ContinueFilter, items: List<ContinueItem>): String? = when (filter) {
    is ContinueFilter.Service -> items.firstOrNull { it.packageName == filter.packageName }
        ?.serviceLabel ?: filter.packageName
    else -> null
}

internal fun continueFilterName(filter: ContinueFilter, items: List<ContinueItem>, text: TextResources): String =
    when (filter) {
        ContinueFilter.All -> text.string(R.string.tv_filter_all)
        is ContinueFilter.Service -> continueFilterLabel(filter, items) ?: filter.packageName
        ContinueFilter.Short -> text.string(R.string.tv_filter_short)
        ContinueFilter.Series -> text.string(R.string.tv_filter_series)
        ContinueFilter.Movies -> text.string(R.string.tv_filter_movies)
    }

internal fun newsFilterName(applied: String?, genres: NewsGenres, text: TextResources): String =
    applied?.let { id -> genres.choices.firstOrNull { it.id == id }?.name }
        ?: text.string(R.string.tv_settings_genre_all)

// The News row's choice, as kept in the profile: null follows the default genre, NEWS_ALL_GENRES is
// every genre, anything else a genre id. A genre no title carries any more falls back to the default,
// so the row never ends up with nothing to focus. The result is the genre the row shows, null for all.
fun appliedGenre(choice: String?, default: String?, present: Set<String>): String? = when (choice) {
    null -> default
    NEWS_ALL_GENRES -> null
    in present -> choice
    else -> default
}

// All genres, then every genre a title carries, with the profile's default marked.
fun newsFilterOptions(items: List<NewsItem>, default: String?): List<FilterOption<String>> =
    newsFilterOptions(items.size, genreChoicesOf(items), default)

// The same over choices already counted from total titles.
fun newsFilterOptions(total: Int, choices: List<GenreChoice>, default: String?): List<FilterOption<String>> =
    listOf(FilterOption(NEWS_ALL_GENRES, total, isDefault = default == null)) +
        choices.map { FilterOption(it.id, it.count, label = it.name, isDefault = it.id == default) }

// The option a choice stands for in the panel: the one whose row is the row shown.
fun FilterOption<String>.shows(applied: String?): Boolean =
    if (filter == NEWS_ALL_GENRES) applied == null else filter == applied

private const val SHORT_MILLIS = TvTokens.Behavior.SHORT_CONTINUE_MIN * 60_000L
