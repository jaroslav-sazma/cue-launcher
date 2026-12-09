package app.cue.launcher.tv.continuewatching

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import app.cue.launcher.tv.R

internal data class RemainingTime(val hours: Int, val minutes: Int)

// Rounded up, so the last half minute still reads "1 min"; nothing left is no remaining time at all.
internal fun remainingTimeOf(millis: Long): RemainingTime? {
    val minutes = ((millis + MILLIS_PER_MINUTE - 1) / MILLIS_PER_MINUTE).toInt()
    return if (minutes <= 0) null else RemainingTime(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
}

internal interface TextResources {
    fun string(@StringRes id: Int, vararg args: Any): String

    fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String
}

// Czech makes the verb agree with the leading number ("Zbývají 2 min", "Zbývá 5 min"), so the
// quantity is the hours whenever there are any.
internal fun remainingText(time: RemainingTime, text: TextResources): String = when {
    time.hours == 0 -> text.plural(R.plurals.tv_continue_remaining_minutes, time.minutes, time.minutes)
    time.minutes == 0 -> text.plural(R.plurals.tv_continue_remaining_hours, time.hours, time.hours)
    else -> text.plural(R.plurals.tv_continue_remaining_hours_minutes, time.hours, time.hours, time.minutes)
}

internal fun heroMetaOf(item: ContinueItem, text: TextResources): List<String> = listOfNotNull(
    item.subtitle,
    item.seasonNumber?.let { text.string(R.string.tv_continue_season, it) },
    item.episodeNumber?.let { text.string(R.string.tv_continue_episode, it) },
    item.remainingMillis?.let(::remainingTimeOf)?.let { remainingText(it, text) },
)

private const val MILLIS_PER_MINUTE = 60_000L
private const val MINUTES_PER_HOUR = 60
