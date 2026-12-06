package app.cue.launcher.tv.scenes

import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.TvPayload
import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.TextResources
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

class SceneWordsTest {

    @Test
    fun `a window that lists no day is worded without a day`() {
        val words = SceneWords(Text, Locale.ENGLISH, ZoneId.of("Europe/Prague"), LocalTime::toString)

        val never = Condition.TimeWindow(from = "20:00", to = "22:00", days = emptyList())

        assertEquals("${R.string.tv_scene_no_day_window}(20:00,22:00)", words.summary(scene(never)))
        assertEquals(
            "${R.string.tv_scene_no_day_window_negated}(20:00,22:00)",
            words.summary(scene(never.copy(negate = true))),
        )
    }

    private fun scene(condition: Condition) =
        Scene(id = "s", name = "S", conditions = listOf(condition), tv = TvPayload())

    private object Text : TextResources {
        override fun string(id: Int, vararg args: Any): String = "$id${args.joinToString(",", "(", ")")}"

        override fun plural(id: Int, quantity: Int, vararg args: Any): String = "$id/$quantity"
    }
}
