package app.cue.launcher.feature.scenarios

import app.cue.launcher.data.reader.ReaderFeedConfig
import app.cue.launcher.data.reader.ReaderTabConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// The reader fetches a source's icon from its website, so a website elsewhere is never hidden, and a
// tab's own name never hides its address and is the one the restore will store.
class ImportReaderPreviewTest {

    @Test
    fun `a website on the feed's own host is not repeated, one elsewhere is shown`() {
        assertNull(shownSite(ReaderFeedConfig("https://a.example/feed", siteUrl = "https://a.example/")))
        assertNull(shownSite(ReaderFeedConfig("https://a.example/feed")))
        assertEquals(
            "https://tracker.example/",
            shownSite(ReaderFeedConfig("https://a.example/feed", siteUrl = "https://tracker.example/")),
        )
        assertEquals(
            "https://a.example:8443/",
            shownSite(ReaderFeedConfig("https://a.example/feed", siteUrl = "https://a.example:8443/")),
        )
        assertEquals(
            "https://www.a.example/",
            shownSite(ReaderFeedConfig("https://a.example/feed?x=1", siteUrl = "https://www.a.example/")),
        )
    }

    @Test
    fun `a tab's own name is shown after its address, a tab without one shows the address alone`() {
        val named = { url: String, name: String -> "$url (named “$name”)" }

        assertEquals(
            "https://scores.example/ (named “Scores”)",
            shownTab(ReaderTabConfig("https://scores.example/", "Scores"), named),
        )
        assertEquals("https://scores.example/", shownTab(ReaderTabConfig("https://scores.example/"), named))
    }

    @Test
    fun `the preview shows the name the restore stores, and none for one that cleans to nothing`() {
        val named = { url: String, name: String -> "$url (named “$name”)" }
        val url = "https://scores.example/"

        assertEquals(url, shownTab(ReaderTabConfig(url, " \n\t "), named))
        assertEquals(url, shownTab(ReaderTabConfig(url, "${Char(0x200B)}${Char(0x202E)}${Char(0xFEFF)}"), named))
        assertEquals("$url (named “Live scores”)", shownTab(ReaderTabConfig(url, " Live\n  scores "), named))
        assertEquals("$url (named “Q&amp;A”)", shownTab(ReaderTabConfig(url, "Q&amp;A"), named))
    }
}
