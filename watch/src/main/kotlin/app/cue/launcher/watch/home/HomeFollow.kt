package app.cue.launcher.watch.home

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import app.cue.launcher.watch.datalayer.PhoneHaStates
import app.cue.launcher.watch.datalayer.PhoneLink
import app.cue.launcher.watch.datalayer.PhoneState
import app.cue.launcher.watch.datalayer.WatchContentStore
import app.cue.launcher.watch.stack.liveRequest
import app.cue.launcher.watch.stack.offlineContent
import app.cue.launcher.watch.stack.stackCards
import app.cue.launcher.watch.stack.traceLiveGlyphs
import app.cue.launcher.watch.stack.traceStackGlyphs
import app.cue.launcher.watch.tap.WatchOpener
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Each start (and each retry, attempt) takes the phone's answer as startPlanOf says.
@Composable
internal fun FollowPhone(
    model: HomeModel,
    phoneLink: PhoneLink,
    store: WatchContentStore,
    entered: StateFlow<Boolean>,
    attempt: Int,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LifecycleStartEffect(phoneLink, attempt) {
        val app = context.applicationContext
        val recent = phoneLink.recentAnswer()
        val plan = startPlanOf(model.view.value, model.takeRestored(), recent)
        if (plan == StartPlan.RESTART) model.restart { store.shapeNow(System.currentTimeMillis()) }
        val publish: (StartView) -> Unit = { next ->
            model.released.value = true
            model.view.value = next
        }
        val job = scope.launch {
            launch { traceStackGlyphs(store, app) }
            launch { followStack(model, store, app) }
            when (plan) {
                StartPlan.KEEP -> model.released.value = true
                StartPlan.REUSE -> StartGate(entered).run(fetch = { checkNotNull(recent) }, apply = { it }, publish)
                StartPlan.RESUME, StartPlan.RESTART -> StartGate(entered).run(
                    fetch = { withContext(Dispatchers.Default) { phoneLink.ask() } },
                    apply = { answer -> withContext(Dispatchers.IO) { phoneLink.take(answer) } },
                    publish,
                )
            }
        }
        onStopOrDispose {
            job.cancel()
            model.released.value = false
        }
    }
}

// The Home Assistant states of the cards on screen, from the phone at node; none while it is null:
// no connected phone, the screen off, or no card that shows one. Like the phone's answer, the states
// are asked for only once the launch animation is over. After a stop or with the screen off, no
// answer from before it shows; the cards wait for the next one. A recreation keeps it.
@Composable
internal fun FollowLive(
    model: HomeModel,
    haStates: PhoneHaStates,
    node: String?,
    entered: StateFlow<Boolean>,
    fastUntil: StateFlow<Long>,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = LocalActivity.current
    LifecycleStartEffect(haStates, node) {
        val job = node?.let {
            scope.launch {
                entered.first { it }
                val asked = combine(model.cards, model.visible) { shownCards, visible ->
                    liveRequest(shownCards.orEmpty().filter { it.scenarioId in visible })
                }
                val read = liveReader(haStates, node, context.applicationContext)
                LiveFollow(SystemClock::elapsedRealtime).follow(read, asked, model.live, fastUntil)
            }
        }
        onStopOrDispose {
            job?.cancel()
            if (activity?.isChangingConfigurations != true) model.live.value = null
        }
    }
}

// The phone at node asked whether its content changed each time the screen comes back on while the
// app stays started (PhoneLink.refresh); the start itself asks as startPlanOf says, so the screen's
// state as the effect starts asks nothing.
@Composable
internal fun FollowScreenOn(phoneLink: PhoneLink, node: String?, screenOn: Boolean) {
    val scope = rememberCoroutineScope()
    val on = rememberUpdatedState(screenOn)
    LifecycleStartEffect(phoneLink, node) {
        val job = node?.let {
            scope.launch {
                snapshotFlow { on.value }.drop(1).filter { it }.collectLatest { phoneLink.refresh(node) }
            }
        }
        onStopOrDispose { job?.cancel() }
    }
}

// The stack as it stands, read only once the start's answer was taken (released): during the launch
// animation the screen keeps what it shows. Only with no phone in range is it read for the remembered
// places that open here.
private suspend fun followStack(model: HomeModel, store: WatchContentStore, app: Context) = coroutineScope {
    model.released.first { it }
    launch { stackCards(store).collect { model.cards.value = it } }
    model.view.map { it == StartView.Answered(PhoneState.NotConnected) }.distinctUntilChanged().collectLatest { away ->
        if (away) {
            stackCards(store) { content -> offlineContent(content) { WatchOpener.opensPlaceHere(app, it) } }
                .collect { model.offline.value = it }
        } else {
            model.offline.value = null
        }
    }
}

private fun liveReader(
    haStates: PhoneHaStates,
    node: String,
    context: Context,
): suspend (List<WatchHaCard>) -> WatchHaReply? = { request ->
    haStates.read(node, request)?.also { traceLiveGlyphs(context, it) }
}
