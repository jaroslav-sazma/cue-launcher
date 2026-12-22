package app.cue.launcher.feature.settings.tv

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.data.tv.PairedTv
import app.cue.launcher.data.tv.TvChip
import app.cue.launcher.data.tv.TvConfig
import app.cue.launcher.designsystem.DetailPaneScaffold
import app.cue.launcher.designsystem.Flash
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.designsystem.Message
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.SectionLabel
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberFlashState
import app.cue.launcher.feature.settings.SettingsRow
import app.cue.launcher.system.tvmanage.TvCallResult
import app.cue.launcher.system.tvmanage.TvManagement
import app.cue.launcher.system.tvmanage.TvReach
import app.cue.launcher.system.tvmanage.TvSyncFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// One TV profile: its scenes, dock, look and News as the phone keeps them. Every change is stored on
// the phone at once and waits; Save to TV carries it over, and so does the next opening of the TV list
// while the TV answers. A conflict is not merged: the TV wins, and the screen says so.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TvProfileScreen(
    pairId: String,
    onClose: () -> Unit,
    onEditScene: (sceneId: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val management = rememberTvManagement()
    val network = rememberStartedScope()
    val edits = rememberCoroutineScope()
    val flash = rememberFlashState()
    val tvs by management.tvs.collectAsStateWithLifecycle(initialValue = null)
    val reach by management.reach.collectAsStateWithLifecycle()
    val (granted, localNetworkRequest) = rememberTvLocalNetwork()
    val resources = LocalResources.current
    val actions = remember(management, network, edits, flash, resources) {
        TvProfileActions(pairId, management, network, edits, flash, resources)
    }
    val tv = tvs?.firstOrNull { it.pairId == pairId }

    if (tvs != null && tv == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    DetailPaneScaffold(
        title = tv?.tvName.orEmpty(),
        subtitle = tv?.profileName,
        onBack = onClose,
        modifier = modifier,
        flash = flash,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Tokens.Settings.rowGap),
        ) {
            tv ?: return@Column
            TvStatusSection(
                tv = tv,
                reach = reach[pairId],
                busy = actions.busy,
                granted = granted,
                onSave = actions::save,
            )
            localNetworkRequest()
            val config = remember(tv.draft, tv.base) { tv.config }
            val state = remember(tv.state) { tv.stateOrNull }
            if (config != null) {
                TvScenesSection(
                    tv = tv,
                    config = config,
                    state = state,
                    onEdit = onEditScene,
                    onActivate = { actions.activating = it },
                    onSwitchOff = actions::switchOff,
                )
                TvBaseSections(tv = tv, config = config, state = state, actions = actions)
            }
            TvPairingSection(onUnpair = { actions.confirmUnpair = true })
        }
    }
    tv?.let { TvProfileDialogs(tv = it, actions = actions) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TvPairingSection(onUnpair: () -> Unit) {
    SectionLabel(title = stringResource(R.string.tv_section_pairing))
    Note(text = stringResource(R.string.tv_unpair_note))
    OutlinedButton(
        onClick = onUnpair,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
    ) {
        Text(text = stringResource(R.string.tv_unpair))
    }
}

// What the screen asks the TV and the phone's queue to do, and the dialogs on the way.
internal class TvProfileActions(
    val pairId: String,
    val management: TvManagement,
    private val network: CoroutineScope,
    private val edits: CoroutineScope,
    private val flash: FlashState,
    private val resources: Resources,
) {
    var busy by mutableStateOf(false)
        private set

    var activating by mutableStateOf<String?>(null)

    var confirmUnpair by mutableStateOf(false)

    var offerForget by mutableStateOf(false)

    fun edit(transform: (TvConfig) -> TvConfig) {
        edits.launch { management.edit(pairId, transform) }
    }

    fun save() = contact {
        val result = management.sync(pairId)
        val push = result?.push
        if (result != null && push == TvSyncFlow.Push.INVALID) {
            val parts = result.problems.distinct().map { resources.getString(problemText(it)) }
            flash.show(Flash(resources.getString(R.string.tv_sync_invalid, parts.joinToString()), error = true))
            return@contact
        }
        val text = syncResultText(push, management.reach.value[pairId])
        flash.show(text, error = push == null || push == TvSyncFlow.Push.CONFLICT || push == TvSyncFlow.Push.REFUSED)
    }

    fun activate(sceneId: String, duration: app.cue.launcher.system.tvmanage.TvManualDuration) {
        activating = null
        contact { report(management.activate(pairId, sceneId, duration), R.string.tv_call_done_on) }
    }

    fun switchOff() = contact { report(management.switchOff(pairId), R.string.tv_call_done_off) }

    fun unpair() {
        confirmUnpair = false
        contact {
            when (val result = management.unpair(pairId)) {
                TvCallResult.DONE -> Unit
                TvCallResult.UNREACHABLE, TvCallResult.FORGOTTEN -> offerForget = true
                else -> flash.show(callResultText(result), error = true)
            }
        }
    }

    fun forget() {
        offerForget = false
        edits.launch { management.forget(pairId) }
    }

    private fun report(result: TvCallResult, done: Int) {
        if (result == TvCallResult.DONE) flash.show(done) else flash.show(callResultText(result), error = true)
    }

    private fun contact(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        network.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TvStatusSection(tv: PairedTv, reach: TvReach?, busy: Boolean, granted: Boolean, onSave: () -> Unit) {
    SettingsRow(label = reachText(tv, reach), badge = { TvStatusChip(chip = tv.chip) })
    val status = stringResource(statusText(tv))
    if (tv.chip == TvChip.SYNCED) Note(text = status) else Message(text = status)
    Row(
        modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Settings.fieldGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = onSave, shapes = ButtonDefaults.shapes(), enabled = granted && !busy) {
            Text(text = stringResource(if (tv.hasPending) R.string.tv_save else R.string.tv_sync))
        }
        if (busy) LoadingIndicator()
    }
}

@Composable
private fun TvProfileDialogs(tv: PairedTv, actions: TvProfileActions) {
    actions.activating?.let { sceneId ->
        val name = tv.config?.sceneEntries?.firstOrNull { it.id == sceneId }?.scene?.name.orEmpty()
        TvChoiceSheet(
            title = stringResource(R.string.tv_activate_title, name),
            options = manualDurations(),
            selected = null,
            onSelect = { actions.activate(sceneId, it) },
            onDismiss = { actions.activating = null },
            note = stringResource(R.string.tv_activate_note),
        )
    }
    if (actions.confirmUnpair) {
        TvConfirmDialog(
            title = stringResource(R.string.tv_unpair_title, tv.tvName),
            text = stringResource(R.string.tv_unpair_detail),
            confirm = stringResource(R.string.tv_unpair),
            onConfirm = actions::unpair,
            onDismiss = { actions.confirmUnpair = false },
        )
    }
    if (actions.offerForget) {
        TvConfirmDialog(
            title = stringResource(R.string.tv_forget_title),
            text = stringResource(R.string.tv_forget_detail, tv.tvName),
            confirm = stringResource(R.string.tv_forget),
            onConfirm = actions::forget,
            onDismiss = { actions.offerForget = false },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TvConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = { Text(text = text) },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) { Text(text = confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.tv_cancel))
            }
        },
    )
}
