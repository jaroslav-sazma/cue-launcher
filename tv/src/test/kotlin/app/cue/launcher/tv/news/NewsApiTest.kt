package app.cue.launcher.tv.news

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeStringUtf8
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class NewsApiTest {

    @Test
    fun `a page parses with the shows beside the changes, unknown fields ignored`() = runTest {
        val api = api { respondJson(fixture("changes-page1.json")) }

        val page = api.changes(query(), KEY)

        assertEquals(3, page.changes.size)
        assertTrue(page.hasMore)
        assertEquals("1764600000:1500", page.nextCursor)
        val show = page.shows.getValue("82")
        assertEquals("Svatební komedie", show.title)
        assertEquals(listOf("comedy", "romance"), show.genres.map { it.id })
        assertEquals(71, show.rating)
        assertEquals(104, show.runtime)
        assertEquals("https://img/b82-1080.jpg", show.imageSet?.horizontalBackdrop?.get("w1080"))
        assertEquals(1764700000L, show.streamingOptions.getValue("cz").single().availableSince)
    }

    @Test
    fun `a show missing its images, overview and rating still parses`() = runTest {
        val api = api { respondJson(fixture("changes-page2.json")) }

        val page = api.changes(query(), KEY)

        val show = page.shows.getValue("99")
        assertNull(show.imageSet)
        assertNull(show.overview)
        assertNull(show.rating)
        assertFalse(page.hasMore)
        assertNull(page.nextCursor)
    }

    @Test
    fun `the request carries the key, the host, and the documented parameters`() = runTest {
        var seen: HttpRequestData? = null
        val api = api { request ->
            seen = request
            respondJson("""{"changes":[],"shows":{},"hasMore":false}""")
        }

        api.changes(query(cursor = "c:1"), KEY)

        val request = requireNotNull(seen)
        assertEquals("/changes", request.url.encodedPath)
        assertEquals(KEY, request.headers["X-RapidAPI-Key"])
        assertEquals("streaming-availability.p.rapidapi.com", request.headers["X-RapidAPI-Host"])
        val parameters = request.url.parameters
        assertEquals("cz", parameters["country"])
        assertEquals("new", parameters["change_type"])
        assertEquals("show", parameters["item_type"])
        assertEquals("netflix.subscription,disney.subscription", parameters["catalogs"])
        assertEquals("1764000000", parameters["from"])
        assertEquals("cs", parameters["output_language"])
        assertEquals("desc", parameters["order_direction"])
        assertEquals("c:1", parameters["cursor"])
    }

    @Test
    fun `a Movie of the Night key goes to its own host in its own header`() = runTest {
        var seen: HttpRequestData? = null
        val client = HttpClient(MockEngine { request ->
            seen = request
            respondJson("""{"changes":[],"shows":{},"hasMore":false}""")
        })

        NewsApi(client).changes(query(), "motn-key-v4-abc")

        val request = requireNotNull(seen)
        assertEquals("api.movieofthenight.com", request.url.host)
        assertEquals("/v4/changes", request.url.encodedPath)
        assertEquals("motn-key-v4-abc", request.headers["X-API-Key"])
        assertNull(request.headers["X-RapidAPI-Key"])
    }

    @Test
    fun `any other key is a RapidAPI one`() = runTest {
        var seen: HttpRequestData? = null
        val client = HttpClient(MockEngine { request ->
            seen = request
            respondJson("""{"changes":[],"shows":{},"hasMore":false}""")
        })

        NewsApi(client).changes(query(), "0123456789abcdef")

        val request = requireNotNull(seen)
        assertEquals("streaming-availability.p.rapidapi.com", request.url.host)
        assertEquals("/changes", request.url.encodedPath)
        assertNull(request.headers["X-API-Key"])
        assertEquals(NewsProvider.RapidApi, NewsProvider.of("0123456789abcdef"))
    }

    @ParameterizedTest
    @CsvSource("401, KeyRejected", "403, KeyRejected", "429, QuotaExceeded", "500, Transient", "503, Transient")
    fun `an error status names what it means for the refresh`(status: Int, kind: NewsApiException.Kind) = runTest {
        val api = api { respond("{}", HttpStatusCode.fromValue(status)) }

        val failure = assertThrows<NewsApiException> { api.changes(query(), KEY) }

        assertEquals(kind, failure.kind)
    }

    @Test
    fun `a body that is not the page is a failure worth retrying`() = runTest {
        val api = api { respondJson("<html>gateway</html>") }

        val failure = assertThrows<NewsApiException> { api.changes(query(), KEY) }

        assertEquals(NewsApiException.Kind.Transient, failure.kind)
    }

    @Test
    fun `a connection lost while the body streams in is a failure worth retrying`() = runTest {
        val api = api {
            val body = ByteChannel()
            body.writeStringUtf8("""{"changes":[""")
            body.flush()
            body.cancel(IOException("Connection reset"))
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        val failure = assertThrows<NewsApiException> { api.changes(query(), KEY) }

        assertEquals(NewsApiException.Kind.Transient, failure.kind)
    }

    @Test
    fun `a body up to the cap parses, one byte more is a failure worth retrying`() = runTest {
        val page = """{"changes":[],"shows":{},"hasMore":false}"""
        val atCap = page.padEnd(NewsApi.MAX_BODY_BYTES.toInt(), ' ')
        val json = headersOf(HttpHeaders.ContentType, "application/json")

        assertFalse(api { respond(atCap, HttpStatusCode.OK, json) }.changes(query(), KEY).hasMore)

        val streamed = api { respond("$atCap ".toByteArray(), HttpStatusCode.OK, json) }
        val failure = assertThrows<NewsApiException> { streamed.changes(query(), KEY) }
        assertEquals(NewsApiException.Kind.Transient, failure.kind)
    }

    @Test
    fun `a declared length past the cap is refused before the body is read`() = runTest {
        // Never closed: reading it would wait for good.
        val api = api {
            val body = ByteChannel()
            body.writeStringUtf8("{}")
            body.flush()
            val headers = headersOf(
                HttpHeaders.ContentType to listOf("application/json"),
                HttpHeaders.ContentLength to listOf((NewsApi.MAX_BODY_BYTES + 1).toString()),
            )
            respond(body, HttpStatusCode.OK, headers)
        }

        val failure = assertThrows<NewsApiException> { api.countries(KEY) }

        assertEquals(NewsApiException.Kind.Transient, failure.kind)
        assertEquals("Body over ${NewsApi.MAX_BODY_BYTES} bytes", failure.message)
    }

    @Test
    fun `a redirect is not followed, so the key never reaches the host it names`() = runTest {
        val hosts = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            hosts += request.url.host
            if (request.url.host == "mock.test") {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://elsewhere.test/changes"))
            } else {
                respondJson("""{"changes":[],"shows":{},"hasMore":false}""")
            }
        }) { newsClientConfig() }

        val failure = assertThrows<NewsApiException> { NewsApi(client, "https://mock.test").changes(query(), KEY) }

        assertEquals(NewsApiException.Kind.Transient, failure.kind)
        assertEquals(listOf("mock.test"), hosts)
    }

    @ParameterizedTest
    @CsvSource("abc\u0001def", "klíč-123", "'abc def'")
    fun `a key no header can carry is rejected before any request instead of failing the worker`(key: String) =
        runTest {
            var asked = false
            val api = api {
                asked = true
                respondJson("{}")
            }

            val failure = assertThrows<NewsApiException> { api.countries(key) }

            assertEquals(NewsApiException.Kind.KeyRejected, failure.kind)
            assertFalse(asked)
            assertNull(failure.cause)
        }

    @Test
    fun `a failure of the engine or the answer is never taken for a rejected key`() = runTest {
        val api = api { throw IllegalArgumentException("Unexpected") }

        val failure = assertThrows<IllegalArgumentException> { api.countries(KEY) }

        assertEquals("Unexpected", failure.message)
    }

    @Test
    fun `the refresh follows the cursor until the last page`() = runTest {
        val cursors = mutableListOf<String?>()
        val api = api { request ->
            val cursor = request.url.parameters["cursor"]
            cursors += cursor
            respondJson(fixture(if (cursor == null) "changes-page1.json" else "changes-page2.json"))
        }
        val dao = FakeDao()

        val outcome = NewsRefresher(api, dao, clock = { NOW }, log = {})
            .refresh(KEY, setOf("netflix", "disney"), "cs", COUNTRY, force = false)

        assertEquals(RefreshOutcome.Done(requests = 2, shows = 3), outcome)
        assertEquals(listOf(null, "1764600000:1500"), cursors)
        assertEquals(setOf("82", "1500", "99"), dao.shows.keys)
        assertEquals(setOf("netflix", "disney"), dao.coverage.keys)
    }

    @Test
    fun `a hidden title stays hidden while its show is cached and goes with the show`() = runTest {
        val api = api { request ->
            val cursor = request.url.parameters["cursor"]
            respondJson(fixture(if (cursor == null) "changes-page1.json" else "changes-page2.json"))
        }
        val dao = FakeDao()
        dao.shows["old"] =
            NewsShowEntity("old", "Old", false, null, null, null, null, null, null, emptyList(), null, null)
        dao.offers["old" to "netflix"] = NewsOfferEntity("old", "netflix", "Netflix", null, addedAt = 0L)
        dao.hidden += setOf("old", "82")

        NewsRefresher(api, dao, clock = { NOW }, log = {})
            .refresh(KEY, setOf("netflix", "disney"), "cs", COUNTRY, force = false)

        assertEquals(setOf("82"), dao.hidden)
    }

    @Test
    fun `a refresh stops at the page cap even when the API has more`() = runTest {
        var requests = 0
        val api = api {
            requests++
            respondJson("""{"changes":[],"shows":{},"hasMore":true,"nextCursor":"more"}""")
        }

        NewsRefresher(api, FakeDao(), clock = { NOW }, log = {})
            .refresh(KEY, setOf("netflix"), "en", COUNTRY, force = false)

        assertEquals(MAX_PAGES, requests)
    }

    @Test
    fun `a rejected key stops the refresh and stores nothing`() = runTest {
        val api = api { respond("", HttpStatusCode.Unauthorized) }
        val dao = FakeDao()

        val outcome = NewsRefresher(api, dao, clock = { NOW }, log = {})
            .refresh(KEY, setOf("netflix"), "cs", COUNTRY, force = true)

        assertEquals(RefreshOutcome.KeyRejected, outcome)
        assertTrue(dao.shows.isEmpty())
        assertTrue(dao.coverage.isEmpty())
    }

    @Test
    fun `a failed page keeps the coverage, so the next run asks for the same window`() = runTest {
        var requests = 0
        val api = api {
            requests++
            if (requests == 1) respondJson(fixture("changes-page1.json")) else respond("", HttpStatusCode.BadGateway)
        }
        val dao = FakeDao()

        val outcome = NewsRefresher(api, dao, clock = { NOW }, log = {})
            .refresh(KEY, setOf("netflix"), "cs", COUNTRY, force = false)

        assertEquals(RefreshOutcome.Failed, outcome)
        assertTrue(dao.coverage.isEmpty())
    }

    @Test
    fun `a failed second plan keeps the first one stored, and the retry asks only for the rest`() = runTest {
        val catalogs = mutableListOf<String?>()
        var failing = true
        val api = api { request ->
            val asked = request.url.parameters["catalogs"]
            catalogs += asked
            if (asked == "hbo.subscription" && failing) {
                respond("", HttpStatusCode.BadGateway)
            } else {
                respondJson(fixture("changes-page2.json"))
            }
        }
        val dao = FakeDao()
        dao.coverage["netflix"] = NewsCoverageEntity("netflix", NOW - TimeUnit.DAYS.toMillis(1))

        val first = NewsRefresher(api, dao, clock = { NOW }, log = {})
            .refresh(KEY, setOf("netflix", "hbo"), "cs", COUNTRY, force = false)

        assertEquals(RefreshOutcome.Failed, first)
        assertEquals(listOf("netflix.subscription", "hbo.subscription"), catalogs)
        assertEquals(NOW, dao.coverage.getValue("netflix").coveredUntil)
        assertFalse("hbo" in dao.coverage)
        assertTrue(dao.shows.isNotEmpty())

        catalogs.clear()
        failing = false
        val retry = NewsRefresher(api, dao, clock = { NOW + TimeUnit.MINUTES.toMillis(30) }, log = {})
            .refresh(KEY, setOf("netflix", "hbo"), "cs", COUNTRY, force = false)

        assertTrue(retry is RefreshOutcome.Done)
        assertEquals(listOf("hbo.subscription"), catalogs)
        assertTrue("hbo" in dao.coverage)
    }

    @Test
    fun `nothing is asked for a service fetched a moment ago`() = runTest {
        var requests = 0
        val api = api {
            requests++
            respondJson("""{"changes":[],"shows":{},"hasMore":false}""")
        }
        val dao = FakeDao()
        dao.coverage["netflix"] = NewsCoverageEntity("netflix", NOW - TimeUnit.HOURS.toMillis(1))

        val outcome = NewsRefresher(api, dao, clock = { NOW }, log = {})
            .refresh(KEY, setOf("netflix"), "cs", COUNTRY, force = false)

        assertEquals(RefreshOutcome.Done(requests = 0, shows = 0), outcome)
        assertEquals(0, requests)
    }

    private fun api(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        NewsApi(HttpClient(MockEngine(handler)) { expectSuccess = false }, "https://mock.test")

    private fun MockRequestHandleScope.respondJson(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun query(cursor: String? = null) = ChangesQuery(
        country = COUNTRY,
        catalogs = listOf("netflix.subscription", "disney.subscription"),
        fromSeconds = 1764000000,
        language = "cs",
        cursor = cursor,
    )

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("news/$name")).readText()

    private companion object {
        const val KEY = "test-key"
        const val COUNTRY = "cz"
        const val NOW = 1764800000000L
    }
}

