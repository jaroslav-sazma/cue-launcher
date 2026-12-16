package app.cue.launcher.system.watch

import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

// The watch's "open on phone": the phone's Wear OS app opens WatchOpenLink here, waking the screen.
// Exported and BROWSABLE, as the companion app starts it as a link, so any app or web page can open
// it too: only a token the watch got over the Data Layer for one item, unused and under a minute
// old, runs anything; every other link finishes without a trace. The token is spent as the link
// arrives, and its minute holds until the item starts: on a locked phone the item waits for the
// unlock the activity asks for, and runs nothing if the user does not unlock within it, nor once
// the activity stopped after the unlock. Shows nothing; while it is on screen the item's activity
// may start from it.
class WatchOpenActivity : ComponentActivity() {

    // noHistory finishes the activity when the user leaves it, but not when it stops for the screen
    // going off; behind the keyguard it is stopped anyway, so only a stop after an unlock it asked
    // for counts. A phone without the keyguard waits for its screen within the token's minute.
    private var awaitingFront = false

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
        val open = token?.let { graph?.watchTaps?.redeem(it) }
        if (graph == null || open == null) {
            finish()
            return
        }
        // Without the keyguard's service there is no telling whether the phone is locked.
        val keyguard = getSystemService(KeyguardManager::class.java) ?: return notRun(R.string.watch_open_locked)
        lifecycleScope.launch {
            val remaining = open.remainingMillis(now())
            if (remaining == 0L) return@launch notRun(R.string.watch_open_expired)
            if (keyguard.isKeyguardLocked) {
                if (withTimeoutOrNull(remaining) { unlock(keyguard) } != true) {
                    return@launch notRun(R.string.watch_open_locked)
                }
                awaitingFront = true
            }
            val inFront = withTimeoutOrNull(open.remainingMillis(now())) {
                lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            }
            awaitingFront = false
            if (inFront == null || open.remainingMillis(now()) == 0L) return@launch notRun(R.string.watch_open_expired)
            run(graph, open.item)
        }
    }

    override fun onStop() {
        super.onStop()
        if (awaitingFront) finish()
    }

    // A phone asleep keeps the unlock prompt in the dark, and drops it unseen.
    private suspend fun unlock(keyguard: KeyguardManager): Boolean = suspendCancellableCoroutine { asked ->
        setTurnScreenOn(true)
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = asked.resume(true)

                override fun onDismissCancelled() = asked.resume(false)

                override fun onDismissError() = asked.resume(false)
            },
        )
    }

    // The item runs in the process's scope, as noHistory ends the activity once what the item opens
    // comes to the front, and a call to Home Assistant may take longer than that. The activity waits
    // for it only a moment: an app's activity may start only while a window of the app shows.
    private suspend fun run(graph: AppGraph, item: WatchOpenItem) {
        val app = applicationContext
        val work = graph.processScope.launch {
            val outcome = graph.watchTaps.runOnScreen(item)
            withContext(Dispatchers.Main) { app.toast(watchOpenMessage(outcome)) }
        }
        withTimeoutOrNull(WINDOW_MILLIS) { work.join() }
        finish()
    }

    private fun notRun(@StringRes message: Int) {
        applicationContext.toast(message)
        finish()
    }

    private fun Context.toast(@StringRes message: Int?) {
        message?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
    }

    // The clock WatchOpenTokens sets the expiry on.
    private fun now() = SystemClock.elapsedRealtime()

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
