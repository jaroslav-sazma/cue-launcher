package app.cue.launcher.tv.news

import android.app.LocaleManager
import android.content.Context
import androidx.compose.runtime.Immutable
import app.cue.launcher.tv.settings.NewsCredential
import app.cue.launcher.tv.settings.SealedSecret
import app.cue.launcher.tv.settings.Stored
import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.concurrent.TimeUnit

// The /countries endpoint (docs.movieofthenight.com, Countries): every country the API covers, keyed
// by its ISO 3166-1 alpha-2 code in lower case, each with the services it has there.
@Serializable
data class CountryDto(
    val countryCode: String = "",
    val name: String? = null,
    val services: List<CountryServiceDto> = emptyList(),
)

@Serializable
data class CountryServiceDto(val id: String = "", val streamingOptionTypes: StreamingOptionTypesDto? = null)

@Serializable
data class StreamingOptionTypesDto(val subscription: Boolean = false)

// What the API offers, as the launcher keeps it: per country the services with a subscription
// catalogue there, which is all a request asks for (see catalogOf). Fetched per key (see NewsRun).
@Serializable
data class NewsCountries(val services: Map<String, List<String>> = emptyMap(), val fetchedAt: Long = 0L)

fun newsCountriesOf(answer: Map<String, CountryDto>, now: Long): NewsCountries = NewsCountries(
    services = answer.entries
        .mapNotNull { (key, country) ->
            val code = country.countryCode.ifBlank { key }.lowercase(Locale.ROOT).takeIf(::isCountryCode)
            code?.let { it to country.services.filter(::hasSubscription).map { service -> service.id }.distinct() }
        }
        .toMap(),
    fetchedAt = now,
)

private fun hasSubscription(service: CountryServiceDto): Boolean =
    service.id.isNotBlank() && service.streamingOptionTypes?.subscription == true

// The countries where at least one service the launcher knows has its catalogue; anywhere else the
// row could never show a title.
fun NewsCountries.supported(known: Collection<String> = newsServices.map { it.id }): Set<String> =
    services.filterValues { ids -> ids.any(known::contains) }.keys

// The catalogue the News cache follows: the country chosen in the settings while the API still covers
// it, otherwise the TV's own where it does. Before the API's list is known for the key, the country
// that will apply if it is covered is only tentative.
sealed interface CatalogCountry {
    data class Pending(val tentative: String?) : CatalogCountry

    data object NeedsChoice : CatalogCountry

    data class Resolved(val code: String, val chosen: Boolean) : CatalogCountry
}

fun catalogCountryOf(chosen: String?, tvCountry: String?, supported: Set<String>?): CatalogCountry = when {
    supported == null -> CatalogCountry.Pending(chosen ?: tvCountry)
    chosen != null && chosen in supported -> CatalogCountry.Resolved(chosen, chosen = true)
    tvCountry != null && tvCountry in supported -> CatalogCountry.Resolved(tvCountry, chosen = false)
    else -> CatalogCountry.NeedsChoice
}

// The country a cache must be for to be shown under this resolution; none while a choice is due.
val CatalogCountry.cacheCountry: String?
    get() = when (this) {
        is CatalogCountry.Resolved -> code
        is CatalogCountry.Pending -> tentative
        CatalogCountry.NeedsChoice -> null
    }

val CatalogCountry.code: String? get() = (this as? CatalogCountry.Resolved)?.code

// The TV's country as its locale names it; a locale without a region, or with a numeric one such as
// es-419, names none.
fun tvCountryOf(locale: Locale): String? = locale.country.lowercase(Locale.ROOT).takeIf(::isCountryCode)

// Trap: the region of the system's locale, not of the launcher's own configuration, which carries the
// language picked for the launcher alone in the TV's app settings and says nothing about where the TV
// is. Resources.getSystem() carries that override too; LocaleManager does not.
fun systemTvCountry(context: Context): String? = context.getSystemService(LocaleManager::class.java)
    ?.systemLocales
    ?.takeUnless { it.isEmpty }
    ?.get(0)
    ?.let(::tvCountryOf)

private fun isCountryCode(code: String): Boolean = code.length == 2 && code.all { it in 'a'..'z' }

// The choice and the API's list as the settings store them.
@Immutable
data class CountrySettings(val chosen: String?, val countries: NewsCountries?)

// What the settings show about the country: how it resolves, what may be chosen, and the TV's own.
@Immutable
data class NewsCatalog(
    val resolution: CatalogCountry,
    val supported: Set<String>?,
    val tvCountry: String?,
    val chosen: String?,
)

