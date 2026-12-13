package app.cue.launcher.system.watch

import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import app.cue.launcher.CueApplication
import app.cue.launcher.R
import app.cue.launcher.di.AppGraph
import app.cue.launcher.feature.home.messageRes
import app.cue.launcher.system.ActionOutcome
import app.cue.launcher.wearcontract.WatchOpenLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// The watch's "open on phone": the phone's Wear OS app opens WatchOpenLink here, waking the screen.
// Exported and BROWSABLE, as the companion app starts it as a link, so any app or web page can open
// it too: only a token the watch got over the Data Layer for one item, unused and under a minute
// old, runs anything; every other link finishes without a trace. The token is spent as the link
// arrives. On a locked phone the item waits for the unlock the activity asks for, and runs nothing
// if the user does not unlock. Shows nothing; while it is on screen the item's activity may start
// from it.
class WatchOpenActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent?.data
        val token = watchOpenTokenOf(
            data?.scheme,
            data?.host,
            data?.path,
            data?.encodedQuery,
            packageName,
            recreated = savedInstanceState != null,
        )
        val graph = (application as? CueApplication)?.graph
        val item = token?.let { graph?.watchTaps?.redeem(it) }
        if (graph == null || item == null) {
            finish()
            return
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            // A phone asleep keeps the unlock prompt in the dark, and drops it unseen.
            setTurnScreenOn(true)
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = runWhenResumed(graph, item)

                    override fun onDismissCancelled() = notRun()

                    override fun onDismissError() = notRun()
                },
            )
        } else {
            runWhenResumed(graph, item)
        }
    }

    // The item runs in the process's scope, as noHistory ends the activity once what the item opens
    // comes to the front, and a call to Home Assistant may take longer than that. The activity waits
    // for it only a moment: an app's activity may start only while a window of the app shows.
    private fun runWhenResumed(graph: AppGraph, item: WatchOpenItem) {
        lifecycleScope.launch {
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            val app = applicationContext
            val work = graph.processScope.launch {
                val outcome = graph.watchTaps.runOnScreen(item)
                withContext(Dispatchers.Main) { app.toast(watchOpenMessage(outcome)) }
            }
            withTimeoutOrNull(WINDOW_MILLIS) { work.join() }
            finish()
        }
    }

    private fun notRun() {
        applicationContext.toast(R.string.watch_open_locked)
        finish()
    }

    private fun Context.toast(@StringRes message: Int?) {
        message?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
    }

    private companion object {
        const val WINDOW_MILLIS = 2_000L
    }
}

// The token of a link of exactly the watch's form for this build, or null: another build's host, a
// recreated instance, whose token is spent already, or no token at all opens nothing.
@Suppress("LongParameterList")
fun watchOpenTokenOf(
    scheme: String?,
    host: String?,
    path: String?,
    query: String?,
    packageName: String,
    recreated: Boolean,
): String? = WatchOpenLink.tokenOf(scheme, host, path, query)?.takeIf { host == packageName && !recreated }

// As on the home screen, except that what would open a request there asks for Cue: itself. No
// outcome is an item that changed or went away on the phone since the watch drew it.
@StringRes
fun watchOpenMessage(outcome: ActionOutcome?): Int? = when (outcome) {
    null -> R.string.watch_open_changed
    ActionOutcome.DONE, ActionOutcome.CONFIRMATION_DISMISSED -> null
    else -> outcome.messageRes() ?: R.string.watch_open_needs_launcher
}
