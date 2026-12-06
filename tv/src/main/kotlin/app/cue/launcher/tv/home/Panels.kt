package app.cue.launcher.tv.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.TextResources

// Every panel the screen has; one at most is open.
@Composable
internal fun Panels(state: TvHomeState, text: TextResources) {
    FilterPanel(
        content = filterPanelContentOf(state, text),
        onStep = state.filters::step,
        onConfirm = state.filters::confirm,
    )
    OptionsLayer(state)
    TitleOptionsLayer(state)
    ProfilesLayer(state)
    SettingsPanel(state)
    NotificationsPanel(state)
}

@Composable
private fun TitleOptionsLayer(state: TvHomeState) {
    val resources = LocalResources.current
    val request = state.titleOptions
    OptionsPanel(
        content = request?.let {
            PanelContent(
                key = it,
                kicker = resources.getString(R.string.tv_options),
                title = it.title,
                items = it.options.map { option ->
                    if (option.withService) {
                        resources.getString(option.label, it.origin.service)
                    } else {
                        resources.getString(option.label)
                    }
                },
            )
        },
        onChoose = { index -> request?.let { state.chooseTitle(it, it.options[index]) } },
    )
}

@Composable
private fun OptionsLayer(state: TvHomeState) {
    val resources = LocalResources.current
    val request = state.options
    OptionsPanel(
        content = request?.let {
            PanelContent(
                key = it,
                kicker = it.kicker ?: resources.getString(R.string.tv_options),
                title = it.title,
                items = it.options.map { option -> resources.getString(option.label) },
            )
        },
        onChoose = { index -> request?.let { state.choose(it, it.options[index]) } },
    )
}

@Composable
private fun ProfilesLayer(state: TvHomeState) {
    val resources = LocalResources.current
    val shown = state.panel as? HeaderPanel.Profiles
    OptionsPanel(
        content = shown?.let { panel ->
            PanelContent(
                key = panel,
                kicker = resources.getString(R.string.tv_profiles_kicker),
                title = resources.getString(R.string.tv_profiles_title),
                items = panel.entries.map { entry ->
                    when (entry) {
                        ProfileEntry.Current -> resources.getString(R.string.tv_profile_current)
                        ProfileEntry.Switch -> resources.getString(R.string.tv_profile_switch)
                        ProfileEntry.Manage -> resources.getString(R.string.tv_profile_manage)
                        ProfileEntry.Cancel -> resources.getString(R.string.tv_cancel)
                    }
                },
            )
        },
        onChoose = { index -> shown?.let { state.chooseProfile(it.entries[index]) } },
    )
}
