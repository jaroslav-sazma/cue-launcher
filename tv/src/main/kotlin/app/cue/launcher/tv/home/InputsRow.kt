package app.cue.launcher.tv.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.inputs.InputConnection
import app.cue.launcher.tv.inputs.InputKind
import app.cue.launcher.tv.inputs.TvInput
import app.cue.launcher.tv.inputs.glyph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

// The hero over an input: what it is and whether anything is plugged in, where the TV says.
internal fun inputsHeroOf(row: InputsRowState, text: TextResources): HeroContent? = row.rememberedItem?.let { input ->
    HeroContent(
        kicker = text.string(R.string.tv_inputs_kicker),
        title = input.label,
        meta = listOf(text.string(input.kind.label), text.string(input.connection.label)),
        hints = listOf(HeroHint(text.string(R.string.tv_hint_ok), text.string(R.string.tv_inputs_hint_switch))),
    )
}

private val InputKind.label: Int
    get() = when (this) {
        InputKind.Tuner -> R.string.tv_inputs_kind_tuner
        InputKind.Hdmi -> R.string.tv_inputs_kind_hdmi
        InputKind.Component -> R.string.tv_inputs_kind_component
        InputKind.Composite -> R.string.tv_inputs_kind_composite
        InputKind.Scart -> R.string.tv_inputs_kind_scart
        InputKind.SVideo -> R.string.tv_inputs_kind_svideo
        InputKind.Dvi -> R.string.tv_inputs_kind_dvi
        InputKind.Vga -> R.string.tv_inputs_kind_vga
        InputKind.DisplayPort -> R.string.tv_inputs_kind_displayport
        InputKind.Other -> R.string.tv_inputs_kind_other
    }

private val InputConnection.label: Int
    get() = when (this) {
        InputConnection.Connected -> R.string.tv_inputs_connected
        InputConnection.Standby -> R.string.tv_inputs_standby
        InputConnection.Disconnected -> R.string.tv_inputs_disconnected
    }

// The row of tiles under its title; ↑ and ↓ lead where the caller says, and holding OK only says
// there is nothing more to it. Its RowPendingFocusEffect is the caller's, as for PosterRow.
@Composable
internal fun InputsRow(
    state: InputsRowState,
    up: () -> FocusRequester,
    down: () -> FocusRequester,
    onOpen: (TvInput) -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
    ghostKey: String? = null,
) {
    val items = state.items
    val row = TvTokens.InputsRow
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .padding(horizontal = TvTokens.Layout.Safe.horizontal)
                .height(row.titleHeight),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = stringResource(R.string.tv_inputs_row_title),
                style = TvTokens.Type.titleRow.spec.toTextStyle(TvTokens.Colors.textPrimary),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(row.cardsTop))
        PinnedRow(state, height = row.tileH, gap = row.gap) {
            itemsIndexed(
                items = items,
                key = { _, input -> input.id },
                contentType = { _, _ -> ROW_CARD },
            ) { index, input ->
                InputTile(
                    input = input,
                    onClick = { onOpen(input) },
                    onLongClick = onHold,
                    ghost = ghostKey == input.id,
                    modifier = Modifier
                        .focusRequester(state.requesterFor(input.id))
                        .onFocusChanged { if (it.isFocused) state.onFocused(input.id) }
                        .rowEdges(up, down, first = index == 0, last = index == items.lastIndex),
                )
            }
        }
    }
}

private val inputShape = RoundedCornerShape(TvTokens.InputsRow.radius)

