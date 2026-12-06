package app.cue.launcher.tv.news

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NewsLaunchTest {

    @Test
    fun `netflix title links become watch links`() {
        assertEquals(
            "https://www.netflix.com/watch/80057281",
            netflixWatchLinkOf("https://www.netflix.com/title/80057281", NETFLIX),
        )
        assertEquals(
            "https://www.netflix.com/watch/80057281",
            netflixWatchLinkOf("https://www.netflix.com/cz/title/80057281", NETFLIX),
        )
        assertEquals(
            "https://www.netflix.com/watch/80057281",
            netflixWatchLinkOf("https://www.netflix.com/cs-CZ/title/80057281?s=a&trkid=1", NETFLIX),
        )
        assertEquals(
            "https://www.netflix.com/watch/80057281",
            netflixWatchLinkOf("https://www.netflix.com/title/80057281/", NETFLIX),
        )
    }

    @Test
    fun `other links and other services keep their link`() {
        assertNull(netflixWatchLinkOf("https://www.netflix.com/browse", NETFLIX))
        assertNull(netflixWatchLinkOf("https://www.netflix.com/title/abc", NETFLIX))
        assertNull(netflixWatchLinkOf("https://evil.example/https://www.netflix.com/title/1", NETFLIX))
        assertNull(netflixWatchLinkOf("https://www.disneyplus.com/movies/x/1", "com.disney.disneyplus"))
        assertNull(netflixWatchLinkOf("https://www.netflix.com/title/80057281", "com.disney.disneyplus"))
    }

    private companion object {
        const val NETFLIX = "com.netflix.ninja"
    }
}
