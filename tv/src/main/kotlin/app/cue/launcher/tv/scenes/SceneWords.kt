package app.cue.launcher.tv.scenes

import app.cue.launcher.data.scenario.ALL_WEEK_DAYS
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.ConditionMatch
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.engine.minuteOfDayOf
import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.TextResources
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

// How the scenes page words a scene: times in the TV's own format, days in its language.
internal class SceneWords(
    private val text: TextResources,
    private val locale: Locale,
    private val zone: ZoneId,
    private val time: (LocalTime) -> String,
) {

    // The scene's conditions in one line, then whether it is on by hand and whether it is disabled.
    fun supporting(status: SceneStatus): String = listOfNotNull(
        summary(status.scene),
        manualLine(status),
        text.string(R.string.tv_scene_disabled).takeUnless { status.scene.enabled },
    ).joinToString(SEPARATOR).replaceFirstChar { it.titlecase(locale) }

    fun summary(scene: Scene): String {
        if (scene.isFallback) return text.string(R.string.tv_scene_fallback)
        val join = if (scene.match == ConditionMatch.ANY) R.string.tv_scene_or else R.string.tv_scene_and
        return scene.conditions.map(::phrase).distinct().reduce { left, right -> text.string(join, left, right) }
    }

    private fun manualLine(status: SceneStatus): String? = when {
        !status.manualOn -> null
        status.manualUntil == null -> text.string(R.string.tv_scene_on_until_off)
        else -> text.string(
            R.string.tv_scene_on_until,
            time(Instant.ofEpochMilli(status.manualUntil).atZone(zone).toLocalTime()),
        )
    }

    private fun phrase(condition: Condition): String = when (condition) {
        is Condition.TimeWindow -> window(condition)
        Condition.Manual -> text.string(R.string.tv_scene_manual)
        else -> text.string(R.string.tv_scene_other)
    }

    // A window may list no day at all, and then never holds.
    private fun window(condition: Condition.TimeWindow): String = when {
        condition.days.isEmpty() -> text.string(
            if (condition.negate) R.string.tv_scene_no_day_window_negated else R.string.tv_scene_no_day_window,
            clock(condition.from),
            clock(condition.to),
        )
        else -> text.string(
            if (condition.negate) R.string.tv_scene_time_window_negated else R.string.tv_scene_time_window,
            days(condition.days),
            clock(condition.from),
            clock(condition.to),
        )
    }

    private fun clock(value: String): String =
        minuteOfDayOf(value)?.let { time(LocalTime.of(it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR)) } ?: value

    // Every day, a run of three or more days as its two ends, any other set day by day.
    private fun days(days: List<Int>): String {
        val sorted = days.distinct().sorted()
        return when {
            sorted == ALL_WEEK_DAYS -> text.string(R.string.tv_scene_every_day)
            sorted.size >= MIN_RUN && sorted.last() - sorted.first() == sorted.size - 1 ->
                text.string(R.string.tv_scene_day_range, dayName(sorted.first()), dayName(sorted.last()))
            else -> sorted.joinToString(DAY_SEPARATOR, transform = ::dayName)
        }
    }

    private fun dayName(isoDay: Int): String = DayOfWeek.of(isoDay).getDisplayName(TextStyle.SHORT, locale)
}

private const val SEPARATOR = " · "
private const val DAY_SEPARATOR = ", "
private const val MIN_RUN = 3
private const val MINUTES_PER_HOUR = 60
