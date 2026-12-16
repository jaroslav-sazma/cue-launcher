package app.cue.launcher.system

import android.content.Intent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class DeepLinkIntentTest {

    private val own = "app.cue.launcher"

    @Test
    fun `a link into another app is allowed`() {
        assertTrue(
            deepLinkTargetAllowed(
                packageName = "com.google.android.apps.chromecast.app",
                componentPackage = null,
                data = "googlehome://devices/controller",
                ownPackage = own,
            ),
        )
    }

    @Test
    fun `a link that turns back on the launcher is refused`() {
        assertFalse(deepLinkTargetAllowed(own, null, "cue:x", own))
        assertFalse(deepLinkTargetAllowed(null, own, "cue:x", own))
    }

    @Test
    fun `a file target is refused whatever the case`() {
        assertFalse(deepLinkTargetAllowed(null, null, "file:///sdcard/a.jpg", own))
        assertFalse(deepLinkTargetAllowed(null, null, "FILE:///sdcard/a.jpg", own))
    }

    @Test
    fun `a link without a target at all is allowed`() {
        assertTrue(deepLinkTargetAllowed(null, null, null, own))
    }

    @Test
    fun `web data the browser could read another way is refused`() {
        assertFalse(deepLinkTargetAllowed("com.android.chrome", null, "https://evil.example\\@bank.example/", own))
        assertTrue(deepLinkTargetAllowed("com.android.chrome", null, "https://bank.example/login", own))
    }

    // What parseUri makes of "intent://evil.example\@bank.example/#Intent;scheme=%20https;…;end" and
    // of scheme=ht%09tps: it decodes the scheme and trims nothing, and Chrome opens evil.example.
    @ParameterizedTest
    @ValueSource(
        strings = [
            " https://evil.example\\@bank.example/",
            "ht\ttps://evil.example\\@bank.example/",
            "\thttps://bank.example/",
            "https\n://bank.example/",
            "ht tps://bank.example/",
            "1https://bank.example/",
            ":https://bank.example/",
        ],
    )
    fun `intent data whose scheme is not written plainly is refused`(data: String) {
        assertFalse(deepLinkTargetAllowed(null, "com.android.chrome", data, own), data)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://www.youtube.com/watch?v=x",
            "mailto:a@b.example",
            "tel:+420123456789",
            "geo:0,0?q=a@b",
            "market://details?id=x",
            "sms:+420123456789",
            "smsto:+420123456789",
            "content://com.android.calendar/time/1",
            "googlehome://devices/controller",
            "//www.youtube.com:443/watch",
            "www.youtube.com/watch",
        ],
    )
    fun `intent data of a plainly written scheme, or of none, passes`(data: String) {
        assertTrue(deepLinkTargetAllowed(null, "com.android.chrome", data, own), data)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://example.org",
            "https://example.org/path?q=a@b#frag",
            "HTTPS://Example.org",
            "http://192.168.1.10:8123/lovelace",
            "https://[2001:db8::1]:8443/",
            "https://example.org/a\\b",
        ],
    )
    fun `a plain web address passes`(url: String) {
        assertTrue(webLinkAccepted(url), url)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://evil.example\\@bank.example/",
            "https://evil.example\\.bank.example/",
            "https://user@bank.example/",
            "https://evil.example@bank.example/",
            "https:evil.example",
            "https:/evil.example",
            "https:///evil.example",
            "https://",
            "https://:443/",
            "https://[]/",
            "https://[::1/",
            "https://bank.example:evil/",
            "https://ev il.example/",
            "https://evil.example\n.bank.example/",
            "https://evil\t.example/",
            " https://bank.example/",
            "ftp://bank.example/",
            "javascript:alert(1)",
            "bank.example",
        ],
    )
    fun `a web address either reader could split another way is refused`(url: String) {
        assertFalse(webLinkAccepted(url), url)
    }

    @Test
    fun `an invisible or reordering character in the host is refused`() {
        listOf(NO_BREAK_SPACE, RIGHT_TO_LEFT_OVERRIDE, LANGUAGE_TAG).forEach { codePoint ->
            val url = "https://bank" + String(Character.toChars(codePoint)) + ".example/"
            assertFalse(webLinkAccepted(url), "U+%04X".format(codePoint))
        }
    }

    @Test
    fun `a refused link names why`() {
        assertEquals(LinkRefusal.FILE, linkDataRefusal("file:///sdcard/a.jpg"))
        assertEquals(LinkRefusal.UNCLEAR_WEB, linkDataRefusal("https://evil.example\\@bank.example/"))
        assertEquals(LinkRefusal.UNCLEAR_SCHEME, linkDataRefusal(" https://bank.example/"))
        assertNull(linkDataRefusal("tel:+420123456789"))
    }

    @Test
    fun `uri permission grants never survive`() {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or
            Intent.FLAG_ACTIVITY_NEW_TASK

        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, sanitizedDeepLinkFlags(flags))
    }

    @Test
    fun `flags a link may keep are kept`() {
        val flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP

        assertEquals(flags, sanitizedDeepLinkFlags(flags))
    }

    @Test
    fun `an app screen of the launcher itself is refused`() {
        assertFalse(activityLaunchAllowed(own, own))
        assertFalse(activityLaunchAllowed(" $own\n", own))
        assertTrue(activityLaunchAllowed("com.android.chrome", own))
    }

    private companion object {
        const val NO_BREAK_SPACE = 0xA0
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
        const val LANGUAGE_TAG = 0xE0001
    }
}
