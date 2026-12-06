package app.cue.launcher.tv.home

import androidx.annotation.StringRes
import app.cue.launcher.tv.R
import app.cue.launcher.tv.apps.neighbourAfterRemoval

enum class AppOption(@param:StringRes val label: Int) {
    Launch(R.string.tv_option_launch),
    Move(R.string.tv_option_move),
    AddToDock(R.string.tv_option_add_to_dock),
    RemoveFromDock(R.string.tv_option_remove_from_dock),
    AddApp(R.string.tv_option_add_app),
    EditBaseDock(R.string.tv_option_edit_base_dock),
    Cancel(R.string.tv_cancel),
}

// Where the long press came from: an app in the dock or one in the Apps grid.
sealed interface OptionsOrigin {
    val packageName: String

    data class Dock(override val packageName: String) : OptionsOrigin

    data class Grid(override val packageName: String) : OptionsOrigin
}

// 01-UX-CHOVANI.md §5.5 and §7; the last item is always Cancel (§8).
fun optionsFor(origin: OptionsOrigin, inDock: Boolean): List<AppOption> = when (origin) {
    is OptionsOrigin.Dock -> listOf(AppOption.Move, AppOption.RemoveFromDock, AppOption.AddApp, AppOption.Cancel)
    is OptionsOrigin.Grid -> listOf(
        AppOption.Launch,
        if (inDock) AppOption.RemoveFromDock else AppOption.AddToDock,
        AppOption.Cancel,
    )
}

// What a long press offers on a dock a scene sets.
val sceneDockOptions: List<AppOption> = listOf(AppOption.EditBaseDock, AppOption.Cancel)

sealed interface FocusAfter {
    data class DockItem(val key: String) : FocusAfter

    data class GridItem(val packageName: String) : FocusAfter

    data object FirstApp : FocusAfter
}

// After the panel closes focus lands on the same item, except that an app removed from the dock
// hands it to its neighbour and Add an app… opens the Apps grid at its first app (§8, §5.5).
// dockKeys are the dock's items as shown, the All apps tile included, so it is always the neighbour
// of last resort. The stored dock that replaces a scene's keeps focus on the same app where it holds
// it too, and otherwise starts at its first tile.
fun focusAfter(
    option: AppOption,
    origin: OptionsOrigin,
    dockKeys: List<String>,
    baseDockKeys: List<String> = dockKeys,
): FocusAfter = when (origin) {
    is OptionsOrigin.Grid -> FocusAfter.GridItem(origin.packageName)
    is OptionsOrigin.Dock -> when (option) {
        AppOption.RemoveFromDock ->
            FocusAfter.DockItem(neighbourAfterRemoval(dockKeys, origin.packageName) ?: DOCK_ALL_APPS_KEY)
        AppOption.EditBaseDock ->
            FocusAfter.DockItem(origin.packageName.takeIf { it in baseDockKeys } ?: baseDockKeys.first())
        AppOption.AddApp -> FocusAfter.FirstApp
        else -> FocusAfter.DockItem(origin.packageName)
    }
}
