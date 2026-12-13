package app.cue.launcher.feature.settings.watch

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.designsystem.DetailPaneScaffold
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.SectionLabel
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.rememberFlashState
import app.cue.launcher.feature.settings.SettingsRow
import app.cue.launcher.system.watch.WATCH_TAG
import app.cue.launcher.system.watch.Watch
import app.cue.launcher.system.watch.WatchApp
import app.cue.launcher.system.watch.WatchPeers
import app.cue.launcher.system.watch.WatchRemoval
import app.cue.launcher.system.watch.WatchSeenCache
import app.cue.launcher.system.watch.WatchStatus
import app.cue.launcher.wearcontract.PeerCompatibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

// The process's one record of a watch seen, so the mirror learns of it at once.
val LocalWatchSeen = staticCompositionLocalOf<WatchSeenCache?> { null }

val LocalWatchRemoval = staticCompositionLocalOf<WatchRemoval?> { null }

// The watches are asked when the screen starts and on Check again; leaving it cancels the asking,
// so nothing of this runs while the screen is not shown.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WatchScreen(watchSeen: Flow<Boolean>, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val seen = LocalWatchSeen.current
    val peers = remember(context) { WatchPeers(context) }
    var status by remember { mutableStateOf<WatchStatus?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val everSeen by watchSeen.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    val flash = rememberFlashState()

    LifecycleStartEffect(peers, attempt) {
        val job = scope.launch {
            status = null
            val found = peers.status()
            status = found
            if (found is WatchStatus.Connected && found.watches.any { it.app == WatchApp.Installed }) seen?.mark()
        }
        onStopOrDispose { job.cancel() }
    }

    DetailPaneScaffold(
        title = stringResource(R.string.watch_title),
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
            Note(text = stringResource(R.string.watch_intro))
            WatchStatusSection(status) { watch ->
                scope.launch {
                    when {
                        peers.openStoreOnWatch(watch.nodeId) -> flash.show(R.string.watch_store_opened)
                        peers.openStoreOnPhone(context) -> flash.show(R.string.watch_store_on_phone)
                        else -> flash.show(R.string.watch_store_failed, error = true)
                    }
                }
            }
            if (status != null && status != WatchStatus.NoPlayServices) {
                OutlinedButton(
                    onClick = { attempt++ },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
                ) {
                    Text(text = stringResource(R.string.watch_check_again))
                }
            }
            if (everSeen) RemoveWatch(scope, flash)
        }
    }
}

// The screen's scope, as this leaves the composition once the watch is forgotten.
@Suppress("TooGenericExceptionCaught")
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RemoveWatch(scope: CoroutineScope, flash: FlashState) {
    val removal = LocalWatchRemoval.current ?: return
    var confirming by remember { mutableStateOf(false) }
    Note(text = stringResource(R.string.watch_remove_note))
    OutlinedButton(
        onClick = { confirming = true },
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
    ) {
        Text(text = stringResource(R.string.watch_remove))
    }
    if (confirming) {
        RemoveWatchDialog(
            removal = removal,
            onConfirm = {
                confirming = false
                scope.launch {
                    val removed = try {
                        removal.remove()
                        true
                    } catch (cause: CancellationException) {
                        throw cause
                    } catch (cause: Exception) {
                        Log.w(WATCH_TAG, "The watch could not be removed", cause)
                        false
                    }
                    if (removed) {
                        flash.show(R.string.watch_removed)
                    } else {
                        flash.show(R.string.watch_remove_failed, error = true)
                    }
                }
            },
            onDismiss = { confirming = false },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RemoveWatchDialog(removal: WatchRemoval, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val plan = remember(removal) { removal.plans() }.collectAsStateWithLifecycle(initialValue = null).value
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.watch_remove_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Tokens.Settings.textSpacing),
            ) {
                when {
                    plan == null -> Unit
                    plan.deleted.isEmpty() -> Text(text = stringResource(R.string.watch_remove_none_deleted))
                    else -> {
                        Column {
                            Text(text = stringResource(R.string.watch_remove_deleted))
                            plan.deleted.forEach { scenario ->
                                Text(text = stringResource(R.string.watch_remove_item, scenario.name))
                            }
                        }
                    }
                }
                Text(text = stringResource(R.string.watch_remove_phone_only))
                Text(text = stringResource(R.string.watch_remove_comes_back))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = plan != null, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.watch_remove_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(text = stringResource(R.string.watch_remove_cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WatchStatusSection(status: WatchStatus?, onOpenStore: (Watch) -> Unit) {
    when (status) {
        null -> {
            LoadingIndicator(modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding))
            Note(text = stringResource(R.string.watch_checking))
        }
        WatchStatus.NoPlayServices -> Note(text = stringResource(R.string.watch_no_play_services))
        WatchStatus.NoWatch -> Note(text = stringResource(R.string.watch_none))
        is WatchStatus.Connected -> {
            SectionLabel(title = stringResource(R.string.watch_section_connected))
            status.watches.forEach { watch -> WatchRow(watch) { onOpenStore(watch) } }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WatchRow(watch: Watch, onOpenStore: () -> Unit) {
    val app = watch.app
    val detail = when {
        app is WatchApp.Installed -> R.string.watch_app_installed
        app is WatchApp.Missing -> R.string.watch_app_missing
        app is WatchApp.Mismatch && app.compatibility == PeerCompatibility.SELF_OUTDATED ->
            R.string.watch_app_phone_outdated
        else -> R.string.watch_app_watch_outdated
    }
    SettingsRow(label = watch.name, detail = stringResource(detail))
    val storeLabel = when {
        app is WatchApp.Missing -> R.string.watch_install
        app is WatchApp.Mismatch && app.compatibility == PeerCompatibility.PEER_OUTDATED -> R.string.watch_update
        else -> null
    }
    if (storeLabel != null) {
        Button(
            onClick = onOpenStore,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
        ) {
            Text(text = stringResource(storeLabel))
        }
    }
}
