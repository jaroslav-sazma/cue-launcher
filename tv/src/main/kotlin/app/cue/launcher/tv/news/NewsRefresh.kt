package app.cue.launcher.tv.news

import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

data class FetchedShow(val show: NewsShowEntity, val offers: List<NewsOfferEntity>)

// One request's worth of services and where its window starts.
data class RequestPlan(val serviceIds: List<String>, val fromMillis: Long)

// The window of a refresh (03-IMPLEMENTACE.md §3.3): a service fetched before is asked again from
// shortly before its last fetch, since the API dates some changes back to when the title became
// available rather than when it learnt of it; a service never fetched gets the whole 31 days. The
// two kinds go in a request each, so a newly installed app does not widen everyone's window. Unless
// forced, a service fetched within the last few hours is left out. A coverage from before the window
// (an app reinstalled after weeks) or from the future (a clock set back since) says nothing, so its
// service counts as never fetched.
fun planRefresh(
    serviceIds: Collection<String>,
    coverage: Map<String, Long>,
    now: Long,
    force: Boolean,
): List<RequestPlan> {
    val windowStart = now - WINDOW_MILLIS + WINDOW_SLACK_MILLIS
    val usable = coverage.filterValues { it in windowStart..now }
    val due = serviceIds.sorted().filter { id ->
        val covered = usable[id]
        force || covered == null || now - covered >= MIN_INTERVAL_MILLIS
    }
    val (known, fresh) = due.partition { usable[it] != null }
    return listOfNotNull(
        known.takeIf { it.isNotEmpty() }?.let { ids ->
            val from = ids.minOf { usable.getValue(it) } - MARGIN_MILLIS
            RequestPlan(ids, from.coerceIn(windowStart, now))
        },
        fresh.takeIf { it.isNotEmpty() }?.let { RequestPlan(it, windowStart) },
    )
}

// What a page says about the wanted services, a show at most once, each service at most once on it.
fun fetchedShowsOf(page: ChangesPage, wanted: Set<String>, now: Long, country: String): List<FetchedShow> {
    val fetched = page.changes.mapNotNull { change ->
        val serviceId = change.service?.id?.takeIf { it in wanted && change.isNewShow() }
        val showId = change.showId
        val dto = showId?.let(page.shows::get)
        if (serviceId == null || showId == null || dto == null) return@mapNotNull null
        val options = dto.streamingOptions[country].orEmpty()
        val offer = offerOf(change, serviceId, showId, options, now)
        FetchedShow(showEntityOf(showId, dto, change.showType), listOf(offer))
    }
    return merged(fetched)
}

private fun ChangeDto.isNewShow(): Boolean =
    (changeType == null || changeType == CHANGE_NEW) && (itemType == null || itemType == ITEM_SHOW)

// The change's own link and date, else what the show's streaming option in the country says.
private fun offerOf(
    change: ChangeDto,
    serviceId: String,
    showId: String,
    options: List<StreamingOptionDto>,
    now: Long,
): NewsOfferEntity {
    val option = options.firstOrNull { it.service?.id == serviceId }
    return NewsOfferEntity(
        showId = showId,
        serviceId = serviceId,
        serviceName = listOfNotNull(change.service?.name, option?.service?.name).firstOrNull { it.isNotBlank() }
            ?: serviceId,
        link = change.link ?: option?.link,
        addedAt = (change.timestamp ?: option?.availableSince)?.let(TimeUnit.SECONDS::toMillis) ?: now,
    )
}

private fun showEntityOf(id: String, dto: ShowDto, changeShowType: String?): NewsShowEntity = NewsShowEntity(
    id = id,
    title = dto.title.ifBlank { id },
    series = (dto.showType ?: changeShowType) == SHOW_SERIES,
    year = dto.releaseYear ?: dto.firstAirYear,
    overview = dto.overview?.trim()?.takeIf { it.isNotEmpty() },
    rating = dto.rating?.takeIf { it in RATING_RANGE },
    runtimeMinutes = dto.runtime?.takeIf { it > 0 },
    seasonCount = dto.seasonCount?.takeIf { it > 0 },
    episodeCount = dto.episodeCount?.takeIf { it > 0 },
    genres = dto.genres.filter { it.id.isNotBlank() && it.name.isNotBlank() }.map { NewsGenre(it.id, it.name) },
    posterUrl = webImageOf(pickImage(dto.imageSet?.verticalPoster, POSTER_WIDTHS)),
    backdropUrl = webImageOf(pickImage(dto.imageSet?.horizontalBackdrop, BACKDROP_WIDTHS)),
)

// The API is a third party and its images come from a server; any other scheme the image loader
// knows (file://, content://) would have the launcher read something on the TV instead.
internal fun webImageOf(url: String?): String? =
    url?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }

