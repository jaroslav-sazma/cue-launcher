package app.cue.launcher.tv.continuewatching

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

// The texts come from the real strings.xml files, picked by the CLDR plural rule of each locale, so
// a wrong quantity choice and a wrong translation both fail here.
class ContinueTextTest {

    @ParameterizedTest
    @CsvSource(
        "0, ",
        "1, 0:1",
        "30000, 0:1",
        "60000, 0:1",
        "60001, 0:2",
        "1140000, 0:19",
        "3600000, 1:0",
        "3840000, 1:4",
    )
    fun `remaining time rounds up to whole minutes`(millis: Long, expected: String?) {
        val time = remainingTimeOf(millis)

        if (expected == null) {
            assertNull(time)
        } else {
            assertEquals(expected, "${time!!.hours}:${time.minutes}")
        }
    }

    @ParameterizedTest
    @CsvSource(
        "0, 1, Zbývá 1 min",
        "0, 2, Zbývají 2 min",
        "0, 4, Zbývají 4 min",
        "0, 5, Zbývá 5 min",
        "0, 19, Zbývá 19 min",
        "0, 22, Zbývá 22 min",
        "1, 0, Zbývá 1 h",
        "3, 0, Zbývají 3 h",
        "1, 4, Zbývá 1 h 4 min",
        "2, 30, Zbývají 2 h 30 min",
        "5, 2, Zbývá 5 h 2 min",
    )
    fun `Czech agrees the verb with the leading number`(hours: Int, minutes: Int, expected: String) {
        assertEquals(expected, remainingText(RemainingTime(hours, minutes), czech))
    }

    @ParameterizedTest
    @CsvSource(
        "0, 1, 1 min left",
        "0, 19, 19 min left",
        "1, 0, 1 h left",
        "1, 4, 1 h 4 min left",
        "2, 30, 2 h 30 min left",
    )
    fun `English reads the same in every number`(hours: Int, minutes: Int, expected: String) {
        assertEquals(expected, remainingText(RemainingTime(hours, minutes), english))
    }

    @Test
    fun `the hero meta joins season, episode and remaining time, leaving out what is missing`() {
        val episode = item(season = "2", episode = "5", position = 41 * MINUTE, duration = 60 * MINUTE)
        val movie = item(season = null, episode = null, position = 36 * MINUTE, duration = 100 * MINUTE)
        val unknown = item(season = null, episode = "3", position = null, duration = null)

        assertEquals(listOf("Řada 2", "Díl 5", "Zbývá 19 min"), heroMetaOf(episode, czech))
        assertEquals(listOf("Season 2", "Episode 5", "19 min left"), heroMetaOf(episode, english))
        assertEquals(listOf("Zbývá 1 h 4 min"), heroMetaOf(movie, czech))
        assertEquals(listOf("Episode 3"), heroMetaOf(unknown, english))
    }

    @Test
    fun `both locales carry every quantity their plural rules can pick`() {
        listOf(english, czech).forEach { text ->
            text.plurals.forEach { (name, items) ->
                assertEquals(text.quantities, items.keys) { "${text.locale}: $name" }
            }
        }
        assertEquals(english.plurals.keys, czech.plurals.keys)
    }

    private fun item(season: String?, episode: String?, position: Long?, duration: Long?) = ContinueItem(
        key = "k",
        packageName = "p",
        serviceLabel = null,
        title = "t",
        seasonNumber = season,
        episodeNumber = episode,
        imageUri = null,
        intentUri = null,
        positionMillis = position,
        durationMillis = duration,
        lastEngagementMillis = 0,
    )

    private companion object {
        const val MINUTE = 60_000L
        val english = XmlText.english
        val czech = XmlText.czech
    }
}
