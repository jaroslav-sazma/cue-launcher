package app.cue.launcher.watch.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleStartEffect
import app.cue.launcher.watch.datalayer.redrawWidget
import app.cue.launcher.wearcontract.WATCH_HORIZON_REFRESH_MILLIS
import app.cue.launcher.wearcontract.WIDGET_DAY_MILLIS
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.widgetSignature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// The document's count of minutes wraps a day after its render (HostWindow), and no entry point may
// wake the watch for that: a render half a day old is redrawn by any content that comes — the
// phone's horizon refresh brings one about as often (WATCH_HORIZON_REFRESH_MILLIS) — and by the
// app's start, drawn once the launch animation is over (WidgetRedraws).
// A clock set back since counts as stale too. No render on record means no widget to redraw.
internal fun renderStale(renderedAt: Long, now: Long): Boolean =
    renderedAt != 0L && now - renderedAt !in 0L until WATCH_HORIZON_REFRESH_MILLIS

// With whether it drew the phone away, which only a change of the phone's reach redraws.
internal fun recordRender(context: Context, at: Long, phoneAway: Boolean) {
    widgetPreferences(context).edit {
        putLong(RENDERED_AT, at)
        putBoolean(DRAWN_AWAY, phoneAway)
    }
}

internal fun renderStaleAt(context: Context, now: Long): Boolean =
    renderStale(widgetPreferences(context).getLong(RENDERED_AT, 0L), now)

// For a content that came, whatever the store made of it: the last render is half a day old, or the
// content the store holds draws a start or an end the document cannot hold, past the day after its
// render's minute (HostWindow), while the widget's day from now reaches it.
internal fun widgetBehind(renderedAt: Long, held: WatchContent?, now: Long): Boolean {
    if (renderStale(renderedAt, now)) return true
    val documentEnd = Math.floorDiv(renderedAt, MINUTE_MILLIS) * MINUTE_MILLIS + WIDGET_DAY_MILLIS
    return renderedAt != 0L && held != null &&
        held.widgetSignature(now).any { line -> listOfNotNull(line.from, line.until).any { it >= documentEnd } }
}

internal fun widgetBehindAt(context: Context, held: WatchContent?, now: Long): Boolean =
    widgetBehind(widgetPreferences(context).getLong(RENDERED_AT, 0L), held, now)

// Null with no render on record.
internal fun drawnPhoneAway(context: Context): Boolean? =
    widgetPreferences(context).takeIf { it.contains(DRAWN_AWAY) }?.getBoolean(DRAWN_AWAY, false)

@Composable
fun RedrawStaleWidget() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(context) {
        val job = scope.launch(Dispatchers.IO) {
            if (renderStaleAt(context, System.currentTimeMillis())) redrawWidget(context)
        }
        onStopOrDispose { job.cancel() }
    }
}

internal fun widgetPreferences(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

private const val FILE = "watch_widget"
private const val RENDERED_AT = "rendered_at"
private const val DRAWN_AWAY = "drawn_phone_away"
private const val MINUTE_MILLIS = 60_000L
