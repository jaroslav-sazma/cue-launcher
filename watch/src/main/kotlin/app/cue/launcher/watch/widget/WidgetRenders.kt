package app.cue.launcher.watch.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleStartEffect
import app.cue.launcher.watch.datalayer.redrawWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// The document's count of minutes wraps a day after its render (HostWindow), and no entry point may
// wake the watch for that: only the app's start asks for a render, once the last is half a day old,
// drawn once the launch animation is over (WidgetRedraws).
// A clock set back since counts as stale too. No render on record means no widget to redraw.
internal fun renderStale(renderedAt: Long, now: Long): Boolean =
    renderedAt != 0L && now - renderedAt !in 0L until STALE_AFTER_MILLIS

internal fun recordRender(context: Context, at: Long) {
    widgetPreferences(context).edit { putLong(RENDERED_AT, at) }
}

@Composable
fun RedrawStaleWidget() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(context) {
        val job = scope.launch(Dispatchers.IO) {
            if (renderStale(widgetPreferences(context).getLong(RENDERED_AT, 0L), System.currentTimeMillis())) {
                redrawWidget(context)
            }
        }
        onStopOrDispose { job.cancel() }
    }
}

internal fun widgetPreferences(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

private const val FILE = "watch_widget"
private const val RENDERED_AT = "rendered_at"
private const val STALE_AFTER_MILLIS = 12 * 3_600_000L
