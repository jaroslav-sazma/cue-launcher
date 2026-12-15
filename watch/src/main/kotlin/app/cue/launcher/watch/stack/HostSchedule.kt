package app.cue.launcher.watch.stack

import app.cue.launcher.wearcontract.WatchContent
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// When the widget's host shows an entry, in whole minutes after the minute of the render by the
// watch's local clock; a null side is open. Trap: the host repaints a document that reads its epoch
// second or the second of the hour every second, and the carousel with it, its neighbours included;
// one that reads only the minute of the day is repainted once a minute, and the host's date fields
// read 0 (measured on Wear OS 7.1). So the host counts the minutes since the render on its own local
// clock, which wraps after a day: a document is exact for the day after its render, and what lies
// further waits for the next render. A content that comes renders it when it changes what the widget
// draws, holds a start or an end past the document's day, or finds the last render half a day old
// (widgetBehind), and the phone's first step past half a day since its last put sends one
// (horizonRefreshDue).
// Past that day the count starts over, and nothing in the document can tell the second day from the
// first: a window that passed shows again at the same time of day, one open at its end hides until
// its start comes round again, and one valid now that ends beyond the day never ends. That last
// stays open on purpose: any end within the day would hide a card still valid in the day that is
// exact. Nothing wakes the watch for the wrap; the app's start also asks for a render once the last
// is half a day old (RedrawStaleWidget).
data class HostWindow(val from: Int?, val until: Int?) {

    val isOpen: Boolean get() = from == null && until == null

    fun holdsAt(elapsedMinutes: Int): Boolean =
        (from == null || elapsedMinutes >= from) && (until == null || elapsedMinutes < until)

    companion object {
        val ALWAYS = HostWindow(null, null)
    }
}

data class PlannedCard(val card: StackCard, val window: HostWindow, val order: Int)

// shown are the candidates for the widget's first card in queue order, ending with the first entry
// that holds throughout, if any: the host shows the first whose window holds. counted are the
// windows of everything that can be valid within the document's day, for the count of the rest.
data class WidgetPlan(val renderMinute: Int, val shown: List<PlannedCard>, val counted: List<HostWindow>) {

    // Whether anything in it switches by time: only then does the document read the host's clock,
    // and only then is it repainted, once a minute.
    val timed: Boolean get() = shown.any { !it.window.isOpen } || counted.any { !it.isOpen }

    fun fewer(maxShown: Int): WidgetPlan {
        val fallback = shown.lastOrNull()?.takeIf { it.window.isOpen }
        val timed = if (fallback == null) shown else shown.dropLast(1)
        if (timed.size <= maxShown) return this
        val kept = timed.sortedWith(START_ORDER).take(maxShown).toSet()
        return copy(shown = timed.filter { it in kept } + listOfNotNull(fallback))
    }
}

// What the document reads on the host: the minutes since the render's minute, from the host's minute
// of the day (HostClock writes the same for the host).
fun hostElapsed(minuteOfDay: Int, renderMinute: Int): Int =
    (minuteOfDay + MINUTES_PER_DAY - renderMinute) % MINUTES_PER_DAY

// Every entry that can still hold within the document's day, soonest first. The candidates are the
// timed entries queued before the first one that holds throughout, which closes the list: whatever is
// queued after it is never first, and between the timed windows it is what the widget shows. The cap
// leaves out the latest starts, never that last one. An entry shows in exactly the whole minutes that
// lie inside its validity: from the first whole minute at or after its start, until the whole minute
// its end falls in.
fun planWidget(
    content: WatchContent?,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    maxShown: Int = MAX_SHOWN,
): WidgetPlan {
    val render = Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)
    val renderMinute = render.hour * MINUTES_PER_HOUR + render.minute
    if (content == null) return WidgetPlan(renderMinute, emptyList(), emptyList())
    val planned = content.entries
        .mapNotNull { entry ->
            windowOf(entry.validFrom, entry.validUntil?.coerceAtMost(content.horizonEnd), now, render, zone)
                ?.let { window -> PlannedCard(cardOf(entry), window, entry.order) }
        }
        .sortedWith(START_ORDER)
        .take(MAX_COUNTED)
    val fallback = planned.filter { it.window.isOpen }.minByOrNull { it.order }
    val timed = planned.filter { !it.window.isOpen && (fallback == null || it.order < fallback.order) }
    return WidgetPlan(renderMinute, timed.sortedBy { it.order } + listOfNotNull(fallback), planned.map { it.window })
        .fewer(maxShown)
}

// Null for an entry that holds in no whole minute of the document's day.
private fun windowOf(validFrom: Long, end: Long?, now: Long, render: LocalDateTime, zone: ZoneId): HostWindow? {
    if (end != null && end <= now) return null
    val from = if (validFrom <= now) {
        null
    } else {
        Math.ceilDiv(millisAfter(render, validFrom, zone), MINUTE).coerceAtLeast(1L)
    }
    val until = end?.let { untilOf(maxOf(validFrom, now), it, render, zone) }?.takeIf { it < MINUTES_PER_DAY }
    return when {
        from != null && from >= MINUTES_PER_DAY -> null
        until != null && (from ?: 0L) >= until -> null
        else -> HostWindow(from?.toInt(), until?.toInt())
    }
}

// Trap: when the clock goes back at the end of daylight saving time, the wall clock repeats an hour
// and the host's count drops back with it, so no window is exact while that hour repeats; whatever
// the render, the error stays inside it. An instant in the second pass of that hour can fall before
// an instant of the first by the wall clock: a start before the render's own minute takes the next
// minute, and an end the wall clock puts before the start, which would drop a card that is valid,
// moves to where the repeated hour ends by the clock. Such a card hides early or shows once more
// within that hour, rather than vanish, or stay until the next render as an open end would.
private fun untilOf(start: Long, end: Long, render: LocalDateTime, zone: ZoneId): Long {
    val endLocal = millisAfter(render, end, zone)
    val repeat = zone.rules.nextTransition(Instant.ofEpochMilli(start))
        ?.takeIf { it.isOverlap && it.instant.toEpochMilli() < end && endLocal <= millisAfter(render, start, zone) }
        ?: return Math.floorDiv(endLocal, MINUTE)
    return Math.floorDiv(ChronoUnit.MILLIS.between(render, repeat.dateTimeBefore), MINUTE)
}

// By the local clock, as the host counts: across a change of daylight saving time the minutes
// follow the clock on the wall, not the time that passed.
private fun millisAfter(render: LocalDateTime, at: Long, zone: ZoneId): Long =
    ChronoUnit.MILLIS.between(render, Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime())

private val START_ORDER = compareBy<PlannedCard>({ it.window.from ?: 0 }, { it.order })

const val MINUTES_PER_DAY = 1_440

private const val MINUTES_PER_HOUR = 60
private const val MINUTE = 60_000L

// Every candidate is a whole card in the document, so their number is what bounds its size.
const val MAX_SHOWN = 8

private const val MAX_COUNTED = 64
