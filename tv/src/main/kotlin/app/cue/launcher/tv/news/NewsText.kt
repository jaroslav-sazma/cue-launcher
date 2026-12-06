package app.cue.launcher.tv.news

import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.TextResources
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

// "today", "yesterday", "2 days ago", then whole weeks from the second one (01-UX-CHOVANI.md §5.4).
// Counted in calendar days of the TV's zone, so a title added last night is yesterday's this morning.
internal fun addedAgoText(addedAt: Long, now: Long, zone: ZoneId, text: TextResources): String {
    val days = ChronoUnit.DAYS.between(
        Instant.ofEpochMilli(addedAt).atZone(zone).toLocalDate(),
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate(),
    ).toInt()
    return when {
        days <= 0 -> text.string(R.string.tv_news_added_today)
        days == 1 -> text.string(R.string.tv_news_added_yesterday)
        days < DAYS_BEFORE_WEEKS -> text.plural(R.plurals.tv_news_added_days, days, days)
        else -> (days / DAYS_PER_WEEK).let { weeks -> text.plural(R.plurals.tv_news_added_weeks, weeks, weeks) }
    }
}

internal fun newsKickerOf(item: NewsItem, now: Long, zone: ZoneId, text: TextResources): String =
    text.string(R.string.tv_news_kicker, item.serviceName, addedAgoText(item.addedAt, now, zone, text))

// `2026 · Film · 1 h 44 min · Komedie, Romantický` or `2025 · Seriál · 8 dílů · 55 min · …`; the
// rating goes after it, drawn with its star. Whatever the API did not say is left out.
internal fun newsMetaOf(item: NewsItem, text: TextResources): List<String> = listOfNotNull(
    item.year?.toString(),
    text.string(if (item.series) R.string.tv_news_series else R.string.tv_news_movie),
    if (item.series) seriesLengthOf(item, text) else null,
    item.runtimeMinutes?.let { runtimeText(it, text) },
    item.genres.takeIf { it.isNotEmpty() }?.joinToString(GENRE_SEPARATOR) { it.name },
)

private fun seriesLengthOf(item: NewsItem, text: TextResources): String? =
    item.episodeCount?.let { text.plural(R.plurals.tv_news_episodes, it, it) }
        ?: item.seasonCount?.let { text.plural(R.plurals.tv_news_seasons, it, it) }

internal fun runtimeText(minutes: Int, text: TextResources): String {
    val hours = minutes / MINUTES_PER_HOUR
    val rest = minutes % MINUTES_PER_HOUR
    return when {
        hours == 0 -> text.string(R.string.tv_news_runtime_minutes, rest)
        rest == 0 -> text.string(R.string.tv_news_runtime_hours, hours)
        else -> text.string(R.string.tv_news_runtime_hours_minutes, hours, rest)
    }
}

// The API rates 0–100; the design writes it out of ten with one decimal, "7,1" in Czech.
fun ratingText(rating: Int?, locale: Locale): String? =
    rating?.let { String.format(locale, RATING_FORMAT, it / RATING_SCALE) }

private const val DAYS_BEFORE_WEEKS = 14
private const val DAYS_PER_WEEK = 7
private const val MINUTES_PER_HOUR = 60
private const val GENRE_SEPARATOR = ", "
private const val RATING_FORMAT = "%.1f"
private const val RATING_SCALE = 10.0
