package app.cue.launcher.data.reader.feed

import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneOffset

// A time without a zone is read as UTC; one that cannot be read is null.
object FeedTime {

    fun parse(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH } ?: return null
        return iso(text) ?: rfc822(text)
    }

    private fun iso(text: String): Long? {
        val group = ISO.matchEntire(text)?.groupValues ?: return null
        val nanos = group[ISO_FRACTION].take(NANO_DIGITS).padEnd(NANO_DIGITS, '0').toInt()
        return instant(
            group[ISO_YEAR].toInt(), group[ISO_MONTH].toInt(), group[ISO_DAY].toInt(),
            group[HOUR], group[MINUTE], group[SECOND], nanos, offsetSeconds(group[ISO_ZONE]),
        )
    }

    private fun rfc822(text: String): Long? {
        val group = RFC822.find(text)?.groupValues ?: return null
        val day = group[RFC822_DAY]
        val yearText = group[RFC822_YEAR]
        val (hour, minute, second) = Triple(group[HOUR], group[MINUTE], group[SECOND])
        val zone = group[RFC822_ZONE]
        val month = MONTHS.indexOfFirst { group[RFC822_MONTH].lowercase().startsWith(it) } + 1
        val short = yearText.toInt()
        val year = when {
            yearText.length != 2 -> short
            short < CENTURY_PIVOT -> TWENTY_FIRST + short
            else -> TWENTIETH + short
        }
        val offset = offsetSeconds(zone)
        return if (month == 0 || offset == null) {
            null
        } else {
            instant(year, month, day.toInt(), hour, minute, second, 0, offset)
        }
    }

    @Suppress("LongParameterList")
    private fun instant(
        year: Int,
        month: Int,
        day: Int,
        hour: String,
        minute: String,
        second: String,
        nanos: Int,
        offset: Int?,
    ): Long? = try {
        val local = LocalDateTime.of(
            year, month, day,
            hour.toIntOrNull() ?: 0, minute.toIntOrNull() ?: 0, second.toIntOrNull() ?: 0, nanos,
        )
        local.toInstant(ZoneOffset.ofTotalSeconds(offset ?: 0)).toEpochMilli()
    } catch (_: DateTimeException) {
        null
    }

    // Null for a zone this does not know, which makes the whole time unreadable rather than wrong by
    // the hours of a guess; an absent zone is UTC.
    private fun offsetSeconds(zone: String): Int? {
        val upper = zone.uppercase()
        val numeric = NUMERIC_ZONE.matchEntire(upper)
        return when {
            upper.isEmpty() -> 0
            numeric != null -> {
                val (sign, hours, minutes) = numeric.destructured
                val total = hours.toInt() * SECONDS_PER_HOUR + (minutes.toIntOrNull() ?: 0) * SECONDS_PER_MINUTE
                if (hours.toInt() > MAX_OFFSET_HOURS) null else if (sign == "-") -total else total
            }
            else -> NAMED_ZONES[upper]?.let { it * SECONDS_PER_HOUR }
        }
    }

    private const val MAX_LENGTH = 64

    private const val NANO_DIGITS = 9

    private const val ISO_YEAR = 1

    private const val ISO_MONTH = 2

    private const val ISO_DAY = 3

    private const val RFC822_DAY = 1

    private const val RFC822_MONTH = 2

    private const val RFC822_YEAR = 3

    private const val HOUR = 4

    private const val MINUTE = 5

    private const val SECOND = 6

    private const val ISO_FRACTION = 7

    private const val ISO_ZONE = 8

    private const val RFC822_ZONE = 7

    private const val CENTURY_PIVOT = 50

    private const val TWENTY_FIRST = 2000

    private const val TWENTIETH = 1900

    private const val SECONDS_PER_HOUR = 3600

    private const val SECONDS_PER_MINUTE = 60

    private const val MAX_OFFSET_HOURS = 18

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private val NAMED_ZONES = mapOf(
        "Z" to 0, "UT" to 0, "UTC" to 0, "GMT" to 0,
        "EST" to -5, "EDT" to -4, "CST" to -6, "CDT" to -5, "MST" to -7, "MDT" to -6, "PST" to -8, "PDT" to -7,
        // Not RFC 822's, but what Central European sites write.
        "CET" to 1, "CEST" to 2, "BST" to 1, "WET" to 0, "WEST" to 1, "EET" to 2, "EEST" to 3,
    )

    private val NUMERIC_ZONE = Regex("""([+-])(\d{2}):?(\d{2})?""")

    private val ISO = Regex(
        """(\d{4})-(\d{2})-(\d{2})(?:[Tt ](\d{2}):(\d{2})(?::(\d{2})(?:[.,](\d+))?)?)?\s*""" +
            """(Z|z|[+-]\d{2}(?::?\d{2})?)?""",
    )

    private val RFC822 = Regex(
        """^(?:[A-Za-z]+\.?,?\s*)?(\d{1,2})[\s-]+([A-Za-z]{3,9})\.?[\s-]+(\d{4}|\d{2})""" +
            """(?:[\sT,]+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?)?\s*([A-Za-z]{1,5}|[+-]\d{2}:?\d{2})?""",
    )
}
