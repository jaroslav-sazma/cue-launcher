package app.cue.launcher.data.reader

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ReaderUrlsTest {

    @Test
    fun `a source is normalised once, into OkHttp's canonical form`() {
        assertEquals("https://example.org/", ReaderUrls.source("Example.org")?.toString())
        assertEquals("https://example.org/feed", ReaderUrls.source("http://example.org:443/feed")?.toString())
        assertEquals(
            "https://xn--luouk-uva4it5a4g.cz/zpr%C3%A1vy",
            ReaderUrls.source("žluťoučký.cz/zprávy")?.toString(),
        )
        assertNull(ReaderUrls.source("https://user@example.org/"))
        assertNull(ReaderUrls.source("ftp://example.org/"))
    }

    // :engine's stored form is written without OkHttp, for the backup's checks; it has to be OkHttp's
    // to the character, or a restore would merge or drop what the checks let through.
    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://a.example",
            "https://A.EXAMPLE:443/",
            "https://a.example:0443/x",
            "https://a.example:08443/x",
            "https://a.example?x=1",
            "https://a.example#top",
            "https://a.example/a/./b/../c",
            "https://a.example/a/%2E%2e/b",
            "https://a.example/..",
            "https://a.example/a/b/..",
            "https://a.example/a/b/./",
            "https://a.example/a//b/",
            "https://a.example/žluť?q=é#ž",
            "https://a.example/😀?😀#😀",
            "https://a.example/a^b`c{d}e|f\"g<h>i",
            "https://a.example/?q='<>^\"",
            "https://a.example/~a!$&'()*+,;=:@",
            "https://a.example/?a=/?:@&b==&&c+d",
            "https://a.example/?",
            "https://a.example/#",
            "https://a.example/%zz%41%2F",
            "https://[2001:DB8:0:0:0:0:0:1]/",
            "https://[::ffff:1.2.3.4]/",
            "https://[::1.2.3.4]/",
            "https://[0:0:0:0:0:0:0:0]:8443/",
            "https://[1:0:0:2:0:0:3:4]/",
            "https://[1:0:0:2:0:0:0:3]/",
            "https://[fe80::0001]/",
            "https://Příklad.CZ/feed",
            "https://xn--pklad-zsa96e.cz/",
            "https://faß.example/",
            "https://ＥＸＡＭＰＬＥ.org/",
            "https://example.org./",
            "https://news_site.example/",
            "https://1.2.3.4:8080/",
            "https://a-b.c-d.example/",
        ],
    )
    fun `the shared rule's stored form is OkHttp's own`(input: String) {
        val stored = (ReaderAddress.check(input) as? ReaderAddressResult.Valid)?.url

        assertNotNull(stored) { input }
        assertEquals(stored, stored!!.toHttpUrl().toString())
        assertEquals(stored, ReaderUrls.source(input)?.toString())
        // A Unicode host reaches OkHttp only in the rule's ASCII form, and OkHttp's IDNA maps a few
        // names (faß) otherwise than java.net.IDN.
        if (input.substringAfter("//").substringBefore('/').all { it.code < ASCII_END }) {
            assertEquals(input.toHttpUrl().toString(), stored) { input }
        }
    }

    @Test
    fun `the url key drops the fragment and the fixed tracking parameters, and nothing else`() {
        val key = ReaderUrls.urlKey(
            "HTTPS://News.Example/a/B?utm_source=rss&id=7&fbclid=x&UTM_Medium=y&gclid=z&ref=home#comments".toHttpUrl(),
        )

        assertEquals("https://news.example/a/B?id=7&ref=home", key)
        assertEquals("https://news.example/a", ReaderUrls.urlKey("https://news.example/a?utm_source=rss".toHttpUrl()))
        assertEquals("http://news.example/a", ReaderUrls.urlKey("http://news.example/a#x".toHttpUrl()))
    }

    @Test
    fun `links are http or https, read against their base, and images https only`() {
        val base = "https://news.example/section/".toHttpUrl()

        assertEquals("https://news.example/section/item", ReaderUrls.link(base, " item ")?.toString())
        assertEquals("http://other.example/x", ReaderUrls.link(base, "http://other.example/x")?.toString())
        assertNull(ReaderUrls.link(base, "javascript:alert(1)"))
        assertNull(ReaderUrls.link(base, "mailto:a@example.org"))
        assertNull(ReaderUrls.link(base, "https://user:pw@news.example/"))
        assertNull(ReaderUrls.image(base, "http://news.example/a.jpg"))
        assertEquals("https://news.example/a.jpg", ReaderUrls.image(base, "/a.jpg")?.toString())
    }

    @Test
    fun `a link longer than the cap once resolved or encoded is no link`() {
        val long = "https://news.example/${"s".repeat(ReaderAddress.MAX_LENGTH - 30)}/".toHttpUrl()
        val fits = "a".repeat(ReaderAddress.MAX_LENGTH - long.toString().length)

        assertEquals(ReaderAddress.MAX_LENGTH, ReaderUrls.link(long, fits)?.toString()?.length)
        assertNull(ReaderUrls.link(long, fits + "a"))
        assertNull(ReaderUrls.link(null, "https://news.example/" + "ž".repeat(ReaderAddress.MAX_LENGTH / 3)))
    }

    private companion object {
        const val ASCII_END = 0x80
    }
}