fun newsCatalogOf(settings: CountrySettings, tvCountry: String?): NewsCatalog {
    val supported = settings.countries?.supported()
    return NewsCatalog(catalogCountryOf(settings.chosen, tvCountry, supported), supported, tvCountry, settings.chosen)
}

// Where the refresh keeps the API's list and reads the choice. The list is stored, and dropped, only
// for the key it was fetched with, so a key saved meanwhile gets a fetch of its own.
interface NewsCountryStore {
    suspend fun newsCountries(): NewsCountries?

    suspend fun chosenNewsCountry(): String?

    suspend fun storeNewsCountries(countries: NewsCountries, sealed: SealedSecret)

    suspend fun dropNewsCountries(sealed: SealedSecret)
}

// One run of the News job: the API's list of countries, then the catalogue of the country that
// applies. Without one nothing is asked for; the row stays empty until one is chosen. The list is
// asked for once per key and again once it is two weeks old, at most once a run; until a fresh one
// comes the old one serves. An answer that covers nothing is never stored, as it would leave nothing
// to choose: the old list serves, or without one the run fails and is tried again. A 400 to a request
// for changes means the list offered what the API has since dropped, so the list goes and the next
// run asks for it again.
class NewsRun(
    private val api: NewsApi,
    private val refresher: NewsRefresher,
    private val store: NewsCountryStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun run(
        credential: NewsCredential,
        installed: Set<String>,
        language: String,
        tvCountry: String?,
        force: Boolean,
    ): RefreshOutcome {
        val countries = try {
            countriesFor(credential)
        } catch (failure: NewsApiException) {
            return failure.kind.outcome
        }
        val country = countries?.let { catalogCountryOf(store.chosenNewsCountry(), tvCountry, it.supported()).code }
        return when {
            countries == null -> RefreshOutcome.Failed
            country == null -> RefreshOutcome.NoCountry
            else -> {
                val services = installed.intersect(countries.services[country].orEmpty().toSet())
                refresher.refresh(credential.key, services, language, country, force).also { outcome ->
                    if (outcome == RefreshOutcome.Refused) store.dropNewsCountries(credential.sealed)
                }
            }
        }
    }

    // The stored list while it is fresh, else the API's; the stored one, however old, while the API's
    // covers nothing or could not be had for now. Null when there is neither.
    private suspend fun countriesFor(credential: NewsCredential): NewsCountries? {
        val stored = store.newsCountries()
        val now = clock()
        if (stored != null && now - stored.fetchedAt in 0 until COUNTRIES_MAX_AGE_MILLIS) return stored
        val fetched = fetchCountries(credential.key, now, fallback = stored != null)
            ?.takeUnless { it.supported().isEmpty() }
        fetched?.let { store.storeNewsCountries(it, credential.sealed) }
        return fetched ?: stored
    }

    // Null when the fetch failed for now and there is a list to fall back on.
    private suspend fun fetchCountries(key: String, now: Long, fallback: Boolean): NewsCountries? = try {
        newsCountriesOf(api.countries(key), now)
    } catch (failure: NewsApiException) {
        if (!fallback || failure.kind != NewsApiException.Kind.Transient) throw failure
        null
    }
}

// A clock set back before the list was fetched counts as old.
internal val COUNTRIES_MAX_AGE_MILLIS: Long = TimeUnit.DAYS.toMillis(14)

// The cache is for one country (NewsCatalogEntity); under another, or while one must be chosen, the row
// shows nothing rather than another country's titles, until the job has fetched the right ones.
fun cacheShownFor(country: CatalogCountry?, cacheCountry: Stored<String?>): Boolean {
    val wanted = country?.cacheCountry ?: return false
    return (cacheCountry as? Stored.Read)?.value == wanted
}

// Whether the screen asks the job to run now: over a cache never filled, or filled for another country
// than the one that applies; null while the stores are unread or a choice is due, which no run helps.
suspend fun catchUpDue(
    country: CatalogCountry?,
    cacheCountry: Stored<String?>,
    neverFetched: suspend () -> Boolean,
): Boolean? {
    val cached = (cacheCountry as? Stored.Read)?.value
    return when {
        country == null || cacheCountry !is Stored.Read || country == CatalogCountry.NeedsChoice -> null
        country is CatalogCountry.Resolved && cached != country.code -> true
        else -> neverFetched()
    }
}

internal val NewsApiException.Kind.outcome: RefreshOutcome
    get() = when (this) {
        NewsApiException.Kind.KeyRejected -> RefreshOutcome.KeyRejected
        NewsApiException.Kind.QuotaExceeded -> RefreshOutcome.QuotaExceeded
        NewsApiException.Kind.Refused -> RefreshOutcome.Refused
        NewsApiException.Kind.Transient -> RefreshOutcome.Failed
    }
