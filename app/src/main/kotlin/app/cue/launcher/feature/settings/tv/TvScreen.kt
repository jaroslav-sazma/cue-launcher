package app.cue.launcher.feature.settings.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.designsystem.DetailPaneScaffold
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.SectionLabel
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.feature.settings.SettingsRow
import kotlinx.coroutines.launch

// The paired TVs. Opening the screen is what reaches them: each is synced once on every start, its
// waiting edits going first, and leaving cancels whatever is still under way.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TvScreen(
    onClose: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (pairId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val management = rememberTvManagement()
    val scope = rememberStartedScope()
    val tvs by management.tvs.collectAsStateWithLifecycle(initialValue = emptyList())
    val reach by management.reach.collectAsStateWithLifecycle()
    val (granted, localNetworkRequest) = rememberTvLocalNetwork()

    LifecycleStartEffect(management, granted) {
        val job = if (granted) scope.launch { management.syncAll() } else null
        onStopOrDispose { job?.cancel() }
    }

    DetailPaneScaffold(title = stringResource(R.string.tv_title), onBack = onClose, modifier = modifier) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Tokens.Settings.rowGap),
        ) {
            Note(text = stringResource(R.string.tv_intro))
            localNetworkRequest()
            SectionLabel(title = stringResource(R.string.tv_section_paired))
            if (tvs.isEmpty()) Note(text = stringResource(R.string.tv_none))
            tvs.forEach { tv ->
                val reached = reachText(tv, reach[tv.pairId])
                SettingsRow(
                    label = stringResource(R.string.tv_where, tv.tvName, tv.profileName),
                    detail = if (tv.kid) stringResource(R.string.tv_kid_detail, reached) else reached,
                    onClick = { onOpen(tv.pairId) },
                    badge = { TvStatusChip(chip = tv.chip) },
                )
            }
            Row(
                modifier = Modifier.padding(horizontal = Tokens.Settings.surfacePadding),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Settings.fieldGap),
            ) {
                Button(onClick = onAdd, shapes = ButtonDefaults.shapes()) {
                    Text(text = stringResource(R.string.tv_add))
                }
                if (tvs.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { scope.launch { management.syncAll() } },
                        shapes = ButtonDefaults.shapes(),
                        enabled = granted,
                    ) {
                        Text(text = stringResource(R.string.tv_sync))
                    }
                }
            }
            Note(text = stringResource(R.string.tv_reach_note))
        }
    }
}
