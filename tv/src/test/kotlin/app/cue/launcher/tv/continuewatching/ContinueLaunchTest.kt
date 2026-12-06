package app.cue.launcher.tv.continuewatching

import android.os.FileUriExposedException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.URISyntaxException
import kotlin.coroutines.cancellation.CancellationException

class ContinueLaunchTest {

    private val deepLink = "intent://watch/80100172#Intent;scheme=nflx;package=com.netflix.ninja;end"

    @Test
    fun `the deep link comes first and the service's launch intent backs it up`() {
        assertEquals(
            listOf(LaunchTarget.DeepLink(deepLink), LaunchTarget.App("com.netflix.ninja")),
            launchTargetsOf(item(deepLink)),
        )
    }

    @Test
    fun `without a deep link only the service is opened`() {
        assertEquals(listOf(LaunchTarget.App("com.netflix.ninja")), launchTargetsOf(item(null)))
        assertEquals(listOf(LaunchTarget.App("com.netflix.ninja")), launchTargetsOf(item("  ")))
    }

    @Test
    fun `a deep link that does not start falls back to the service`() {
        val tried = mutableListOf<LaunchTarget>()

        val started = launchFirst(launchTargetsOf(item(deepLink))) { tried += it; it is LaunchTarget.App }

        assertTrue(started)
        assertEquals(launchTargetsOf(item(deepLink)), tried)
    }

    @Test
    fun `a deep link that starts is the only thing tried`() {
        val tried = mutableListOf<LaunchTarget>()

        launchFirst(launchTargetsOf(item(deepLink))) { tried += it; true }

        assertEquals(listOf(LaunchTarget.DeepLink(deepLink)), tried)
    }

    @Test
    fun `nothing that starts is reported for the toast`() {
        assertFalse(launchFirst(launchTargetsOf(item(deepLink))) { false })
    }

    // On the JVM android.content.Intent is a stub, so the seams stand in for Intent.parseUri and
    // startActivity, throwing what those throw on a device for the same links.
    @Test
    fun `a link whose extra does not parse falls back to the service instead of crashing`() {
        val malformed = "intent:#Intent;i.x=zz;package=com.netflix.ninja;end"
        val started = mutableListOf<String>()

        val opened = openFirst(
            targets = launchTargetsOf(item(malformed)),
            deepLink = { throw NumberFormatException("For input string: \"zz\"") },
            app = { pkg -> "launch:$pkg" },
            start = { started += it },
        )

        assertTrue(opened)
        assertEquals(listOf("launch:com.netflix.ninja"), started)
    }

    @Test
    fun `a file link the system refuses to start is reported, not thrown`() {
        val fileLink = "file:///sdcard/Movies/film.mp4"

        val opened = openFirst(
            targets = launchTargetsOf(item(fileLink)),
            deepLink = { uri -> uri },
            app = { null },
            start = { uri -> if (uri.startsWith("file:")) throw FileUriExposedException("$uri exposed") },
        )

        assertFalse(opened)
    }

    @Test
    fun `a link that does not parse at all is skipped`() {
        val opened = openFirst<String>(
            targets = launchTargetsOf(item("intent:#Intent;end")),
            deepLink = { throw URISyntaxException(it, "no scheme") },
            app = { null },
            start = { },
        )

        assertFalse(opened)
    }

    @Test
    fun `cancellation is never swallowed`() {
        assertThrows<CancellationException> {
            openFirst(
                targets = launchTargetsOf(item(deepLink)),
                deepLink = { it },
                app = { it },
                start = { throw CancellationException("left") },
            )
        }
    }

    private fun item(intentUri: String?) = ContinueItem(
        key = "com.netflix.ninja/#1",
        packageName = "com.netflix.ninja",
        serviceLabel = "Netflix",
        title = "Film",
        seasonNumber = null,
        episodeNumber = null,
        imageUri = null,
        intentUri = intentUri,
        positionMillis = null,
        durationMillis = null,
        lastEngagementMillis = 0,
    )
}
