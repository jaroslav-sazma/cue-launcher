package app.cue.launcher.watch.home

import app.cue.launcher.watch.datalayer.PhoneState
import app.cue.launcher.watch.stack.StackCard
import app.cue.launcher.wearcontract.WatchLayout

sealed interface HomeScreen {
    // The stack; its cards null until they are read after the start, which the skeleton stands for.
    // lastKnown marks a stack the phone has not confirmed since the start, and retry offers to ask
    // the phone again, which is in range but did not answer.
    data class Stack(
        val cards: List<StackCard>?,
        val lastKnown: Boolean = false,
        val retry: Boolean = false,
    ) : HomeScreen

    // No phone in range: the remembered places that open here.
    data class Offline(val cards: List<StackCard>) : HomeScreen

    data class Phone(val state: PhoneState) : HomeScreen
}

// Drawn once the skeleton gave way: to the phone's stack, the stored one marked, or what the phone said.
fun drawnAfterStart(screen: HomeScreen, shown: StartView): Boolean = when (screen) {
    is HomeScreen.Stack -> shown != StartView.Waiting && screen.cards != null
    is HomeScreen.Offline -> true
    is HomeScreen.Phone -> shown is StartView.Answered
}

// What the app's screen shows. The skeleton stands in for a stored stack until the phone answers,
// never the cards from before, and a phone that keeps quiet past the start's limit leaves the stored
// stack marked as last known; one in range that let the hello time out keeps it so, with a retry.
// With nothing stored, the screen says the phone is being looked for, or is not answering, instead.
// With no phone in range the skeleton stays while the remembered places that open here are read, so
// the screen changes once.
fun homeScreenOf(
    view: StartView,
    cards: List<StackCard>?,
    skeleton: List<WatchLayout>,
    offline: List<StackCard>?,
): HomeScreen {
    val nothingStored = cards?.isEmpty() ?: skeleton.isEmpty()
    return when (view) {
        StartView.Waiting -> if (skeleton.isEmpty()) HomeScreen.Phone(PhoneState.Checking) else HomeScreen.Stack(null)
        StartView.LastKnown -> if (nothingStored) {
            HomeScreen.Phone(PhoneState.Checking)
        } else {
            HomeScreen.Stack(cards, lastKnown = true)
        }
        is StartView.Answered -> answeredScreen(view.state, cards, skeleton, offline, nothingStored)
    }
}

private fun answeredScreen(
    state: PhoneState,
    cards: List<StackCard>?,
    skeleton: List<WatchLayout>,
    offline: List<StackCard>?,
    nothingStored: Boolean,
): HomeScreen = when {
    state is PhoneState.Connected -> HomeScreen.Stack(cards)
    state is PhoneState.AppMissing && !state.certain ->
        if (nothingStored) HomeScreen.Phone(state) else HomeScreen.Stack(cards, lastKnown = true, retry = true)
    state != PhoneState.NotConnected -> HomeScreen.Phone(state)
    offline == null && skeleton.isNotEmpty() -> HomeScreen.Stack(null)
    offline.isNullOrEmpty() -> HomeScreen.Phone(state)
    else -> HomeScreen.Offline(offline)
}
