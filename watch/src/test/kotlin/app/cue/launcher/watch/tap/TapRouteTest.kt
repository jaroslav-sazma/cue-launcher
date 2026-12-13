package app.cue.launcher.watch.tap

import android.content.ActivityNotFoundException
import app.cue.launcher.watch.datalayer.TapFailure
import app.cue.launcher.watch.datalayer.TapResult
import app.cue.launcher.watch.datalayer.tapResultOf
import app.cue.launcher.watch.stack.stackAt
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.WatchTap
import app.cue.launcher.wearcontract.WatchTapResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TapRouteTest {

    private val maps = WatchOpenHint(uri = "geo:50.08,14.42")

    private val content = WatchContent(
        generatedAt = 1L,
        horizonEnd = 2L,
        entries = listOf(
            WatchContentEntry(
                scenarioId = "door",
                order = 0,
                name = "Front door",
                validFrom = 0L,
                layout = WatchLayout.FOUR_ICONS,
                items = listOf(
                    WatchContentItem(index = 0, label = "Light", run = WatchRunClass.PHONE),
                    WatchContentItem(index = 1, label = "Open gate", run = WatchRunClass.PHONE, protected = true),
                    WatchContentItem(index = 2, run = WatchRunClass.PHONE_SCREEN, protected = true),
                    WatchContentItem(index = 3, run = WatchRunClass.TRY_WATCH, open = maps),
                    WatchContentItem(index = 4, run = WatchRunClass.NEVER),
                    WatchContentItem(index = 5, run = WatchRunClass.PHONE, enabled = false),
                    WatchContentItem(index = 6, label = " ", run = WatchRunClass.PHONE, protected = true),
                    WatchContentItem(index = 7, run = WatchRunClass.PHONE_SCREEN, readsPlace = true),
                    WatchContentItem(index = 8, run = WatchRunClass.PHONE_SCREEN, readsPlace = true, enabled = false),
                ).map { it.copy(itemKey = "k${it.index}") },
            ),
        ),
    )

    private fun route(scenario: String, index: Int, key: String? = "k$index") =
        routeOf(content, WatchTap(scenarioId = scenario, itemIndex = index, generatedAt = 1L, itemKey = key))

    @Test
    fun `each run class goes its way`() {
        assertEquals(TapRoute.Phone, route("door", 0))
        assertEquals(TapRoute.Confirm("Front door", "Open gate"), route("door", 1))
        assertEquals(TapRoute.TryWatch(maps), route("door", 3))
    }

    @Test
    fun `what the phone's screen runs asks there, never on the watch`() {
        assertEquals(TapRoute.PhoneScreen, route("door", 2))
    }

    @Test
    fun `remembering the place reads it on the watch, unless the item is off or changed`() {
        assertEquals(TapRoute.RememberPlace, route("door", 7))
        assertEquals(TapRoute.Nothing, route("door", 8))
        assertEquals(TapRoute.Stale, route("door", 7, key = "k6"))
    }

    @Test
    fun `a remembered place walks there first, then opens the map, each also without BROWSABLE`() {
        val walk = "google.navigation:q=50.1,14.4&mode=w"
        val map = "geo:50.1,14.4?q=50.1,14.4"

        assertEquals(
            listOf(
                WatchOpener.Link(walk, browsable = true),
                WatchOpener.Link(walk, browsable = false),
                WatchOpener.Link(map, browsable = true),
                WatchOpener.Link(map, browsable = false),
            ),
            WatchOpener.linksToTry(WatchOpenHint(uri = map, walkUri = walk)),
        )
        assertEquals(
            listOf(WatchOpener.Link(map, browsable = true), WatchOpener.Link(map, browsable = false)),
            WatchOpener.linksToTry(WatchOpenHint(uri = map, walkUri = "intent:#Intent;end")),
        )
    }

    @Test
    fun `a scenario's own link opens only as a link from a web page would`() {
        val map = "geo:50.1,14.4?q=50.1,14.4"

        assertEquals(listOf(WatchOpener.Link(map, browsable = true)), WatchOpener.linksToTry(maps.copy(uri = map)))
        val web = WatchOpenHint(uri = "https://example.org", walkUri = "google.navigation:q=1,2&mode=w")
        assertEquals(WatchOpener.Link("https://example.org", browsable = true), WatchOpener.linksToTry(web).last())
    }

    @Test
    fun `an item without a label is asked about by the scenario's title`() {
        assertEquals(TapRoute.Confirm("Front door", null), route("door", 6))
    }

    @Test
    fun `an item that never runs here, is off, or whose scenario is not in the content goes nowhere`() {
        assertEquals(TapRoute.Nothing, route("door", 4))
        assertEquals(TapRoute.Nothing, route("door", 5))
        assertEquals(TapRoute.Nothing, route("gone", 0))
        assertEquals(TapRoute.Nothing, routeOf(null, WatchTap(scenarioId = "door", itemIndex = 0, generatedAt = 1L)))
    }

    @Test
    fun `a button drawn before the content changed under it is stale, never another item's tap`() {
        assertEquals(TapRoute.Stale, route("door", 9))
        assertEquals(TapRoute.Stale, route("door", 1, key = "k0")) { "the items were reordered since" }
        assertEquals(TapRoute.Stale, route("door", 0, key = null))
    }

    @Test
    fun `a button taps its item as it was drawn, key included`() {
        val card = stackAt(content, now = 1L).single()

        assertEquals(
            WatchTap(scenarioId = "door", itemIndex = 1, generatedAt = 1L, itemKey = "k1"),
            card.tapOn(card.buttons[1]),
        )
    }

    @Test
    fun `the phone's answers become what the watch shows, an unreadable one a failure`() {
        assertEquals(TapResult.Done, tapResultOf(WatchTapResult.OK))
        assertEquals(TapResult.NeedsScreen, tapResultOf(WatchTapResult.PHONE_SCREEN))
        assertEquals(TapResult.NeedsConfirmation, tapResultOf(WatchTapResult.CONFIRM))
        assertEquals(TapResult.Failed(TapFailure.HA_UNREACHABLE), tapResultOf(WatchTapResult.HA_UNREACHABLE))
        assertEquals(TapResult.Failed(TapFailure.TIMEOUT), tapResultOf(WatchTapResult.TIMEOUT))
        assertEquals(TapResult.Failed(TapFailure.FAILED), tapResultOf(null))
        WatchTapResult.entries.forEach { result ->
            val mapped = tapResultOf(result)
            if (result != WatchTapResult.FAILED && mapped is TapResult.Failed) {
                assertTrue(mapped.reason != TapFailure.FAILED) { "$result deserves its own words" }
            }
        }
    }

    @Test
    fun `only a plain link opens on the watch`() {
        listOf("geo:50.08,14.42", "google.navigation:q=Prague", "https://example.org", "spotify:album:1")
            .forEach { assertTrue(WatchOpener.opensHere(it)) { it } }
        listOf("intent:#Intent;component=x/y;end", "android-app://x", "file:///sdcard/a", "content://x/y", "", "nope")
            .forEach { assertFalse(WatchOpener.opensHere(it)) { it } }
    }

    @Test
    fun `what nothing on the watch opens, or the watch refuses, goes to the phone instead`() {
        val logged = mutableListOf<String>()

        assertFalse(WatchOpener.launched(logged::add) { throw ActivityNotFoundException() })
        assertFalse(WatchOpener.launched(logged::add) { throw SecurityException("not exported") })
        assertTrue(WatchOpener.launched(logged::add) {})
        assertEquals(2, logged.size)
        assertTrue(logged.none { "not exported" in it }) { "the log names the kind of failure only" }
    }
}
