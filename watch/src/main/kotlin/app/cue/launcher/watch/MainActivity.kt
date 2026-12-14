package app.cue.launcher.watch

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import app.cue.launcher.watch.home.WatchHome
import app.cue.launcher.watch.stack.LIVE_FAST_MILLIS
import app.cue.launcher.watch.stack.StackRequest
import app.cue.launcher.watch.tap.TapHost
import app.cue.launcher.watch.tap.TapSession
import app.cue.launcher.watch.tap.tapOn
import app.cue.launcher.watch.widget.RedrawStaleWidget
import app.cue.launcher.watch.widget.WidgetRedraws
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {

    private val requests = MutableStateFlow(StackRequest(0))

    // Until when the Home Assistant states of the cards follow every second, after a tap on a card
    // that shows one and after the phone's answer to it.
    private val fastUntil = MutableStateFlow(0L)

    private val handler = Handler(Looper.getMainLooper())
    private var holdingRedraws = false
    private val releaseLate = Runnable { releaseRedraws("hold's limit") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as WatchApplication).graph
        val taps = TapSession(graph.tapRunner, this, lifecycleScope)
        // Back, the swipe included, closes the app onto the watch face rather than the carousel the
        // widget opened it from. The dialogs are windows of their own and keep their back. Trap: the
        // watch's home returns to the page it last showed on a plain home intent, and to the face
        // only on the extra the home button's own intent carries (measured on Wear OS 7.1). A plain
        // finish() would leave the task in the recents.
        onBackPressedDispatcher.addCallback(this) {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).putExtra(FROM_HOME_KEY, true))
            finishAndRemoveTask()
        }
        setContent {
            WatchTheme {
                RedrawStaleWidget()
                WatchHome(graph.phoneLink, graph.contentStore, graph.haStates, requests, fastUntil) { card, button ->
                    taps.start(card.tapOn(button)) {
                        if (card.haLive) fastUntil.value = SystemClock.elapsedRealtime() + LIVE_FAST_MILLIS
                    }
                }
                TapHost(taps)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        holdingRedraws = true
        WidgetRedraws.hold(this)
        handler.postDelayed(releaseLate, WidgetRedraws.HOLD_MAX_MILLIS)
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        releaseRedraws("animation's end")
    }

    override fun onStop() {
        super.onStop()
        releaseRedraws("stop")
    }

    private fun releaseRedraws(reason: String) {
        if (!holdingRedraws) return
        holdingRedraws = false
        handler.removeCallbacks(releaseLate)
        WidgetRedraws.release(this, reason)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requests.update { StackRequest(it.nonce + 1) }
    }

    private companion object {
        // Intent.EXTRA_FROM_HOME_KEY, hidden in the SDK.
        const val FROM_HOME_KEY = "android.intent.extra.FROM_HOME_KEY"
    }
}
