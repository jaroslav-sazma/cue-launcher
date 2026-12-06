package app.cue.launcher.tv.news

import app.cue.launcher.tv.settings.NewsCredential
import app.cue.launcher.tv.settings.SealedSecret
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.util.Locale
import java.util.concurrent.TimeUnit

class NewsCountryTest {

    @Nested
    inner class Resolution {

        private val supported = setOf("cz", "de")

        @Test
        fun `a chosen country the API covers applies`() {
            assertEquals(CatalogCountry.Resolved("de", chosen = true), catalogCountryOf("de", "cz", supported))
        }

        @Test
        fun `without a choice the TV's own country applies where the API covers it`() {
            assertEquals(CatalogCountry.Resolved("cz", chosen = false), catalogCountryOf(null, "cz", supported))
        }

        @Test
        fun `a choice the API no longer covers gives way to the TV's country`() {
            assertEquals(CatalogCountry.Resolved("cz", chosen = false), catalogCountryOf("jp", "cz", supported))
        }

        @Test
        fun `an uncovered TV country, or none in the locale, needs a choice`() {
            assertEquals(CatalogCountry.NeedsChoice, catalogCountryOf(null, "us", supported))
            assertEquals(CatalogCountry.NeedsChoice, catalogCountryOf(null, null, supported))
            assertEquals(CatalogCountry.NeedsChoice, catalogCountryOf("jp", "us", supported))
        }

        @Test
        fun `before the list is known the country is only tentative`() {
            assertEquals(CatalogCountry.Pending("de"), catalogCountryOf("de", "cz", null))
            assertEquals(CatalogCountry.Pending("cz"), catalogCountryOf(null, "cz", null))
            assertEquals(CatalogCountry.Pending(null), catalogCountryOf(null, null, null))
        }

        @Test
        fun `the cache shown follows the resolution`() {
            assertEquals("de", CatalogCountry.Resolved("de", chosen = true).cacheCountry)
            assertEquals("cz", CatalogCountry.Pending("cz").cacheCountry)
            assertNull(CatalogCountry.NeedsChoice.cacheCountry)
        }

        @ParameterizedTest
        @CsvSource("cs-CZ, cz", "en-US, us", "de-AT, at")
        fun `the TV's country is its locale's region in lower case`(tag: String, country: String) {
            assertEquals(country, tvCountryOf(Locale.forLanguageTag(tag)))
        }

        @Test
        fun `a locale without a region, or with a numeric one, names no country`() {
            assertNull(tvCountryOf(Locale.forLanguageTag("cs")))
            assertNull(tvCountryOf(Locale.forLanguageTag("es-419")))
            assertNull(tvCountryOf(Locale.ROOT))
        }
    }

    @Nested
    inner class Countries {

        @Test
        fun `the list keeps per country the services with a subscription there`() = runTest {
            val api = api { respondJson(fixture()) }

            val countries = newsCountriesOf(api.countries(KEY), NOW)

            assertEquals(listOf("netflix", "disney", "hbo", "skyshowtime", "prime", "apple"), countries.services["cz"])
            assertEquals(listOf("netflix", "disney", "prime", "wow"), countries.services["de"])
            assertEquals(listOf("hulu"), countries.services["jp"])
            assertEquals(NOW, countries.fetchedAt)
        }

        @Test
        fun `a service that does not say it has a subscription catalogue is left out`() {
            val services = listOf(
                CountryServiceDto("netflix"),
                CountryServiceDto("disney", StreamingOptionTypesDto(subscription = false)),
                CountryServiceDto("hbo", StreamingOptionTypesDto(subscription = true)),
            )

            val countries = newsCountriesOf(mapOf("cz" to CountryDto("cz", services = services)), NOW)

            assertEquals(listOf("hbo"), countries.services["cz"])
        }

        @Test
        fun `only a country with a service the launcher knows is offered`() = runTest {
            val countries = newsCountriesOf(api { respondJson(fixture()) }.countries(KEY), NOW)

            assertEquals(setOf("cz", "de"), countries.supported())
        }

        @Test
        fun `the request goes to the countries endpoint with the key`() = runTest {
            var seen: HttpRequestData? = null
            val api = api { request ->
                seen = request
                respondJson("{}")
            }

            api.countries(KEY)

            val request = requireNotNull(seen)
            assertEquals("/countries", request.url.encodedPath)
            assertEquals(KEY, request.headers["X-RapidAPI-Key"])
        }
    }

