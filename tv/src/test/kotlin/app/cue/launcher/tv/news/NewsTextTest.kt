package app.cue.launcher.tv.news

import app.cue.launcher.tv.continuewatching.LaunchTarget
import app.cue.launcher.tv.continuewatching.XmlText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class NewsTextTest {

    @ParameterizedTest
    @CsvSource(
        "0, dnes, today",
        "1, včera, yesterday",
        "2, před 2 dny, 2 days ago",
        "4, před 4 dny, 4 days ago",
        "5, před 5 dny, 5 days ago",
        "13, před 13 dny, 13 days ago",
        "14, před 2 týdny, 2 weeks ago",
        "20, před 2 týdny, 2 weeks ago",
        "21, před 3 týdny, 3 weeks ago",
        "30, před 4 týdny, 4 weeks ago",
    )
    fun `added reads in calendar days, then weeks`(days: Long, czechText: String, englishText: String) {
        val now = at(2026, 12, 5, 9, 0)
        val added = at(2026, 12, 5, 7, 30) - days * DAY

        assertEquals(czechText, addedAgoText(added, now, ZONE, czech))
        assertEquals(englishText, addedAgoText(added, now, ZONE, english))
    }

    @Test
    fun `a title added late last night is yesterday's in the morning`() {
        assertEquals("včera", addedAgoText(at(2026, 12, 4, 23, 50), at(2026, 12, 5, 0, 10), ZONE, czech))
    }

    @Test
    fun `the kicker names the service and when, as the design writes it`() {
        val item = item("1", addedAt = at(2026, 12, 3, 12, 0))

        assertEquals("Novinka v Netflix · přidáno před 2 dny", newsKickerOf(item, at(2026, 12, 5, 12, 0), ZONE, czech))
        assertEquals("New on Netflix · added 2 days ago", newsKickerOf(item, at(2026, 12, 5, 12, 0), ZONE, english))
    }

    @Test
    fun `a movie's meta has its year, kind, length and genres`() {
        val movie = item("1", "comedy", "romance").copy(
            year = 2026,
            runtimeMinutes = 104,
            genres = listOf(NewsGenre("comedy", "Komedie"), NewsGenre("romance", "Romantický")),
        )

        assertEquals(listOf("2026", "Film", "1 h 44 min", "Komedie, Romantický"), newsMetaOf(movie, czech))
        assertEquals(listOf("2026", "Movie", "1 h 44 min", "Komedie, Romantický"), newsMetaOf(movie, english))
    }

    @ParameterizedTest
    @CsvSource("1, 1 díl, 1 episode", "3, 3 díly, 3 episodes", "8, 8 dílů, 8 episodes", "22, 22 dílů, 22 episodes")
    fun `a series counts its episodes with the right Czech plural`(episodes: Int, czech: String, english: String) {
        val series = item("1").copy(series = true, year = 2025, episodeCount = episodes, runtimeMinutes = 55)

        assertEquals(listOf("2025", "Seriál", czech, "55 min"), newsMetaOf(series, NewsTextTest.czech))
        assertEquals(listOf("2025", "Series", english, "55 min"), newsMetaOf(series, NewsTextTest.english))
    }

    @Test
    fun `a series without an episode count falls back to its seasons, and nothing unknown is said`() {
        val series = item("1").copy(series = true, seasonCount = 3)

        assertEquals(listOf("Seriál", "3 řady"), newsMetaOf(series, czech))
        assertEquals(listOf("Movie"), newsMetaOf(item("2"), english))
    }

    @Test
    fun `lengths are hours and minutes, whichever there are`() {
        assertEquals("55 min", runtimeText(55, czech))
        assertEquals("2 h", runtimeText(120, czech))
        assertEquals("1 h 4 min", runtimeText(64, english))
    }

    @Test
    fun `the rating is out of ten with one decimal in the locale's way`() {
        assertEquals("7,1", ratingText(71, Locale.forLanguageTag("cs")))
        assertEquals("7.1", ratingText(71, Locale.ENGLISH))
        assertEquals("10,0", ratingText(100, Locale.forLanguageTag("cs")))
        assertNull(ratingText(null, Locale.ENGLISH))
    }

    @Test
    fun `OK opens the web link in the service's app first, then the app itself`() {
        val withLink = item("1").copy(link = "https://www.netflix.com/title/1")
        val odd = item("2").copy(link = "intent://evil#Intent;end")
        val plain = item("4").copy(link = "http://www.netflix.com/title/4")

        assertEquals(
            listOf(LaunchTarget.DeepLink("https://www.netflix.com/title/1"), LaunchTarget.App("com.netflix.ninja")),
            newsLaunchTargetsOf(withLink),
        )
        assertEquals(listOf(LaunchTarget.App("com.netflix.ninja")), newsLaunchTargetsOf(odd))
        assertEquals(listOf(LaunchTarget.App("com.netflix.ninja")), newsLaunchTargetsOf(plain))
        assertEquals(listOf(LaunchTarget.App("com.netflix.ninja")), newsLaunchTargetsOf(item("3")))
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZONE).toInstant().toEpochMilli()

    private companion object {
        val ZONE: ZoneId = ZoneId.of("Europe/Prague")
        const val DAY = 86_400_000L
        val czech = XmlText.czech
        val english = XmlText.english
    }
}
