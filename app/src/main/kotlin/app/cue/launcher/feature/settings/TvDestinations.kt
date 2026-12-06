package app.cue.launcher.feature.settings

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import app.cue.launcher.engine.SystemStateSource
import app.cue.launcher.feature.settings.tv.TvPairScreen
import app.cue.launcher.feature.settings.tv.TvProfileScreen
import app.cue.launcher.feature.settings.tv.TvSceneScreen
import app.cue.launcher.feature.settings.tv.TvScreen
import kotlinx.serialization.Serializable

@Serializable
data object TvList : NavKey

@Serializable
data object TvPairing : NavKey

@Serializable
data class TvProfile(val pairId: String) : NavKey

@Serializable
data class TvScene(val pairId: String, val sceneId: String? = null) : NavKey

// The TV screens: the paired TVs, adding one, a profile, and a scene of it. A pairing that completes
// takes the place of its screen with the profile it paired.
internal fun EntryProviderScope<NavKey>.tvEntries(
    backStack: NavBackStack<NavKey>,
    systemState: SystemStateSource,
    pop: () -> Unit,
) {
    entry<TvList> {
        TvScreen(
            onClose = pop,
            onAdd = { backStack.pushOnce(TvPairing) },
            onOpen = { backStack.add(TvProfile(it)) },
        )
    }
    entry<TvPairing> {
        TvPairScreen(
            onClose = pop,
            onPaired = { pairId ->
                pop()
                backStack.add(TvProfile(pairId))
            },
        )
    }
    entry<TvProfile> { key ->
        TvProfileScreen(
            pairId = key.pairId,
            onClose = { backStack.remove(key) },
            onEditScene = { backStack.add(TvScene(key.pairId, it)) },
        )
    }
    entry<TvScene> { key ->
        TvSceneScreen(
            pairId = key.pairId,
            sceneId = key.sceneId,
            systemState = systemState,
            onClose = { backStack.remove(key) },
        )
    }
}
