package app.cue.conventions.watchface

import kotlin.math.ceil

data class Sources(
    val hour: String,
    val minute: String,
    val dayOfWeek: String,
    val day: String,
    val month: String,
    val weatherAvailable: String,
    val weatherCondition: String,
    val weatherIsDay: String,
    val temperature: String,
    val temperatureUnit: String,
    val steps: String,
    val heartRate: String,
    val battery: String,
    val frozenTime: FrozenTime?,
) {

    companion object {

        val LIVE = Sources(
            hour = "[HOUR_0_23]",
            minute = "[MINUTE]",
            dayOfWeek = "[DAY_OF_WEEK]",
            day = "[DAY]",
            month = "[MONTH]",
            weatherAvailable = "[WEATHER.IS_AVAILABLE]",
            weatherCondition = "[WEATHER.CONDITION]",
            weatherIsDay = "[WEATHER.IS_DAY]",
            temperature = "[WEATHER.TEMPERATURE]",
            temperatureUnit = "[WEATHER.TEMPERATURE_UNIT]",
            steps = "[STEP_COUNT]",
            heartRate = "[HEART_RATE]",
            battery = "[BATTERY_PERCENT]",
            frozenTime = null,
        )

        // Monday 3 November at 10:10:48, 29 degrees and rain (condition 6), 1000 steps, 71 bpm, 100 %.
        val VERIFY = Sources(
            hour = "10",
            minute = "10",
            dayOfWeek = "2",
            day = "3",
            month = "11",
            weatherAvailable = "1",
            weatherCondition = "6",
            weatherIsDay = "1",
            temperature = "29",
            temperatureUnit = "1",
            steps = "1000",
            heartRate = "71",
            battery = "100",
            frozenTime = FrozenTime(10, 10, 48),
        )
    }
}

data class FrozenTime(val hour: Int, val minute: Int, val second: Int) {
    val hourAngle get() = (hour % 12 + minute / 60.0 + second / 3600.0) * 30
    val minuteAngle get() = (minute + second / 60.0) * 6
    val secondAngle get() = second * 6.0
}

data class DigitPlacement(val slot: String, val value: Int, val expression: String, val x: Double, val y: Double, val width: Int)

object Expressions {

    // Advances of the digits of Cue Sans Text at 25 px; WatchFaceExpressionsTest holds them to the font.
    val TEXT25: Map<Char, Double> = mapOf(
        '0' to 16.175, '1' to 9.6625, '2' to 13.4875, '3' to 13.6375, '4' to 14.9375,
        '5' to 14.2625, '6' to 14.2125, '7' to 12.575, '8' to 14.125, '9' to 14.2125, '-' to 8.3,
    )

    private const val HOUR_BASELINE = 195.0
    private const val MINUTE_BASELINE = 456.0

    // The owner's deviation from the renders: their units column ran a wide digit under the ring
    // and off the edge, so it stands this far left of assets.json's, in whole pixels to keep the
    // grid's one sub-pixel offset (design/README.md).
    private const val UNITS_SHIFT = -20

    // The tens a source can show, so a position offers no image it never draws: 0–2 covers an
    // hour of 0–23 as well as one of 1–12, 0–5 a minute of 0–59.
    private val HOUR_TENS = 0..2
    private val MINUTE_TENS = 0..5

    fun digits(metrics: DigitMetrics, variant: String, sources: Sources): List<List<DigitPlacement>> {
        val spec = requireNotNull(metrics.variants[variant]) { "no digit variant $variant" }
        val width = ceil(metrics.advance + 2 * spec.padLeft).toInt()
        val columns = metrics.columns.mapIndexed { slot, column -> if (slot == 1) column + UNITS_SHIFT else column }
        val rows = listOf(
            Triple("h", sources.hour, HOUR_TENS) to HOUR_BASELINE,
            Triple("m", sources.minute, MINUTE_TENS) to MINUTE_BASELINE,
        )
        return rows
            .flatMap { (row, baseline) ->
                val (name, source, tens) = row
                listOf("floor($source / 10)" to tens, "($source % 10)" to 0..9).mapIndexed { slot, (digit, range) ->
                    range.map { n ->
                        DigitPlacement(
                            slot = "$name$slot",
                            value = n,
                            expression = "$digit == $n",
                            x = columns[slot] - metrics.advance / 2 - spec.padLeft,
                            y = baseline - spec.baselineFromTop,
                            width = width,
                        )
                    }
                }
            }
    }

    // Exact for 0 ≤ source < 10^maxDigits; every further digit repeats the source in the expression.
    fun numberWidth(source: String, maxDigits: Int): String = (0 until maxDigits).joinToString(" + ") { i ->
        val digit = "(floor(($source) / ${pow10(i)}) % 10)"
        val advance = "876543210".fold(TEXT25.getValue('9').format()) { acc, c ->
            "($digit == $c ? ${TEXT25.getValue(c).format()} : $acc)"
        }
        if (i == 0) advance else "(($source) >= ${pow10(i)} ? $advance : 0)"
    }

    fun iconX(right: Double, source: String, maxDigits: Int, gap: Double, size: Double): String =
        "${right.format()} - (${numberWidth(source, maxDigits)}) - ${gap.format()} - ${size.format()}"

    fun textWidth(text: String): Double = text.sumOf { TEXT25.getValue(it) }

    private fun pow10(i: Int) = (1..i).fold(1) { acc, _ -> acc * 10 }
}

fun Double.format(): String {
    val rounded = Math.round(this * 10000) / 10000.0
    return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
}
