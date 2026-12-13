package app.cue.launcher.watch

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import app.cue.launcher.watch.home.WatchHome
import app.cue.launcher.watch.stack.LIVE_FAST_MILLIS
import app.cue.launcher.watch.stack.StackRequest
import app.cue.launcher.watch.tap.TapHost
import app.cue.launcher.watch.tap.TapSession
import app.cue.launcher.watch.tap.tapOn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class MainActivity : ComponentActivity() {

    private val requests = MutableStateFlow(StackRequest(0))

    // Until when the Home Assistant states of the cards follow every second, after a tap on a card
    // that shows one and after the phone's answer to it.
    private val fastUntil = MutableStateFlow(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as WatchApplication).graph
        val taps = TapSession(graph.tapRunner, this, lifecycleScope)
        setContent {
            WatchTheme {
                WatchHome(graph.phoneLink, graph.contentStore, graph.haStates, requests, fastUntil) { card, button ->
                    taps.start(card.tapOn(button)) {
                        if (card.haLive) fastUntil.value = SystemClock.elapsedRealtime() + LIVE_FAST_MILLIS
                    }
                }
                TapHost(taps)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requests.update { StackRequest(it.nonce + 1) }
    }
}
