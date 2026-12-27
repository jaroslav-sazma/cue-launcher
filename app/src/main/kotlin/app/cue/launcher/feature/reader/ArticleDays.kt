package app.cue.launcher.feature.reader

import android.text.format.DateFormat
import androidx.collection.LongIntMap
import androidx.collection.MutableLongIntMap
import androidx.collection.emptyLongIntMap
import androidx.compose.runtime.Immutable
import app.cue.launcher.data.reader.db.ArticleKey
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class DayName { TODAY, YESTERDAY, OTHER }

// From and to bound the day in the zone it was grouped by, so Mark day marks exactly what the header
// stands over, however long a change of the clocks makes the day.
@Immutable
data class DayHeader(
    val date: LocalDate,
    val name: DayName,
    val thisYear: Boolean,
    val hasUnread: Boolean,
    val from: Long,
    val to: Long,
) {
    val key: String get() = "$DAY_KEY${date.toEpochDay()}"
}

enum class CardKind { TEXT, IMAGE, BIG }

@Immutable
data class Segment(val index: Int, val count: Int)

// The list as the lazy column holds it: each day's header, then its articles. An article's index in
// ids is therefore not its item index; every scroll, window and anchor goes through this mapping.
// Built off the main thread from the keys of the whole list, never from the window of loaded cards,
// and so is the index of ids, which keeps every lookup by id on the main thread off the whole list.
@Immutable
@Suppress("TooManyFunctions")
class ArticleLayout private constructor(
    val ids: LongArray,
    val days: List<DayHeader>,
    // Where each day's articles start in ids, and after the last day the end of the list.
    private val starts: IntArray,
    private val times: LongArray,
    private val kinds: Array<CardKind>,
    private val positions: LongIntMap,
) {

    // Null for an empty list.
    val newestId: Long? = ids.maxOrNull()

    // -1 when the article is not in the list.
    fun indexOf(id: Long): Int = positions.getOrDefault(id, -1)

    operator fun contains(id: Long): Boolean = positions.containsKey(id)

    fun dayStart(day: Int): Int = starts[day]

    fun dayEnd(day: Int): Int = starts[day + 1]

    fun headerItem(day: Int): Int = starts[day] + day

    fun dayOf(article: Int): Int = lastAtMost(days.size) { starts[it] <= article }

    fun itemOf(article: Int): Int = article + dayOf(article) + 1

    fun segmentOf(article: Int): Segment {
        val day = dayOf(article)
        return Segment(article - starts[day], starts[day + 1] - starts[day])
    }

    // The first article at or after the item, so a header counts as the first article of its day.
    fun articleFrom(item: Int): Int {
        if (days.isEmpty()) return 0
        val day = lastAtMost(days.size) { headerItem(it) <= item }
        return (item - day - if (item == headerItem(day)) 0 else 1).coerceIn(0, ids.size)
    }

    fun timeOf(article: Int): Long = times[article]

    fun kindOf(article: Int): CardKind = kinds[article]

    companion object {

        val EMPTY = ArticleLayout(
            LongArray(0),
            emptyList(),
            intArrayOf(0),
            LongArray(0),
            emptyArray(),
            emptyLongIntMap(),
        )

        // An article's day is the local day it was published, which for an article without a date is
        // the day it was first seen (its stored time), and in the read list the day it was read. The keys
        // come sorted by that time, so each day is one run. Today and yesterday are decided here, so a
        // redraw or a new start past midnight renames them; no timer runs for it. A day's big card is its
        // first article in the list's order whose picture is big enough, read or not, and the read list
        // has none. A key within the current day's bounds needs no date of its own: only one that crosses
        // them is converted.
        fun of(keys: List<ArticleKey>, now: Long, zone: ZoneId, archive: Boolean): ArticleLayout {
            if (keys.isEmpty()) return EMPTY
            val today = dateOf(now, zone)
            val ids = LongArray(keys.size)
            val positions = MutableLongIntMap(keys.size)
            val days = ArrayList<DayHeader>()
            val starts = ArrayList<Int>()
            val times = LongArray(keys.size)
            val kinds = Array(keys.size) { CardKind.TEXT }
            var current: LocalDate? = null
            var from = Long.MAX_VALUE
            var to = Long.MIN_VALUE
            var unread = false
            var bigTaken = false
            keys.forEachIndexed { index, key ->
                if (key.time < from || key.time >= to) {
                    current?.let { days += headerOf(it, today, from, to, unread && !archive) }
                    val date = dateOf(key.time, zone)
                    starts += index
                    current = date
                    from = date.atStartOfDay(zone).toInstant().toEpochMilli()
                    to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    unread = false
                    bigTaken = false
                }
                ids[index] = key.id
                if (key.id !in positions) positions[key.id] = index
                times[index] = key.time
                unread = unread || !key.read
                if (key.hasImage) kinds[index] = CardKind.IMAGE
                if (key.bigImage && !bigTaken && !archive) {
                    kinds[index] = CardKind.BIG
                    bigTaken = true
                }
            }
            current?.let { days += headerOf(it, today, from, to, unread && !archive) }
            starts += keys.size
            return ArticleLayout(ids, days, starts.toIntArray(), times, kinds, positions)
        }

        private fun headerOf(date: LocalDate, today: LocalDate, from: Long, to: Long, hasUnread: Boolean) = DayHeader(
            date = date,
            name = when (date) {
                today -> DayName.TODAY
                today.minusDays(1) -> DayName.YESTERDAY
                else -> DayName.OTHER
            },
            thisYear = date.year == today.year,
            hasUnread = hasUnread,
            from = from,
            to = to,
        )
    }
}

internal fun dateOf(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

private inline fun lastAtMost(count: Int, fits: (Int) -> Boolean): Int {
    var low = 0
    var high = count - 1
    while (low < high) {
        val middle = (low + high + 1) ushr 1
        if (fits(middle)) low = middle else high = middle - 1
    }
    return low
}

// Null in midnight's minute, here or in UTC: a feed that gives only a date, not the time of day. Some of
// them add a few seconds to keep the day's articles in order.
internal fun publishedTime(millis: Long, zone: ZoneId): LocalTime? {
    val published = Instant.ofEpochMilli(millis).truncatedTo(ChronoUnit.MINUTES)
    return published.atZone(zone).toLocalTime()
        .takeUnless { it == LocalTime.MIDNIGHT || published.atZone(ZoneOffset.UTC).toLocalTime() == LocalTime.MIDNIGHT }
}

// The launcher's clock asks the system the same way, but the reader keeps out of the launcher's code.
fun articleTimeText(
    time: LocalTime,
    use24Hour: Boolean,
    locale: Locale,
    bestPattern: (Locale, String) -> String = DateFormat::getBestDateTimePattern,
): String = skeletonFormatter(locale, if (use24Hour) TIME_24 else TIME_12, bestPattern).format(time)

// The pattern generator is slow, and a card or a day's header is composed anew each time the list
// scrolls back to it.
internal fun skeletonFormatter(
    locale: Locale,
    skeleton: String,
    bestPattern: (Locale, String) -> String = DateFormat::getBestDateTimePattern,
): DateTimeFormatter = formatters.getOrPut(locale to skeleton) {
    DateTimeFormatter.ofPattern(bestPattern(locale, skeleton), locale)
}

private val formatters = ConcurrentHashMap<Pair<Locale, String>, DateTimeFormatter>()

private const val TIME_24 = "Hmm"

private const val TIME_12 = "hmm"

private const val DAY_KEY = "day-"
