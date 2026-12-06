package app.cue.launcher.tv.news

import app.cue.launcher.tv.settings.NEWS_ALL_GENRES
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.SealedSecret
import app.cue.launcher.tv.settings.newsKeyStatusOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class NewsItemTest {

    @Test
    fun `only services installed here and only the last 31 days are shown, newest first`() {
        val rows = listOf(
            row("old", offer("old", "netflix", NOW - 32 * DAY)),
            row("gone", offer("gone", "hbo", NOW - DAY)),
            row("a", offer("a", "netflix", NOW - 3 * DAY)),
            row("b", offer("b", "netflix", NOW - DAY)),
        )

        val items = newsItemsOf(rows, mapOf("netflix" to NETFLIX_TV), NOW)

        assertEquals(listOf("b", "a"), items.map { it.key })
        assertEquals(NETFLIX_TV, items.first().servicePackage)
    }

    @Test
    fun `a show new on two services is shown once, on the one installed it is newest on`() {
        val rows = listOf(
            row(
                "x",
                offer("x", "netflix", NOW - 5 * DAY),
                offer("x", "disney", NOW - 2 * DAY),
                offer("x", "hbo", NOW - DAY),
            ),
        )

        val item = newsItemsOf(rows, mapOf("netflix" to NETFLIX_TV, "disney" to DISNEY), NOW).single()

        assertEquals("disney", item.serviceName)
        assertEquals(DISNEY, item.servicePackage)
    }

    @Test
    fun `the services map to the packages installed, the first listed winning`() {
        val services = listOf(NewsService("hbo", listOf("max.new", "max.old"), verifiedOnTv = false))

        assertEquals(mapOf("hbo" to "max.new"), installedServices(setOf("max.old", "max.new"), services))
        assertEquals(mapOf("hbo" to "max.old"), installedServices(setOf("max.old"), services))
        assertEquals(emptyMap<String, String>(), installedServices(setOf("other"), services))
    }

    @Test
    fun `the catalogs ask for what a subscription includes`() {
        assertEquals("netflix.subscription", catalogOf("netflix"))
        assertTrue(newsServices.any { it.packages.contains("com.netflix.ninja") })
    }

    @Test
    fun `genres are named by the launcher, an unknown one keeps the API's name`() {
        val show = NewsShowEntity(
            "x", "x", false, null, null, null, null, null, null,
            listOf(NewsGenre("comedy", "Comedy"), NewsGenre("newgenre", "New Genre")),
            null, null,
        )
        val rows = listOf(NewsShowWithOffers(show, listOf(offer("x", "netflix", NOW))))
        val named = { genre: NewsGenre -> if (genre.id == "comedy") "Komedie" else genre.name }

        val item = newsItemsOf(rows, mapOf("netflix" to NETFLIX_TV), NOW, named).single()

        assertEquals(listOf("Komedie", "New Genre"), item.genres.map { it.name })
        assertEquals(app.cue.launcher.tv.R.string.tv_genre_comedy, genreNameRes("comedy"))
        assertNull(genreNameRes("newgenre"))
    }

    @Test
    fun `genre choices count the cards that carry each genre, most common first`() {
        val items = listOf(item("1", "comedy", "drama"), item("2", "comedy"), item("3", "crime"))

        assertEquals(
            listOf(
                GenreChoice("comedy", "comedy-name", 2),
                GenreChoice("crime", "crime-name", 1),
                GenreChoice("drama", "drama-name", 1),
            ),
            genreChoicesOf(items),
        )
    }

    @Test
    fun `an adult profile defaults to comedy, a child's to family then animation`() {
        assertEquals("comedy", effectiveGenre(null, kid = false, present = setOf("comedy", "family")))
        assertEquals("family", effectiveGenre(null, kid = true, present = setOf("comedy", "family", "animation")))
        assertEquals("animation", effectiveGenre(null, kid = true, present = setOf("comedy", "animation")))
        assertNull(effectiveGenre(null, kid = false, present = setOf("drama")))
    }

    @Test
    fun `a chosen genre applies while cards carry it, all genres otherwise`() {
        assertEquals("drama", effectiveGenre("drama", kid = false, present = setOf("comedy", "drama")))
        assertNull(effectiveGenre("drama", kid = false, present = setOf("comedy")))
        assertNull(effectiveGenre(NEWS_ALL_GENRES, kid = false, present = setOf("comedy")))
    }

    @Test
    fun `the News row filters by the genre, all of it without one`() {
        val items = listOf(item("1", "comedy"), item("2", "drama"), item("3", "comedy", "drama"))

        assertEquals(listOf("1", "3"), items.inGenre("comedy").map { it.key })
        assertEquals(items, items.inGenre(null))
    }

    @Test
    fun `Discover has everything first, then the design's genres that have cards`() {
        val items = listOf(item("1", "comedy"), item("2", "crime"), item("3", "western"))

        val rows = discoverRowsOf(items)

        assertEquals(listOf(DISCOVER_ALL, "comedy", "crime"), rows.map { it.id })
        assertEquals(items, rows.first().items)
        assertEquals("crime-name", rows[2].genre?.name)
        assertTrue(discoverRowsOf(emptyList()).isEmpty())
    }

    @Test
    fun `a stored key is trusted only when the Keystore opens it and the API has not turned it down`() {
        val sealed = SealedSecret("iv", "data")

        assertEquals(NewsKeyStatus.Unset, newsKeyStatusOf(null, rejected = false) { "key" })
        assertEquals(NewsKeyStatus.Usable, newsKeyStatusOf(sealed, rejected = false) { "key" })
        assertEquals(NewsKeyStatus.Unreadable, newsKeyStatusOf(sealed, rejected = false) { null })
        assertEquals(NewsKeyStatus.Rejected, newsKeyStatusOf(sealed, rejected = true) { "key" })
    }

    @Test
    fun `the API's language follows the TV's, Czech or English`() {
        assertEquals("en", apiLanguageOf("cs"))
        assertEquals("en", apiLanguageOf("en"))
        assertEquals("de", apiLanguageOf("de"))
        assertEquals("en", apiLanguageOf("pl"))
    }

    private fun row(id: String, vararg offers: NewsOfferEntity) = NewsShowWithOffers(
        NewsShowEntity(id, id, false, null, null, null, null, null, null, emptyList(), null, null),
        offers.toList(),
    )

    private fun offer(showId: String, service: String, addedAt: Long) =
        NewsOfferEntity(showId, service, service, null, addedAt)

    private companion object {
        val DAY = TimeUnit.DAYS.toMillis(1)
        const val NOW = 1_764_800_000_000L
        const val NETFLIX_TV = "com.netflix.ninja"
        const val DISNEY = "com.disney.disneyplus"
    }
}

internal fun item(key: String, vararg genres: String, addedAt: Long = 0) = NewsItem(
    key = key,
    title = key,
    series = false,
    year = null,
    overview = null,
    rating = null,
    runtimeMinutes = null,
    seasonCount = null,
    episodeCount = null,
    genres = genres.map { NewsGenre(it, "$it-name") },
    posterUrl = null,
    backdropUrl = null,
    serviceName = "Netflix",
    servicePackage = "com.netflix.ninja",
    link = null,
    addedAt = addedAt,
)
