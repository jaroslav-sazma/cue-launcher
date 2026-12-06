package app.cue.launcher.tv.home

import android.content.Intent
import android.database.SQLException
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Density
import androidx.core.util.Consumer
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.moveSpec
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.apps.defaultDock
import app.cue.launcher.tv.continuewatching.ContinueState
import app.cue.launcher.tv.continuewatching.ContinueWatchingSource
import app.cue.launcher.tv.continuewatching.HiddenContinueDao
import app.cue.launcher.tv.continuewatching.staleHidden
import app.cue.launcher.tv.notifications.TvNotifications
import app.cue.launcher.tv.settings.StoredDock
import app.cue.launcher.tv.settings.TvSettingsRepository
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// collectAsStateWithLifecycle keeps Watch Next's observer to the started screen; the epoch restarts
// the read after the permission dialog, which only pauses the activity. The row stays loading until
// the hidden titles are known too, so none of them flashes in first.
@Composable
internal fun ContinueEffects(
    state: TvHomeState,
    source: ContinueWatchingSource,
    dao: HiddenContinueDao,
    access: WatchNextAccess,
) {
    val continueState by remember(source, access.epoch) { source.state() }
        .collectAsStateWithLifecycle(ContinueState.Loading)
    val hidden by remember(dao) { dao.observe() }.collectAsStateWithLifecycle(null)
    LaunchedEffect(continueState, access.permanentlyDenied, hidden) {
        val records = hidden?.associate { it.itemKey to it.lastEngagementMillis } ?: return@LaunchedEffect
        state.acceptContinue(continueState, access.permanentlyDenied, records)
        val stale = (continueState as? ContinueState.Items)?.let { staleHidden(it.items, records) }.orEmpty()
        if (stale.isNotEmpty()) {
            try {
                dao.delete(stale)
            } catch (failure: SQLException) {
                Log.w(TAG, "The hidden titles could not be pruned", failure)
            }
        }
    }
}

// Home pressed (01-UX-CHOVANI.md §10). Trap: the system's Home brings a HOME intent, but Button
// Mapper, the v0 way to bind the key (03-IMPLEMENTACE.md §2), starts the launcher entry instead, so
// any MAIN intent that reaches the running screen counts as Home. The time is taken on arrival: an
// intent carries none, and 2× Home is told by the gap between two (03-IMPLEMENTACE.md §6).
@Composable
internal fun HomeIntentEffect(state: TvHomeState) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    DisposableEffect(activity, state) {
        // elapsedRealtime, not uptimeMillis: the gap between two Home presses must keep counting
        // through doze, or a sleep between presses would read as a double press.
        val listener = Consumer<Intent> { intent -> state.onNewIntent(intent.action, SystemClock.elapsedRealtime()) }
        activity.addOnNewIntentListener(listener)
        onDispose { activity.removeOnNewIntentListener(listener) }
    }
    LifecycleResumeEffect(state) {
        state.onResume()
        onPauseOrDispose {}
    }
}

internal fun TvHomeState.onNewIntent(action: String?, atMillis: Long): HomeOutcome? =
    if (action == Intent.ACTION_MAIN) onHomeIntent(atMillis) else null

// While the filter panel is open Home's hero and rows stand right of it (design/TVFiltr.dc.html);
// the move is the panel's own spring, so both arrive together.
@Composable
internal fun rememberFilterShift(open: Boolean): () -> Float {
    val shift = animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = TvTokens.Motion.panel.moveSpec(currentReducedMotion),
        label = "filterShift",
    )
    // One lambda for good: a new one would be a new modifier for everything it shifts.
    return remember(shift) { { shift.value } }
}

internal fun Density.filterShiftPx(progress: Float): Int =
    ((TvTokens.FilterPanel.contentStart - TvTokens.Layout.Safe.horizontal) * progress).roundToPx()

// The first run stores the default dock once both the store and the app list are known, so it never
// grows later just because one of the default apps got installed (01-UX-CHOVANI.md §5.5).
@Composable
internal fun FirstDockEffect(apps: List<TvApp>?, stored: StoredDock?, settings: TvSettingsRepository) {
    val unset = apps != null && stored != null && stored.packages == null
    LaunchedEffect(unset) {
        if (!unset) return@LaunchedEffect
        try {
            settings.initDock(defaultDock(apps.mapTo(HashSet()) { it.packageName }))
        } catch (failure: IOException) {
            Log.w(TAG, "The default dock could not be stored", failure)
        }
    }
}

// Compose itself focuses the first control when the window gains focus, so having focus says
// nothing; only a key the user pressed does. Read by the focus effect alone, so a plain field.
internal class HomeFocus {
    var userMoved = false
}

// The backdrop belongs to the remembered card only after focus has rested on it for the dwell, so
// fast scrolling never flashes stills (02-DESIGN-TOKENY.md §4). The card is followed outside
// composition and the result derived, so a step in the row changes the backdrop's state at most
// once, not the screen on every step.
@Composable
internal fun rememberDwelledBackdrop(row: ContinueRowState): State<String?> {
    val dwelled = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(row) {
        snapshotFlow { row.rememberedKey }.collectLatest { key ->
            delay(TvTokens.Behavior.DWELL_MS)
            dwelled.value = key
        }
    }
    return remember(row) { derivedStateOf { row.rememberedItem?.takeIf { it.key == dwelled.value }?.imageUri } }
}

// A provider slow after boot must not pull away the focus the user has already moved.
@Composable
internal fun InitialFocus(ready: Boolean, target: () -> FocusRequester, isFocusTaken: () -> Boolean) {
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (placed || !ready) return@LaunchedEffect
        placed = true
        val requester = target()
        repeat(INITIAL_FOCUS_FRAMES) {
            withFrameNanos {}
            if (isFocusTaken() || requester.requestFocus()) return@LaunchedEffect
        }
    }
}

private const val TAG = "CueTvHome"
private const val INITIAL_FOCUS_FRAMES = 5

// The notification shade is followed only while the screen is started.
@Composable
internal fun ShadeEffect(notifications: TvNotifications) {
    LifecycleStartEffect(notifications) {
        notifications.enter()
        onStopOrDispose { notifications.leave() }
    }
}

// What follows the system while the screen is started, and only then.
@Composable
internal fun StartedEffects(services: TvHomeServices) {
    ShadeEffect(services.notifications)
    ManageEffect(services.manage)
}
