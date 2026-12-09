package app.cue.launcher.tv.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens

// The two background switches in the settings' main page, each with its state under it. What the
// link to adbd or the helper asks of the user is the same for both, so it is said once, under the
// row it holds up.
@Composable
internal fun FeatureRows(state: TvHomeState, focusIf: (SettingsPage) -> Modifier) {
    val features = state.features
    val rows = remember { TvFeature.entries.associateWith { FocusRequester() } }
    FocusBack(features.attentionFocus, rows)
    TvFeature.entries.forEach { feature ->
        SettingsRow(
            label = stringResource(feature.label),
            supporting = stringResource(features.status(feature).summary),
            onClick = { features.toggle(feature) },
            modifier = focusIf(feature.page).focusRequester(rows.getValue(feature)),
            wraps = true,
        )
        features.attentionUnder(feature)?.let { Attention(features, feature, it) }
    }
}

// An attention that holds focus and asks nothing more — Try again that worked — moves focus to its
// switch first and only then goes (AttentionFocus).
@Composable
private fun FocusBack(focus: AttentionFocus, rows: Map<TvFeature, FocusRequester>) {
    DisposableEffect(focus) { onDispose { focus.returned() } }
    val back = focus.back
    LaunchedEffect(back) {
        if (back == null) return@LaunchedEffect
        run {
            repeat(FOCUS_ATTEMPT_FRAMES) {
                withFrameNanos {}
                if (rows.getValue(back).requestFocus()) return@run
            }
        }
        focus.returned()
    }
}

@Composable
private fun Attention(features: FeatureSwitchesState, feature: TvFeature, attention: FeatureStatus) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { features.attentionFocus.focused(feature, it.hasFocus) },
        verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
    ) {
        AttentionRows(features, attention)
    }
}

@Composable
private fun AttentionRows(features: FeatureSwitchesState, attention: FeatureStatus) {
    when (attention) {
        is FeatureStatus.AwaitingApproval -> {
            Description(stringResource(R.string.tv_feature_awaiting_detail), TvTokens.Settings.detail)
            Fingerprint(attention.fingerprint)
        }
        FeatureStatus.AutoStartBlocked, FeatureStatus.MayBeBlocked, FeatureStatus.OnUntilRestart -> {
            val detail = when (attention) {
                FeatureStatus.AutoStartBlocked -> R.string.tv_feature_autostart_blocked_detail
                FeatureStatus.OnUntilRestart -> R.string.tv_feature_on_until_restart_detail
                else -> R.string.tv_feature_autostart_maybe_detail
            }
            Description(stringResource(detail), TvTokens.Settings.detail)
            SettingsRow(label = stringResource(R.string.tv_feature_autostart_allow), onClick = features::askAutoStart)
        }
        // The row's own click opens the accessibility settings.
        FeatureStatus.NotRunningYet ->
            Description(stringResource(R.string.tv_feature_not_running_detail), TvTokens.Settings.detail)
        else -> {
            attention.detail?.let { Description(stringResource(it), TvTokens.Settings.detail) }
            if (attention == FeatureStatus.DebuggingOff && features.developerOptions) {
                SettingsRow(
                    label = stringResource(R.string.tv_feature_developer_options),
                    onClick = features::openDeveloperOptions,
                )
            }
            SettingsRow(label = stringResource(R.string.tv_feature_retry), onClick = features::retry)
        }
    }
}

// The confirmation a switch is turned on through (design §4.7, §6.3): what it does, why something then
// runs while the screen is away, and where adb is used, in the main profile, what USB debugging needs.
// That last part, with the fingerprint, stays above the buttons, so it cannot be confirmed unseen; the
// text above it takes focus only when it is long enough to scroll. The home switch's own is the
// prominent disclosure before the system's settings, without adb, and is put up again for a service
// that runs without it. Focus starts on Cancel, and Back cancels too.
@Composable
internal fun ColumnScope.FeatureConfirmPage(state: TvHomeState, page: SettingsPage, first: FocusRequester) {
    val features = state.features
    val main = features.mainProfile
    val adb = main && (page == SettingsPage.ConfirmYoutube || page == SettingsPage.ConfirmAutoStart)
    val list = rememberLazyListState()
    val label = if (page == SettingsPage.ConfirmYoutube) TvFeature.YoutubeResume.label else TvFeature.DefaultHome.label
    // Trap: the disclosure comes up on its own, possibly over a move or a filter panel, which the
    // screen's Back would end first; here Back is its Cancel at once.
    BackHandler(enabled = page == SettingsPage.HomeConsent) { features.cancel(page) }
    PanelHeader(stringResource(R.string.tv_settings_title), stringResource(label))
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .scrollingText(list, enabled = list.canScrollForward || list.canScrollBackward),
    ) {
        LazyColumn(
            state = list,
            modifier = Modifier.fadingEnds(list),
            userScrollEnabled = false,
            verticalArrangement = Arrangement.spacedBy(TvTokens.Licenses.paragraphGap),
        ) {
            items(paragraphsOf(page, main, features.home?.connected == true)) { Paragraph(stringResource(it)) }
        }
    }
    if (adb) {
        Column(
            modifier = Modifier.padding(vertical = TvTokens.Licenses.paragraphGap),
            verticalArrangement = Arrangement.spacedBy(TvTokens.Settings.rowGap),
        ) {
            Paragraph(stringResource(R.string.tv_feature_needs))
            Fingerprint(features.fingerprint)
            // Allowing the start is done once; only YouTube's connections come back every week.
            if (page == SettingsPage.ConfirmYoutube) Paragraph(stringResource(R.string.tv_feature_repeat))
        }
    }
    if (adb && features.developerOptions) {
        SettingsRow(
            label = stringResource(R.string.tv_feature_developer_options),
            onClick = features::openDeveloperOptions,
        )
    }
    SettingsRow(label = stringResource(R.string.tv_feature_confirm), onClick = { features.confirm(page) })
    SettingsRow(
        label = stringResource(R.string.tv_cancel),
        onClick = { features.cancel(page) },
        modifier = Modifier.focusRequester(first),
    )
}

