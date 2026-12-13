package app.cue.launcher.watch.stack

import app.cue.launcher.wearcontract.WatchContent
import java.time.Instant
import java.time.ZoneId

// A moment at which the widget's host changes what it shows. The host's epoch second is coarse:
// measured on renderer 1.6.1 it is the float of the float of the epoch milliseconds over 1000, which
// moves in steps of about 131 s and strays up to 130 s either way. Its local time of day is exact but
// says nothing about the date, and its UTC offset reads 0 on that renderer, so it cannot be turned
// into UTC there. Together they are exact: the coarse second tells which side of the boundary the
// watch is on whenever it lies at least HOST_SLACK away, and closer to it, where the time of day is
// unambiguous, the time of day decides. localSecondOfDay is the boundary's in the zone of the
// render; a zone change after it can move the boundary within the coarse band, a few minutes at most.
data class HostBoundary(val epochSecond: Long, val localSecondOfDay: Int) {

    // Rounded outwards onto whole HOST_STEPs, which the host's float holds exactly.
    val early: Long = Math.floorDiv(epochSecond - HOST_SLACK, HOST_STEP) * HOST_STEP
    val late: Long = Math.ceilDiv(epochSecond + HOST_SLACK, HOST_STEP) * HOST_STEP

    // What the document evaluates on the host, from its coarse epoch second and its local time of day.
    fun passedAt(coarseSecond: Long, secondOfDay: Int): Boolean =
        coarseSecond >= late || (coarseSecond >= early && shiftedSince(secondOfDay) >= HALF_DAY)

    // The signed distance from the boundary's time of day plus half a day, so that it is never
    // negative: at least HALF_DAY from the boundary on, for half a day.
    fun shiftedSince(secondOfDay: Int): Int = (secondOfDay - localSecondOfDay + DAY + HALF_DAY) % DAY

    companion object {
        fun of(epochSecond: Long, zone: ZoneId): HostBoundary = HostBoundary(
            epochSecond = epochSecond,
            localSecondOfDay = Instant.ofEpochSecond(epochSecond).atZone(zone).toLocalTime().toSecondOfDay(),
        )
    }
}

// When the host shows an entry; a null side is open.
data class HostWindow(val from: HostBoundary?, val until: HostBoundary?) {

    val isOpen: Boolean get() = from == null && until == null

    fun holdsAt(coarseSecond: Long, secondOfDay: Int): Boolean =
        (from == null || from.passedAt(coarseSecond, secondOfDay)) &&
            (until == null || !until.passedAt(coarseSecond, secondOfDay))

    companion object {
        val ALWAYS = HostWindow(null, null)
    }
}

data class PlannedCard(val card: StackCard, val window: HostWindow, val order: Int)

// shown are the candidates for the widget's first card in queue order, ending with the first entry
// that holds throughout, if any: the host shows the first whose window holds. counted are the
// windows of everything that can be valid before the horizon, for the count of the rest.
data class WidgetPlan(val shown: List<PlannedCard>, val counted: List<HostWindow>) {

    fun fewer(maxShown: Int): WidgetPlan {
        val fallback = shown.lastOrNull()?.takeIf { it.window.isOpen }
        val timed = if (fallback == null) shown else shown.dropLast(1)
        if (timed.size <= maxShown) return this
        val kept = timed.sortedWith(START_ORDER).take(maxShown).toSet()
        return copy(shown = timed.filter { it in kept } + listOfNotNull(fallback))
    }
}

// With timed false the host has no clock to read, so only what holds at the render counts, and it
// stays until the next render.
fun planWidget(
    content: WatchContent?,
    now: Long,
    timed: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
    maxShown: Int = MAX_SHOWN,
): WidgetPlan = when {
    content == null -> WidgetPlan(emptyList(), emptyList())
    timed -> timedPlan(content, now, zone).fewer(maxShown)
    else -> stackAt(content, now).let { cards ->
        WidgetPlan(
            cards.take(maxShown).mapIndexed { index, card -> PlannedCard(card, HostWindow.ALWAYS, index) },
            cards.map { HostWindow.ALWAYS },
        )
    }
}

// Every entry that can still hold before the horizon, soonest first. The candidates are the timed
// entries queued before the first one that holds throughout, which closes the list: whatever is
// queued after it is never first, and between the timed windows it is what the widget shows. The
// cap leaves out the latest starts, never that last one.
private fun timedPlan(content: WatchContent, now: Long, zone: ZoneId): WidgetPlan {
    val nowSecond = Math.floorDiv(now, MILLIS)
    val planned = content.entries
        .mapNotNull { entry ->
            val end = entry.validUntil?.coerceAtMost(content.horizonEnd)
            val from = if (entry.validFrom <= now) null else Math.ceilDiv(entry.validFrom, MILLIS)
            // The host's epoch second is an Int: it wraps in January 2038, so nothing past that can
            // start, and an end past it never comes.
            if (from != null && from + HOST_SLACK + HOST_STEP > Int.MAX_VALUE) return@mapNotNull null
            val until = end?.let { Math.floorDiv(it, MILLIS) }?.takeIf { it + HOST_SLACK + HOST_STEP <= Int.MAX_VALUE }
            val over = until != null && until <= nowSecond
            val empty = from != null && until != null && from >= until
            if (over || empty) return@mapNotNull null
            val window = HostWindow(from?.let { HostBoundary.of(it, zone) }, until?.let { HostBoundary.of(it, zone) })
            PlannedCard(cardOf(entry, content.generatedAt), window, entry.order)
        }
        .sortedWith(START_ORDER)
        .take(MAX_COUNTED)
    val fallback = planned.filter { it.window.isOpen }.minByOrNull { it.order }
    val timed = planned.filter { !it.window.isOpen && (fallback == null || it.order < fallback.order) }
    return WidgetPlan(timed.sortedBy { it.order } + listOfNotNull(fallback), planned.map { it.window })
}

private val START_ORDER = compareBy<PlannedCard>({ it.window.from?.epochSecond ?: 0L }, { it.order })

// The spacing of a float at today's epoch second, and the most the host's reading of it strays: half
// a float step of the epoch milliseconds (65.5 s), half a HOST_STEP (64 s) and a second to spare.
const val HOST_STEP = 128L
const val HOST_SLACK = 132L

const val DAY = 86_400
const val HALF_DAY = 43_200

private const val MILLIS = 1_000L

// Every candidate is a whole card in the document, so their number is what bounds its size.
const val MAX_SHOWN = 8

private const val MAX_COUNTED = 64
