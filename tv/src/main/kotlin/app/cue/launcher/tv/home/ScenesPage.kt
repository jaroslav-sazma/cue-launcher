package app.cue.launcher.tv.home

import android.text.format.DateFormat
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.scenes.SceneStatus
import app.cue.launcher.tv.scenes.SceneWords
import app.cue.launcher.tv.spec
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// The scenes of this profile (settings → Scenes): each with what switches it on, whether it is
// active, and the one in force marked. They are made on the phone; here OK switches one on or off by
// hand and a hold deletes it. Focus lands where the view says, see ScenesView.
@Composable
internal fun ColumnScope.ScenesPage(
    state: TvHomeState,
    view: ScenesView,
    first: FocusRequester,
    active: Boolean,
) {
    val scenes = state.scenes
    val dialog = view.dialog
    val dialogScene = dialog?.let { scenes.status(it.sceneId) }
    LaunchedEffect(dialog, dialogScene) {
        if (dialog != null && dialogScene == null) state.sceneMenu.closeDialog()
    }
    FocusOnShow(view to scenes.scenes.map { it.scene.id }, active, first)
    if (dialog != null && dialogScene != null) {
        SceneDialogPage(state, dialog, dialogScene, first)
    } else {
        SceneList(state, scenes.scenes, view, first)
    }
}

@Composable
private fun ColumnScope.SceneList(
    state: TvHomeState,
    scenes: List<SceneStatus>,
    view: ScenesView,
    first: FocusRequester,
) {
    PanelHeader(stringResource(R.string.tv_settings_title), stringResource(R.string.tv_settings_scenes))
    val focusId = view.focusId?.takeIf { id -> scenes.any { it.scene.id == id } }
        ?: scenes.getOrNull(view.focusIndex.coerceAtMost(scenes.lastIndex))?.scene?.id
    if (scenes.isEmpty()) {
        Text(
            text = stringResource(R.string.tv_scenes_empty),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = TvTokens.Panel.itemPaddingH, vertical = TvTokens.Settings.rowPaddingV),
            style = TvTokens.Panel.item.spec.toTextStyle(TvTokens.Colors.textTertiary),
            maxLines = TvTokens.Settings.description.maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    } else {
        val words = rememberSceneWords()
        val winner = state.scenes.winner?.id
        PanelList {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .panelListRoom()
                    .verticalScroll(rememberScrollState())
                    .padding(panelListPadding),
                verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
            ) {
                scenes.forEach { status ->
                    key(status.scene.id) {
                        SceneRow(
                            status = status,
                            supporting = words.supporting(status),
                            winner = status.scene.id == winner,
                            onClick = { state.sceneMenu.onOk(status.scene.id) },
                            onLongClick = { state.sceneMenu.onHold(status.scene.id) },
                            modifier = if (status.scene.id == focusId) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                }
            }
        }
    }
    SettingsRow(
        label = stringResource(R.string.tv_settings_back),
        onClick = { state.showSettingsPage(SettingsPage.Main) },
        modifier = if (focusId == null) Modifier.focusRequester(first) else Modifier,
    )
}

@Composable
private fun SceneDialogPage(state: TvHomeState, dialog: SceneDialog, status: SceneStatus, first: FocusRequester) {
    val kicker = when (dialog) {
        is SceneDialog.Duration -> R.string.tv_scene_switch_kicker
        is SceneDialog.Delete -> R.string.tv_options
    }
    PanelHeader(stringResource(kicker), status.scene.name)
    sceneOptionsFor(dialog).forEachIndexed { index, option ->
        SettingsRow(
            label = stringResource(option.label),
            onClick = { state.sceneMenu.choose(option) },
            modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
        )
    }
}

// The scene in force carries the accent's mark; another active one, which a higher priority keeps
// out, says only that it is active.
@Composable
private fun SceneRow(
    status: SceneStatus,
    supporting: String,
    winner: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    PanelItemFrame(
        selected = focused,
        modifier = modifier
            .semantics { selected = winner }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            ),
        tall = true,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { RowTexts(status.scene.name, supporting, focused) }
            val mark = when {
                winner -> R.string.tv_scene_applies
                status.active -> R.string.tv_scene_active
                else -> null
            }
            if (mark != null) {
                Text(
                    text = stringResource(mark),
                    modifier = Modifier.padding(start = TvTokens.Settings.swatchGap),
                    style = TvTokens.Settings.supporting.spec.toTextStyle(
                        when {
                            focused -> TvTokens.Focus.Control.content
                            winner -> LocalAccentRoles.current.eyebrow
                            else -> TvTokens.Colors.textTertiary
                        },
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun rememberSceneWords(): SceneWords {
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(context)
    val zone = ZoneId.systemDefault()
    return remember(resources, locale, is24Hour, zone) {
        val pattern = DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hm" else "hm")
        val time = DateTimeFormatter.ofPattern(pattern, locale)
        SceneWords(ResourceText(resources), locale, zone, time::format)
    }
}
