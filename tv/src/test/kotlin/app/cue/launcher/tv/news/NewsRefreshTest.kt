package app.cue.launcher.tv.news

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class NewsRefreshTest {

    @Test
    fun `a service never fetched gets the whole 31 days, just inside the API's limit`() {
        val plans = planRefresh(listOf("netflix"), coverage = emptyMap(), now = NOW, force = false)

        val plan = plans.single()
        assertEquals(listOf("netflix"), plan.serviceIds)
        assertTrue(plan.fromMillis > NOW - DAYS_31)
        assertTrue(plan.fromMillis <= NOW - DAYS_31 + TimeUnit.HOURS.toMillis(1))
    }

    @Test
    fun `a service fetched yesterday is asked again from two days before that`() {
        val yesterday = NOW - DAY
        val coverage = mapOf("netflix" to yesterday, "disney" to yesterday)
        val plans = planRefresh(listOf("netflix", "disney"), coverage, NOW, force = false)

        assertEquals(listOf(RequestPlan(listOf("disney", "netflix"), yesterday - 2 * DAY)), plans)
    }

    @Test
    fun `a window never reaches past 31 days, however old the last fetch`() {
        val plans = planRefresh(listOf("netflix"), mapOf("netflix" to NOW - 60 * DAY), NOW, force = false)

        assertTrue(plans.single().fromMillis > NOW - DAYS_31)
    }

    @Test
    fun `a newly installed service gets a request of its own and does not widen the others`() {
        val yesterday = NOW - DAY
        val plans = planRefresh(listOf("netflix", "hbo"), mapOf("netflix" to yesterday), NOW, force = false)

        assertEquals(2, plans.size)
        assertEquals(RequestPlan(listOf("netflix"), yesterday - 2 * DAY), plans[0])
        assertEquals(listOf("hbo"), plans[1].serviceIds)
        assertTrue(plans[1].fromMillis < NOW - 30 * DAY)
    }

    @Test
    fun `a coverage from the future, left by a clock set back since, does not stall the refresh`() {
        val plans = planRefresh(listOf("netflix"), mapOf("netflix" to NOW + 10 * DAY), NOW, force = false)

        val plan = plans.single()
        assertEquals(listOf("netflix"), plan.serviceIds)
        assertTrue(plan.fromMillis < NOW - 30 * DAY)
    }

    @Test
    fun `a service reinstalled after weeks gets the whole window and does not widen the others`() {
        val yesterday = NOW - DAY
        val coverage = mapOf("netflix" to yesterday, "hbo" to NOW - 45 * DAY)
        val plans = planRefresh(listOf("netflix", "hbo"), coverage, NOW, force = false)

        assertEquals(2, plans.size)
        assertEquals(RequestPlan(listOf("netflix"), yesterday - 2 * DAY), plans[0])
        assertEquals(listOf("hbo"), plans[1].serviceIds)
        assertTrue(plans[1].fromMillis < NOW - 30 * DAY)
    }

    @Test
    fun `a service fetched hours ago is skipped unless the refresh is forced`() {
        val recent = mapOf("netflix" to NOW - TimeUnit.HOURS.toMillis(2))

        assertTrue(planRefresh(listOf("netflix"), recent, NOW, force = false).isEmpty())
        assertEquals(1, planRefresh(listOf("netflix"), recent, NOW, force = true).size)
    }

    @Test
    fun `changes map to shows for the wanted services only, with the fallbacks the API leaves room for`() {
        val page = ChangesPage(
            changes = listOf(
                change("1", "netflix", timestamp = 1_000, link = "https://n/1"),
                change("2", "disney", timestamp = null, link = null),
                change("3", "mubi", timestamp = 1_000, link = "https://m/3"),
                change("1", "netflix", timestamp = 2_000, link = "https://n/1b"),
            ),
            shows = mapOf(
                "1" to ShowDto(id = "1", title = "One", showType = "movie", releaseYear = 2026, runtime = 104),
                "2" to ShowDto(
                    id = "2",
                    title = "Two",
                    showType = "series",
                    firstAirYear = 2025,
                    episodeCount = 8,
                    imageSet = ImageSetDto(verticalPoster = mapOf("w720" to "https://p/2")),
                    streamingOptions = mapOf(
                        "cz" to listOf(
                            StreamingOptionDto(
                                service = ServiceDto("disney", "Disney+"),
                                link = "https://d/2",
                                availableSince = 500,
                            ),
                        ),
                    ),
                ),
                "3" to ShowDto(id = "3", title = "Three"),
            ),
        )

        val shows = fetchedShowsOf(page, wanted = setOf("netflix", "disney"), now = NOW, country = "cz")
            .associateBy { it.show.id }

        assertEquals(setOf("1", "2"), shows.keys)
        val one = shows.getValue("1")
        assertEquals(2_000_000L, one.offers.single().addedAt)
        assertEquals("https://n/1b", one.offers.single().link)
        assertEquals("netflix", one.offers.single().serviceName)
        assertEquals(2026, one.show.year)
        assertEquals(false, one.show.series)
        assertNull(one.show.posterUrl)
        val two = shows.getValue("2")
        assertEquals(true, two.show.series)
        assertEquals(2025, two.show.year)
        assertEquals(8, two.show.episodeCount)
        assertEquals("https://p/2", two.show.posterUrl)
        assertEquals("https://d/2", two.offers.single().link)
        assertEquals("Disney+", two.offers.single().serviceName)
        assertEquals(500_000L, two.offers.single().addedAt)
    }

    @Test
    fun `the poster prefers the card's width and the backdrop the TV's, else whatever there is`() {
        assertEquals("a", pickImage(mapOf("w720" to "b", "w240" to "a"), listOf("w240", "w360")))
        assertEquals("b", pickImage(mapOf("w720" to "b"), listOf("w240", "w360")))
        assertNull(pickImage(emptyMap(), listOf("w240")))
        assertNull(pickImage(null, listOf("w240")))
    }

    @Test
    fun `only a web address is kept for a show's image`() {
        assertEquals("https://img/p.jpg", webImageOf("https://img/p.jpg"))
        assertEquals("http://10.0.2.2/p.jpg", webImageOf("http://10.0.2.2/p.jpg"))
        assertNull(webImageOf("file:///data/data/app.cue.launcher/files/p.jpg"))
        assertNull(webImageOf("content://media/external/images/1"))
        assertNull(webImageOf(null))
    }

    @Test
    fun `a show met twice keeps each service's latest date`() {
        val show = NewsShowEntity("1", "One", false, null, null, null, null, null, null, emptyList(), null, null)
        val merged = merged(
            listOf(
                FetchedShow(show, listOf(offer("1", "netflix", 5))),
                FetchedShow(show, listOf(offer("1", "netflix", 9), offer("1", "hbo", 1))),
            ),
        )

        val dates = merged.single().offers.associate { it.serviceId to it.addedAt }
        assertEquals(mapOf("netflix" to 9L, "hbo" to 1L), dates)
    }

    private fun change(showId: String, service: String, timestamp: Long?, link: String?) = ChangeDto(
        changeType = "new",
        itemType = "show",
        showId = showId,
        service = ServiceDto(service),
        timestamp = timestamp,
        link = link,
    )

    private fun offer(showId: String, service: String, addedAt: Long) =
        NewsOfferEntity(showId, service, service, null, addedAt)

    private companion object {
        val DAY = TimeUnit.DAYS.toMillis(1)
        val DAYS_31 = 31 * DAY
        const val NOW = 1_764_800_000_000L
    }
}
