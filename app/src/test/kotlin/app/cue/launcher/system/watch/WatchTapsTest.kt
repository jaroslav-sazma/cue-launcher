package app.cue.launcher.system.watch

import app.cue.launcher.R
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.WatchItem
import app.cue.launcher.engine.WatchRun
import app.cue.launcher.engine.watchItemKey
import app.cue.launcher.system.ActionOutcome
import app.cue.launcher.system.PlaceReading
import app.cue.launcher.wearcontract.WatchFix
import app.cue.launcher.wearcontract.WatchOpenLink
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import app.cue.launcher.wearcontract.WatchTapResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchTapsTest {

    private val torch = TapAction.SystemAction(SystemActionType.FLASHLIGHT)
    private val gate = TapAction.HaAction(service = "cover.open_cover", entity = "cover.gate", confirm = true)
    private val settings = TapAction.SystemAction(SystemActionType.OPEN_SETTINGS)

    private fun item(
        action: TapAction,
        run: WatchRun,
        protected: Boolean = false,
        enabled: Boolean = true,
        label: String? = null,
    ) = WatchItem(
        label = label,
        icon = null,
        actions = listOf(action),
        run = run,
        protected = protected,
        enabled = enabled,
    )

    private fun entry(vararg items: WatchItem) = WatchEntry(
        scenarioId = "door",
        name = "Door",
        priority = 0,
        isStatic = true,
        layout = TemplateLayout.FOUR_ICONS,
        text = null,
        text2 = null,
        items = items.toList(),
        since = 0L,
        validFrom = 0L,
        validUntil = null,
    )

    private val shown = entry(
        item(torch, WatchRun.ON_PHONE),
        item(gate, WatchRun.ON_PHONE, protected = true),
        item(settings, WatchRun.PHONE_SCREEN),
        item(TapAction.SystemAction(SystemActionType.MAC_LOCK), WatchRun.ON_PHONE, enabled = false),
    )

    // A tap as the watch makes it on the content it drew: the key of the item it showed there.
    private fun tap(index: Int, confirmed: Boolean = false, drawn: WatchEntry = shown) = WatchTap(
        scenarioId = "door",
        itemIndex = index,
        generatedAt = 1L,
        confirmed = confirmed,
        itemKey = drawn.items.getOrNull(index)?.let { watchItemKey("door", it) },
    )

    private fun keyOf(index: Int, drawn: WatchEntry = shown) = watchItemKey("door", drawn.items[index])

    @Test
    fun `a headless tap runs the phone's own actions of that item`() {
        assertEquals(WatchTapPlan.Run(listOf(torch)), headlessPlan(shown, tap(0)))
    }

    @Test
    fun `a scenario that no longer shows, or an item that is off, runs nothing`() {
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), headlessPlan(null, tap(0)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), headlessPlan(shown, tap(3)))
    }

    @Test
    fun `an item the phone no longer has there is stale`() {
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), headlessPlan(shown, tap(4).copy(itemKey = "x")))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), headlessPlan(shown, tap(-1)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), headlessPlan(entry(shown.items[0]), tap(2)))
    }

    @Test
    fun `a tap without the item's key runs nothing, confirmed or not`() {
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), headlessPlan(shown, tap(0).copy(itemKey = null)))
        assertEquals(
            WatchTapPlan.Refuse(WatchTapResult.STALE),
            headlessPlan(shown, tap(1, confirmed = true).copy(itemKey = null)),
        )
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), screenPlan(shown, 2, null))
    }

    @Test
    fun `a label edited between the watch's render and the tap makes the tap stale`() {
        val drawn = entry(item(gate, WatchRun.ON_PHONE, protected = true, label = "Gate"))
        val edited = entry(item(gate, WatchRun.ON_PHONE, protected = true, label = "Garage"))

        assertEquals(
            WatchTapPlan.Refuse(WatchTapResult.STALE),
            headlessPlan(edited, tap(0, confirmed = true, drawn = drawn)),
        )
        assertEquals(WatchTapPlan.Run(listOf(gate), confirmed = true), headlessPlan(drawn, tap(0, true, drawn)))
    }

    @Test
    fun `items reordered on the phone never run the neighbour the index now points at`() {
        val reordered = entry(shown.items[1], shown.items[0], shown.items[2])

        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), headlessPlan(reordered, tap(0)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), headlessPlan(reordered, tap(1, confirmed = true)))
    }

    @Test
    fun `a scenario triggered again with other values makes the tap on the old card stale`() {
        fun light(entity: String) = TapAction.HaAction(
            service = "light.turn_on",
            entity = entity,
            data = buildJsonObject { put("brightness", JsonPrimitive(80)) },
        )
        val drawn = entry(item(light("light.hall"), WatchRun.ON_PHONE))
        val again = entry(item(light("light.porch"), WatchRun.ON_PHONE))

        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), headlessPlan(again, tap(0, drawn = drawn)))
        assertEquals(WatchTapPlan.Run(listOf(light("light.hall"))), headlessPlan(drawn, tap(0, drawn = drawn)))
    }

    @Test
    fun `a protected item runs only confirmed on the watch, and then without the phone's prompt`() {
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.CONFIRM), headlessPlan(shown, tap(1)))
        assertEquals(WatchTapPlan.Run(listOf(gate), confirmed = true), headlessPlan(shown, tap(1, confirmed = true)))
    }

    @Test
    fun `a confirmation counts for nothing on an item that asks for none`() {
        assertEquals(WatchTapPlan.Run(listOf(torch), confirmed = false), headlessPlan(shown, tap(0, confirmed = true)))
    }

    @Test
    fun `what needs the phone's screen is never run headless, and the screen runs nothing headless`() {
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.PHONE_SCREEN), headlessPlan(shown, tap(2)))
        assertEquals(WatchTapPlan.Run(listOf(settings)), screenPlan(shown, 2, keyOf(2)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), screenPlan(shown, 0, keyOf(0)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), screenPlan(shown, 1, keyOf(1)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), screenPlan(shown, 2, keyOf(0)))
    }

    @Test
    fun `remembering the place from the watch sends the user to Cue on the phone`() {
        val remember = entry(item(TapAction.SystemAction(SystemActionType.REMEMBER_PLACE), WatchRun.PHONE_SCREEN))

        assertEquals(WatchTapPlan.Refuse(WatchTapResult.PHONE_SCREEN), headlessPlan(remember, tap(0, drawn = remember)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.OPEN_PHONE), screenPlan(remember, 0, keyOf(0, remember)))
    }

    private val remember = TapAction.SystemAction(SystemActionType.REMEMBER_PLACE)
    private val parking = entry(
        item(remember, WatchRun.PHONE_SCREEN),
        WatchItem(label = null, icon = null, actions = listOf(remember, torch), run = WatchRun.PHONE_SCREEN),
        WatchItem(label = null, icon = null, actions = listOf(remember, settings), run = WatchRun.PHONE_SCREEN),
    )
    private val fix = WatchFix(latitude = 50.08, longitude = 14.42, accuracyMeters = 12f, fixedAt = 1_000L)

    private fun place(index: Int, fix: WatchFix? = null, key: String? = keyOf(index, parking)) =
        WatchPlaceRequest(scenarioId = "door", itemIndex = index, itemKey = key, fix = fix)

    private class Saves {
        val performed = mutableListOf<Pair<List<TapAction>, PlaceReading.Found>>()
        var published = 0

        suspend fun answer(
            plan: WatchTapPlan,
            fix: WatchFix?,
            awaits: Boolean = true,
            outcome: ActionOutcome = ActionOutcome.DONE,
        ) = answerPlace(
            plan = plan,
            fix = fix,
            now = 1_500L,
            awaitsPlace = { awaits },
            perform = { actions, found ->
                performed += actions to found
                outcome
            },
            performed = { published++ },
        )
    }

    @Test
    fun `a place from the watch is taken only for the item as the watch drew it`() {
        assertEquals(WatchTapPlan.Run(listOf(remember)), placePlan(parking, place(0)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), placePlan(parking, place(0, key = keyOf(1, parking))))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.STALE), placePlan(parking, place(0, key = null)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), placePlan(null, place(0)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), placePlan(shown, place(0, key = keyOf(0))))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), placePlan(parking, place(2))) {
            "an item that also needs the phone's screen stays on the phone"
        }
        val saves = Saves()
        val stale = placePlan(parking, place(0, fix, key = "x"))
        runBlocking { assertEquals(WatchTapResult.STALE, saves.answer(stale, fix)) }
        assertTrue(saves.performed.isEmpty())
    }

    @Test
    fun `with no scenario waiting for a place the watch is told so before it reads one, and nothing is saved`() {
        val saves = Saves()

        runBlocking {
            val plan = placePlan(parking, place(0))
            assertEquals(WatchTapResult.PLACE_NOT_AWAITED, saves.answer(plan, fix = null, awaits = false))
            assertEquals(WatchTapResult.PLACE_NOT_AWAITED, saves.answer(plan, fix, awaits = false))
        }
        assertTrue(saves.performed.isEmpty())
    }

    @Test
    fun `the check answers without saving, the fix is saved as the phone's own reading, then the rest runs`() {
        val saves = Saves()

        runBlocking {
            assertEquals(WatchTapResult.OK, saves.answer(placePlan(parking, place(0)), fix = null))
            assertTrue(saves.performed.isEmpty())
            assertEquals(WatchTapResult.OK, saves.answer(placePlan(parking, place(1, fix)), fix))
            assertEquals(
                WatchTapResult.PLACE_NOT_AWAITED,
                saves.answer(placePlan(parking, place(0, fix)), fix, outcome = ActionOutcome.PLACE_NOT_AWAITED),
            )
        }
        assertEquals(listOf(remember, torch), saves.performed.first().first)
        assertEquals(PlaceReading.Found(50.08, 14.42, accuracyMeters = 12), saves.performed.first().second)
    }

    @Test
    fun `a saved place is put to the watch at once, and a check or a refused fix puts nothing`() {
        val saves = Saves()

        runBlocking {
            saves.answer(placePlan(parking, place(0)), fix = null)
            saves.answer(placePlan(parking, place(0, fix)), fix.copy(latitude = 91.0))
            saves.answer(placePlan(parking, place(0, fix)), fix, awaits = false)
            assertEquals(0, saves.published)
            saves.answer(placePlan(parking, place(0, fix)), fix)
            assertEquals(1, saves.published)
            saves.answer(placePlan(parking, place(1, fix)), fix, outcome = ActionOutcome.FAILED)
        }
        assertEquals(2, saves.published) { "the place was saved even when an action after it failed" }
    }

    @Test
    fun `a fix too rough, no real point, of no stated accuracy or stamped far from now is not saved`() {
        val saves = Saves()
        val plan = placePlan(parking, place(0))

        runBlocking {
            assertEquals(WatchTapResult.FAILED, saves.answer(plan, fix.copy(latitude = 91.0)))
            assertEquals(WatchTapResult.FAILED, saves.answer(plan, fix.copy(longitude = Double.NaN)))
            assertEquals(WatchTapResult.PLACE_NOT_FOUND, saves.answer(plan, fix.copy(accuracyMeters = 2_000f)))
            assertEquals(WatchTapResult.PLACE_NOT_FOUND, saves.answer(plan, fix.copy(accuracyMeters = 120f))) {
                "Watch 1.0.2 and older send fixes up to 150 m, and know a place not found"
            }
            assertEquals(WatchTapResult.FAILED, saves.answer(plan, fix.copy(accuracyMeters = Float.POSITIVE_INFINITY)))
            assertEquals(WatchTapResult.FAILED, saves.answer(plan, fix.copy(accuracyMeters = 120f, latitude = 91.0)))
            assertEquals(WatchTapResult.FAILED, saves.answer(plan, fix.copy(accuracyMeters = null)))
            assertEquals(WatchTapResult.FAILED, saves.answer(plan, fix.copy(fixedAt = 1_500L - 16 * 60_000L)))
            assertEquals(WatchTapResult.FAILED, saves.answer(plan, fix.copy(fixedAt = 1_500L + 16 * 60_000L)))
        }
        assertTrue(saves.performed.isEmpty())
    }

    @Test
    fun `the vault's unlock never runs from the watch, whatever the projection says`() {
        val unlock = entry(item(TapAction.SystemAction(SystemActionType.VAULT_UNLOCK), WatchRun.ON_PHONE))
        val screen = entry(item(TapAction.SystemAction(SystemActionType.VAULT_UNLOCK), WatchRun.PHONE_SCREEN))

        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), headlessPlan(unlock, tap(0, drawn = unlock)))
        assertEquals(WatchTapPlan.Refuse(WatchTapResult.UNAVAILABLE), screenPlan(screen, 0, keyOf(0, screen)))
    }

    @Test
    fun `every outcome maps to a result, and what needs the user sends them to the phone`() {
        ActionOutcome.entries.forEach { assertNotNull(tapResultOf(it)) }
        assertEquals(WatchTapResult.OK, tapResultOf(ActionOutcome.DONE))
        assertEquals(WatchTapResult.OPEN_PHONE, tapResultOf(ActionOutcome.PERMISSION_REQUIRED))
        assertEquals(WatchTapResult.OPEN_PHONE, tapResultOf(ActionOutcome.VAULT_SETTINGS))
        assertEquals(WatchTapResult.HA_UNREACHABLE, tapResultOf(ActionOutcome.HA_UNREACHABLE))
    }

    @Test
    fun `a token opens its item once, within a minute`() {
        var now = 1_000L
        val tokens = WatchOpenTokens(clock = { now })
        val door = WatchOpenItem("door", 2, "k")
        val token = tokens.issue(door)

        assertEquals(token, WatchOpenLink.tokenOf("cue", "app.cue.launcher", WatchOpenLink.PATH, "t=$token"))
        assertEquals(door, tokens.redeem(token)?.item)
        assertNull(tokens.redeem(token)) { "a token is good for one use" }

        val late = tokens.issue(door)
        now += WatchOpenTokens.TTL_MILLIS
        assertNull(tokens.redeem(late)) { "a token is good for a minute" }
        assertNull(tokens.redeem("AAAAAAAAAAAAAAAAAAAAAA"))
    }

    @Test
    fun `tokens are random and only the latest few are kept`() {
        val tokens = WatchOpenTokens(clock = { 0L })
        val issued = (0 until 20).map { tokens.issue(WatchOpenItem("door", it, null)) }

        assertEquals(issued.size, issued.toSet().size)
        assertNotEquals(issued[0], issued[1])
        assertNull(tokens.redeem(issued.first())) { "the oldest outstanding token makes way" }
        assertTrue(tokens.redeem(issued.last())?.item == WatchOpenItem("door", 19, null))
    }

    @Test
    fun `a redeemed token keeps counting down its minute for the wait that follows`() {
        var now = 1_000L
        val tokens = WatchOpenTokens(clock = { now })
        val token = tokens.issue(WatchOpenItem("door", 2, "k"))

        now += 45_000L
        val open = tokens.redeem(token)!!
        assertEquals(15_000L, open.remainingMillis(now))
        assertEquals(1L, open.remainingMillis(now + 14_999L))
        assertEquals(0L, open.remainingMillis(now + 15_000L)) { "the minute ends for the unlock too" }
        assertEquals(0L, open.remainingMillis(now + 30 * 60_000L)) { "an unlock much later runs nothing" }
    }

    @Test
    fun `the trampoline takes only its own build's link, and a recreated one takes none`() {
        val query = "t=$TOKEN"
        fun token(host: String?, path: String? = WatchOpenLink.PATH, q: String? = query, recreated: Boolean = false) =
            watchOpenTokenOf(WatchOpenLink.SCHEME, host, path, q, "app.cue.launcher.debug", recreated)

        assertEquals(TOKEN, token("app.cue.launcher.debug"))
        assertNull(token("app.cue.launcher")) { "the release build's link is not this build's" }
        assertNull(token("evil.example"))
        assertNull(token(null))
        assertNull(token("app.cue.launcher.debug", recreated = true)) { "its token was spent by the first instance" }
        assertNull(token("app.cue.launcher.debug", q = null))
        assertNull(token("app.cue.launcher.debug", q = "t="))
        assertNull(token("app.cue.launcher.debug", path = "/watch/open/x"))
        val debug = "app.cue.launcher.debug"
        assertNull(watchOpenTokenOf("https", debug, WatchOpenLink.PATH, query, debug, recreated = false))
    }

    @Test
    fun `the phone says when an item changed under the link, and stays quiet on success`() {
        assertEquals(R.string.watch_open_changed, watchOpenMessage(null))
        assertNull(watchOpenMessage(ActionOutcome.DONE))
        assertNull(watchOpenMessage(ActionOutcome.CONFIRMATION_DISMISSED))
        ActionOutcome.entries.filter { it != ActionOutcome.DONE && it != ActionOutcome.CONFIRMATION_DISMISSED }
            .forEach { assertNotNull(watchOpenMessage(it)) { "$it" } }
    }

    private companion object {
        const val TOKEN = "AAAAAAAAAAAAAAAAAAAA_-"
    }
}
