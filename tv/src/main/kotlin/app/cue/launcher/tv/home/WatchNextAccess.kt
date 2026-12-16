package app.cue.launcher.tv.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.tv.continuewatching.READ_TV_LISTINGS
import app.cue.launcher.tv.settings.TvSettingsRepository
import kotlinx.coroutines.launch
import java.io.IOException

// READ_TV_LISTINGS is asked for just in time, from the row's access card. A grant or a denial bumps
// the epoch, which makes the row read again; the permission itself is checked anew on every start.
@Stable
class WatchNextAccess {
    var epoch by mutableIntStateOf(0)
        private set

    var permanentlyDenied by mutableStateOf(false)
        private set

    internal fun onStart(permanentlyDenied: Boolean) {
        this.permanentlyDenied = permanentlyDenied
    }

    internal fun onResult(permanentlyDenied: Boolean) {
        this.permanentlyDenied = permanentlyDenied
        epoch++
    }
}

@Composable
fun rememberWatchNextAccess(): WatchNextAccess = remember { WatchNextAccess() }

// The system reports a dialog dismissed with Back exactly like a lasting denial: not granted, no
// rationale. Only a denial seen before — a rationale after an earlier result, kept in the settings
// so it outlives the process — makes that reading final.
internal fun isPermanentlyDenied(granted: Boolean, rationale: Boolean, deniedOnce: Boolean): Boolean =
    !granted && !rationale && deniedOnce

// Once the system no longer shows the dialog, the card leads to the app's settings instead, and says
// so when even those cannot open.
@Composable
fun rememberAllowAccess(
    access: WatchNextAccess,
    settings: TvSettingsRepository,
    onSettingsMissing: () -> Unit,
): () -> Unit {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deniedOnce by settings.watchNextDeniedOnce.collectAsStateWithLifecycle(false)
    fun rationale() = activity?.shouldShowRequestPermissionRationale(PERMISSION) == true

    LifecycleStartEffect(deniedOnce) {
        val granted = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
        access.onStart(isPermanentlyDenied(granted, rationale(), deniedOnce))
        onStopOrDispose {}
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val rationale = rationale()
        if (!granted && rationale && !deniedOnce) {
            scope.launch {
                try {
                    settings.recordWatchNextDenial()
                } catch (failure: IOException) {
                    Log.w(TAG, "The denial could not be recorded (${failure.javaClass.simpleName})")
                }
            }
        }
        access.onResult(isPermanentlyDenied(granted, rationale, deniedOnce))
    }
    return {
        if (!access.permanentlyDenied) {
            launcher.launch(PERMISSION)
        } else if (!context.openAppSettings()) {
            onSettingsMissing()
        }
    }
}

private fun Context.openAppSettings(): Boolean = try {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}

private const val PERMISSION = READ_TV_LISTINGS
private const val TAG = "CueTvAccess"
