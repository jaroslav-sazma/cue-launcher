package app.cue.launcher.data.reader.web

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WebRulesTest {

    @Test
    fun `https loads in the tab, in the main frame and in a subframe, with or without a gesture`() {
        assertEquals(Navigation.Allow, WebRules.navigation("https://example.cz/", mainFrame = true, gesture = false))
        assertEquals(Navigation.Allow, WebRules.navigation("https://ads.example/f", mainFrame = false, gesture = false))
        assertEquals(Navigation.Allow, WebRules.navigation("HTTPS://Example.org/a", mainFrame = true, gesture = true))
    }

    @Test
    fun `http in the main frame is tried as https, port and path kept`() {
        assertEquals(
            Navigation.Upgrade("https://example.org/a?b=1"),
            WebRules.navigation("http://example.org/a?b=1", mainFrame = true, gesture = true),
        )
        assertEquals(
            Navigation.Upgrade("https://example.org:8080/"),
            WebRules.navigation("http://example.org:8080/", mainFrame = true, gesture = false),
        )
        assertEquals(
            Navigation.Upgrade("https://example.org/"),
            WebRules.navigation("http://example.org:80/", mainFrame = true, gesture = false),
        )
    }

    @Test
    fun `another scheme goes to the system only with a gesture`() {
        listOf("tel:+420123456789", "mailto:a@example.org", "market://details?id=x", "sms:123", "geo:0,0").forEach {
            assertEquals(Navigation.HandOff(it), WebRules.navigation(it, mainFrame = true, gesture = true), it)
            assertEquals(Navigation.Block, WebRules.navigation(it, mainFrame = true, gesture = false), it)
        }
    }

    @Test
    fun `the app's files, code and the browser's own pages are never handed on, a gesture or not`() {
        listOf(
            "javascript:alert(1)", "file:///data/data/x", "content://app.cue.launcher.reader/x", "data:text/html,hi",
            "blob:https://example.org/1", "about:blank", "chrome://crash", "view-source:https://example.org",
            "wss://example.org/socket",
        ).forEach {
            assertEquals(Navigation.Block, WebRules.navigation(it, mainFrame = true, gesture = true), it)
        }
    }

    @Test
    fun `a subframe gets nothing but http and https`() {
        listOf("intent://x#Intent;scheme=https;end", "tel:123", "market://details?id=x").forEach {
            assertEquals(Navigation.Block, WebRules.navigation(it, mainFrame = false, gesture = true), it)
        }
        assertEquals(Navigation.Allow, WebRules.navigation("http://ads.example/f", mainFrame = false, gesture = false))
    }

    @Test
    fun `an intent with a fallback opens the fallback in the tab, gesture or not`() {
        val intent = "intent://scan/#Intent;scheme=zxing;package=com.example.scanner;" +
            "S.browser_fallback_url=https%3A%2F%2Fexample.org%2Fscanner%3Fa%3D1%2B2;end"
        val expected = Navigation.Instead("https://example.org/scanner?a=1+2")
        assertEquals(expected, WebRules.navigation(intent, mainFrame = true, gesture = false))
        assertEquals(expected, WebRules.navigation(intent, mainFrame = true, gesture = true))
    }

    @Test
    fun `an intent's http fallback is tried as https, any other one does not count`() {
        val http = "intent://x#Intent;scheme=x;S.browser_fallback_url=http%3A%2F%2Fexample.org%2F;end"
        assertEquals(Navigation.Instead("https://example.org/"), WebRules.navigation(http, true, gesture = false))
        val js = "intent://x#Intent;scheme=x;S.browser_fallback_url=javascript%3Aalert(1);end"
        assertEquals(Navigation.Block, WebRules.navigation(js, true, gesture = false))
        assertEquals(Navigation.HandOff(js), WebRules.navigation(js, true, gesture = true))
    }

    @Test
    fun `an intent without a fallback needs a gesture`() {
        val intent = "intent://details?id=x#Intent;scheme=market;package=com.android.vending;end"
        assertEquals(Navigation.HandOff(intent), WebRules.navigation(intent, mainFrame = true, gesture = true))
        assertEquals(Navigation.Block, WebRules.navigation(intent, mainFrame = true, gesture = false))
    }

    @Test
    fun `http that comes back as a redirect, or right after it was tried as https, is not secure`() {
        assertEquals(
            Navigation.Insecure,
            WebRules.navigation("http://example.org/", mainFrame = true, gesture = false, redirect = true),
        )
        val tried = "http://example.org/"
        assertEquals(
            Navigation.Insecure,
            WebRules.navigation(tried, mainFrame = true, gesture = true, upgraded = tried),
        )
        assertEquals(
            Navigation.Upgrade("https://example.org/b"),
            WebRules.navigation("http://example.org/b", mainFrame = true, gesture = false, upgraded = tried),
        )
        assertEquals(
            Navigation.Allow,
            WebRules.navigation("https://example.org/", mainFrame = true, gesture = false, redirect = true),
        )
    }

    @Test
    fun `an intent's own target is judged by the same rules, a web address loading in the tab`() {
        listOf(
            "intent://data/data/app.cue.launcher/x#Intent;scheme=file;end",
            "intent://app.cue.launcher.reader/x#Intent;scheme=content;end",
            "intent:alert(1)#Intent;scheme=javascript;end",
            "intent://x#Intent;scheme=intent;end",
            "intent:intent://x#Intent;end",
            "intent:file:///sdcard/x#Intent;end",
            "intent:#Intent;component=app.cue.launcher/.MainActivity;end",
            "intent://x",
        ).forEach {
            assertEquals(Navigation.Block, WebRules.navigation(it, mainFrame = true, gesture = true), it)
        }
        assertEquals(
            Navigation.Instead("https://example.org/a"),
            WebRules.navigation("intent://example.org/a#Intent;scheme=https;package=x.y;end", true, gesture = false),
        )
        assertEquals(
            Navigation.Instead("https://example.org/"),
            WebRules.navigation("intent://example.org/#Intent;scheme=http;end", true, gesture = true),
        )
        val withFallback = "intent://x#Intent;scheme=file;S.browser_fallback_url=https%3A%2F%2Fexample.org%2F;end"
        assertEquals(Navigation.Instead("https://example.org/"), WebRules.navigation(withFallback, true, false))
    }

    @Test
    fun `an intent's target is what Intent parseUri reads`() {
        assertEquals("market://details?id=x", WebRules.intentTarget("intent://details?id=x#Intent;scheme=market;end"))
        assertEquals("tel:123", WebRules.intentTarget("intent:123#Intent;scheme=tel;end"))
        assertEquals("file:///x", WebRules.intentTarget("intent:file:///x#Intent;action=a;end"))
        assertEquals("intent://x", WebRules.intentTarget("intent://x"))
        assertEquals("a b://x", WebRules.intentTarget("intent://x#Intent;scheme=a%20b;end"))
        assertNull(WebRules.intentTarget("intent://x#Intent;scheme=%zz;end"))
    }

    @Test
    fun `only a link that is neither the app's own nor a web address goes to the system`() {
        listOf("tel:1", "mailto:a@example.org", "market://details?id=x", "geo:0,0").forEach {
            assertTrue(WebRules.handsOff(it), it)
        }
        listOf("file:///x", "content://x", "javascript:x", "intent://x", "https://x", "http://x", "", null).forEach {
            assertFalse(WebRules.handsOff(it), "$it")
        }
    }

    @Test
    fun `a main frame that is not https is answered before it is sent, POST or not, and so is http below it`() {
        assertTrue(WebRules.blocksRequest("http://127.0.0.1:8099/post", mainFrame = true))
        assertTrue(WebRules.blocksRequest("data:text/html,x", mainFrame = true))
        assertFalse(WebRules.blocksRequest("https://example.org/", mainFrame = true))
        assertFalse(WebRules.blocksRequest("about:blank", mainFrame = true))
        assertTrue(WebRules.blocksRequest("http://ads.example/pixel.gif", mainFrame = false))
        assertFalse(WebRules.blocksRequest("https://ads.example/pixel.gif", mainFrame = false))
        assertFalse(WebRules.blocksRequest("data:image/png;base64,AA", mainFrame = false))
    }

    @Test
    fun `a broken fallback is no fallback`() {
        assertNull(WebRules.fallbackOf("intent://x#Intent;S.browser_fallback_url=https%3A%2F%2Fexample.org%2;end"))
        assertNull(WebRules.fallbackOf("intent://x#Intent;S.browser_fallback_url=%zzexample;end"))
        assertNull(WebRules.fallbackOf("intent://x#Intent;scheme=x;end"))
        assertNull(WebRules.fallbackOf("intent://x"))
    }

    @Test
    fun `what is not an address is blocked`() {
        listOf("", "nothing", ":no-scheme", "1http://example.org").forEach {
            assertEquals(Navigation.Block, WebRules.navigation(it, mainFrame = true, gesture = true), it)
        }
    }

    @Test
    fun `a main frame that starts on anything but https is stopped, WebView's own empty page aside`() {
        assertTrue(WebRules.pageStarts("https://example.org/"))
        assertTrue(WebRules.pageStarts("about:blank"))
        assertFalse(WebRules.pageStarts("http://insecure.example/"))
        assertFalse(WebRules.pageStarts("data:text/html,x"))
        assertFalse(WebRules.isSecure("about:blank"))
    }

    @Test
    fun `a failed main frame is offline, failed, or not secure whatever the error`() {
        assertEquals(WebScreen.INSECURE, WebRules.errorScreen("http://insecure.example/post", online = true))
        assertEquals(WebScreen.INSECURE, WebRules.errorScreen("http://insecure.example/post", online = false))
        assertEquals(WebScreen.OFFLINE, WebRules.errorScreen("https://example.org/", online = false))
        assertEquals(WebScreen.FAILED, WebRules.errorScreen("https://example.org/", online = true))
    }

    @Test
    fun `the saved page goes into the activity's state only with saveState and under the cap`() {
        assertTrue(WebRules.persistsState(supported = true, bytes = 2_000))
        assertTrue(WebRules.persistsState(supported = true, bytes = WebRules.STATE_MAX_BYTES))
        assertFalse(WebRules.persistsState(supported = true, bytes = WebRules.STATE_MAX_BYTES + 1))
        assertFalse(WebRules.persistsState(supported = true, bytes = 0))
        assertFalse(WebRules.persistsState(supported = false, bytes = 2_000))
    }
}
