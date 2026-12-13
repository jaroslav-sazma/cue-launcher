package app.cue.launcher.system.watch

import app.cue.launcher.data.ha.HaProbe
import app.cue.launcher.data.ha.HaStateRead
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.Surface
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileSize
import app.cue.launcher.engine.HaIconContext
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.watchItemKey
import app.cue.launcher.engine.watchProjection
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaItemState
import app.cue.launcher.wearcontract.WatchHaLimits
import app.cue.launcher.wearcontract.WatchHaReply
import app.cue.launcher.wearcontract.WatchHaRequest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId

class WatchHaStatesTest {

    private val now = 1_797_000_000_000L

    private val doorbell = Scenario(
        id = "doorbell",
        name = "Doorbell",
        size = TileSize.GRID_2X2,
        surfaces = listOf(Surface.PHONE, Surface.WATCH),
        conditions = listOf(Condition.HaEvent("doorbell", durationSec = 300)),
        content = TileContent.Template(
            TemplateLayout.TEXT_TWO_ICONS,
            text = "Someone rang",
            items = listOf(
                TemplateItem(
                    label = "Gate",
                    actions = listOf(TapAction.HaAction("cover.open_cover", "cover.gate", JsonObject(emptyMap()))),
                ),
                TemplateItem(label = "Camera", actions = listOf(TapAction.DeepLink("app://camera"))),
            ),
        ),
    )

    private val read = mutableListOf<Set<String>>()

    private var clock = 0L

    @Test
    fun `the answer carries the gate's state with the glyphs the content would have sent for it`() {
        val entry = entry()

        val reply = watchHaReplyOf(
            shown = mapOf("doorbell" to (doorbell to entry)),
            wanted = mapOf("doorbell" to keysOf(entry)),
            states = mapOf("cover.gate" to "open"),
            icons = HaIconContext(),
        )

        val card = reply.cards.single()
        assertEquals(null, card.text)
        assertEquals(
            listOf(
                WatchHaItemState(
                    index = 0,
                    itemKey = watchItemKey("doorbell", entry.items[0]),
                    glyphs = listOf("home-assistant"),
                    state = "open",
                    active = true,
                ),
            ),
            card.items,
        )
    }

    @Test
    fun `a scenario the phone does not show on the watch now is not read`() = runTest {
        val states = states(shown = emptyMap())

        val reply = states.answer(WatchHaRequest(cards = listOf(WatchHaCard("doorbell", listOf("k0")))))

        assertEquals(WatchHaReply(), reply)
        assertEquals(emptyList<Set<String>>(), read)
    }

    @Test
    fun `a card that shows no Home Assistant state is not read`() = runTest {
        val entry = entry().copy(haLive = false)
        val states = states(shown = mapOf("doorbell" to (doorbell to entry)))

        val reply = states.answer(WatchHaRequest(cards = listOf(WatchHaCard("doorbell", keysOf(entry).toList()))))

        assertEquals(WatchHaReply(), reply)
        assertEquals(emptyList<Set<String>>(), read)
    }

    @Test
    fun `a request is cut to its first cards and their first items`() = runTest {
        val entry = entry()
        val asked = mutableListOf<Set<String>>()
        val states = states(shown = mapOf("doorbell" to (doorbell to entry)), asked = asked)
        val others = (1..WatchHaLimits.MAX_CARDS).map { WatchHaCard("other$it", listOf("k")) }
        val filler = (1..WatchHaLimits.MAX_ITEMS).map { "old$it" }

        val tooMany = states.answer(WatchHaRequest(cards = others + WatchHaCard("doorbell", keysOf(entry).toList())))
        clock += 1_000L
        val late = states.answer(WatchHaRequest(cards = listOf(WatchHaCard("doorbell", filler + keysOf(entry)))))
        clock += 1_000L
        val fitting = states.answer(WatchHaRequest(cards = listOf(WatchHaCard("doorbell", keysOf(entry).toList()))))

        assertEquals(others.mapTo(mutableSetOf()) { it.scenarioId }, asked.first())
        assertEquals(WatchHaReply(), tooMany)
        assertEquals(emptyList<WatchHaItemState>(), late?.cards?.single()?.items)
        assertEquals(listOf("open"), fitting?.cards?.single()?.items?.map { it.state })
        assertEquals(listOf(setOf("cover.gate"), setOf("cover.gate")), read)
    }

    @Test
    fun `no more than three requests a second are taken`() {
        var clock = 0L
        val pace = WatchHaPace({ clock })

        repeat(3) { assertTrue(pace.admit()) }
        assertFalse(pace.admit())
        clock = 999L
        assertFalse(pace.admit())
        clock = 1_000L
        assertTrue(pace.admit())
    }

    // The watch's fast window asks every second and never within 600 ms of its last request; the
    // transport may still deliver them closer together.
    @Test
    fun `the fast window's requests are taken however the transport bunches them`() {
        var clock = 0L
        val pace = WatchHaPace({ clock })
        val arrivals = listOf(0L, 350L, 600L, 1_200L, 1_500L, 2_100L, 2_400L, 3_000L)

        val admitted = arrivals.map { at ->
            clock = at
            pace.admit()
        }

        assertEquals(arrivals.map { true }, admitted)
    }

    private fun entry(): WatchEntry {
        val activation = Activation("doorbell", since = now - 1_000, expiresAt = now + 60_000)
        return watchProjection(listOf(doorbell), listOf(activation), now, ZoneId.of("UTC")).entries.single()
    }

    private fun keysOf(entry: WatchEntry): Set<String> =
        entry.items.mapTo(mutableSetOf()) { watchItemKey("doorbell", it) }

    private fun states(
        shown: Map<String, Pair<Scenario, WatchEntry>>,
        asked: MutableList<Set<String>> = mutableListOf(),
    ) = WatchHaStates(
        entriesNow = { ids ->
            asked += ids
            shown.filterKeys { it in ids }
        },
        readStates = { entities ->
            read += entities
            HaStateRead(HaProbe.Ok(entities.size, 1L), values = mapOf("cover.gate" to "open"))
        },
        iconTable = { _, _ -> null },
        clock = { clock },
        log = {},
    )
}
