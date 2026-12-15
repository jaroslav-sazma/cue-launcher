package app.cue.launcher.watch.tap

import android.content.Context
import app.cue.launcher.watch.datalayer.TapFailure
import app.cue.launcher.watch.datalayer.TapResult
import app.cue.launcher.watch.place.PlaceLaunch
import app.cue.launcher.wearcontract.WatchTap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface TapStep {
    data object Idle : TapStep

    data class Confirming(val tap: WatchTap, val question: TapRoute.Confirm) : TapStep

    data object Sending : TapStep

    data object Done : TapStep

    data object OnPhone : TapStep

    data class Failed(val reason: TapFailure) : TapStep
}

// One tap at a time on the app's screen, from the route to the dialog that ends it. Lives with the
// activity's scope: a screen that goes leaves nothing running. A tap's onAnswer follows every answer
// the phone gave to it, a confirmed one included.
class TapSession(
    private val runner: TapRunner,
    private val context: Context,
    private val scope: CoroutineScope,
) {

    private val state = MutableStateFlow<TapStep>(TapStep.Idle)
    val step: StateFlow<TapStep> = state.asStateFlow()

    private var onAnswer: () -> Unit = {}

    fun start(drawn: WatchTap, onAnswer: () -> Unit = {}) {
        this.onAnswer = onAnswer
        scope.launch {
            val (tap, route) = runner.routed(drawn)
            when (route) {
                TapRoute.Nothing -> fail(TapFailure.UNAVAILABLE)
                TapRoute.Stale -> fail(TapFailure.STALE)
                TapRoute.Phone -> send(tap)
                is TapRoute.Confirm -> ask(tap, route)
                TapRoute.PhoneScreen -> openOnPhone(tap)
                is TapRoute.TryWatch -> if (WatchOpener.open(context, route.hint)) end() else openOnPhone(tap)
                TapRoute.RememberPlace -> {
                    context.startActivity(PlaceLaunch.intent(context, tap))
                    end()
                }
            }
        }
    }

    fun confirm() {
        val asking = state.value as? TapStep.Confirming ?: return
        scope.launch { send(asking.tap.copy(confirmed = true)) }
    }

    fun dismiss() {
        end()
    }

    private fun end() {
        state.value = TapStep.Idle
    }

    private fun ask(tap: WatchTap, question: TapRoute.Confirm) {
        state.value = if (runner.watchSecure()) {
            TapStep.Confirming(tap, question)
        } else {
            TapStep.Failed(TapFailure.NO_SCREEN_LOCK)
        }
    }

    // What the watch showed no longer matches the phone: the content comes anew while the dialog
    // says so, and the next tap finds the item as it is now.
    private fun fail(reason: TapFailure) {
        state.value = TapStep.Failed(reason)
        if (reason == TapFailure.STALE || reason == TapFailure.UNAVAILABLE) scope.launch { runner.refreshContent() }
    }

    private suspend fun send(tap: WatchTap) {
        state.value = TapStep.Sending
        val result = runner.send(tap)
        onAnswer()
        when (result) {
            TapResult.Done -> state.value = TapStep.Done
            TapResult.NeedsScreen -> openOnPhone(tap)
            TapResult.NeedsConfirmation -> ask(tap, runner.confirmRouteOf(tap))
            is TapResult.Failed -> fail(result.reason)
        }
    }

    // The dialog follows the phone's start, so it never says "check your phone" for nothing.
    private suspend fun openOnPhone(tap: WatchTap) {
        state.value = TapStep.Sending
        when (val result = runner.openOnPhone(tap)) {
            TapResult.Done -> state.value = TapStep.OnPhone
            is TapResult.Failed -> fail(result.reason)
            // The phone would run it another way than the watch asked for.
            TapResult.NeedsScreen, TapResult.NeedsConfirmation -> fail(TapFailure.UNAVAILABLE)
        }
    }
}
