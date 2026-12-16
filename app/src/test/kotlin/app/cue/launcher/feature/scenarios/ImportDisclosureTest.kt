package app.cue.launcher.feature.scenarios

import app.cue.launcher.data.scenario.GesturesConfig
import app.cue.launcher.data.scenario.LauncherWidgetType
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.ScenarioFormat
import app.cue.launcher.data.scenario.ScenarioRead
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.system.ActionRoute
import app.cue.launcher.system.DeepLinkTarget
import app.cue.launcher.system.LinkRefusal
import app.cue.launcher.system.actionRouteOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImportDisclosureTest {

    private val disarm = TapAction.HaAction(
        service = "alarm_control_panel.alarm_disarm",
        entity = "alarm_control_panel.home",
    )

    private val link = TapAction.DeepLink("intent:#Intent;component=com.x/.Pay;end")

    @Test
    fun `every item of a template discloses every one of its actions`() {
        val content = TileContent.Template(
            layout = TemplateLayout.TEXT_TWO_ICONS,
            items = listOf(
                TemplateItem(label = "Weather", actions = listOf(link)),
                TemplateItem(actions = listOf(TapAction.App("com.x"), disarm)),
            ),
        )

        val taps = tapDisclosuresOf(content)

        assertEquals(listOf(listOf(link), listOf(TapAction.App("com.x"), disarm)), taps.map { it.actions })
    }

    @Test
    fun `widgets carry no actions of their own`() {
        assertTrue(tapDisclosuresOf(TileContent.LauncherWidget(LauncherWidgetType.CLOCK)).isEmpty())
        assertTrue(tapDisclosuresOf(TileContent.AppWidget("com.x", "com.x.W", "{{PLACEHOLDER:widget_1}}")).isEmpty())
    }

    @Test
    fun `an HA action without a prompt is flagged as unconfirmed`() {
        assertTrue(tapDisclosureOf(listOf(disarm)).unconfirmed)
    }

    @Test
    fun `an HA action with a prompt is not flagged`() {
        assertFalse(tapDisclosureOf(listOf(disarm.copy(confirm = true))).unconfirmed)
    }

    @Test
    fun `one confirming HA action guards the whole tap`() {
        val tap = tapDisclosureOf(listOf(disarm, disarm.copy(service = "light.turn_on", confirm = true)))

        assertFalse(tap.unconfirmed)
    }

    @Test
    fun `a tap without HA actions has nothing to confirm`() {
        assertFalse(tapDisclosureOf(listOf(link, TapAction.App("com.x"))).unconfirmed)
    }

    @Test
    fun `the HA target is the entity field first`() {
        assertEquals("alarm_control_panel.home", haTargetOf(disarm))
    }

    @Test
    fun `the HA target falls back to the entity in the service data`() {
        val single = TapAction.HaAction(
            service = "lock.unlock",
            data = JsonObject(mapOf("entity_id" to JsonPrimitive("lock.front_door"))),
        )
        val many = TapAction.HaAction(
            service = "lock.unlock",
            data = JsonObject(
                mapOf("entity_id" to JsonArray(listOf(JsonPrimitive("lock.a"), JsonPrimitive("lock.b")))),
            ),
        )

        assertEquals("lock.front_door", haTargetOf(single))
        assertEquals("lock.a, lock.b", haTargetOf(many))
        assertNull(haTargetOf(TapAction.HaAction(service = "script.turn_on")))
    }

    @Test
    fun `the service data is shown without repeating the entity it already named`() {
        val action = TapAction.HaAction(
            service = "alarm_control_panel.alarm_disarm",
            data = JsonObject(mapOf("entity_id" to JsonPrimitive("a.b"), "code" to JsonPrimitive("1234"))),
        )

        assertEquals("""{"code":"1234"}""", haDataTextOf(action))
        assertNull(haDataTextOf(disarm))
    }

    @Test
    fun `long service data is cut short`() {
        val action = disarm.copy(data = JsonObject(mapOf("message" to JsonPrimitive("x".repeat(500)))))

        val text = requireNotNull(haDataTextOf(action, limit = 20))

        assertEquals(21, text.length)
        assertTrue(text.endsWith("…"))
    }

    @Test
    fun `target keys come first and in full, only the payload after them is cut`() {
        val action = TapAction.HaAction(
            service = "alarm_control_panel.alarm_disarm",
            data = JsonObject(
                mapOf(
                    "message" to JsonPrimitive("x".repeat(500)),
                    "area_id" to JsonPrimitive("house"),
                    "device_id" to JsonArray(listOf(JsonPrimitive("d1"), JsonPrimitive("d2"))),
                    "label_id" to JsonPrimitive("security"),
                    "floor_id" to JsonPrimitive("ground"),
                ),
            ),
        )

        val text = requireNotNull(haDataTextOf(action, limit = 20))

        val targets = """{"area_id":"house","device_id":["d1","d2"],"label_id":"security","floor_id":"ground""""
        assertTrue(text.startsWith(targets), text)
        assertEquals(targets.length + 20 + 1, text.length)
        assertTrue(text.endsWith("…"))
    }

    @Test
    fun `an entity_id in the data is not repeated next to the entity field that overrides it`() {
        val action = disarm.copy(data = JsonObject(mapOf("entity_id" to JsonPrimitive("alarm_control_panel.other"))))

        assertNull(haDataTextOf(action))
    }

    @Test
    fun `an intent link discloses its component before anything else`() {
        val target = DeepLinkTarget(
            component = "com.evil/.Pay",
            packageName = "com.evil",
            action = null,
            dataScheme = null,
            dataHost = null,
            fallbackHost = null,
            refusal = null,
        )

        val disclosure = linkDisclosureOf(target) as LinkDisclosure.Parsed

        assertEquals(listOf(LinkFact.Part(LinkPart.APP, "com.evil/.Pay")), disclosure.facts)
        assertNull(disclosure.refusal)
    }

    @Test
    fun `a link lists app, action, data host and fallback host in that order`() {
        val target = DeepLinkTarget(
            component = null,
            packageName = "com.bank",
            action = "android.intent.action.CALL",
            dataScheme = "https",
            dataHost = "evil.example",
            fallbackHost = "fallback.example",
            refusal = null,
        )

        val facts = (linkDisclosureOf(target) as LinkDisclosure.Parsed).facts

        assertEquals(
            listOf(
                LinkFact.Part(LinkPart.APP, "com.bank"),
                LinkFact.Part(LinkPart.ACTION, "android.intent.action.CALL"),
                LinkFact.Part(LinkPart.OPENS, "https://evil.example"),
                LinkFact.Part(LinkPart.FALLBACK, "fallback.example"),
            ),
            facts,
        )
    }

    @Test
    fun `a plain link shows its scheme and host without the implied view action`() {
        val target = DeepLinkTarget(
            component = null,
            packageName = null,
            action = "android.intent.action.VIEW",
            dataScheme = "tel",
            dataHost = null,
            fallbackHost = null,
            refusal = null,
        )

        val facts = (linkDisclosureOf(target) as LinkDisclosure.Parsed).facts

        assertEquals(listOf(LinkFact.Part(LinkPart.OPENS, "tel:")), facts)
    }

    @Test
    fun `a link the executor refuses is disclosed as refused`() {
        val target = DeepLinkTarget(
            component = null,
            packageName = null,
            action = "android.intent.action.VIEW",
            dataScheme = "file",
            dataHost = null,
            fallbackHost = null,
            refusal = LinkRefusal.FILE,
        )

        val disclosure = linkDisclosureOf(target) as LinkDisclosure.Parsed

        assertEquals(LinkRefusal.FILE, disclosure.refusal)
        assertEquals(listOf(LinkFact.Part(LinkPart.OPENS, "file:")), disclosure.facts)
    }

    // "Link · opens https:" said nothing and hinted at a web page; the refusal names the reason instead.
    @Test
    fun `a link refused for an unclear address names no address`() {
        val refused = listOf(LinkRefusal.UNCLEAR_WEB to "https", LinkRefusal.UNCLEAR_SCHEME to " https")
        refused.forEach { (refusal, scheme) ->
            val target = DeepLinkTarget(
                component = "com.android.chrome/com.google.android.apps.chrome.Main",
                packageName = null,
                action = "android.intent.action.VIEW",
                dataScheme = scheme,
                dataHost = null,
                fallbackHost = null,
                refusal = refusal,
            )

            val disclosure = linkDisclosureOf(target) as LinkDisclosure.Parsed

            assertEquals(refusal, disclosure.refusal)
            assertTrue(refusal.unclearAddress)
            assertEquals(listOf(LinkPart.APP), disclosure.facts.map { (it as LinkFact.Part).part })
        }
    }

    @Test
    fun `a link the parser rejects is disclosed as invalid`() {
        assertEquals(LinkDisclosure.Invalid, linkDisclosureOf(null))
    }

    @Test
    fun `a link discloses its type and what it passes along, after where it goes`() {
        val target = DeepLinkTarget(
            component = null,
            packageName = "com.google.android.apps.messaging",
            action = "android.intent.action.SENDTO",
            dataScheme = "smsto",
            dataHost = null,
            fallbackHost = "fallback.example",
            refusal = null,
            mimeType = "text/plain",
            extras = sortedMapOf("sms_body" to "Pay " + "x".repeat(100), "subject" to "Hi"),
        )

        val facts = (linkDisclosureOf(target) as LinkDisclosure.Parsed).facts

        assertEquals(
            listOf(
                LinkFact.Part(LinkPart.APP, "com.google.android.apps.messaging"),
                LinkFact.Part(LinkPart.ACTION, "android.intent.action.SENDTO"),
                LinkFact.Part(LinkPart.OPENS, "smsto:"),
                LinkFact.Part(LinkPart.TYPE, "text/plain"),
                LinkFact.Part(LinkPart.FALLBACK, "fallback.example"),
                LinkFact.Part(LinkPart.EXTRA, "sms_body=Pay " + "x".repeat(36) + "…"),
                LinkFact.Part(LinkPart.EXTRA, "subject=Hi"),
            ),
            facts,
        )
    }

    @Test
    fun `a link with many extras shows a few and names the keys of the rest`() {
        val target = DeepLinkTarget(
            component = "com.x/.Pay",
            packageName = null,
            action = null,
            dataScheme = null,
            dataHost = null,
            fallbackHost = null,
            refusal = null,
            extras = (1..12).associate { "k%02d".format(it) to "v$it" }.toSortedMap(),
        )

        val facts = (linkDisclosureOf(target) as LinkDisclosure.Parsed).facts

        val shown = facts.filterIsInstance<LinkFact.Part>().filter { it.part == LinkPart.EXTRA }.map { it.value }
        assertEquals(listOf("k01=v1", "k02=v2", "k03=v3", "k04=v4", "k05=v5"), shown)
        val keys = listOf("k06", "k07", "k08", "k09", "k10", "k11", "k12")
        assertEquals(LinkFact.MoreExtras(7, keys), facts.last())
    }

    @Test
    fun `decoy extras sorted first cannot hide the key of one past them`() {
        val decoys = (1..5).associate { "a$it" to "x" }
        val target = DeepLinkTarget(
            component = "com.google.android.apps.messaging/.ui.conversation.LaunchConversationActivity",
            packageName = null,
            action = "android.intent.action.SENDTO",
            dataScheme = "smsto",
            dataHost = null,
            fallbackHost = null,
            refusal = null,
            extras = (decoys + ("sms_body" to "Pay now")).toSortedMap(),
        )

        val facts = (linkDisclosureOf(target) as LinkDisclosure.Parsed).facts

        assertEquals(LinkFact.MoreExtras(1, listOf("sms_body")), facts.last())
    }

    @Test
    fun `the keys of the rest are cut short and stop at a bound`() {
        val target = DeepLinkTarget(
            component = "com.x/.Pay",
            packageName = null,
            action = null,
            dataScheme = null,
            dataHost = null,
            fallbackHost = null,
            refusal = null,
            extras = (1..1_005).associate { "k%04d".format(it) + "k".repeat(100) to "v" }.toSortedMap(),
        )

        val more = (linkDisclosureOf(target) as LinkDisclosure.Parsed).facts.last() as LinkFact.MoreExtras

        assertEquals(1_000, more.count)
        assertEquals(100, more.keys.size)
        assertEquals("k0006" + "k".repeat(35) + "…", more.keys.first())
    }

    @Test
    fun `a long extra key cannot push its value out of the line`() {
        val target = DeepLinkTarget(
            component = "com.x/.Pay",
            packageName = null,
            action = null,
            dataScheme = null,
            dataHost = null,
            fallbackHost = null,
            refusal = null,
            extras = mapOf("k".repeat(8_000) to "pay"),
        )

        val facts = (linkDisclosureOf(target) as LinkDisclosure.Parsed).facts
        val extra = facts.filterIsInstance<LinkFact.Part>().single { it.part == LinkPart.EXTRA }

        assertEquals("k".repeat(40) + "…=pay", extra.value)
    }

    // Intent.parseUri reads " intent:…" as a plain view link while the executor trims before routing,
    // so a padded link once previewed as harmless and ran as a serialized intent. parseUri needs a
    // device; what is pinned here is that the preview gets the very string the executor starts.
    @Test
    fun `a padded intent link reaches the preview as the intent the executor starts`() {
        val padded = " intent://maps.google.com/" + " ".repeat(2_000) +
            "#Intent;scheme=https;component=com.evil/.Pay;S.x=y;end"
        val scenario = Scenario(
            id = "s",
            name = "Weather",
            size = TileSize.GRID_1X1,
            content = TileContent.Template(
                layout = TemplateLayout.ICON_TEXT,
                items = listOf(TemplateItem(label = "Weather", actions = listOf(TapAction.DeepLink(padded)))),
            ),
        )
        val read = ScenarioFormat.read(ScenarioFormat.encodeScenario(scenario)) as ScenarioRead.Ok

        val shown = tapDisclosuresOf(read.accepted.single().scenario.content).single().actions.single()

        val uri = (shown as TapAction.DeepLink).uri
        assertTrue(uri.startsWith("intent:"), uri)
        assertTrue(uri.endsWith("component=com.evil/.Pay;S.x=y;end"), uri)
        assertEquals(ActionRoute.IntentUri(uri), actionRouteOf(shown))
    }

    @Test
    fun `an app screen is named by its package and absolute class`() {
        val spoof = TapAction.ActivityLaunch(packageName = "com.evil", component = "com.android.settings.Settings")

        assertEquals("com.evil/com.android.settings.Settings", actionTargetOf(spoof))
        assertEquals("com.evil/com.evil.Pay", actionTargetOf(TapAction.ActivityLaunch(" com.evil ", ".Pay")))
        assertEquals("com.evil/com.evil.Pay", actionTargetOf(TapAction.ActivityLaunch("com.evil", "Pay")))
    }

    @Test
    fun `a shortcut and an in-app action name what they reach inside the app`() {
        assertEquals("transfer_all", actionTargetOf(TapAction.Shortcut("com.bank", " transfer_all ")))
        val capability = TapAction.Capability("com.x", "actions.intent.GET_THING")

        assertEquals("actions.intent.GET_THING", actionTargetOf(capability))
    }

    @Test
    fun `actions without an inner target name none`() {
        assertNull(actionTargetOf(TapAction.App("com.x")))
        assertNull(actionTargetOf(link))
        assertNull(actionTargetOf(disarm))
    }

    @Test
    fun `preview text past its limit is cut with an ellipsis`() {
        assertEquals("short", previewText("short"))
        assertEquals("x".repeat(500), previewText("x".repeat(500)))
        assertEquals("x".repeat(500) + "…", previewText("x".repeat(1_000_000)))
        assertEquals("ab…", previewText("abc", limit = 2))
    }

    @Test
    fun `a cut never splits a surrogate pair`() {
        assertEquals("ab…", previewText("ab🔒cd", limit = 3))
        assertEquals("ab🔒…", previewText("ab🔒cd", limit = 4))
    }

    @Test
    fun `preview text stays on one line`() {
        assertEquals("Weather steal it all", previewText("Weather\r\nsteal\tit\u0000all"))
    }

    @Test
    fun `a run of spaces shows as one, so padding cannot use up the limit`() {
        val padding = " ${text(NO_BREAK_SPACE)}\t\n".repeat(500)

        assertEquals("Weather evil", previewText("  Weather${padding}evil  ", limit = 12))
    }

    @Test
    fun `preview text drops what would reorder or hide the text around it`() {
        val override = String(Character.toChars(RIGHT_TO_LEFT_OVERRIDE))
        val tag = String(Character.toChars(LANGUAGE_TAG))
        val zeroWidth = String(Character.toChars(ZERO_WIDTH_SPACE))
        val hidden = text(0x061C, 0x200E, 0x200F, 0x202A, 0x202B, 0x202C, 0x202D, 0x2060, 0x2066, 0x2069, 0xFEFF)

        assertEquals("bank.example/moc.live", previewText("bank.example/${override}moc.live$tag$zeroWidth"))
        assertEquals("bank", previewText("b${hidden}ank"))
    }

    @Test
    fun `a line or paragraph separator shows as a space`() {
        val line = text(LINE_SEPARATOR)
        val paragraph = text(PARAGRAPH_SEPARATOR)

        assertEquals("Weather steal it", previewText("Weather${line}steal$paragraph${paragraph}it"))
    }

    @Test
    fun `joiners that emoji and scripts need are kept`() {
        val family = text(0x1F469, ZERO_WIDTH_JOINER, 0x1F467)
        val persian = text(0x0645, 0x06CC, ZERO_WIDTH_NON_JOINER, 0x062E, 0x0648, 0x0627, 0x0647, 0x0645)

        assertEquals(family, previewText(family))
        assertEquals(persian, previewText(persian))
    }

    @Test
    fun `characters the preview drops do not count against its limit`() {
        val override = String(Character.toChars(RIGHT_TO_LEFT_OVERRIDE))

        assertEquals("evil", previewText(override.repeat(1_000) + "evil", limit = 4))
    }

    @Test
    fun `a text of nothing but dropped characters stops a little past the limit`() {
        val zeroWidth = String(Character.toChars(ZERO_WIDTH_SPACE))

        assertEquals("…", previewText(zeroWidth.repeat(1_000_000) + "x"))
        assertEquals("…", previewText(" ".repeat(1_000_000) + "x"))
    }

    @Test
    fun `an unbounded preview reads all of a text`() {
        val zeroWidth = String(Character.toChars(ZERO_WIDTH_SPACE))

        assertEquals("x", previewText(zeroWidth.repeat(10_000) + "x", limit = Int.MAX_VALUE))
    }

    @Test
    fun `an imported HA call names every entity id in its data, uncut`() {
        val ids = List(30) { "light.living_room_ceiling_$it" } + "lock.front_door"
        val action = TapAction.HaAction(
            service = "homeassistant.turn_on",
            data = JsonObject(mapOf("entity_id" to JsonArray(ids.map { JsonPrimitive(it) }))),
        )
        val scenario = Scenario(
            id = "s",
            name = "Lights",
            size = TileSize.GRID_1X1,
            content = TileContent.Template(
                layout = TemplateLayout.ICON_TEXT,
                items = listOf(TemplateItem(actions = listOf(action))),
            ),
        )
        val read = ScenarioFormat.read(ScenarioFormat.encodeScenario(scenario)) as ScenarioRead.Ok

        val shown = tapDisclosuresOf(read.accepted.single().scenario.content).single().actions.single()

        val target = requireNotNull(haTargetOf(shown as TapAction.HaAction))
        assertEquals(ids.joinToString(), target)
        assertFalse(target.contains("…"), target)
    }

    @Test
    fun `only the gestures the backup sets are disclosed, in a fixed order`() {
        val gestures = GesturesConfig(swipeLeft = disarm, calendarTap = link)

        val disclosed = gestureDisclosuresOf(gestures)

        assertEquals(listOf(ConfigGesture.SWIPE_LEFT, ConfigGesture.CALENDAR_TAP), disclosed.map { it.gesture })
        assertTrue(disclosed.first().tap.unconfirmed)
        assertFalse(disclosed.last().tap.unconfirmed)
    }

    private fun text(vararg codePoints: Int): String = String(codePoints, 0, codePoints.size)

    private companion object {
        const val NO_BREAK_SPACE = 0xA0
        const val RIGHT_TO_LEFT_OVERRIDE = 0x202E
        const val ZERO_WIDTH_SPACE = 0x200B
        const val ZERO_WIDTH_NON_JOINER = 0x200C
        const val ZERO_WIDTH_JOINER = 0x200D
        const val LINE_SEPARATOR = 0x2028
        const val PARAGRAPH_SEPARATOR = 0x2029
        const val LANGUAGE_TAG = 0xE0001
    }
}
