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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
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
            generatedAt = now,
        )

        assertEquals(listOf(0, 1, 2, 3), card.iconButtons.map { it.index })
        assertEquals(listOf(true, false, false, true), card.buttons.map { it.enabled })
        assertNull(card.buttons[1].label)
        assertEquals(listOf("application-outline"), card.buttons[1].glyphs)
        assertNull(card.bodyButton)
    }

    @Test
    fun `a text-only card is its one item`() {
        val card = cardOf(
            entry("text").copy(layout = WatchLayout.TEXT_ONLY, items = listOf(item(0, "Open"))),
            generatedAt = now,
        )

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
            generatedAt = now,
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
        assertEquals(listOf(card), listOf(card).withLive(LiveStates(at = 0L, cards = emptyList())))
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
