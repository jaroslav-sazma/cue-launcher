package app.cue.launcher.tv.scenes

import androidx.compose.runtime.Immutable
import app.cue.launcher.data.scenario.TV_NEWS_ALL_GENRES
import app.cue.launcher.data.scenario.TV_ROW_CONTINUE
import app.cue.launcher.data.scenario.TV_ROW_INPUTS
import app.cue.launcher.data.scenario.TV_ROW_NEWS
import app.cue.launcher.data.scenario.TvPayload
import app.cue.launcher.tv.apps.visibleDock
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES

// Which of Home's rows the look shows. Home places Continue above the dock, News below it and Inputs
// last, so the order a scene lists them in changes nothing yet; rows it does not list are hidden. The
// Inputs row also needs the settings' switch: a scene can hide it, never bring it unasked.
@Immutable
data class HomeRows(
    val continueShown: Boolean = true,
    val newsShown: Boolean = true,
    val inputsShown: Boolean = true,
)

fun homeRowsOf(look: TvPayload?): HomeRows =
    look?.rows?.let { rows ->
        HomeRows(
            continueShown = TV_ROW_CONTINUE in rows,
            newsShown = TV_ROW_NEWS in rows,
            inputsShown = TV_ROW_INPUTS in rows,
        )
    } ?: HomeRows()

// The dock as shown: the scene's while it sets one, the stored one otherwise and while the user edits
// the stored one under the scene. Either way only what is installed, in its order.
fun shownDock(stored: List<String>, look: TvPayload?, editingBase: Boolean, installed: Set<String>): List<String> {
    val scene = look?.dock?.takeUnless { editingBase }
    return visibleDock(scene ?: stored, installed)
}

fun accentOf(stored: Int, look: TvPayload?): Int = look?.accentRgb ?: stored

// The format's word for every genre is the store's NEWS_ALL_GENRES.
fun sceneNewsGenre(look: TvPayload?): String? =
    look?.newsGenre?.let { if (it == TV_NEWS_ALL_GENRES) NEWS_ALL_GENRES else it }