    @Nested
    inner class Runs {

        @Test
        fun `the list is fetched once for a key and kept for later runs`() = runTest {
            val server = Server()
            val store = FakeStore()
            val run = server.run(store)

            run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)
            run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = true)

            assertEquals(1, server.paths.count { it == "/countries" })
            assertEquals(2, server.paths.count { it == "/changes" })
            assertEquals(NOW, store.countries?.fetchedAt)
        }

        @Test
        fun `a list cleared for a new key is fetched again`() = runTest {
            val server = Server()
            val store = FakeStore()
            val run = server.run(store)
            run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)

            store.countries = null
            run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = true)

            assertEquals(2, server.paths.count { it == "/countries" })
        }

        @Test
        fun `without a country that applies nothing but the list is asked for`() = runTest {
            val server = Server()
            val store = FakeStore()
            val run = server.run(store)

            val outcome = run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "us", force = true)

            assertEquals(RefreshOutcome.NoCountry, outcome)
            assertEquals(listOf("/countries"), server.paths)
        }

        @Test
        fun `the chosen country is asked for its own services only`() = runTest {
            val server = Server()
            val store = FakeStore(chosen = "de")
            val run = server.run(store)

            run.run(CREDENTIAL, setOf("netflix", "skyshowtime"), "en", tvCountry = "cz", force = false)

            assertEquals(listOf("de"), server.countries)
            assertEquals(listOf("netflix.subscription"), server.catalogs)
        }

        @Test
        fun `a list two weeks old is asked for again, once, and a younger one is kept`() = runTest {
            val server = Server()
            val young = NewsCountries(mapOf("cz" to listOf("netflix")), fetchedAt = NOW - COUNTRIES_MAX_AGE_MILLIS + 1)
            val store = FakeStore(countries = young)

            server.run(store).run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)
            assertEquals(0, server.paths.count { it == "/countries" })
            assertEquals(young, store.countries)

            val later = NOW + 1
            server.run(store, now = later).run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)
            assertEquals(1, server.paths.count { it == "/countries" })
            assertEquals(later, store.countries?.fetchedAt)
            assertEquals(setOf("cz", "de"), store.countries?.supported())
        }

        @Test
        fun `an old list serves while a fresh one cannot be had`() = runTest {
            val server = Server()
            val old = NewsCountries(mapOf("cz" to listOf("netflix")), fetchedAt = NOW - COUNTRIES_MAX_AGE_MILLIS)
            val store = FakeStore(countries = old)
            server.countriesBody = "<html>gateway</html>"

            val outcome = server.run(store).run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)

            assertTrue(outcome is RefreshOutcome.Done)
            assertEquals(old, store.countries)
            assertEquals(listOf("cz"), server.countries)
        }

        @Test
        fun `a list that covers nothing is never stored, and without an older one the run fails`() = runTest {
            val server = Server()
            server.countriesBody = """{"us":{"countryCode":"us","services":[]}}"""
            val store = FakeStore()

            val outcome = server.run(store).run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)

            assertEquals(RefreshOutcome.Failed, outcome)
            assertNull(store.countries)
            assertEquals(listOf("/countries"), server.paths)
        }

        @Test
        fun `a list that covers nothing leaves the older one in place`() = runTest {
            val server = Server()
            server.countriesBody = "{}"
            val old = NewsCountries(mapOf("cz" to listOf("netflix")), fetchedAt = NOW - COUNTRIES_MAX_AGE_MILLIS)
            val store = FakeStore(countries = old)

            val outcome = server.run(store).run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)

            assertTrue(outcome is RefreshOutcome.Done)
            assertEquals(old, store.countries)
        }

        @Test
        fun `a 400 to the changes drops the list, and the next run asks for it again`() = runTest {
            val server = Server()
            val store = FakeStore()
            val run = server.run(store)
            server.changesStatus = HttpStatusCode.BadRequest

            val outcome = run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)

            assertEquals(RefreshOutcome.Refused, outcome)
            assertNull(store.countries)

            server.changesStatus = HttpStatusCode.OK
            run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)
            assertEquals(2, server.paths.count { it == "/countries" })
            assertEquals(NOW, store.countries?.fetchedAt)
        }

        @ParameterizedTest
        @CsvSource("400, Refused", "401, KeyRejected", "429, QuotaExceeded", "500, Failed")
        fun `a failed list stores nothing and says why`(status: Int, expected: String) = runTest {
            val api = api { respond("{}", HttpStatusCode.fromValue(status)) }
            val store = FakeStore()
            val run = NewsRun(api, NewsRefresher(api, FakeDao(), clock = { NOW }, log = {}), store) { NOW }

            val outcome = run.run(CREDENTIAL, setOf("netflix"), "en", tvCountry = "cz", force = false)

            assertEquals(expected, outcome.toString())
            assertNull(store.countries)
        }
    }

    @Nested
    inner class Cache {

        @Test
        fun `another country drops the cache, and its whole window is fetched`() = runTest {
            val server = Server()
            val dao = FakeDao(catalog = "cz")
            dao.shows["old"] =
                NewsShowEntity("old", "Old", false, null, null, null, null, null, null, emptyList(), null, null)
            dao.offers["old" to "netflix"] = NewsOfferEntity("old", "netflix", "Netflix", null, addedAt = NOW)
            dao.coverage["netflix"] = NewsCoverageEntity("netflix", NOW - TimeUnit.HOURS.toMillis(1))

            NewsRefresher(server.api, dao, clock = { NOW }, log = {})
                .refresh(KEY, setOf("netflix"), "en", "de", force = false)

            assertEquals("de", dao.catalog)
            assertTrue("old" !in dao.shows)
            assertEquals(listOf("de"), server.countries)
            val windowStart = TimeUnit.MILLISECONDS.toSeconds(NOW - WINDOW_MILLIS + TimeUnit.MINUTES.toMillis(10))
            assertEquals(listOf(windowStart), server.froms)
            assertEquals(NOW, dao.coverage.getValue("netflix").coveredUntil)
        }

        @Test
        fun `the same country keeps the cache and its coverage`() = runTest {
            val server = Server()
            val dao = FakeDao(catalog = "cz")
            dao.coverage["netflix"] = NewsCoverageEntity("netflix", NOW - TimeUnit.HOURS.toMillis(1))

            NewsRefresher(server.api, dao, clock = { NOW }, log = {})
                .refresh(KEY, setOf("netflix"), "en", "cz", force = false)

            assertTrue(server.paths.isEmpty())
            assertEquals(NOW - TimeUnit.HOURS.toMillis(1), dao.coverage.getValue("netflix").coveredUntil)
        }
    }

    // Answers /countries from the fixture and every /changes with an empty last page, noting what was
    // asked.
    private inner class Server {
        fun run(store: NewsCountryStore, now: Long = NOW) =
            NewsRun(api, NewsRefresher(api, FakeDao(), clock = { now }, log = {}), store) { now }

        var countriesBody: String? = null
        var changesStatus = HttpStatusCode.OK
        val paths = mutableListOf<String>()
        val countries = mutableListOf<String?>()
        val catalogs = mutableListOf<String?>()
        val froms = mutableListOf<Long?>()
        val api = api { request ->
            paths += request.url.encodedPath
            if (request.url.encodedPath == "/countries") {
                respondJson(countriesBody ?: fixture())
            } else {
                countries += request.url.parameters["country"]
                catalogs += request.url.parameters["catalogs"]
                froms += request.url.parameters["from"]?.toLong()
                if (changesStatus == HttpStatusCode.OK) {
                    respondJson("""{"changes":[],"shows":{},"hasMore":false}""")
                } else {
                    respond("{}", changesStatus)
                }
            }
        }
    }

    private class FakeStore(var chosen: String? = null, var countries: NewsCountries? = null) : NewsCountryStore {
        override suspend fun newsCountries(): NewsCountries? = countries

        override suspend fun chosenNewsCountry(): String? = chosen

        override suspend fun storeNewsCountries(countries: NewsCountries, sealed: SealedSecret) {
            this.countries = countries
        }

        override suspend fun dropNewsCountries(sealed: SealedSecret) {
            countries = null
        }
    }

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        NewsApi(HttpClient(MockEngine(handler)) { expectSuccess = false }, "https://mock.test")

    private fun MockRequestHandleScope.respondJson(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun fixture(): String = requireNotNull(javaClass.classLoader?.getResource("news/countries.json")).readText()

    private companion object {
        const val KEY = "test-key"
        const val NOW = 1764800000000L
        val CREDENTIAL = NewsCredential(KEY, SealedSecret("iv", "data"))
    }
}
