package app.cue.launcher.watch.place

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material3.AppScaffold
import app.cue.launcher.watch.WatchApplication
import app.cue.launcher.watch.WatchTheme
import app.cue.launcher.watch.datalayer.TapResult
import app.cue.launcher.wearcontract.FixProgress
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.first

// Remembering the place from the watch, for a tap in the list: the only screen of the watch app that
// reads the location, and only while it is in front. It finishes with its dialog; a recreated
// instance finishes at once, as its session went with the old one.
class PlaceActivity : ComponentActivity() {

    private var session: PlaceSession? = null

    // A prompt swiped away comes back empty. Only a real refusal of the precise location counts
    // towards telling a permission refused for good (locationAccessOf).
    private val prompt = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results[Manifest.permission.ACCESS_FINE_LOCATION] == false) refusedBefore = true
        session?.permissionAnswered(answered = results.isNotEmpty())
    }

    private val preferences by lazy { getSharedPreferences(PREFERENCES, MODE_PRIVATE) }

    private var refusedBefore: Boolean
        get() = preferences.getBoolean(KEY_REFUSED, false)
        set(value) = preferences.edit { putBoolean(KEY_REFUSED, value) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tap = PlaceLaunch.tapOf(intent)
        if (tap == null || savedInstanceState != null) {
            finish()
            return
        }
        val graph = (application as WatchApplication).graph
        val locator = WatchLocator(this)
        val steps = object : PlaceSteps {
            override suspend fun ask(request: WatchPlaceRequest): TapResult = graph.tapRunner.place(request)

            override fun access(): LocationAccess {
                val precise = locator.precise()
                if (precise) refusedBefore = false
                return locationAccessOf(
                    precise = precise,
                    approximate = locator.approximate(),
                    refusedBefore = refusedBefore,
                    rationale = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION),
                )
            }

            override suspend fun locate(saveNow: ReceiveChannel<Unit>, onProgress: (FixProgress) -> Unit) =
                locator.read(saveNow, onProgress)

            override suspend fun refreshContent() = graph.tapRunner.refreshContent()
        }
        val session = PlaceSession(steps, tap, lifecycleScope).also { session = it }
        Log.i(TAG, "Remember the place")
        session.start()
        setContent {
            WatchTheme {
                AppScaffold {
                    PlaceHost(
                        session = session,
                        onAllow = { prompt.launch(WatchLocator.PERMISSIONS) },
                        onSettings = {
                            openSettings()
                            session.dismiss()
                        },
                    )
                }
            }
            LaunchedEffect(session) {
                session.ends.first { it > 0 }
                finish()
            }
        }
    }

    private fun openSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Log.w(TAG, "No settings screen for the app")
        }
    }

    // A check or a fix under way is given up with the screen; the system's prompt in front of this
    // one stops it too, but nothing then runs.
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) session?.stop()
    }

    private companion object {
        const val TAG = "CueWatchPlace"
        const val PREFERENCES = "watch_place"
        const val KEY_REFUSED = "precise_refused"
    }
}

object PlaceLaunch {

    fun intent(context: Context, tap: WatchTap): Intent = Intent(context, PlaceActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(EXTRA_SCENARIO, tap.scenarioId)
        .putExtra(EXTRA_ITEM, tap.itemIndex)
        .putExtra(EXTRA_GENERATED_AT, tap.generatedAt)
        .putExtra(EXTRA_KEY, tap.itemKey)

    fun tapOf(intent: Intent?): WatchTap? {
        val scenario = intent?.getStringExtra(EXTRA_SCENARIO)
        val item = intent?.getIntExtra(EXTRA_ITEM, -1) ?: -1
        if (intent == null || scenario == null || item < 0) return null
        return WatchTap(
            scenarioId = scenario,
            itemIndex = item,
            generatedAt = intent.getLongExtra(EXTRA_GENERATED_AT, 0L),
            itemKey = intent.getStringExtra(EXTRA_KEY),
        )
    }

    private const val EXTRA_SCENARIO = "app.cue.launcher.watch.extra.TAP_SCENARIO"
    private const val EXTRA_ITEM = "app.cue.launcher.watch.extra.TAP_ITEM"
    private const val EXTRA_GENERATED_AT = "app.cue.launcher.watch.extra.TAP_GENERATED_AT"
    private const val EXTRA_KEY = "app.cue.launcher.watch.extra.TAP_KEY"
}
