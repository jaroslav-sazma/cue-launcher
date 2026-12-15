package app.cue.launcher.watch.datalayer

import app.cue.launcher.watch.BuildConfig
import app.cue.launcher.watch.WatchApplication
import app.cue.launcher.watch.widget.drawnPhoneAway
import app.cue.launcher.wearcontract.HelloRequest
import app.cue.launcher.wearcontract.WearCapabilities
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import app.cue.launcher.wearcontract.compatibilityWith
import app.cue.launcher.wearcontract.helloReply
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

// Bound by Google Play services only for a request, a DataItem or a capability change the manifest
// lists, and unbound about 1.5 s later: each is one short step that reads only what it answers,
// stores or redraws.
class WatchListenerService : WearableListenerService() {

    private val graph get() = (application as WatchApplication).graph

    // The hello's redraw runs after the answer has gone, in what is left of the binding; it ends with
    // the service at the latest.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // The phone's hello says which version of Cue: it runs; a change of that redraws the widget.
    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        val hello = request.takeIf { path == WearPaths.HELLO }
            ?.let { WearCodec.decode(HelloRequest.serializer(), it) }
            ?: return null
        if (graph.peerStatus.record(peerStatusOf(compatibilityWith(hello.protocolVersion)))) {
            scope.launch { withTimeoutOrNull(STEP_BUDGET_MS) { redrawWidget(this@WatchListenerService) } }
        }
        return Tasks.forResult(helloReply(BuildConfig.VERSION_CODE.toLong()))
    }

    // On the service's own thread, which Play services keeps bound until this returns: the content is
    // stored and the widget asked to draw it before the process may go.
    // A deletion is the phone's removal of the watch, and clears what is stored.
    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val changes = dataEvents.mapNotNull { contentChangeOf(it.type, it.dataItem.uri.path) { it.dataItem.data } }
        if (changes.isEmpty()) return
        val store = graph.contentStore
        runBlocking {
            withTimeoutOrNull(STEP_BUDGET_MS) {
                applyContentChanges(changes, store::store, store::clear) { redrawWidget(this@WatchListenerService) }
            }
        }
    }

    // The phone came into range or left it: the widget's renders take that from here (PhoneLink), and
    // the widget swaps its scenarios for the notice, or back, only when that is not what it drew.
    // Capabilities do not resolve between the emulators, so this is seen on real devices only.
    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        if (capabilityInfo.name != WearCapabilities.PHONE) return
        val away = capabilityInfo.nodes.isEmpty()
        graph.phoneLink.reached(!away)
        if (drawnPhoneAway(this) == away) return
        runBlocking { withTimeoutOrNull(STEP_BUDGET_MS) { redrawWidget(this@WatchListenerService) } }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val STEP_BUDGET_MS = 8_000L
    }
}

internal sealed interface ContentChange {
    class Put(val bytes: ByteArray) : ContentChange

    data object Deleted : ContentChange
}

internal fun contentChangeOf(type: Int, path: String?, data: () -> ByteArray?): ContentChange? = when {
    path != WearPaths.CONTENT -> null
    type == DataEvent.TYPE_DELETED -> ContentChange.Deleted
    type == DataEvent.TYPE_CHANGED -> data()?.let(ContentChange::Put)
    else -> null
}

internal suspend fun applyContentChanges(
    changes: List<ContentChange>,
    store: suspend (ByteArray) -> Boolean,
    clear: suspend () -> Boolean,
    redraw: suspend () -> Unit,
) {
    val changed = changes.map { change ->
        when (change) {
            ContentChange.Deleted -> clear()
            is ContentChange.Put -> store(change.bytes)
        }
    }.any { it }
    if (changed) redraw()
}
