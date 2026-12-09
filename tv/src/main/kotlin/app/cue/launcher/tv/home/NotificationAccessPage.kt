package app.cue.launcher.tv.home

import android.content.ComponentName
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.notifications.TvNotificationListener

// Trap: a sideloaded app's access is a restricted setting, its switch greyed out on the screen that
// opens; adb grants it anyway, so the command stays offered under the button.
@Composable
internal fun AccessPage(state: TvHomeState, shown: HeaderPanel.Notifications, active: Boolean) {
    PanelHeader(stringResource(R.string.app_name), stringResource(R.string.tv_notifications_title))
    val route = shown.access
    val first = remember(route) { FocusRequester() }
    FocusOnShow(route, active, first)
    val context = LocalContext.current
    val component = remember(context) {
        ComponentName(context, TvNotificationListener::class.java).flattenToShortString()
    }
    val command = stringResource(R.string.tv_notifications_adb_command, component)
    if (route != null) {
        AccessText(stringResource(R.string.tv_notifications_access_settings))
        SettingsRow(
            label = stringResource(R.string.tv_notifications_access_open),
            onClick = state.bell::openAccess,
            modifier = Modifier.focusRequester(first),
        )
        AccessText(stringResource(R.string.tv_notifications_access_restricted), command)
    } else {
        AccessText(stringResource(R.string.tv_notifications_access_adb), command)
    }
    SettingsRow(
        label = stringResource(R.string.tv_settings_close),
        onClick = state::closePanel,
        modifier = if (route == null) Modifier.focusRequester(first) else Modifier,
    )
}

@Composable
private fun AccessText(text: String, command: String? = null) {
    Column(
        modifier = Modifier.padding(
            start = TvTokens.Panel.itemPaddingH,
            end = TvTokens.Panel.itemPaddingH,
            bottom = TvTokens.Settings.rowGap,
        ),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Settings.rowGap),
    ) {
        val description = TvTokens.Settings.description
        Text(
            text = text,
            style = description.spec.toTextStyle(TvTokens.Colors.textSecondary),
            maxLines = description.maxLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (command != null) CodeLine(command)
    }
}

@Composable
internal fun CodeLine(code: String) {
    val role = TvTokens.Notifications.code
    Text(
        text = code,
        modifier = Modifier
            .fillMaxWidth()
            .background(
                LocalTvAppearance.current.glass.thick,
                RoundedCornerShape(TvTokens.Notifications.codeRadius),
            )
            .padding(TvTokens.Notifications.codePadding),
        style = role.spec.toTextStyle(TvTokens.Colors.textPrimary).copy(fontFamily = TvTokens.Notifications.codeFont),
    )
}