@Composable
private fun Paragraph(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH),
        style = TvTokens.Settings.description.spec.toTextStyle(TvTokens.Colors.textPrimary),
    )
}

// Null while the key is still being made.
@Composable
private fun Fingerprint(fingerprint: String?) {
    Box(Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH)) {
        when (fingerprint) {
            null -> CodeLine(stringResource(R.string.tv_feature_fingerprint_pending))
            KEY_MISSING -> Paragraph(stringResource(R.string.tv_feature_key_missing))
            else -> CodeLine(fingerprint)
        }
    }
}

private val TvFeature.label: Int
    get() = when (this) {
        TvFeature.YoutubeResume -> R.string.tv_settings_youtube_resume
        TvFeature.DefaultHome -> R.string.tv_settings_default_home
    }

// The home switch's service is enabled in each profile's own settings, so only YouTube's page tells a
// secondary profile about the main one. Allowing the start with the service connected is about the
// TV's next restart.
private fun paragraphsOf(page: SettingsPage, main: Boolean, connected: Boolean): List<Int> = when (page) {
    SettingsPage.ConfirmYoutube -> listOfNotNull(
        R.string.tv_feature_youtube_what,
        R.string.tv_feature_youtube_background,
        R.string.tv_feature_secondary.takeUnless { main },
    )
    SettingsPage.ConfirmHome -> listOf(
        R.string.tv_feature_home_what,
        R.string.tv_feature_home_background,
        R.string.tv_feature_home_next,
    )
    SettingsPage.HomeConsent -> listOf(
        R.string.tv_feature_home_what,
        R.string.tv_feature_home_background,
        R.string.tv_feature_home_consent,
    )
    else -> listOf(if (connected) R.string.tv_feature_autostart_restart else R.string.tv_feature_autostart_what)
}

private val FeatureStatus.summary: Int
    get() = when (this) {
        FeatureStatus.Off -> R.string.tv_feature_off
        FeatureStatus.On -> R.string.tv_feature_on
        FeatureStatus.Checking -> R.string.tv_feature_checking
        FeatureStatus.Starting -> R.string.tv_feature_starting
        FeatureStatus.Running -> R.string.tv_feature_running
        FeatureStatus.NoVideo -> R.string.tv_feature_youtube_no_video
        FeatureStatus.Unreadable -> R.string.tv_feature_youtube_unreadable
        FeatureStatus.HelperStopped -> R.string.tv_feature_helper_stopped
        is FeatureStatus.AwaitingApproval -> R.string.tv_feature_awaiting
        FeatureStatus.DebuggingOff -> R.string.tv_feature_debugging_off
        FeatureStatus.NotApproved -> R.string.tv_feature_not_approved
        FeatureStatus.NotRemembered -> R.string.tv_feature_not_remembered
        FeatureStatus.Expired -> R.string.tv_feature_expired
        FeatureStatus.Failed -> R.string.tv_feature_failed
        FeatureStatus.MainProfileFirst -> R.string.tv_feature_main_profile
        FeatureStatus.NotRunningYet, FeatureStatus.MayBeBlocked -> R.string.tv_feature_not_running
        FeatureStatus.AutoStartBlocked -> R.string.tv_feature_autostart_blocked
        FeatureStatus.AutoStartInMainProfile -> R.string.tv_feature_autostart_main_profile
        FeatureStatus.OnUntilRestart -> R.string.tv_feature_on_until_restart
        FeatureStatus.OnUntilRestartInMainProfile -> R.string.tv_feature_on_until_restart_main_profile
        FeatureStatus.AutoStartFailed -> R.string.tv_feature_autostart_failed
    }

private val FeatureStatus.detail: Int?
    get() = when (this) {
        FeatureStatus.DebuggingOff -> R.string.tv_feature_debugging_off_detail
        FeatureStatus.NotApproved -> R.string.tv_feature_not_approved_detail
        FeatureStatus.NotRemembered -> R.string.tv_feature_not_remembered_detail
        FeatureStatus.Expired -> R.string.tv_feature_expired_detail
        FeatureStatus.Failed -> R.string.tv_feature_failed_detail
        FeatureStatus.HelperStopped -> R.string.tv_feature_helper_stopped_detail
        FeatureStatus.AutoStartFailed -> R.string.tv_feature_autostart_failed_detail
        else -> null
    }
