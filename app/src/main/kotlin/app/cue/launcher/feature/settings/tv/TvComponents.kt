package app.cue.launcher.feature.settings.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.cue.launcher.R
import app.cue.launcher.data.scenario.parseAccentHex
import app.cue.launcher.data.tv.TvApp
import app.cue.launcher.data.tv.TvChip
import app.cue.launcher.designsystem.GLYPH_CHECK
import app.cue.launcher.designsystem.GLYPH_CHEVRON
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.ModalSheet
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.RowText
import app.cue.launcher.designsystem.SheetFrame
import app.cue.launcher.designsystem.SheetHeader
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.TonalRow
import app.cue.launcher.designsystem.rememberExpandedSheetState
import app.cue.launcher.feature.scenarios.JitPermission
import app.cue.launcher.feature.scenarios.JitRequirement
import app.cue.launcher.feature.scenarios.builder.rememberRequirementResolver
import app.cue.launcher.feature.settings.SettingsGrantRequest
import app.cue.launcher.system.localNetworkGranted

// The state of a TV's copy at a glance: calm while synced, toned while waiting, error-coloured when the
// TV turned something down or no longer knows the phone.
@Composable
internal fun TvStatusChip(chip: TvChip, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (container, ink) = when (chip) {
        TvChip.SYNCED -> scheme.secondaryContainer to scheme.onSecondaryContainer
        TvChip.PENDING -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        else -> scheme.errorContainer to scheme.onErrorContainer
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(Tokens.Scenarios.badgeRadius),
        color = container,
        contentColor = ink,
    ) {
        Text(
            text = stringResource(chipText(chip)),
            modifier = Modifier.padding(horizontal = Tokens.Scenarios.badgePadding, vertical = Tokens.Settings.rowGap),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

// Every contact with a TV needs local network access on Android 17. Without it the edits still go
// into the phone's queue, and this says what is missing.
@Composable
internal fun rememberTvLocalNetwork(): Pair<Boolean, @Composable () -> Unit> {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val permissions = rememberRequirementResolver { if (it == JitPermission.LOCAL_NETWORK) denied = true }
    val granted = remember(permissions.tick) { localNetworkGranted(context) }
    val request: @Composable () -> Unit = {
        if (!granted) {
            SettingsGrantRequest(
                action = stringResource(R.string.tv_local_network_grant),
                onGrant = { permissions.resolve(JitRequirement.Grant(JitPermission.LOCAL_NETWORK)) },
                note = stringResource(R.string.tv_local_network_note),
                message = if (denied) stringResource(R.string.tv_local_network_denied) else null,
            )
        }
    }
    return granted to request
}

// An ordered list of TV apps, for the base dock and a scene's dock alike.
@Composable
internal fun TvDockEditor(dock: List<String>, apps: List<TvApp>, onChange: (List<String>) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    if (dock.isEmpty()) Note(text = stringResource(R.string.tv_dock_empty))
    dock.forEachIndexed { index, packageName ->
        val label = apps.firstOrNull { it.packageName == packageName }?.label
        TonalRow(onClick = null) {
            RowText(
                title = label ?: packageName,
                modifier = Modifier.weight(1f),
                detail = if (label == null) stringResource(R.string.tv_dock_missing) else null,
            )
            DockButton(GLYPH_UP, R.string.tv_dock_up, enabled = index > 0) {
                onChange(dock.toMutableList().apply { add(index - 1, removeAt(index)) })
            }
            DockButton(GLYPH_DOWN, R.string.tv_dock_down, enabled = index < dock.lastIndex) {
                onChange(dock.toMutableList().apply { add(index + 1, removeAt(index)) })
            }
            DockButton(GLYPH_REMOVE, R.string.tv_dock_remove, enabled = true) { onChange(dock - packageName) }
        }
    }
    TonalRow(onClick = { picking = true }) {
        RowText(title = stringResource(R.string.tv_dock_add), modifier = Modifier.weight(1f))
        GlyphIcon(name = GLYPH_CHEVRON, size = Tokens.Settings.glyph, tint = LocalContentColor.current)
    }
    if (picking) {
        TvAppPickerSheet(
            apps = apps.filterNot { it.packageName in dock },
            onPick = { app ->
                picking = false
                onChange(dock + app.packageName)
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun DockButton(glyph: String, description: Int, enabled: Boolean, onClick: () -> Unit) {
    val text = stringResource(description)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = text }) {
        GlyphIcon(name = glyph, size = Tokens.Settings.glyph, tint = LocalContentColor.current)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TvAppPickerSheet(apps: List<TvApp>, onPick: (TvApp) -> Unit, onDismiss: () -> Unit) {
    ModalSheet(onDismissRequest = onDismiss, sheetState = rememberExpandedSheetState()) {
        SheetFrame(header = { SheetHeader(title = stringResource(R.string.tv_apps_title), onClose = onDismiss) }) {
            if (apps.isEmpty()) Note(text = stringResource(R.string.tv_apps_none))
            apps.forEach { app ->
                TonalRow(onClick = { onPick(app) }) {
                    RowText(title = app.label, modifier = Modifier.weight(1f), detail = app.packageName)
                }
            }
        }
    }
}

// One of a list of choices, in a sheet: genres, countries, how long a switch lasts.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> TvChoiceSheet(
    title: String,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    note: String? = null,
) {
    ModalSheet(onDismissRequest = onDismiss, sheetState = rememberExpandedSheetState()) {
        SheetFrame(
            header = { SheetHeader(title = title, onClose = onDismiss) },
            modifier = Modifier.imePadding(),
        ) {
            note?.let { Note(text = it) }
            options.forEach { (value, label) ->
                TonalRow(onClick = { onSelect(value) }, selected = value == selected) {
                    RowText(title = label, modifier = Modifier.weight(1f))
                    if (value == selected) {
                        GlyphIcon(name = GLYPH_CHECK, size = Tokens.Settings.glyph, tint = LocalContentColor.current)
                    }
                }
            }
        }
    }
}

// The TV's own palette, as its state lists it: the phone offers nothing the TV would turn down.
@Composable
internal fun TvAccentPalette(accents: List<String>, selected: String?, onSelect: (String) -> Unit) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Settings.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Settings.fieldGap),
        verticalArrangement = Arrangement.spacedBy(Tokens.Settings.fieldGap),
    ) {
        accents.forEach { hex ->
            val rgb = parseAccentHex(hex) ?: return@forEach
            val chosen = hex.equals(selected, ignoreCase = true)
            val description = stringResource(R.string.tv_accent_swatch, hex.uppercase())
            val scheme = MaterialTheme.colorScheme
            Box(
                modifier = Modifier
                    .size(Tokens.Settings.paletteSwatch)
                    .border(
                        width = if (chosen) Tokens.Settings.paletteRing else Tokens.Settings.swatchBorder,
                        color = if (chosen) scheme.onSurface else scheme.outlineVariant,
                        shape = CircleShape,
                    )
                    .padding(Tokens.Settings.paletteRing)
                    .background(color = Color(rgb).copy(alpha = 1f), shape = CircleShape)
                    .clickable(role = Role.RadioButton) { onSelect(hex) }
                    .semantics {
                        contentDescription = description
                        this.selected = chosen
                    },
                contentAlignment = Alignment.Center,
            ) {}
        }
    }
}

private const val GLYPH_UP = "arrow-up"
private const val GLYPH_DOWN = "arrow-down"
private const val GLYPH_REMOVE = "close"