// Pages and plans may name a show twice; each service keeps its latest date.
fun merged(fetched: List<FetchedShow>): List<FetchedShow> =
    fetched.groupBy { it.show.id }.map { (_, copies) ->
        val offers = copies.flatMap { it.offers }
            .groupBy { it.serviceId }
            .map { (_, same) -> same.maxBy { it.addedAt } }
        FetchedShow(copies.last().show, offers)
    }

// The first width the list prefers, otherwise whatever width the set has.
fun pickImage(widths: Map<String, String>?, preferred: List<String>): String? {
    if (widths.isNullOrEmpty()) return null
    return preferred.firstNotNullOfOrNull { widths[it] } ?: widths.values.firstOrNull()
}

sealed interface RefreshOutcome {
    data class Done(val requests: Int, val shows: Int) : RefreshOutcome

    data object KeyRejected : RefreshOutcome

    data object QuotaExceeded : RefreshOutcome

    data object Failed : RefreshOutcome

    // A 400: the request asked for something the API no longer offers (see NewsRun).
    data object Refused : RefreshOutcome

    // No catalogue country applies until one is chosen; nothing was asked for.
    data object NoCountry : RefreshOutcome
}

class NewsRefresher(
    private val api: NewsApi,
    private val dao: NewsDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Log.i(TAG, it) },
) {

    // services are the ids to ask for; language is the API's output_language. A cache filled for
    // another country is dropped first, so what follows fetches the new one's whole window.
    suspend fun refresh(
        key: String,
        services: Set<String>,
        language: String,
        country: String,
        force: Boolean,
    ): RefreshOutcome =
        lock.withLock {
            if (dao.catalogCountry() != country) {
                dao.switchCountry(country)
                log("The cache now follows the catalogue of $country")
            }
            val now = clock()
            val coverage = dao.coverage().associate { it.serviceId to it.coveredUntil }
            val plans = planRefresh(services, coverage, now, force)
            var requests = 0
            var shows = 0
            // Each plan is stored as soon as it is complete: a later plan's failure keeps it, and the
            // retry asks only for what is still missing.
            plans.forEachIndexed { index, plan ->
                val fetched = ArrayList<FetchedShow>()
                try {
                    requests += fetchPlan(plan, PlanContext(key, language, country, now), fetched)
                } catch (failure: NewsApiException) {
                    log("Refresh stopped after $index of ${plans.size} plans: ${failure.kind}")
                    return@withLock failure.kind.outcome
                }
                val merged = merged(fetched)
                val covered = plan.serviceIds.map { NewsCoverageEntity(it, now) }
                dao.store(merged, covered, evictBefore = now - WINDOW_MILLIS)
                shows += merged.size
            }
            log("Refreshed ${plans.sumOf { it.serviceIds.size }} services with $requests requests, $shows shows")
            RefreshOutcome.Done(requests, shows)
        }

    // Newest first: a window too long for the page cap keeps its newest part, which is what the row
    // shows first anyway.
    private suspend fun fetchPlan(plan: RequestPlan, context: PlanContext, into: MutableList<FetchedShow>): Int {
        var cursor: String? = null
        var pages = 0
        val wanted = plan.serviceIds.toSet()
        do {
            val query = ChangesQuery(
                country = context.country,
                catalogs = plan.serviceIds.map(::catalogOf),
                fromSeconds = TimeUnit.MILLISECONDS.toSeconds(plan.fromMillis),
                language = context.language,
                cursor = cursor,
            )
            val page = api.changes(query, context.key)
            pages++
            into += fetchedShowsOf(page, wanted, context.now, context.country)
            cursor = page.nextCursor.takeIf { page.hasMore }
        } while (cursor != null && pages < MAX_PAGES)
        return pages
    }

    private class PlanContext(val key: String, val language: String, val country: String, val now: Long)

    companion object {
        private const val TAG = "CueTvNews"

        // Two refreshes, the daily one and one a new key asked for, never run side by side.
        private val lock = Mutex()
    }
}

const val NEWS_WINDOW_DAYS = 31
val WINDOW_MILLIS: Long = TimeUnit.DAYS.toMillis(NEWS_WINDOW_DAYS.toLong())

// The API refuses a from older than 31 days; a little inside keeps a slow clock from crossing it.
private val WINDOW_SLACK_MILLIS = TimeUnit.MINUTES.toMillis(10)
private val MARGIN_MILLIS = TimeUnit.DAYS.toMillis(2)
private val MIN_INTERVAL_MILLIS = TimeUnit.HOURS.toMillis(6)

// 25 changes a page; four pages are a month of the usual services. The cap is per plan, so a refresh
// with both plans spends at most eight requests.
const val MAX_PAGES = 4

private const val CHANGE_NEW = "new"
private const val ITEM_SHOW = "show"
private const val SHOW_SERIES = "series"
private val RATING_RANGE = 0..100
private val POSTER_WIDTHS = listOf("w240", "w360", "w480")
private val BACKDROP_WIDTHS = listOf("w1080", "w1440", "w720")
