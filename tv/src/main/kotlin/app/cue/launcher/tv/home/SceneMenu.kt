package app.cue.launcher.tv.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.scenes.ManualChoice
import app.cue.launcher.tv.scenes.SceneState
import app.cue.launcher.tv.scenes.SceneStatus

// The look the screen wears: the accent the user chose and the scenes, whose winner may override it
// and the rest of the look.
@Immutable
data class HomeLook(val accent: Int = TvTokens.Accent.DEFAULT, val scenes: SceneState = SceneState.None)

// What the scenes page asks of the store. Scenes are made on the phone; the TV only switches them by
// hand and deletes them.
internal interface SceneActions {
    fun switchOn(sceneId: String, choice: ManualChoice)

    fun switchOff(sceneId: String)

    fun delete(sceneId: String)
}

// The scenes as the screen reads them, which has to be from Compose state, and what it asks of them.
internal interface SceneSource : SceneActions {
    val look: HomeLook
}

internal object NoScenes : SceneSource {
    override val look = HomeLook()

    override fun switchOn(sceneId: String, choice: ManualChoice) = Unit

    override fun switchOff(sceneId: String) = Unit

    override fun delete(sceneId: String) = Unit
}

sealed interface SceneDialog {
    val sceneId: String

    data class Duration(override val sceneId: String) : SceneDialog

    data class Delete(override val sceneId: String) : SceneDialog
}

// The scenes page: a dialog over the list, or the list with focus on focusId, or on the row now at
// focusIndex once that one is gone.
@Immutable
data class ScenesView(val dialog: SceneDialog? = null, val focusId: String? = null, val focusIndex: Int = 0)

enum class SceneOption(@param:StringRes val label: Int, val choice: ManualChoice? = null) {
    OneHour(R.string.tv_scene_switch_hour, ManualChoice.OneHour),
    ThreeHours(R.string.tv_scene_switch_three_hours, ManualChoice.ThreeHours),
    UntilMidnight(R.string.tv_scene_switch_midnight, ManualChoice.UntilMidnight),
    UntilOff(R.string.tv_scene_switch_until_off, ManualChoice.UntilOff),
    Delete(R.string.tv_scene_delete),
    Cancel(R.string.tv_cancel),
}

// The last item is always Cancel (01-UX-CHOVANI.md §8).
fun sceneOptionsFor(dialog: SceneDialog): List<SceneOption> = when (dialog) {
    is SceneDialog.Duration -> listOf(
        SceneOption.OneHour,
        SceneOption.ThreeHours,
        SceneOption.UntilMidnight,
        SceneOption.UntilOff,
        SceneOption.Cancel,
    )
    is SceneDialog.Delete -> listOf(SceneOption.Delete, SceneOption.Cancel)
}

// OK on a scene switches it off while it is on by hand, and otherwise asks for how long to switch it
// on — where that can take now; a hold asks before deleting it. A dialog closes back onto its scene,
// or after a deletion onto the row that took its place.
@Stable
internal class SceneMenu(
    private val scenes: () -> SceneState,
    private val actions: SceneActions,
    private val text: TextResources,
    private val toast: TvToastState,
    private val panel: () -> HeaderPanel?,
    private val show: (HeaderPanel) -> Unit,
) {
    val view: ScenesView? get() = shown()?.scenes

    fun onOk(sceneId: String) {
        val status = scenes().status(sceneId) ?: return
        when {
            status.manualOn -> {
                actions.switchOff(sceneId)
                toast.show(text.string(R.string.tv_toast_scene_off, status.scene.name))
            }
            !status.manual -> toast.show(text.string(automaticReason(status)))
            !status.scene.enabled -> toast.show(text.string(R.string.tv_toast_scene_disabled))
            !status.switchable -> toast.show(text.string(R.string.tv_toast_scene_not_now))
            else -> open(SceneDialog.Duration(sceneId))
        }
    }

    fun onHold(sceneId: String) {
        if (scenes().status(sceneId) != null) open(SceneDialog.Delete(sceneId))
    }

    fun choose(option: SceneOption) {
        val dialog = view?.dialog ?: return
        val status = scenes().status(dialog.sceneId)
        val choice = option.choice
        when {
            status == null -> closeDialog()
            choice != null -> {
                actions.switchOn(dialog.sceneId, choice)
                toast.show(text.string(R.string.tv_toast_scene_on, status.scene.name))
                closeDialog()
            }
            option == SceneOption.Delete -> {
                val index = scenes().scenes.indexOfFirst { it.scene.id == dialog.sceneId }.coerceAtLeast(0)
                actions.delete(dialog.sceneId)
                toast.show(text.string(R.string.tv_toast_scene_deleted, status.scene.name))
                shown()?.let { show(it.copy(scenes = ScenesView(focusIndex = index))) }
            }
            else -> closeDialog()
        }
    }

    // Back from a dialog, or the scene it is about went away.
    fun closeDialog() {
        val shown = shown() ?: return
        val dialog = shown.scenes.dialog ?: return
        val index = scenes().scenes.indexOfFirst { it.scene.id == dialog.sceneId }.coerceAtLeast(0)
        show(shown.copy(scenes = ScenesView(focusId = dialog.sceneId, focusIndex = index)))
    }

    private fun open(dialog: SceneDialog) {
        val shown = shown() ?: return
        show(shown.copy(scenes = shown.scenes.copy(dialog = dialog, focusId = dialog.sceneId)))
    }

    private fun automaticReason(status: SceneStatus): Int =
        if (status.scene.isFallback) R.string.tv_toast_scene_fallback else R.string.tv_toast_scene_automatic

    private fun shown(): HeaderPanel.Settings? =
        (panel() as? HeaderPanel.Settings)?.takeIf { it.page == SettingsPage.Scenes }
}
