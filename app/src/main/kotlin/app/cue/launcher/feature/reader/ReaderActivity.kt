package app.cue.launcher.feature.reader

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.cue.launcher.data.reader.load.LoadTrigger
import app.cue.launcher.data.reader.load.ScreenStop
import app.cue.launcher.system.reader.PlatformNetwork
import app.cue.launcher.system.reader.ReaderProcessExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

class ReaderActivity : ComponentActivity() {

    private val screen = ScreenLifecycle(
        peek = { ReaderGraphs.peek()?.session },
        build = { ReaderGraphs.of(applicationContext).session },
    )

    private var stop: ScreenStop? = null

    private var leavingForOwnActivity = false

    private val own = OwnLaunch(opening = ::openingOwnActivity, failed = ::ownActivityFailed)

    private val opener = ArticleOpener(this, own)

    private val web = WebTabController(this, own) { PlatformNetwork(application).online() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Trap: an intent without the launcher's action and category (a bare am start -n) is not the
        // task's root intent and stacks another instance over the reader; the reader's root is always it.
        if (!isTaskRoot) {
            finish()
            return
        }
        stop = savedInstanceState?.let(::stopOf)
        web.restore(savedInstanceState)
        if (savedInstanceState == null || ReaderGraphs.peek() == null) readListEarly()
        setContent {
            ReaderTheme {
                ReaderScreen(opener = opener, own = own, web = web)
            }
        }
    }

    // So a restore finds the whole list at once rather than after the first frame.
    private fun readListEarly() {
        lifecycleScope.launch(Dispatchers.Default) {
            val early = coroutineContext.job
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ReaderGraphs.of(applicationContext).articles.ui.first { it.complete }
                early.cancel()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        screen.started(LoadTrigger.loadsOnStart(stop, SystemClock.elapsedRealtime()))
        stop = null
        lifecycleScope.launch(Dispatchers.Default) { screen.attach() }
        opener.start()
        web.start()
        ReaderProcessExit.started(this)
    }

    override fun onResume() {
        super.onResume()
        // Not in onStart: the share sheet only pauses the reader, so closing it brings no start.
        leavingForOwnActivity = false
        opener.resumed()
    }

    override fun onStop() {
        super.onStop()
        web.stop()
        opener.stop()
        val missed = screen.stopped(isChangingConfigurations)
        val now = SystemClock.elapsedRealtime()
        stop = if (missed) null else ScreenStop(now, leavingForOwnActivity, isChangingConfigurations)
        ReaderProcessExit.stopped(isChangingConfigurations)
    }

    // Since API 28 this comes after onStop, so the stop it saves is the one that just happened.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveInstanceState(outState)
        stop?.let {
            outState.putLong(STOPPED_AT, it.stoppedAt)
            outState.putBoolean(OWN_ACTIVITY, it.ownActivity)
            outState.putBoolean(CHANGING_CONFIGURATION, it.changingConfiguration)
        }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    // Called right before the reader opens something over itself (an article, a file picker), whose
    // return within half an hour does not load.
    fun openingOwnActivity() {
        leavingForOwnActivity = true
    }

    fun ownActivityFailed() {
        leavingForOwnActivity = false
    }

    private fun stopOf(state: Bundle): ScreenStop? = if (state.containsKey(STOPPED_AT)) {
        ScreenStop(
            stoppedAt = state.getLong(STOPPED_AT),
            ownActivity = state.getBoolean(OWN_ACTIVITY),
            changingConfiguration = state.getBoolean(CHANGING_CONFIGURATION),
        )
    } else {
        null
    }

    private companion object {

        const val STOPPED_AT = "reader.stoppedAt"

        const val OWN_ACTIVITY = "reader.ownActivity"

        const val CHANGING_CONFIGURATION = "reader.changingConfiguration"
    }
}