// The glyph where an app tile has its icon and the label along the bottom; with nothing plugged in
// the glyph steps back.
@Composable
private fun InputTile(
    input: TvInput,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    ghost: Boolean,
    modifier: Modifier = Modifier,
) {
    val row = TvTokens.InputsRow
    FocusTile(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = inputShape,
        fill = TvTokens.ContinueCard.fallbackTone,
        edge = TvTokens.ContinueCard.edge,
        edgeWidth = TvTokens.ContinueCard.edgeWidth,
        ghost = ghost,
        modifier = modifier
            .size(row.tileW, row.tileH)
            .semantics { contentDescription = input.label },
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(row.inset)) {
            GlyphIcon(
                name = input.kind.glyph,
                modifier = Modifier.align(Alignment.TopStart),
                size = row.glyph,
                tint = if (input.connection == InputConnection.Disconnected) {
                    TvTokens.Colors.textTertiary
                } else {
                    TvTokens.Colors.textPrimary
                },
            )
            Text(
                text = input.label,
                modifier = Modifier.align(Alignment.BottomStart),
                style = row.label.spec.toTextStyle(TvTokens.Colors.textPrimary),
                maxLines = row.label.maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// The settings' switch and what the TV reports, which the input callback behind it learns only while
// the screen is started and the row turned on.
@Composable
internal fun InputsEffects(state: TvHomeState, services: TvHomeServices) {
    val report by remember(services) { inputsWhileOn(services.settings.inputsRow, services.inputs::inputs) }
        .collectAsStateWithLifecycle(InputsReport(on = null, inputs = null))
    LaunchedEffect(report) {
        state.inputs.switch(report.on)
        state.inputs.accept(report.inputs)
    }
}

// The switch and the inputs come together, so the settings never see the switch on beside the list
// from before it; inputs is null until the first read after the switch went on, and while it is off.
@Immutable
internal data class InputsReport(val on: Boolean?, val inputs: List<TvInput>?)

// The source is collected only while the switch is on, and switching it off ends that collection.
@OptIn(ExperimentalCoroutinesApi::class)
internal fun inputsWhileOn(on: Flow<Boolean>, source: () -> Flow<List<TvInput>>): Flow<InputsReport> =
    on.flatMapLatest { switched ->
        if (switched) {
            source()
                .map { InputsReport(on = true, inputs = it) }
                .onStart { emit(InputsReport(on = true, inputs = null)) }
        } else {
            flowOf(InputsReport(on = false, inputs = null))
        }
    }

// Opt-in, and like News there is no row at all without an input to show, so no hole to focus. It
// waits below News, or in its place without it; ↑ goes back there, or to the dock.
@Composable
internal fun HomeInputsRow(state: TvHomeState, up: () -> FocusRequester, dimmed: Boolean) {
    val inputs = state.inputs
    RowPendingFocusEffect(inputs, away = up)
    if (inputs.items.isEmpty()) return
    InputsRow(
        state = inputs,
        up = up,
        down = noEdge,
        onOpen = state::openInput,
        onHold = state::showInputHint,
        ghostKey = state.ghost?.takeIf { it.area == AnchorArea.Inputs }?.key,
        modifier = Modifier
            .offset(y = inputsRowTop(state.news.items.isNotEmpty()))
            .rowAlpha(rememberRowAlpha(dimmed))
            .onFocusChanged { if (it.hasFocus) state.homeArea = HomeArea.Inputs },
    )
}

private fun inputsRowTop(afterNews: Boolean): Dp =
    if (afterNews) TvTokens.InputsRow.topAfterNews else TvTokens.InputsRow.topAlone

// How far Home's rows rise for the Inputs row to stand where Continue does.
internal fun inputsRowsLift(afterNews: Boolean): Dp = inputsRowTop(afterNews) - TvTokens.InputsRow.focusedTop

// On with nothing to show says so, rather than leave the row missing unexplained.
@Composable
internal fun InputsSettingsRow(state: TvHomeState) {
    SettingsRow(
        label = stringResource(R.string.tv_settings_inputs),
        supporting = stringResource(
            when {
                state.inputsRowOn != true -> R.string.tv_settings_inputs_off
                state.inputs.reported?.isEmpty() == true -> R.string.tv_settings_inputs_none
                else -> R.string.tv_settings_inputs_on
            },
        ),
        onClick = state::toggleInputsRow,
    )
}
