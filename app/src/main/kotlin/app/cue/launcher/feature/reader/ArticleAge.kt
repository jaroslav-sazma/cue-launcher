package app.cue.launcher.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.cue.launcher.R
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// A time ahead of the clock reads as now.
@Immutable
sealed interface ArticleAge {

    data object Now : ArticleAge

    data class Minutes(val count: Int) : ArticleAge

    data class Hours(val count: Int) : ArticleAge

    data object Yesterday : ArticleAge

    data class Days(val count: Int) : ArticleAge

    data class On(val date: LocalDate, val thisYear: Boolean) : ArticleAge

    companion object {

        private const val MINUTE = 60_000L

        private const val HOUR = 60 * MINUTE

        private const val DAY = 24 * HOUR

        private const val WEEK_DAYS = 7

        fun of(publishedAt: Long, now: Long, zone: ZoneId): ArticleAge {
            val elapsed = now - publishedAt
            return when {
                elapsed < MINUTE -> Now
                elapsed < HOUR -> Minutes((elapsed / MINUTE).toInt())
                elapsed < DAY -> Hours((elapsed / HOUR).toInt())
                else -> byDate(dateOf(publishedAt, zone), dateOf(now, zone))
            }
        }

        private fun byDate(published: LocalDate, today: LocalDate): ArticleAge {
            val days = ChronoUnit.DAYS.between(published, today)
            return when {
                days <= 1 -> Yesterday
                days < WEEK_DAYS -> Days(days.toInt())
                else -> On(published, published.year == today.year)
            }
        }
    }
}

@Composable
internal fun ageText(age: ArticleAge): String = when (age) {
    ArticleAge.Now -> stringResource(R.string.reader_age_now)
    is ArticleAge.Minutes -> pluralStringResource(R.plurals.reader_age_minutes, age.count, age.count)
    is ArticleAge.Hours -> pluralStringResource(R.plurals.reader_age_hours, age.count, age.count)
    ArticleAge.Yesterday -> stringResource(R.string.reader_age_yesterday)
    is ArticleAge.Days -> pluralStringResource(R.plurals.reader_age_days, age.count, age.count)
    is ArticleAge.On -> {
        val locale = LocalConfiguration.current.locales[0]
        age.date.format(skeletonFormatter(locale, if (age.thisYear) "dMMM" else "dMMMyyyy"))
    }
}
