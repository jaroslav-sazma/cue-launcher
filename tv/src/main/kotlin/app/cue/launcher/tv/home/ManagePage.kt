package app.cue.launcher.tv.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.manage.PairedPhone
import app.cue.launcher.tv.manage.PairingView
import app.cue.launcher.tv.manage.PinGateView
import app.cue.launcher.tv.manage.TvManage
import app.cue.launcher.tv.manage.qrImage
import app.cue.launcher.tv.spec
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val LocalTvManage = staticCompositionLocalOf<TvManage?> { null }

// settings → Manage from phone: the pairing code for this profile and the phones paired with it.
// In a child's profile the parent PIN stands in front of it, unless a parent turned that off here.
// The code, and with it the listener's pairing secret, exists only while this page is open and the
// screen started.
@Composable
internal fun ColumnScope.ManagePage(state: TvHomeState, first: FocusRequester, active: Boolean) {
    val manage = LocalTvManage.current ?: return
    val gate = manage.pinGateView.collectAsStateWithLifecycle(null).value
    var unlocked by remember { mutableStateOf(false) }
    when {
        gate == null -> Unit
        gate.wanted && !unlocked -> PinPage(state, manage, gate, first, active) { unlocked = true }
        else -> CodePage(state, manage, gate, first, active)
    }
}

@Composable
private fun ColumnScope.CodePage(
    state: TvHomeState,
    manage: TvManage,
    gate: PinGateView,
    first: FocusRequester,
    active: Boolean,
) {
    val resources = LocalResources.current
    LifecycleStartEffect(manage) {
        manage.openPairing()
        onStopOrDispose { manage.closePairing() }
    }
    LaunchedEffect(manage) {
        manage.paired.collect { name -> state.toast.show(resources.getString(R.string.tv_toast_manage_paired, name)) }
    }
    val phones = manage.phones.collectAsStateWithLifecycle(emptyList()).value
    var removing by remember { mutableStateOf<PairedPhone?>(null) }
    // The page's scope, as the dialog leaves the composition with its Remove.
    val scope = rememberCoroutineScope()
    BackHandler(enabled = removing != null) { removing = null }
    FocusOnShow(removing?.id to phones.map { it.id }, active, first)
    val shown = removing
    if (shown != null) {
        RemoveDialog(
            phone = shown,
            first = first,
            onRemove = {
                removing = null
                scope.launch {
                    manage.removePhone(shown.id)
                    state.toast.show(resources.getString(R.string.tv_toast_manage_removed, shown.name))
                }
            },
            onClose = { removing = null },
        )
        return
    }
    val pairing by manage.pairing.collectAsStateWithLifecycle()
    PanelHeader(stringResource(R.string.tv_settings_title), stringResource(R.string.tv_settings_manage))
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
    ) {
        Description(stringResource(R.string.tv_manage_description))
        CodePlate(pairing)
        PanelDivider()
        if (phones.isEmpty()) {
            Description(stringResource(R.string.tv_settings_manage_none))
        } else {
            SectionLabel(stringResource(R.string.tv_manage_phones))
        }
        phones.forEachIndexed { index, phone ->
            SettingsRow(
                label = phone.name,
                supporting = stringResource(R.string.tv_manage_phone_paired, pairedDate(phone.pairedAt)),
                onClick = { removing = phone },
                modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
            )
        }
        if (gate.kid) PinToggleRow(manage, gate, if (phones.isEmpty()) Modifier.focusRequester(first) else Modifier)
    }
    BackRow(state, if (phones.isEmpty() && !gate.kid) Modifier.focusRequester(first) else Modifier)
}

@Composable
private fun RemoveDialog(phone: PairedPhone, first: FocusRequester, onRemove: () -> Unit, onClose: () -> Unit) {
    PanelHeader(stringResource(R.string.tv_manage_phone_kicker), phone.name)
    SettingsRow(
        label = stringResource(R.string.tv_manage_remove),
        onClick = onRemove,
        modifier = Modifier.focusRequester(first),
    )
    SettingsRow(label = stringResource(R.string.tv_manage_keep), onClick = onClose)
}

@Composable
private fun PinToggleRow(manage: TvManage, gate: PinGateView, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    SettingsRow(
        label = stringResource(R.string.tv_manage_pin_toggle),
        supporting = stringResource(
            if (gate.pinOff) R.string.tv_manage_pin_toggle_off else R.string.tv_manage_pin_toggle_on,
        ),
        onClick = { scope.launch { manage.setPinOff(!gate.pinOff) } },
        modifier = modifier,
    )
}

@Composable
internal fun BackRow(state: TvHomeState, modifier: Modifier = Modifier) {
    SettingsRow(
        label = stringResource(R.string.tv_settings_back),
        onClick = { state.showSettingsPage(SettingsPage.Main) },
        modifier = modifier,
    )
}

@Composable
private fun CodePlate(pairing: PairingView) {
    val offer = (pairing as? PairingView.Offered)?.offer
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = TvTokens.Manage.sectionGap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TvTokens.Settings.rowGap),
    ) {
        when {
            offer != null -> {
                val uri = offer.toUri()
                val image = remember(uri) { qrImage(uri, TvTokens.Manage.ink.toArgb(), TvTokens.Manage.plate.toArgb()) }
                val label = stringResource(R.string.tv_manage_code_description)
                Box(
                    modifier = Modifier
                        .background(TvTokens.Manage.plate, RoundedCornerShape(TvTokens.Manage.plateRadius))
                        .padding(TvTokens.Manage.platePadding)
                        .semantics { contentDescription = label },
                ) {
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        modifier = Modifier.size(TvTokens.Manage.code),
                        filterQuality = FilterQuality.None,
                    )
                }
                Text(
                    text = stringResource(R.string.tv_manage_where, offer.tvName, offer.profileName),
                    modifier = Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH),
                    style = TvTokens.Settings.supporting.spec.toTextStyle(TvTokens.Colors.textTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            pairing == PairingView.NoNetwork -> Description(stringResource(R.string.tv_manage_no_network))
            else -> Box(Modifier.size(TvTokens.Manage.code + TvTokens.Manage.platePadding * 2))
        }
    }
}

@Composable
internal fun Description(text: String, role: TvTokens.TypeRole = TvTokens.Settings.description) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TvTokens.Panel.itemPaddingH, vertical = TvTokens.Settings.rowPaddingV),
        style = role.spec.toTextStyle(TvTokens.Colors.textSecondary),
        maxLines = role.maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH, vertical = TvTokens.Settings.rowPaddingV),
        style = TvTokens.Type.label.spec.toTextStyle(TvTokens.Colors.textTertiary),
        maxLines = 1,
    )
}

@Composable
private fun pairedDate(millis: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(millis, locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
    }
}

@Composable
internal fun ManageSettingsRow(state: TvHomeState, modifier: Modifier = Modifier) {
    val manage = LocalTvManage.current ?: return
    val phones = manage.phones.collectAsStateWithLifecycle(null).value
    SettingsRow(
        label = stringResource(R.string.tv_settings_manage),
        supporting = when {
            phones == null -> ""
            phones.isEmpty() -> stringResource(R.string.tv_settings_manage_none)
            else -> pluralStringResource(R.plurals.tv_settings_manage_phones, phones.size, phones.size)
        },
        onClick = { state.showSettingsPage(SettingsPage.Manage) },
        modifier = modifier,
    )
}
