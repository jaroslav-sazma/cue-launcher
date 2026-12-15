package app.cue.launcher.watch.stack

import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaCardState
import app.cue.launcher.wearcontract.WatchHaLimits

// What the phone last answered for the cards asked for (asked, by scenario), kept until expiresAt by
// the watch's elapsed realtime and emptied then, so a card never shows a state the phone read long
// before it was due to be asked again (LiveFollow). Held as null until the phone first answered or
// failed to since the screen started. Each answer is a new instance, which restarts its age; the
// screen follows only what it shows (LiveShown), so an answer that repeats the last one recomposes
// nothing.
class LiveStates(val cards: List<WatchHaCardState>, val asked: Set<String>, val expiresAt: Long) {

    fun shown(): LiveShown = LiveShown(cards, asked)

    fun expired(): LiveStates = LiveStates(emptyList(), asked, expiresAt)
}

data class LiveShown(val cards: List<WatchHaCardState>, val asked: Set<String>)

// Only the cards a state shows on, each with the keys of its items, which the phone checks against
// its own: an item it has changed since is not answered.
fun liveRequest(cards: List<StackCard>): List<WatchHaCard> = cards
    .filter(StackCard::haLive)
    .take(WatchHaLimits.MAX_CARDS)
    .map { card ->
        WatchHaCard(card.scenarioId, card.buttons.mapNotNull(StackButton::key).take(WatchHaLimits.MAX_ITEMS))
    }

// While the phone is followed (following), a card a state shows on holds a placeholder where the
// content has its dash until the phone was asked for it; a card the answer leaves out keeps the
// dash, and so does every card while nothing is followed: the screen off, or no phone.
fun List<StackCard>.withLive(live: LiveShown?, following: Boolean): List<StackCard> {
    val byScenario = live?.cards?.associateBy(WatchHaCardState::scenarioId).orEmpty()
    return map { card ->
        val state = byScenario[card.scenarioId]
        val awaited = following && card.haLive && (live == null || card.scenarioId !in live.asked)
        when {
            state != null -> card.withLive(state)
            awaited -> card.copy(livePending = true)
            else -> card
        }
    }
}

// Until the phone's first answer a glyph that follows a state is a placeholder, never the neutral one
// it would replace a moment later.
fun glyphPending(card: StackCard, button: StackButton): Boolean = card.livePending && button.glyphFromState

fun statePending(card: StackCard, button: StackButton): Boolean = card.livePending && button.statePending

// The dash the phone puts in a text or a label in place of a state it shows live (the engine's
// WATCH_LIVE_PLACEHOLDER).
fun String.holdsLiveState(): Boolean = contains(LIVE_DASH)

private const val LIVE_DASH = "–"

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
                unavailable = item.unavailable,
            )
        },
    )
}

const val LIVE_INTERVAL_MILLIS = 3_000L

// While the answers stay the same, the wait doubles up to this.
const val LIVE_LONGEST_INTERVAL_MILLIS = 12_000L

// After a tap on a card a state shows on, the state follows closely for a while.
const val LIVE_FAST_INTERVAL_MILLIS = 1_000L
const val LIVE_FAST_MILLIS = 10_000L
const val LIVE_MIN_GAP_MILLIS = 600L

// A card that scrolls into view is asked for once the list has held still this long.
const val LIVE_SETTLE_MILLIS = 300L

// A card's placeholders end this long after it was first asked for at the latest, answered or not,
// as the phone's own tiles end theirs.
const val LIVE_PENDING_MILLIS = 3_000L

// An answer lasts this long at the shortest wait, and as much longer as the wait has grown.
const val LIVE_MAX_AGE_MILLIS = 10_000L
