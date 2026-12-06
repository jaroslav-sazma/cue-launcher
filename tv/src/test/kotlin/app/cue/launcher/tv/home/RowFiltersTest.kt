package app.cue.launcher.tv.home

import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueKind
import app.cue.launcher.tv.news.item
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class RowFiltersTest {

    @Test
    fun `the Continue panel offers all, then only the services in the row with their counts, commonest first`() {
        val items = listOf(
            continueItem("a", JELLYFIN, "Jellyfin"),
            continueItem("b", NETFLIX, "Netflix"),
            continueItem("c", NETFLIX, "Netflix"),
            continueItem("d", SKY, "SkyShowtime"),
        )

        val options = continueFilterOptions(items)

        assertEquals(FilterOption<ContinueFilter>(ContinueFilter.All, 4), options.first())
        assertEquals(
            listOf("Netflix" to 2, "Jellyfin" to 1, "SkyShowtime" to 1),
            options.filter { it.group == FilterGroup.Service }.map { it.label to it.count },
        )
        assertEquals(
            listOf(NETFLIX, JELLYFIN, SKY),
            options.mapNotNull { (it.filter as? ContinueFilter.Service)?.packageName },
        )
    }

    @Test
    fun `a service without a label is named by its package`() {
        val options = continueFilterOptions(listOf(continueItem("a", NETFLIX, label = null)))

        assertEquals(NETFLIX, options.single { it.group == FilterGroup.Service }.label)
    }

    @Test
    fun `the time choices count what matches them and leave out the ones that match nothing`() {
        val items = listOf(
            continueItem("short-episode", NETFLIX, kind = ContinueKind.Series, remainingMinutes = 12),
            continueItem("long-episode", NETFLIX, kind = ContinueKind.Series, remainingMinutes = 45),
            continueItem("clip", NETFLIX, kind = ContinueKind.Other, remainingMinutes = null),
        )

        val times = continueFilterOptions(items).filter { it.group == FilterGroup.Time }

        assertEquals(
            listOf<ContinueFilter>(ContinueFilter.Short, ContinueFilter.Series),
            times.map { it.filter },
        )
        assertEquals(listOf(1, 2), times.map { it.count })
    }

    @Test
    fun `an empty row offers all alone`() {
        assertEquals(listOf(FilterOption<ContinueFilter>(ContinueFilter.All, 0)), continueFilterOptions(emptyList()))
    }

    @ParameterizedTest
    @CsvSource(
        "0, true",
        "60000, true",
        "1799999, true",
        "1800000, true",
        "1800001, false",
        "1820000, false",
        "3600000, false",
    )
    fun `up to 30 minutes is what the hero would round up to 30 min or less`(remaining: Long, short: Boolean) {
        val item = continueItem("a", NETFLIX).copy(positionMillis = HOUR - remaining, durationMillis = HOUR)

        assertEquals(short, ContinueFilter.Short.matches(item))
    }

    @Test
    fun `a title without a known remaining time is never short`() {
        assertFalse(ContinueFilter.Short.matches(continueItem("a", NETFLIX, remainingMinutes = null)))
    }

    @Test
    fun `series and movies go by the kind Watch Next gives`() {
        val episode = continueItem("e", NETFLIX, kind = ContinueKind.Series)
        val movie = continueItem("m", NETFLIX, kind = ContinueKind.Movie)

        assertTrue(ContinueFilter.Series.matches(episode))
        assertFalse(ContinueFilter.Series.matches(movie))
        assertTrue(ContinueFilter.Movies.matches(movie))
        assertTrue(ContinueFilter.Service(NETFLIX).matches(movie))
        assertFalse(ContinueFilter.Service(JELLYFIN).matches(movie))
    }

    @Test
    fun `the News panel offers all genres, then every genre a title carries, with the default marked`() {
        val items = listOf(item("1", "comedy", "drama"), item("2", "comedy"), item("3", "crime"))

        val options = newsFilterOptions(items, default = "comedy")

        assertEquals(
            listOf(NEWS_ALL_GENRES to 3, "comedy" to 2, "crime" to 1, "drama" to 1),
            options.map { it.filter to it.count },
        )
        assertEquals(listOf("comedy"), options.filter { it.isDefault }.map { it.filter })
    }

    @Test
    fun `with all genres for a default, all genres is the line marked`() {
        val options = newsFilterOptions(listOf(item("1", "comedy")), default = null)

        assertEquals(listOf(NEWS_ALL_GENRES), options.filter { it.isDefault }.map { it.filter })
    }

    @Test
    fun `the row's choice wins over the default, and a genre no title carries falls back to the default`() {
        val present = setOf("comedy", "drama")

        assertEquals("comedy", appliedGenre(choice = null, default = "comedy", present))
        assertEquals("drama", appliedGenre(choice = "drama", default = "comedy", present))
        assertEquals(null, appliedGenre(choice = NEWS_ALL_GENRES, default = "comedy", present))
        assertEquals("comedy", appliedGenre(choice = "western", default = "comedy", present))
    }

    @Test
    fun `the line that stands for all genres is the one shown without a genre`() {
        val all = FilterOption(NEWS_ALL_GENRES, 3)
        val comedy = FilterOption("comedy", 2)

        assertTrue(all.shows(null))
        assertFalse(all.shows("comedy"))
        assertTrue(comedy.shows("comedy"))
    }

    companion object {
        const val NETFLIX = "com.netflix.ninja"
        const val JELLYFIN = "org.jellyfin.androidtv"
        const val SKY = "com.skyshowtime.skyshowtime.google"
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE

        fun continueItem(
            key: String,
            packageName: String,
            label: String? = "Service",
            kind: ContinueKind = ContinueKind.Other,
            remainingMinutes: Int? = 40,
        ) = ContinueItem(
            key = key,
            packageName = packageName,
            serviceLabel = label,
            title = key,
            seasonNumber = null,
            episodeNumber = null,
            imageUri = null,
            intentUri = null,
            positionMillis = remainingMinutes?.let { HOUR - it * MINUTE },
            durationMillis = remainingMinutes?.let { HOUR },
            lastEngagementMillis = 0L,
            kind = kind,
        )
    }
}
