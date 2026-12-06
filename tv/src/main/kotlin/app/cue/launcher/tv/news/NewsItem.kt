package app.cue.launcher.tv.news

import androidx.compose.runtime.Immutable
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES

// A news card: a show, with the one installed service it is newest on. The show id is its stable
// key (01-UX-CHOVANI.md §12).
@Immutable
data class NewsItem(
    val key: String,
    val title: String,
    val series: Boolean,
    val year: Int?,
    val overview: String?,
    val rating: Int?,
    val runtimeMinutes: Int?,
    val seasonCount: Int?,
    val episodeCount: Int?,
    val genres: List<NewsGenre>,
    val posterUrl: String?,
    val backdropUrl: String?,
    val serviceName: String,
    val servicePackage: String,
    val link: String?,
    val addedAt: Long,
)

// The cache as the screen may show it, decided at read time: only services installed in this
// profile, only what became new within the window, newest first. What fell out is deleted by the
// next refresh. Genres are named by genreName, which knows the TV's language.
fun newsItemsOf(
    rows: List<NewsShowWithOffers>,
    services: Map<String, String>,
    now: Long,
    genreName: (NewsGenre) -> String = { it.name },
): List<NewsItem> {
    val since = now - WINDOW_MILLIS
    return rows.mapNotNull { row ->
        val offer = row.offers
            .filter { it.serviceId in services && it.addedAt >= since }
            .maxWithOrNull(compareBy<NewsOfferEntity> { it.addedAt }.thenBy { it.serviceId })
            ?: return@mapNotNull null
        val show = row.show
        NewsItem(
            key = show.id,
            title = show.title,
            series = show.series,
            year = show.year,
            overview = show.overview,
            rating = show.rating,
            runtimeMinutes = show.runtimeMinutes,
            seasonCount = show.seasonCount,
            episodeCount = show.episodeCount,
            genres = show.genres.map { NewsGenre(it.id, genreName(it)) },
            posterUrl = show.posterUrl,
            backdropUrl = show.backdropUrl,
            serviceName = offer.serviceName,
            servicePackage = services.getValue(offer.serviceId),
            link = offer.link,
            addedAt = offer.addedAt,
        )
    }.sortedWith(compareByDescending<NewsItem> { it.addedAt }.thenBy { it.key })
}

data class GenreChoice(val id: String, val name: String, val count: Int)

// The genres the cards carry, each with how many cards carry it, the most common first.
fun genreChoicesOf(items: List<NewsItem>): List<GenreChoice> = items
    .flatMap { it.genres }
    .groupBy { it.id }
    .map { (id, same) -> GenreChoice(id, same.first().name, same.size) }
    .sortedWith(compareByDescending<GenreChoice> { it.count }.thenBy { it.id })

// The genre the News row is filtered by, null for all of them (01-UX-CHOVANI.md §5.3, §14): the
// profile's choice, else its default — comedy, or for a child family, then animation. A genre no
// card carries any more would leave a row with nothing to focus, so all genres stand in for it.
fun effectiveGenre(stored: String?, kid: Boolean, present: Set<String>): String? = when (stored) {
    NEWS_ALL_GENRES -> null
    null -> (if (kid) KID_DEFAULTS else ADULT_DEFAULTS).firstOrNull { it in present }
    else -> stored.takeIf { it in present }
}

// The default as the settings name it before any choice: what effectiveGenre would pick.
fun defaultGenre(kid: Boolean, present: Set<String>): String? = effectiveGenre(null, kid, present)

fun List<NewsItem>.inGenre(genre: String?): List<NewsItem> =
    if (genre == null) this else filter { item -> item.genres.any { it.id == genre } }

// The Discover page (01-UX-CHOVANI.md §6): everything, then a row per genre of the design; a row
// with nothing in it is left out.
data class DiscoverRowData(val id: String, val genre: NewsGenre?, val items: List<NewsItem>)

fun discoverRowsOf(items: List<NewsItem>): List<DiscoverRowData> {
    if (items.isEmpty()) return emptyList()
    val genreRows = DISCOVER_GENRES.mapNotNull { id ->
        val inGenre = items.inGenre(id)
        val genre = inGenre.firstOrNull()?.genres?.first { it.id == id } ?: return@mapNotNull null
        DiscoverRowData(id, genre, inGenre)
    }
    return listOf(DiscoverRowData(DISCOVER_ALL, null, items)) + genreRows
}

const val DISCOVER_ALL = "all"
private val DISCOVER_GENRES = listOf("comedy", "drama", "crime", "animation", "documentary")
private val ADULT_DEFAULTS = listOf("comedy")
private val KID_DEFAULTS = listOf("family", "animation")
