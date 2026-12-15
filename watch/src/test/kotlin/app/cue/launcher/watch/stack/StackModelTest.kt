package app.cue.launcher.watch.stack

import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaCardState
import app.cue.launcher.wearcontract.WatchHaItemState
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.WATCH_REPLAY_LOOKBACK_MILLIS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StackModelTest {

    private val now = 1_797_000_000_000L
    private val hour = 3_600_000L

    @Test
    fun `the stack holds the entries valid now, in queue order`() {
        val content = content(
            entry("static", order = 2),
            entry("window", order = 1, from = now - hour, until = now + hour),
            entry("later", order = 0, from = now + hour, until = now + 2 * hour),
            entry("ended", order = 0, from = now - 2 * hour, until = now - hour),
        )

        assertEquals(listOf("window", "static"), stackAt(content, now).map { it.scenarioId })
        assertTrue(stackAt(null, now).isEmpty())
    }

    @Test
    fun `scheduled content goes at the horizon, static content stays`() {
        val content = content(entry("static"), entry("long", from = now - hour, until = now + 72 * hour))

        assertEquals(listOf("static"), stackAt(content, now + 49 * hour).map { it.scenarioId })
    }

    @Test
    fun `the next change is the nearest start or end ahead`() {
        val content = content(
            entry("a", from = now - hour, until = now + hour),
            entry("b", from = now + 30 * 60_000L, until = now + 3 * hour),
        )

        assertEquals(now + 30 * 60_000L, nextChangeAfter(content, now))
        assertNull(nextChangeAfter(content(entry("static")), now))
    }

    @Test
    fun `items keep their index, and one that cannot run on the watch is disabled`() {
        val card = cardOf(
            entry("four").copy(
                layout = WatchLayout.FOUR_ICONS,
                items = listOf(
                    item(0, "Lights").copy(glyphs = listOf("lightbulb")),
                    item(1, " ", WatchRunClass.NEVER),
                    item(2, null).copy(glyphs = listOf("lock"), enabled = false),
                    item(3, "Gate"),
                    item(4, "Extra"),
                ),
            ),
        )

        assertEquals(listOf(0, 1, 2, 3), card.iconButtons.map { it.index })
        assertEquals(listOf(true, false, false, true), card.buttons.map { it.enabled })
        assertNull(card.buttons[1].label)
        assertEquals(listOf("application-outline"), card.buttons[1].glyphs)
        assertNull(card.bodyButton)
    }

    @Test
    fun `a text-only card is its one item`() {
        val card = cardOf(entry("text").copy(layout = WatchLayout.TEXT_ONLY, items = listOf(item(0, "Open"))))

        assertEquals(0, card.bodyButton?.index)
        assertTrue(card.iconButtons.isEmpty())
        assertFalse(card.buttons.isEmpty())
    }

    @Test
    fun `only the cards a Home Assistant state shows on are asked for, by their items' keys`() {
        val gate = entry("gate").copy(items = listOf(item(0, "Gate").copy(itemKey = "k0")), haLive = true)
        val cards = stackAt(content(gate, entry("plain")), now)

        assertEquals(listOf(WatchHaCard("gate", listOf("k0"))), liveRequest(cards))
        assertTrue(liveRequest(stackAt(content(entry("plain")), now)).isEmpty())
    }

    @Test
    fun `an answer puts in the state, the glyph and the texts, and an item it does not know stays`() {
        val card = cardOf(
            entry("gate").copy(
                layout = WatchLayout.TEXT_TWO_ICONS,
                text = "Boiler –",
                items = listOf(
                    item(0, "Gate").copy(itemKey = "k0", glyphs = listOf("home-assistant")),
                    item(1, "Light").copy(itemKey = "k1", glyphs = listOf("lightbulb")),
                ),
                haLive = true,
            ),
        )
        val live = WatchHaCardState(
            scenarioId = "gate",
            text = "Boiler 54 °C",
            items = listOf(WatchHaItemState(0, "k0", glyphs = listOf("mdi:gate-open"), state = "open", active = true)),
        )

        val shown = card.withLive(live)

        assertEquals("Boiler 54 °C", shown.text)
        assertEquals(listOf("mdi:gate-open"), shown.buttons[0].glyphs)
        assertEquals("open", shown.buttons[0].state)
        assertTrue(shown.buttons[0].active)
        assertEquals(card.buttons[1], shown.buttons[1])
        assertEquals(card, card.withLive(null))
        assertEquals(listOf(card), listOf(card).withLive(LiveShown(emptyList(), setOf("gate")), following = true))
    }

    @Test
    fun `until the first answer a card a state shows on waits for it, and the rest stay as they are`() {
        val gate = cardOf(entry("gate").copy(text = "Gate –", haLive = true))
        val plain = cardOf(entry("plain"))

        val waiting = listOf(gate, plain).withLive(null, following = true)

        assertTrue(waiting[0].livePending)
        assertTrue(waiting[0].text!!.holdsLiveState())
        assertSame(plain, waiting[1])
        assertEquals(listOf(gate, plain), listOf(gate, plain).withLive(null, following = false)) {
            "nobody is asked, the screen off or no phone: the dash, as the phone sent it"
        }
        fun answeredFor(asked: String) = listOf(gate).withLive(LiveShown(emptyList(), setOf(asked)), following = true)
        assertFalse(answeredFor("gate").single().livePending) {
            "an answer without the card leaves its dash"
        }
        assertTrue(answeredFor("other").single().livePending) {
            "a card that was off screen when the phone was asked waits for the next answer"
        }
    }

    @Test
    fun `a glyph that follows a state waits for the first answer, and greys for an entity without one`() {
        val waits = item(0, "Gate").copy(itemKey = "k", glyphs = listOf("home-assistant"), glyphFromState = true)
        val gate = entry("gate").copy(haLive = true, items = listOf(waits))
        val scene = entry("scene").copy(haLive = true)
        val waiting = listOf(cardOf(gate), cardOf(scene)).withLive(null, following = true)

        assertTrue(glyphPending(waiting[0], waiting[0].buttons.single()))
        assertFalse(glyphPending(waiting[1], waiting[1].buttons.single())) { "its glyph does not change" }
        assertFalse(glyphPending(cardOf(gate), cardOf(gate).buttons.single())) {
            "nobody is asked: the neutral glyph, as the phone sent it"
        }

        val answer = WatchHaCardState(
            scenarioId = "gate",
            items = listOf(
                WatchHaItemState(
                    index = 0,
                    itemKey = "k",
                    glyphs = listOf("mdi:gate"),
                    state = "unavailable",
                    unavailable = true,
                ),
            ),
        )
        val answered = listOf(cardOf(gate))
            .withLive(LiveShown(listOf(answer), setOf("gate")), following = true)
            .single()

        assertFalse(glyphPending(answered, answered.buttons.single()))
        assertEquals(listOf("mdi:gate"), answered.buttons.single().glyphs)
        assertTrue(answered.buttons.single().unavailable)
        val unanswered = listOf(cardOf(gate)).withLive(LiveShown(emptyList(), setOf("gate")), following = true)
        assertFalse(glyphPending(unanswered.single(), unanswered.single().buttons.single())) {
            "an answer without the card ends the wait on the neutral glyph"
        }
    }

    @Test
    fun `only an item that shows a state holds its line while the state is awaited`() {
        val gate = item(0, "Gate").copy(itemKey = "gate", showsState = true)
        val scene = item(1, "Evening").copy(itemKey = "scene", showsState = false)
        val older = item(2, "Lamp").copy(itemKey = "lamp")
        val unkeyed = item(3, "Camera")
        val entry = entry("home")
            .copy(layout = WatchLayout.FOUR_ICONS, haLive = true, items = listOf(gate, scene, older, unkeyed))

        val card = listOf(cardOf(entry)).withLive(null, following = true).single()

        assertEquals(
            listOf(true, false, true, false),
            card.buttons.map { statePending(card, it) },
        ) { "an older phone's keyed item keeps the line, as before" }
        assertFalse(statePending(cardOf(entry), cardOf(entry).buttons.first())) { "nobody is asked" }
    }

    // Compose skips a card equal to the one it drew, so an answer recomposes only the cards it changed.
    @Test
    fun `an answer that changes one card leaves the others equal to what was drawn`() {
        val cards = listOf("gate", "boiler").map { id ->
            cardOf(entry(id).copy(items = listOf(item(0, id).copy(itemKey = "$id-0")), haLive = true))
        }
        fun answer(gate: String) = LiveShown(
            listOf(
                WatchHaCardState("gate", items = listOf(WatchHaItemState(0, "gate-0", state = gate))),
                WatchHaCardState("boiler", "54 °C", items = listOf(WatchHaItemState(0, "boiler-0", state = "heat"))),
            ),
            setOf("gate", "boiler"),
        )

        val first = cards.withLive(answer("closed"), following = true)
        val again = cards.withLive(answer("closed"), following = true)
        val opened = cards.withLive(answer("open"), following = true)

        assertEquals(first, again)
        assertEquals(first[1], opened[1])
        assertEquals("open", opened[0].buttons.single().state)
        assertFalse(first[0] == opened[0])
    }

    // A new content of the same scenarios is equal card for card, so the list recomposes nothing.
    @Test
    fun `a card holds nothing of when its content was made`() {
        val first = content(entry("a"), entry("b", order = 1))
        val again = first.copy(generatedAt = now + hour, horizonEnd = now + 49 * hour)

        assertEquals(stackAt(first, now), stackAt(again, now))
    }

    @Test
    fun `a content measured afresh that shows the same is not stored again`() {
        val stored = content(entry("a"), entry("b", order = 1, from = now - hour, until = now + hour))
        val again = stored.copy(generatedAt = now + 60_000L, horizonEnd = stored.horizonEnd + 60_000L)

        assertTrue(showsTheSame(stored, again, now))
        assertFalse(showsTheSame(stored, again.copy(entries = again.entries.dropLast(1)), now))
        assertFalse(showsTheSame(stored, again.copy(entries = listOf(entry("a").copy(text = "x"), entry("b"))), now))
        assertFalse(showsTheSame(stored, again.copy(horizonEnd = stored.horizonEnd - 1), now)) {
            "a horizon that moved back is the phone's clock going back: stored"
        }
        assertTrue(showsTheSame(stored, again, now + 12 * hour))
        assertFalse(showsTheSame(stored, again, now + 12 * hour + 1)) {
            "a stored horizon less than a day and a half ahead is renewed"
        }
    }

    // The phone's refresh comes once the last put's horizon lies a day and a half ahead less the
    // margin, by the phone's clock (horizonRefreshDue).
    @Test
    fun `the phone's horizon refresh is stored whatever the watch's clock says`() {
        val stored = content(entry("a"))
        val refreshedAt = now + 12 * hour + 30 * 60_000L
        val refresh = stored.copy(generatedAt = refreshedAt, horizonEnd = refreshedAt + 48 * hour)

        listOf(0L, 30 * 60_000L, 3 * hour, 12 * hour).forEach { behind ->
            assertFalse(showsTheSame(stored, refresh, refreshedAt - behind)) { "a watch clock $behind ms behind" }
        }
        assertTrue(showsTheSame(stored, stored.copy(horizonEnd = stored.horizonEnd + 12 * hour - 1), now)) {
            "a horizon moved on by less than a refresh, read early, is kept"
        }
    }

    // As the phone makes it: a state that holds throughout starts at the replay's start and ends at
    // the horizon, both moved with each projection.
    @Test
    fun `a state that holds throughout, measured afresh, is not stored again`() {
        fun throughout(at: Long) = WatchContent(
            generatedAt = at,
            horizonEnd = at + 48 * hour,
            entries = listOf(entry("a", from = at - WATCH_REPLAY_LOOKBACK_MILLIS, until = at + 48 * hour)),
        )
        val later = now + 10 * 60_000L

        assertTrue(showsTheSame(throughout(now), throughout(later), later))
        assertFalse(showsTheSame(throughout(now), throughout(later).copy(protocolVersion = 0), later))
    }

    @Test
    fun `the skeleton's outline holds the templates shown now, in queue order, and nothing else`() {
        val content = content(
            entry("later", order = 0, from = now + hour, until = now + 2 * hour),
            entry("four", order = 2).copy(layout = WatchLayout.FOUR_ICONS, text = "secret"),
            entry("text", order = 1, from = now - hour, until = now + hour).copy(layout = WatchLayout.TEXT_ONLY),
            entry("long", order = 3, from = now - hour, until = now + 72 * hour)
                .copy(layout = WatchLayout.TEXT_TWO_ICONS),
        )
        val outline = outlineOf(content)

        assertFalse(outline.contains("secret") || outline.contains("four"))
        assertEquals(stackAt(content, now).map { it.layout }, layoutsAt(outline, now))
        assertEquals(stackAt(content, now + 90 * 60_000L).map { it.layout }, layoutsAt(outline, now + 90 * 60_000L))
        assertEquals(stackAt(content, now + 49 * hour).map { it.layout }, layoutsAt(outline, now + 49 * hour))
        assertEquals(listOf(WatchLayout.ICON_TEXT), layoutsAt("NOT_A_LAYOUT 0 -\nICON_TEXT 0 -\ngarbage", now))
    }

    @Test
    fun `out of the phone's range only a remembered place Maps here can walk to stays, alone in its card`() {
        val place = WatchOpenHint(uri = "geo:50.1,14.4?q=50.1,14.4", walkUri = "google.navigation:q=50.1,14.4&mode=w")
        val parked = entry("parked").copy(
            layout = WatchLayout.TEXT_TWO_ICONS,
            items = listOf(
                WatchContentItem(index = 0, run = WatchRunClass.TRY_WATCH, open = place),
                item(1, "Close"),
            ),
        )
        val link = entry("link").copy(
            items = listOf(
                WatchContentItem(index = 0, run = WatchRunClass.TRY_WATCH, open = WatchOpenHint(uri = "geo:1,2")),
            ),
        )
        val content = content(parked, link, entry("torch"))

        val offline = offlineContent(content) { true }
        assertEquals(listOf("parked"), offline?.entries?.map { it.scenarioId })
        assertEquals(listOf(true, false), offline?.entries?.single()?.items?.map { it.enabled })
        assertTrue(offlineContent(content) { false }!!.entries.isEmpty()) { "no Maps on the watch, no place" }
        assertNull(offlineContent(null) { true })
    }

    private fun content(vararg entries: WatchContentEntry) =
        WatchContent(generatedAt = now, horizonEnd = now + 48 * hour, entries = entries.toList())

    private fun entry(id: String, order: Int = 0, from: Long = 0L, until: Long? = null) = WatchContentEntry(
        scenarioId = id,
        order = order,
        name = id,
        validFrom = from,
        validUntil = until,
        layout = WatchLayout.ICON_TEXT,
        items = listOf(item(0, id)),
    )

    private fun item(index: Int, label: String?, run: WatchRunClass = WatchRunClass.PHONE) =
        WatchContentItem(index = index, label = label, run = run)
}
