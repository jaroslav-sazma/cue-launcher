package app.cue.launcher.data.reader

import okhttp3.HttpUrl
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The JVM has no public suffix list (OkHttp reads it from the app's assets), so the registrable
// domains come from this map; the real list answered the same on the emulator.
class SiteDataTest {

    private val domains = mapOf(
        "www.example.cz" to "example.cz",
        "m.example.cz" to "example.cz",
        "example.cz" to "example.cz",
        "news.example.co.uk" to "example.co.uk",
        "www.example.co.uk" to "example.co.uk",
        "a.b.deep.co.uk" to "deep.co.uk",
        "other.co.uk" to "other.co.uk",
        "news.example.net" to "example.net",
    )

    private val registrable = { url: HttpUrl -> domains[url.host] }

    @Test
    fun `a website no other tab is on loses its data`() {
        val news = listOf("https://news.example.net/")
        assertTrue(SiteData.clearsSite("https://www.example.cz/", news, registrable))
        assertTrue(SiteData.clearsSite("https://www.example.cz/", emptyList(), registrable))
    }

    @Test
    fun `another tab on a subdomain of the same website keeps it`() {
        assertFalse(SiteData.clearsSite("https://www.example.cz/", listOf("https://m.example.cz/"), registrable))
        assertFalse(SiteData.clearsSite("https://www.example.cz/a", listOf("https://example.cz/b"), registrable))
    }

    @Test
    fun `a public suffix of two labels is not one website`() {
        assertFalse(
            SiteData.clearsSite("https://news.example.co.uk/", listOf("https://www.example.co.uk/"), registrable),
        )
        assertTrue(SiteData.clearsSite("https://news.example.co.uk/", listOf("https://other.co.uk/"), registrable))
        assertTrue(SiteData.clearsSite("https://a.b.deep.co.uk/", listOf("https://news.example.co.uk/"), registrable))
    }

    @Test
    fun `a host the list does not know is a website of its own`() {
        assertTrue(SiteData.clearsSite("https://192.168.1.1/", listOf("https://192.168.1.2/"), registrable))
        assertFalse(SiteData.clearsSite("https://192.168.1.1/a", listOf("https://192.168.1.1/b"), registrable))
    }

    @Test
    fun `a move within the website keeps its data, a move to another one clears it`() {
        val before = "https://www.example.cz/"
        assertFalse(SiteData.clearsOnEdit(before, "https://m.example.cz/fotbal", emptyList(), registrable))
        assertTrue(SiteData.clearsOnEdit(before, "https://news.example.net/", emptyList(), registrable))
        assertFalse(
            SiteData.clearsOnEdit(
                "https://www.example.cz/",
                "https://news.example.net/",
                listOf("https://example.cz/tenis"),
                registrable,
            ),
        )
    }
}
