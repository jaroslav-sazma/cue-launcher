package app.cue.launcher.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.R
import app.cue.launcher.system.reader.ReaderLink
import kotlinx.coroutines.launch

val LocalReaderLink = staticCompositionLocalOf<() -> ReaderLink> { error("No reader link provided") }

@Composable
internal fun ReaderSettingsSection(modifier: Modifier = Modifier) {
    val link = LocalReaderLink.current
    val reader = remember(link) { link() }
    val enabled by reader.enabled.collectAsStateWithLifecycle()
    var wanted by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val shown = wanted ?: enabled
    SettingsSection(title = stringResource(R.string.settings_reader_section), modifier = modifier) {
        SettingsSwitchRow(
            label = stringResource(R.string.settings_reader),
            detail = stringResource(if (shown) R.string.settings_reader_off_hint else R.string.settings_reader_hint),
            checked = shown,
            enabled = wanted == null,
            onCheckedChange = { on ->
                wanted = on
                scope.launch {
                    try {
                        if (on) reader.enable() else reader.disable()
                    } finally {
                        wanted = null
                    }
                }
            },
        )
    }
}
