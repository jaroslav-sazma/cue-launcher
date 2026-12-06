package app.cue.launcher.tv.home

import android.view.KeyEvent.ACTION_DOWN
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import app.cue.launcher.tv.apps.ArtKind
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.apps.TvAppsSource

// Null while it loads, so a tile shows its plain glass until then instead of flashing the fallback.
@Composable
internal fun rememberAppArt(source: TvAppsSource, app: TvApp, kind: ArtKind, width: Dp, height: Dp): TvAppsSource.Art? {
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx() }
    val heightPx = with(density) { height.roundToPx() }
    val art by produceState(source.cachedArt(app, kind), source, app, kind, widthPx, heightPx) {
        value = source.art(app, kind, widthPx, heightPx)
    }
    return art
}

internal val KeyEvent.isConfirm: Boolean
    get() = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

internal val KeyEvent.isDown: Boolean
    get() = nativeKeyEvent.action == ACTION_DOWN
