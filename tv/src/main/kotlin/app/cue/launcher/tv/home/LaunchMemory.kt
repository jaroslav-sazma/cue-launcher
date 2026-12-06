package app.cue.launcher.tv.home

import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.continuewatching.ContinueItem

enum class LaunchKind { Continue, News, App, StoreSearch, Search, Input }

enum class HomeOutcome { Reset, AlreadyAtStart, Relaunched }

// Starts again exactly what started; false when that fails by now.
fun interface Relaunch {
    fun start(): Boolean
}

// key is the source's stable key: the Watch Next key, the show id, the package, the input id, or the
// kind's name.
internal class LastLaunch(val kind: LaunchKind, val key: String, val relaunch: Relaunch)

// What 2× Home starts again and when Home was last pressed (01-UX-CHOVANI.md §10,
// 03-IMPLEMENTACE.md §6). Open point 3 of 04-OVERENI-A-AKCEPTACE.md: whether Button Mapper on the
// TCL delivers two Home presses within the window, without a double press of its own; the
// emulator's two MAIN intents do.
internal class LaunchMemory(private val windowMs: Long = TvTokens.Behavior.DOUBLE_HOME_MS) {
    var last: LastLaunch? = null
        private set

    private var lastPress: Long? = null

    // Records what started; false when nothing did, for the caller to say so.
    fun record(kind: LaunchKind, key: String, relaunch: Relaunch?): Boolean {
        if (relaunch != null) last = LastLaunch(kind, key, relaunch)
        return relaunch != null
    }

    fun forget() {
        last = null
    }

    // A Home press at atMillis (uptime): the launch to start again when it is the second press within
    // the window and there is one. A press that took it starts the count anew, so a third press is
    // a first one again.
    fun press(atMillis: Long): LastLaunch? {
        val previous = lastPress
        lastPress = atMillis
        val double = previous != null && atMillis - previous in 0 until windowMs
        val target = last?.takeIf { double }
        if (target != null) lastPress = null
        return target
    }

    // A title watched to the end leaves Watch Next, and with it what 2× Home would resume.
    fun onWatchNext(items: List<ContinueItem>) {
        val launched = last ?: return
        if (launched.kind == LaunchKind.Continue && items.none { it.key == launched.key }) last = null
    }
}
