package app.cue.launcher.wearcontract

import java.security.MessageDigest

// The phone measures afresh for every content, so the same scenarios come back with a new time of
// making and a horizon moved on, and a state that holds throughout the projection starts this long
// before the content was made (the engine's replay start, which is this constant) and ends at the
// horizon: both move with every projection, yet the watch shows the same.
const val WATCH_REPLAY_LOOKBACK_MILLIS = 8 * 24 * 3_600_000L

// The phone moves the watch's horizon on about this often (horizonRefreshDue), half the day a
// widget document is exact for: every such put redraws a widget whose last render is half a day old,
// so a render comes well before the document's count wraps.
const val WATCH_HORIZON_REFRESH_MILLIS = 12 * 3_600_000L

// While the stored content's horizon lies at least this far ahead — past everything the widget's
// document and the app's list read — the watch keeps it against one that shows the same: the
// projection's 48 hours less a refresh.
const val WATCH_HORIZON_KEPT_MILLIS = 36 * 3_600_000L

// The phone's refresh comes this much after the watch would take it by its own clock, for a watch
// clock a little behind; one further behind takes it all the same, as it moved the horizon on by a
// whole refresh (keepsStoredHorizon), which both horizons count on the phone's clock.
const val WATCH_CLOCK_MARGIN_MILLIS = 30 * 60_000L

// incomingHorizonEnd is the horizon of a content that shows the same; the content request, which
// names the stored content only while it would keep it, passes none.
fun keepsStoredHorizon(storedHorizonEnd: Long, now: Long, incomingHorizonEnd: Long = storedHorizonEnd): Boolean =
    storedHorizonEnd - now >= WATCH_HORIZON_KEPT_MILLIS &&
        incomingHorizonEnd - storedHorizonEnd in 0 until WATCH_HORIZON_REFRESH_MILLIS

// The phone puts a content that only moved its horizon again once the watch takes it, not before:
// until then the put would only wake the watch to be thrown away.
fun horizonRefreshDue(lastHorizonEnd: Long, now: Long): Boolean =
    lastHorizonEnd - now <= WATCH_HORIZON_KEPT_MILLIS - WATCH_CLOCK_MARGIN_MILLIS

// The content as the watch shows it, for telling two projections apart: without the moment it was
// made or its horizon, a start at the replay's own and an end at the horizon taken as such. A start
// that only passed now stays what it is, and everything else, a field added later included, counts
// as it is.
fun WatchContent.shownForm(): WatchContent {
    val replayStart = generatedAt - WATCH_REPLAY_LOOKBACK_MILLIS
    return copy(
        generatedAt = 0L,
        horizonEnd = 0L,
        entries = entries.map { entry ->
            entry.copy(
                validFrom = if (entry.validFrom == replayStart) SHOWN_REPLAY_START else entry.validFrom,
                validUntil = if (entry.validUntil == horizonEnd) SHOWN_HORIZON else entry.validUntil,
            )
        },
    )
}

fun WatchContent.showsSameAs(other: WatchContent): Boolean = shownForm() == other.shownForm()

// The shown form's fingerprint, the same on both sides: the phone's memory of its last put, and what
// the watch names in a content request (WatchContentRequest.shown).
fun WatchContent.shownHash(): String =
    MessageDigest.getInstance("SHA-256")
        .digest(WearCodec.encode(WatchContent.serializer(), shownForm()))
        .joinToString("") { "%02x".format(it) }

// One entry as the watch's widget draws it: its place in the queue, its name, its colour, the glyphs
// of its first item (null without items), whether it offers a place to walk to with no phone in
// range, and when it holds within the day the signature covers, a null side open there. Without its
// name, what it shows is left out (detailWithin).
data class WidgetLine(
    val order: Int,
    val name: String?,
    val semantic: WatchSemantic?,
    val glyphs: List<String>?,
    val walks: Boolean?,
    val from: Long?,
    val until: Long?,
)

// What the widget draws of the content from now on: a document is exact for the day after its
// render, so every entry that holds within that day, in queue order, with when it holds; two contents
// of the same signature draw the same widget then. detailWithin leaves out what an entry shows when it
// starts only after that long, for a caller that asks only what changes soon; the windows, which
// make the count, stay.
fun WatchContent.widgetSignature(
    now: Long,
    within: Long = WIDGET_DAY_MILLIS,
    detailWithin: Long = within,
): List<WidgetLine> = entries
    .filter { entry ->
        val end = entry.validUntil?.coerceAtMost(horizonEnd)
        entry.validFrom < now + within && (end == null || end > now)
    }
    .sortedBy { it.order }
    .map { entry ->
        val detailed = entry.validFrom < now + detailWithin
        val first = entry.items.firstOrNull()
        WidgetLine(
            order = entry.order,
            name = entry.name.takeIf { detailed },
            semantic = entry.semantic.takeIf { detailed },
            glyphs = first?.glyphs?.takeIf { detailed },
            walks = entry.items.any { it.enabled && it.run == WatchRunClass.TRY_WATCH && it.open?.walkUri != null }
                .takeIf { detailed },
            from = entry.validFrom.takeIf { it > now },
            until = entry.validUntil?.coerceAtMost(horizonEnd)?.takeIf { it < now + within },
        )
    }

const val WIDGET_DAY_MILLIS = 24 * 3_600_000L

private const val SHOWN_HORIZON = -1L
private const val SHOWN_REPLAY_START = -2L
