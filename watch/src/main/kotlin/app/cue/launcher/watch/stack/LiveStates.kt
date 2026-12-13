package app.cue.launcher.watch.stack

import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaCardState
import app.cue.launcher.wearcontract.WatchHaLimits

// What the phone last answered for the cards on screen, and when, by the watch's elapsed realtime:
// dropped once it is LIVE_MAX_AGE_MILLIS old, so a card never shows a state the phone read long ago.
class LiveStates(val at: Long, cards: List<WatchHaCardState>) {

    private val byScenario = cards.associateBy(WatchHaCardState::scenarioId)

    fun of(scenarioId: String): WatchHaCardState? = byScenario[scenarioId]
}

// Only the cards a state shows on, each with the keys of its items, which the phone checks against
// its own: an item it has changed since is not answered.
fun liveRequest(cards: List<StackCard>): List<WatchHaCard> = cards
    .filter(StackCard::haLive)
    .take(WatchHaLimits.MAX_CARDS)
    .map { card ->
        WatchHaCard(card.scenarioId, card.buttons.mapNotNull(StackButton::key).take(WatchHaLimits.MAX_ITEMS))
    }

fun List<StackCard>.withLive(states: LiveStates?): List<StackCard> =
    if (states == null) this else map { it.withLive(states.of(it.scenarioId)) }

// Without an answer for it the card stays as the content has it: the neutral glyph and a dash for
// a state in its texts.
fun StackCard.withLive(live: WatchHaCardState?): StackCard {
    if (live == null) return this
    val items = live.items.associateBy { it.itemKey }
    return copy(
        text = live.text?.takeIf(String::isNotBlank) ?: text,
        text2 = live.text2?.takeIf(String::isNotBlank) ?: text2,
        buttons = buttons.map { button ->
            val item = button.key?.let(items::get) ?: return@map button
            button.copy(
                glyphs = item.glyphs.ifEmpty { button.glyphs },
                label = item.label?.takeIf(String::isNotBlank) ?: button.label,
                state = item.state?.takeIf(String::isNotBlank),
                active = item.active,
            )
        },
    )
}

const val LIVE_INTERVAL_MILLIS = 3_000L

// After a tap on a card a state shows on, the state follows closely for a while.
const val LIVE_FAST_INTERVAL_MILLIS = 1_000L
const val LIVE_FAST_MILLIS = 10_000L
const val LIVE_MIN_GAP_MILLIS = 600L

const val LIVE_MAX_AGE_MILLIS = 10_000L
