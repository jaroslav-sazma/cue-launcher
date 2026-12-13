package app.cue.launcher.watch.datalayer

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.concurrent.futures.await
import androidx.core.net.toUri
import androidx.wear.remote.interactions.RemoteActivityHelper
import app.cue.launcher.watch.BuildConfig
import app.cue.launcher.watch.DebugHooks
import app.cue.launcher.wearcontract.HelloReply
import app.cue.launcher.wearcontract.HelloRequest
import app.cue.launcher.wearcontract.PeerCompatibility
import app.cue.launcher.wearcontract.WatchContentRequest
import app.cue.launcher.wearcontract.WearCapabilities
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import app.cue.launcher.wearcontract.WearProtocol
import app.cue.launcher.wearcontract.compatibilityWith
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

sealed interface PhoneState {
    data object Checking : PhoneState

    data object NotConnected : PhoneState

    // certain is false when a phone only let the hello time out: the app screen offers the install,
    // but the widget keeps what it knew.
    data class AppMissing(val nodeId: String, val certain: Boolean = true) : PhoneState

    data class Mismatch(val nodeId: String, val compatibility: PeerCompatibility) : PhoneState

    data class Connected(val nodeId: String) : PhoneState
}

// Every call into Play services catches whatever it throws, ApiException or not: a failing Data
// Layer must leave the phone unknown, never crash the app.
@Suppress("TooGenericExceptionCaught")
@SingleIn(AppScope::class)
@Inject
class PhoneLink(
    private val application: Application,
    private val store: WatchContentStore,
    private val peerStatus: PeerStatusStore,
) {

    // As the app comes to the front: first the content the Data Layer holds from the phone's last put,
    // which came while nothing here ran, then a fresh one from a connected phone that speaks this
    // protocol. Whatever is newer is stored and the widget asked to draw it, as it is when the hello
    // told something new about the phone's app.
    suspend fun refreshContent(state: PhoneState) {
        val learnt = peerStatus.record(statusOf(state))
        val caughtUp = catchUp()
        val fresh = (state as? PhoneState.Connected)?.let { requestContent(it.nodeId) } == true
        if (learnt || caughtUp || fresh) redrawWidget(application)
    }

    // Whether a phone is in range at all, for the widget's render: one query, no hello, so the phone
    // is not woken. Which app it runs the widget takes from what was learnt before. Null when the
    // Data Layer did not answer: that proves no phone gone, so the widget keeps the scenarios.
    suspend fun phoneInRange(): Boolean? = DebugHooks.phoneInRange(application)
        ?: withTimeoutOrNull(REACH_TIMEOUT_MS) {
            try {
                phoneCandidates().isNotEmpty()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Log.w(TAG, "The Data Layer is not available", failure)
                null
            }
        }

    // After the phone refused a tap as made on content it has changed since: the content anew from a
    // phone in range, and the widget asked to draw it.
    suspend fun refreshAfterTap() {
        val node = withTimeoutOrNull(REACH_TIMEOUT_MS) {
            try {
                phoneCandidates().firstOrNull()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Log.i(TAG, "No phone to refresh from: ${failure.javaClass.simpleName}")
                null
            }
        } ?: return
        if (requestContent(node.id)) redrawWidget(application)
    }

    private fun statusOf(state: PhoneState): PeerStatus = when (state) {
        is PhoneState.Connected -> PeerStatus.READY
        is PhoneState.AppMissing -> if (state.certain) PeerStatus.APP_MISSING else PeerStatus.UNKNOWN
        is PhoneState.Mismatch -> peerStatusOf(state.compatibility)
        PhoneState.Checking, PhoneState.NotConnected -> PeerStatus.UNKNOWN
    }

    private suspend fun catchUp(): Boolean = try {
        val uri = Uri.Builder().scheme(WEAR_SCHEME).path(WearPaths.CONTENT).build()
        val items = Wearable.getDataClient(application).getDataItems(uri).await()
        try {
            items.mapNotNull { it.data }.map { store.store(it) }.any { it }
        } finally {
            items.release()
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        Log.w(TAG, "The stored content could not be read", failure)
        false
    }

    private suspend fun requestContent(nodeId: String): Boolean = withTimeoutOrNull(CONTENT_TIMEOUT_MS) {
        try {
            val request = WearCodec.encode(WatchContentRequest.serializer(), WatchContentRequest())
            val bytes = Wearable.getMessageClient(application)
                .sendRequest(nodeId, WearPaths.CONTENT_REQUEST, request)
                .await()
            store.store(bytes)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Log.i(TAG, "No content from the phone: ${failure.javaClass.simpleName}")
            false
        }
    } ?: false

    // Capabilities first, then every connected node: on the emulator pair capabilities never
    // resolve, and only a hello answered proves Cue: is installed on the phone anyway.
    suspend fun probe(): PhoneState = try {
        if (DebugHooks.phoneInRange(application) == true) return PhoneState.Connected(DEBUG_NODE)
        val phones = phoneCandidates()
        val hellos = phones.map { node -> node to hello(node) }
        val answered = hellos.mapNotNull { (node, hello) -> (hello as? Hello.Answered)?.let { node to it.reply } }
        val compatible = answered.firstOrNull { (_, reply) ->
            compatibilityWith(reply.protocolVersion) == PeerCompatibility.COMPATIBLE
        }
        when {
            compatible != null -> PhoneState.Connected(compatible.first.id)
            answered.isNotEmpty() -> answered.first().let { (node, reply) ->
                PhoneState.Mismatch(node.id, compatibilityWith(reply.protocolVersion))
            }
            phones.isNotEmpty() -> PhoneState.AppMissing(
                nodeId = phones.first().id,
                certain = hellos.none { (_, hello) -> hello == Hello.TimedOut },
            )
            else -> PhoneState.NotConnected
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        Log.w(TAG, "The Data Layer is not available", failure)
        PhoneState.NotConnected
    }

    suspend fun openStoreOnPhone(nodeId: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, WearProtocol.STORE_URI.toUri())
            .addCategory(Intent.CATEGORY_BROWSABLE)
        // A request nobody answers would leave the future waiting forever.
        return withTimeoutOrNull(REMOTE_TIMEOUT_MS) {
            try {
                RemoteActivityHelper(application).startRemoteActivity(intent, nodeId).await()
                true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Log.w(TAG, "The phone did not open the Play Store", failure)
                false
            }
        } ?: false
    }

    // Nearby first. Throws whatever Play services throws.
    internal suspend fun phoneCandidates(): List<Node> {
        val capable = Wearable.getCapabilityClient(application)
            .getCapability(WearCapabilities.PHONE, CapabilityClient.FILTER_REACHABLE)
            .await()
            .nodes
        val nodes = capable.ifEmpty { Wearable.getNodeClient(application).connectedNodes.await() }
        return nodes.sortedByDescending { it.isNearby }
    }

    private suspend fun hello(node: Node): Hello = withTimeoutOrNull(HELLO_TIMEOUT_MS) {
        val request = HelloRequest(versionCode = BuildConfig.VERSION_CODE.toLong())
        try {
            val bytes = Wearable.getMessageClient(application)
                .sendRequest(node.id, WearPaths.HELLO, WearCodec.encode(HelloRequest.serializer(), request))
                .await()
            WearCodec.decode(HelloReply.serializer(), bytes)?.let(Hello::Answered) ?: Hello.Refused
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Log.i(TAG, "No hello from ${node.displayName}: ${failure.javaClass.simpleName}")
            Hello.Refused
        }
    } ?: Hello.TimedOut.also { Log.i(TAG, "No hello from ${node.displayName} in time") }

    private sealed interface Hello {
        data class Answered(val reply: HelloReply) : Hello

        data object Refused : Hello

        data object TimedOut : Hello
    }

    private companion object {
        const val TAG = "CueWatchLink"
        const val HELLO_TIMEOUT_MS = 5_000L
        const val REMOTE_TIMEOUT_MS = 10_000L
        const val CONTENT_TIMEOUT_MS = 10_000L
        const val REACH_TIMEOUT_MS = 2_000L
        const val DEBUG_NODE = "debug"
        const val WEAR_SCHEME = "wear"
    }
}
