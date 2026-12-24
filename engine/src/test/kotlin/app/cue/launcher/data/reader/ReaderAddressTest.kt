package app.cue.launcher.data.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class ReaderAddressTest {

    @ParameterizedTest
    @CsvSource(
        "'  example.org/feed.xml ', https://example.org/feed.xml",
        "http://example.org/rss, https://example.org/rss",
        "HTTP://Example.ORG/RSS, https://example.org/RSS",
        "https://example.org, https://example.org/",
        "//example.org/feed, https://example.org/feed",
        "example.org:8443/feed, https://example.org:8443/feed",
        "https://www.example.org/feed?format=rss&x=1#top, https://www.example.org/feed?format=rss&x=1#top",
        "https://[2001:DB8::1]:8443/, https://[2001:db8::1]:8443/",
        "https://žluťoučký.example/zprávy, https://xn--luouk-uva4it5a4g.example/zpr%C3%A1vy",
        "news_site.example/feed, https://news_site.example/feed",
    )
    fun `an address is trimmed, given https and its host in ASCII`(input: String, expected: String) {
        assertEquals(ReaderAddressResult.Valid(expected), ReaderAddress.normalize(input))
    }

    @ParameterizedTest
    @CsvSource(
        delimiterString = " -> ",
        quoteCharacter = '"',
        value = [
            "https://a.example -> https://a.example/",
            "https://A.EXAMPLE:443/ -> https://a.example/",
            "https://a.example:0443/x -> https://a.example/x",
            "https://a.example:08443/x -> https://a.example:8443/x",
            "https://a.example?x=1 -> https://a.example/?x=1",
            "https://a.example#top -> https://a.example/#top",
            "https://a.example/a/./b/../c -> https://a.example/a/c",
            "https://a.example/a/%2E%2e/b -> https://a.example/b",
            "https://a.example/.. -> https://a.example/",
            "https://a.example/a/b/.. -> https://a.example/a/",
            "https://a.example/a//b/ -> https://a.example/a//b/",
            "https://a.example/žluť?q=é#ž -> https://a.example/%C5%BElu%C5%A5?q=%C3%A9#ž",
            "https://a.example/a^b`c{d}e|f -> https://a.example/a%5Eb%60c%7Bd%7De%7Cf",
            "https://a.example/?q='<>^,x -> https://a.example/?q=%27%3C%3E^,x",
            "https://a.example/%zz%41 -> https://a.example/%zz%41",
            "https://[2001:DB8:0:0:0:0:0:1]/ -> https://[2001:db8::1]/",
            "https://[::ffff:1.2.3.4]/ -> https://1.2.3.4/",
            "https://[0:0:0:0:0:0:0:0]/ -> https://[::]/",
            "https://[1:0:0:2:0:0:3:4]/ -> https://[1::2:0:0:3:4]/",
            "https://[1:0:0:2:0:0:0:3]/ -> https://[1:0:0:2::3]/",
            "https://example.org./ -> https://example.org./",
        ],
    )
    fun `an address is read in the reader's stored form`(input: String, expected: String) {
        assertEquals(ReaderAddressResult.Valid(expected), ReaderAddress.check(input))
        assertEquals(ReaderAddressResult.Valid(expected), ReaderAddress.check(expected))
    }

    @ParameterizedTest
    @CsvSource(
        "https://xn--zz.example/, HOST",
        "https://xn--abc-.example/, HOST",
        "https://[1.2.3.4]/, HOST",
        "https://[2001:db8::1::2]/, HOST",
        "https://a.example/\uD800/, CHARACTERS",
    )
    fun `an address OkHttp would refuse or write otherwise is refused`(input: String, problem: ReaderAddressProblem) {
        assertEquals(ReaderAddressResult.Invalid(problem), ReaderAddress.check(input))
    }

    @Test
    fun `the length is the stored form's, after its encoding`() {
        val prefix = "https://example.org/"
        val encoded = prefix + "é".repeat((ReaderAddress.MAX_LENGTH - prefix.length) / ENCODED_E.length + 1)

        assertTrue(encoded.length < ReaderAddress.MAX_LENGTH)
        assertEquals(ReaderAddressResult.Invalid(ReaderAddressProblem.TOO_LONG), ReaderAddress.check(encoded))
    }

    @ParameterizedTest
    @CsvSource(
        "'   ', EMPTY",
        "ftp://example.org/feed, SCHEME",
        "mailto:news@example.org, SCHEME",
        "javascript:alert(1), SCHEME",
        "feed://example.org/rss, SCHEME",
        "https://user:secret@example.org/feed, CREDENTIALS",
        "https://token@example.org/feed, CREDENTIALS",
        "http://user@example.org/, CREDENTIALS",
        "https://example.org:0/, PORT",
        "https://example.org:65536/, PORT",
        "https://example.org:/, PORT",
        "https://example.org:80a/, PORT",
        "https:///feed, HOST",
        "https://exa mple.org/, CHARACTERS",
        "https://example.org\\@evil.example/, CHARACTERS",
        "https://-example.org/, HOST",
        "https://exa..mple.org/, HOST",
        "https://[2001:db8::1/, HOST",
    )
    fun `an address that is not plain https is refused with its reason`(input: String, problem: ReaderAddressProblem) {
        assertEquals(ReaderAddressResult.Invalid(problem), ReaderAddress.normalize(input))
    }

    @Test
    fun `the strict check takes https only and never rewrites the scheme`() {
        assertTrue(ReaderAddress.isAcceptable("https://example.org/feed"))
        assertEquals(
            ReaderAddressResult.Invalid(ReaderAddressProblem.SCHEME),
            ReaderAddress.check("http://example.org/feed"),
        )
        assertFalse(ReaderAddress.isAcceptable("example.org/feed"))
    }

    @Test
    fun `an address's authority is its host and any port but the default, without what follows`() {
        assertEquals("a.example", ReaderAddress.authority("https://a.example/feed"))
        assertEquals("a.example:8443", ReaderAddress.authority("https://a.example:8443/x?y=1"))
        assertEquals("[2001:db8::1]", ReaderAddress.authority("https://[2001:db8::1]/"))
        assertEquals(null, ReaderAddress.authority("http://a.example/feed"))
    }

    @Test
    fun `an address over 2048 characters is refused, one at the limit passes`() {
        val prefix = "https://example.org/"
        val atLimit = prefix + "a".repeat(ReaderAddress.MAX_LENGTH - prefix.length)

        assertTrue(ReaderAddress.isAcceptable(atLimit))
        assertEquals(ReaderAddressResult.Invalid(ReaderAddressProblem.TOO_LONG), ReaderAddress.check(atLimit + "a"))
    }

    private companion object {
        const val ENCODED_E = "%C3%A9"
    }
}