// catalog is the country the cache is filled for; the tests ask for the Czech one.
internal class FakeDao(var catalog: String? = "cz") : NewsDao {
    val shows = LinkedHashMap<String, NewsShowEntity>()
    val offers = LinkedHashMap<Pair<String, String>, NewsOfferEntity>()
    val coverage = LinkedHashMap<String, NewsCoverageEntity>()

    override fun observe(): Flow<List<NewsShowWithOffers>> =
        flowOf(shows.values.map { show -> NewsShowWithOffers(show, offers.values.filter { it.showId == show.id }) })

    override suspend fun coverage(): List<NewsCoverageEntity> = coverage.values.toList()

    override suspend fun upsertShows(shows: List<NewsShowEntity>) {
        shows.forEach { this.shows[it.id] = it }
    }

    override suspend fun upsertOffers(offers: List<NewsOfferEntity>) {
        offers.forEach { this.offers[it.showId to it.serviceId] = it }
    }

    override suspend fun upsertCoverage(coverage: List<NewsCoverageEntity>) {
        coverage.forEach { this.coverage[it.serviceId] = it }
    }

    override suspend fun deleteOffersBefore(before: Long) {
        offers.values.removeAll { it.addedAt < before }
    }

    override suspend fun deleteShowsWithoutOffers() {
        shows.keys.retainAll(offers.values.map { it.showId }.toSet())
    }

    val hidden = LinkedHashSet<String>()

    override suspend fun catalogCountry(): String? = catalog

    override fun observeCatalogCountry(): Flow<String?> = flowOf(catalog)

    override suspend fun deleteAllOffers() = offers.clear()

    override suspend fun deleteAllShows() = shows.clear()

    override suspend fun deleteAllCoverage() = coverage.clear()

    override suspend fun upsertCatalog(catalog: NewsCatalogEntity) {
        this.catalog = catalog.country
    }

    override suspend fun deleteHiddenWithoutShows() {
        hidden.retainAll(shows.keys)
    }
}
