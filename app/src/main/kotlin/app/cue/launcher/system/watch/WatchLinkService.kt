package app.cue.launcher.system.watch

import app.cue.launcher.BuildConfig
import app.cue.launcher.CueApplication
import app.cue.launcher.wearcontract.HelloRequest
import app.cue.launcher.wearcontract.PeerCompatibility
import app.cue.launcher.wearcontract.WatchContentRequest
import app.cue.launcher.wearcontract.WatchHaReply
import app.cue.launcher.wearcontract.WatchHaRequest
import app.cue.launcher.wearcontract.WatchOpenReply
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import app.cue.launcher.wearcontract.WatchTapReply
import app.cue.launcher.wearcontract.WatchTapResult
import app.cue.launcher.wearcontract.WearCapabilities
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import app.cue.launcher.wearcontract.answerHello
import app.cue.launcher.wearcontract.compatibilityWith
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

// Bound by Google Play services only when a paired watch sends a request on a path the manifest
// lists, or when the watch app's capability comes or goes, and unbound about 1.5 s later; a phone
// without a watch never wakes for it. Each is one short step, done before the callback returns or
// before the task it returns completes, so nothing of it outlives the binding: a hello marks the
// watch seen and arms the wakes its scenarios need, a content request arms them too and is answered
// with a freshly measured content, or that it is the one the watch holds, a tap runs the item it
// names and answers with the result, a place the watch read is saved for the item that remembers
// it, a request for a link answers with a token, a request for Home Assistant states reads them
// once, a capability arms or disarms the wakes. The callbacks come on the service's own thread,
// never the main one, which Bluetooth's measurement needs free.
class WatchLinkService : WearableListenerService() {

    private val graph get() = (applicationContext as? CueApplication)?.graph

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? = when (path) {
        WearPaths.HELLO -> answerHello(request, BuildConfig.VERSION_CODE.toLong())
            ?.also { helloFrom(request) }
            ?.let(Tasks::forResult)

        WearPaths.CONTENT_REQUEST -> content(request)

        WearPaths.TAP -> tap(request)

        WearPaths.OPEN_TOKEN -> openToken(request)

        WearPaths.PLACE -> place(request)

        WearPaths.HA_STATES -> haStates(request)

        else -> null
    }

    // Answered before the callback returns, within the few seconds the watch waits, with what a slow
    // Home Assistant has not read yet left without a state (WatchHaStates); only that read outlives
    // the answer, a few seconds at most. A request past the phone's pace is answered with nothing.
    private fun haStates(request: ByteArray): Task<ByteArray>? {
        val ask = WearCodec.decode(WatchHaRequest.serializer(), request)
            ?.takeIf { compatibilityWith(it.protocolVersion) == PeerCompatibility.COMPATIBLE }
        val states = graph?.watchHaStates
        val reply = if (ask != null && states != null) {
            runBlocking { withTimeoutOrNull(HA_STATES_BUDGET_MS) { states.answer(ask) } }
        } else {
            null
        }
        return reply?.let { Tasks.forResult(WearCodec.encode(WatchHaReply.serializer(), it)) }
    }

    // Run here and answered before the callback returns; never queued, so a phone that is not there
    // runs nothing later. Past the budget the action may still have run, and the watch says so.
    private fun tap(request: ByteArray): Task<ByteArray>? = tapsFor(request)?.let { (taps, tap) ->
        val result = runBlocking { withTimeoutOrNull(TAP_BUDGET_MS) { taps.tap(tap) } } ?: WatchTapResult.TIMEOUT
        Tasks.forResult(WearCodec.encode(WatchTapReply.serializer(), WatchTapReply(result = result)))
    }

    // As a tap: the place is saved, and the item's other actions run, before the callback returns.
    private fun place(request: ByteArray): Task<ByteArray>? {
        val place = WearCodec.decode(WatchPlaceRequest.serializer(), request)
            ?.takeIf { compatibilityWith(it.protocolVersion) == PeerCompatibility.COMPATIBLE }
        val taps = graph?.watchTaps
        if (place == null || taps == null) return null
        val result = runBlocking { withTimeoutOrNull(TAP_BUDGET_MS) { taps.place(place) } } ?: WatchTapResult.TIMEOUT
        return Tasks.forResult(WearCodec.encode(WatchTapReply.serializer(), WatchTapReply(result = result)))
    }

    private fun openToken(request: ByteArray): Task<ByteArray>? = tapsFor(request)?.let { (taps, tap) ->
        val reply = runBlocking { withTimeoutOrNull(STEP_BUDGET_MS) { taps.openToken(tap) } }
            ?: WatchOpenReply(result = WatchTapResult.FAILED)
        Tasks.forResult(WearCodec.encode(WatchOpenReply.serializer(), reply))
    }

    // Null for a payload that is not a tap of this protocol, which leaves the request to fail.
    private fun tapsFor(request: ByteArray): Pair<WatchTaps, WatchTap>? {
        val tap = WearCodec.decode(WatchTap.serializer(), request)
            ?.takeIf { compatibilityWith(it.protocolVersion) == PeerCompatibility.COMPATIBLE }
        val taps = graph?.watchTaps
        return if (tap == null || taps == null) null else taps to tap
    }

    // The emulator never delivers it, as capabilities do not sync there; a hello arms the wakes too.
    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        if (capabilityInfo.name != WearCapabilities.WATCH) return
        val graph = graph ?: return
        val reachable = capabilityInfo.nodes.isNotEmpty()
        runBlocking { withTimeoutOrNull(STEP_BUDGET_MS) { graph.watchMirror.watchReachable(reachable) } }
    }

    // Arming is quick and the answer waits for it; the content follows with the watch's request.
    private fun helloFrom(request: ByteArray) {
        val graph = graph ?: return
        val version = WearCodec.decode(HelloRequest.serializer(), request)?.protocolVersion ?: return
        val compatible = compatibilityWith(version) == PeerCompatibility.COMPATIBLE
        runBlocking { withTimeoutOrNull(HELLO_BUDGET_MS) { graph.watchMirror.watchHello(compatible) } }
    }

    // A payload that is no request of this protocol is answered with the content, as before the
    // request carried anything.
    private fun content(request: ByteArray): Task<ByteArray>? {
        val graph = graph ?: return null
        val ask = WearCodec.decode(WatchContentRequest.serializer(), request)
        val answer = TaskCompletionSource<ByteArray>()
        graph.processScope.launch {
            try {
                val content = withTimeoutOrNull(STEP_BUDGET_MS) { graph.watchMirror.answerRequest(ask) }
                if (content != null) answer.trySetResult(content)
            } finally {
                answer.trySetException(IllegalStateException("No content within $STEP_BUDGET_MS ms"))
            }
        }
        return answer.task
    }

    private companion object {
        const val STEP_BUDGET_MS = 8_000L
        // Inside the watch's own wait for the answer.
        const val TAP_BUDGET_MS = 7_000L
        const val HELLO_BUDGET_MS = 2_000L

        // Inside the watch's own wait of three seconds.
        const val HA_STATES_BUDGET_MS = 2_500L
    }
}
