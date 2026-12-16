package app.cue.launcher.watch.datalayer

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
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
import app.cue.launcher.wearcontract.answersUnchanged
import app.cue.launcher.wearcontract.compatibilityWith
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

sealed interface PhoneState {
    data object Checking : PhoneState

    data object NotConnected : PhoneState

    // certain is false when a phone only let the hello time out: it may run Cue: and be slow or
    // asleep, so the app's screen says the phone is not answering and offers to try again, and the
    // widget keeps what it knew. The install is offered only to a phone that refused the hello.
    data class AppMissing(val nodeId: String, val certain: Boolean = true) : PhoneState

    data class Mismatch(val nodeId: String, val compatibility: PeerCompatibility) : PhoneState

    data class Connected(val nodeId: String) : PhoneState
}

class PhoneAnswer(val state: PhoneState, val contents: List<ByteArray>)

// Every call into Play services catches whatever it throws, ApiException or not: a failing Data
// Layer must leave the phone unknown, never crash the app.
@Suppress("TooGenericExceptionCaught", "TooManyFunctions")
@SingleIn(AppScope::class)
@Inject
class PhoneLink(
    private val application: Application,
    private val store: WatchContentStore,
    private val peerStatus: PeerStatusStore,
) {

    @Volatile
    private var connected: Pair<PhoneState.Connected, Long>? = null

    @Volatile
    private var phone: String? = null

    @Volatile
    private var reach: Boolean? = null

    // As the app comes to the front: the phone's state, then the content the Data Layer holds from
    // the phone's last put, which came while nothing here ran, and a fresh one from a connected phone
    // that speaks this protocol. Nothing is stored yet: the app's screen takes it (take) only once the
    // launch animation is over (StartGate). The request names the content the store will hold once
    // the caught-up one is taken, and a phone that still shows the same answers only that it does.
    suspend fun ask(): PhoneAnswer = coroutineScope {
        val caughtUp = async { caughtUp() }
        val state = probe()
        val fresh = (state as? PhoneState.Connected)?.let { connected ->
            contentOf(connected.nodeId, store.heldShownHash(caughtUp.await(), System.currentTimeMillis()))
        }
        PhoneAnswer(state, caughtUp.await() + listOfNotNull(fresh))
    }

    // Whatever is newer is stored and the widget asked to draw it when what it draws changed, as it is
    // when the hello told something new about the phone's app; a content that shows the same as the
    // stored one does neither (WatchContentStore).
    suspend fun take(answer: PhoneAnswer): PhoneState {
        val state = answer.state
        connected = (state as? PhoneState.Connected)?.let { it to SystemClock.elapsedRealtime() }
        phone = (state as? PhoneState.Connected)?.nodeId?.takeIf { it != DEBUG_NODE }
        val learnt = peerStatus.record(statusOf(state))
        var changed = false
        answer.contents.forEach { changed = store.store(it) || changed }
        if (learnt || changed) redrawWidget(application)
        return state
    }

    // The screen came back on while the app stayed started (ScreenOn): the phone puts a change it
    // thinks the widget would not draw without urgency, so a card's text may have changed meanwhile.
    // One content request naming the stored content, nearly always answered that it is still the
    // phone's; a changed one is stored at once, as no launch animation runs, and the list follows it.
    suspend fun refresh(nodeId: String) {
        val content = contentOf(nodeId, store.heldShownHash(emptyList(), System.currentTimeMillis())) ?: return
        if (store.store(content)) redrawWidget(application)
    }

    // A connected phone's answer taken less than RECENT_MILLIS ago, which a start takes as current and
    // asks nothing anew: the app came back from its own place screen or a moment away. The content
    // the phone put meanwhile is stored by the listener as it comes.
    fun recentAnswer(): PhoneState.Connected? = connected?.let { (state, at) ->
        state.takeIf { SystemClock.elapsedRealtime() - at in 0 until RECENT_MILLIS }
    }

    // The phone the last answer came from, which a tap asks first (PhoneTaps), until a request to it
    // fails.
    internal fun rememberedPhone(): String? = phone

    internal fun forgetPhone(nodeId: String) {
        if (phone == nodeId) phone = null
    }

    // The phone's capability came or went (WatchListenerService): what the widget's next render takes.
    fun reached(inRange: Boolean) {
        reach = inRange
        if (!inRange) phone = null
    }

    // Whether a phone is in range at all, for the widget's render: what the capability last said, or
    // with nothing heard since the process started one query, no hello, so the phone is not woken.
    // Which app it runs the widget takes from what was learnt before. Null when the Data Layer did
    // not answer: that proves no phone gone, so the widget keeps the scenarios.
    suspend fun phoneInRange(): Boolean? = DebugHooks.phoneInRange(application)
        ?: reach
        ?: withTimeoutOrNull(REACH_TIMEOUT_MS) {
            try {
                phoneCandidates().isNotEmpty().also { reach = it }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Log.w(TAG, "The Data Layer is not available: ${failure.javaClass.simpleName}")
                null
            }
        }

    // After the phone refused a tap as made on content it has changed since: the content anew from a
    // phone in range, and the widget asked to draw it.
    suspend fun refreshAfterTap() {
        val node = phone ?: withTimeoutOrNull(REACH_TIMEOUT_MS) {
            try {
                phoneCandidates().firstOrNull()?.id
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Log.i(TAG, "No phone to refresh from: ${failure.javaClass.simpleName}")
                null
            }
        } ?: return
        val content = contentOf(node) ?: return
        if (store.store(content)) redrawWidget(application)
    }

    private suspend fun caughtUp(): List<ByteArray> = try {
        val uri = Uri.Builder().scheme(WEAR_SCHEME).path(WearPaths.CONTENT).build()
        val items = Wearable.getDataClient(application).getDataItems(uri).await()
        try {
            items.mapNotNull { it.data }
        } finally {
            items.release()
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        Log.w(TAG, "The stored content could not be read: ${failure.javaClass.simpleName}")
        emptyList()
    }

    // Null as well when the phone answered that the content named (shown) is still its own.
    private suspend fun contentOf(nodeId: String, shown: String? = null): ByteArray? {
        val request = WearCodec.encode(WatchContentRequest.serializer(), WatchContentRequest(shown = shown))
        val answer = withTimeoutOrNull(CONTENT_TIMEOUT_MS) {
            try {
                application.sendRequest(nodeId, WearPaths.CONTENT_REQUEST, request)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Log.i(TAG, "No content from the phone: ${failure.javaClass.simpleName}")
                null
            }
        }
        val unchanged = answer != null && answersUnchanged(answer, shown)
        if (unchanged) Log.i(TAG, "Content unchanged on the phone")
        return answer.takeUnless { unchanged }
    }

    // Capabilities first, then every connected node: on the emulator pair capabilities never
    // resolve, and only a hello answered proves Cue: is installed on the phone anyway.
    suspend fun probe(): PhoneState = try {
        if (DebugHooks.phoneInRange(application) == true) return PhoneState.Connected(DEBUG_NODE)
        val phones = phoneCandidates()
        reach = phones.isNotEmpty()
        val hellos = coroutineScope { phones.map { node -> async { node to hello(node) } }.awaitAll() }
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
        Log.w(TAG, "The Data Layer is not available: ${failure.javaClass.simpleName}")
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
                Log.w(TAG, "The phone did not open the Play Store: ${failure.javaClass.simpleName}")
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
            .ifEmpty { DebugHooks.phoneNodes(application) }
        return nodes.sortedByDescending { it.isNearby }
    }

    private suspend fun hello(node: Node): Hello = withTimeoutOrNull(HELLO_TIMEOUT_MS) {
        val request = HelloRequest(versionCode = BuildConfig.VERSION_CODE.toLong())
        try {
            val hello = WearCodec.encode(HelloRequest.serializer(), request)
            val bytes = application.sendRequest(node.id, WearPaths.HELLO, hello)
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
        const val RECENT_MILLIS = 60_000L
        const val DEBUG_NODE = "debug"
        const val WEAR_SCHEME = "wear"
    }
}

private fun statusOf(state: PhoneState): PeerStatus = when (state) {
    is PhoneState.Connected -> PeerStatus.READY
    is PhoneState.AppMissing -> if (state.certain) PeerStatus.APP_MISSING else PeerStatus.UNKNOWN
    is PhoneState.Mismatch -> peerStatusOf(state.compatibility)
    PhoneState.Checking, PhoneState.NotConnected -> PeerStatus.UNKNOWN
}

// A benchmark build's made-up phone answers in place of the Data Layer (DebugHooks).
private suspend fun Application.sendRequest(nodeId: String, path: String, payload: ByteArray): ByteArray =
    DebugHooks.phoneAnswer(this, path, payload)
        ?: Wearable.getMessageClient(this).sendRequest(nodeId, path, payload).await()
