package app.cue.launcher.feature.scenarios

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.cue.launcher.R
import app.cue.launcher.data.scenario.ConditionType
import app.cue.launcher.engine.WatchBlock
import app.cue.launcher.feature.scenarios.builder.conditionTypeLabel

@Composable
fun watchBlocksText(blocks: List<WatchBlock>): String = blocks.map { watchBlockText(it) }.joinToString("; ")

@Composable
private fun watchBlockText(block: WatchBlock): String = when (block) {
    WatchBlock.LauncherWidget -> stringResource(R.string.watch_block_launcher_widget)
    WatchBlock.AppWidget -> stringResource(R.string.watch_block_app_widget)
    WatchBlock.LargeTile -> stringResource(R.string.watch_block_large_tile)
    is WatchBlock.UnsignalledState ->
        withHint(stringResource(R.string.watch_block_state, conditionTypeLabel(block.type)), block.type)
    is WatchBlock.UnsignalledGateTooLong ->
        withHint(stringResource(R.string.watch_block_gate, conditionTypeLabel(block.type)), block.type)
    WatchBlock.VaultUnlock -> stringResource(R.string.watch_block_vault_unlock)
}

@Composable
private fun withHint(text: String, type: ConditionType): String = when (type) {
    ConditionType.WIFI -> "$text — ${stringResource(R.string.watch_block_wifi_hint)}"
    ConditionType.RINGER_MODE -> "$text — ${stringResource(R.string.watch_block_ringer_hint)}"
    else -> text
}
