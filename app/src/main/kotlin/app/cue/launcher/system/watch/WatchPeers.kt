package app.cue.launcher.system.watch

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.concurrent.futures.await
import androidx.core.net.toUri
import androidx.wear.remote.interactions.RemoteActivityHelper
import app.cue.launcher.BuildConfig
import app.cue.launcher.wearcontract.HelloReply
import app.cue.launcher.wearcontract.HelloRequest
import app.cue.launcher.wearcontract.PeerCompatibility
import app.cue.launcher.wearcontract.WearCapabilities
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import app.cue.launcher.wearcontract.WearProtocol
import app.cue.launcher.wearcontract.compatibilityWith
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

sealed interface WatchStatus {
    data object NoPlayServices : WatchStatus

    data object NoWatch : WatchStatus

    data class Connected(val watches: List<Watch>) : WatchStatus
}

data class Watch(val nodeId: String, val name: String, val app: WatchApp)

sealed interface WatchApp {
    data object Missing : WatchApp

    data object Installed : WatchApp

    data class Mismatch(val compatibility: PeerCompatibility) : WatchApp
}

// Asked by the Watch settings screen while it is shown, and by the watch's mirror to know whether to
// arm its wakes; nothing here registers with the system. Every call into Play services catches
// whatever it throws, ApiException or not: a failing Data Layer must leave the watch unknown, never
// take the home screen's process down with it.
@Suppress("TooGenericExceptionCaught")
class WatchPeers(context: Context) {

    private val context = context.applicationContext

    suspend fun status(): WatchStatus {
        val availability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        if (availability != ConnectionResult.SUCCESS) return WatchStatus.NoPlayServices
        return try {
            val nodes = watchNodes()
            if (nodes.isEmpty()) {
                WatchStatus.NoWatch
            } else {
                val watches = coroutineScope {
                    nodes.map { node -> async { Watch(node.id, node.displayName, appOn(node)) } }.awaitAll()
                }
                WatchStatus.Connected(watches)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            // Without the Wear OS app or a paired watch the Wearable API itself is unavailable.
            Log.i(TAG, "The Data Layer is not available: ${failure.javaClass.simpleName}")
            WatchStatus.NoWatch
        }
    }

    // Whether a reachable node runs Cue: with a protocol this phone speaks. The capability first, a
    // lookup Play services answers locally; on the emulator pair it never resolves, so then every
    // connected node is asked its hello. null whenever it cannot be told — a timeout, a failure,
    // no Play services — which must leave the wakes as they are, never read as a watch gone.
    suspend fun cueWatchReachable(): Boolean? {
        val availability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        val capable = if (availability != ConnectionResult.SUCCESS) {
            null
        } else {
            quick {
                Wearable.getCapabilityClient(context)
                    .getCapability(WearCapabilities.WATCH, CapabilityClient.FILTER_REACHABLE)
                    .await()
                    .nodes
            }
        }
        return when {
            availability != ConnectionResult.SUCCESS -> null
            !capable.isNullOrEmpty() -> true
            else -> helloAround()
        }
    }

    private suspend fun helloAround(): Boolean? {
        val connected = quick { Wearable.getNodeClient(context).connectedNodes.await() } ?: return null
        val replies = coroutineScope {
            connected.map { node -> async { quick { hello(node, rethrow = true) } } }.awaitAll()
        }
        return reachabilityOf(connected.size, replies.map { reply -> reply?.protocolVersion?.let(::compatibilityWith) })
    }

    private suspend fun <T> quick(call: suspend () -> T): T? = withTimeoutOrNull(QUICK_TIMEOUT_MS) {
        try {
            call()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Log.i(TAG, "The Data Layer did not answer: ${failure.javaClass.simpleName}")
            null
        }
    }

    // From a phone the request is a broadcast to the watch's companion app, and a companion with no
    // receiver for it (the Pixel Watch app) never answers: the future would wait forever. False
    // sends the user to the phone's Play Store instead, which installs on a watch too.
    suspend fun openStoreOnWatch(nodeId: String): Boolean {
        if (!companionTakesRemoteIntents(nodeId)) return false
        val intent = Intent(Intent.ACTION_VIEW, WearProtocol.STORE_URI.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        return withTimeoutOrNull(REMOTE_TIMEOUT_MS) {
            try {
                RemoteActivityHelper(context).startRemoteActivity(intent, nodeId).await()
                true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Log.w(TAG, "The watch did not open the Play Store: ${failure.javaClass.simpleName}")
                false
            }
        } ?: false
    }

    private suspend fun companionTakesRemoteIntents(nodeId: String): Boolean {
        val companion = try {
            Wearable.getNodeClient(context).getCompanionPackageForNode(nodeId).await()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Log.i(TAG, "No companion app for the watch: ${failure.javaClass.simpleName}")
            null
        }
        val probe = Intent(RemoteActivityHelper.ACTION_REMOTE_INTENT).setPackage(companion)
        return companion != null && context.packageManager.queryBroadcastReceivers(probe, 0).isNotEmpty()
    }

    // NEW_TASK for the reason openWebPage gives: the launcher's task is the home task.
    fun openStoreOnPhone(activity: Context): Boolean = try {
        activity.startActivity(
            Intent(Intent.ACTION_VIEW, WearProtocol.STORE_URI.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (missing: ActivityNotFoundException) {
        Log.w(TAG, "No Play Store on this phone (${missing.javaClass.simpleName})")
        false
    }

    // Capabilities alone are not enough: on the emulator pair they never resolve, so every
    // connected node is asked, and only a hello answered says Cue: is installed there.
    private suspend fun watchNodes(): List<Node> {
        val connected = Wearable.getNodeClient(context).connectedNodes.await()
        val capable = Wearable.getCapabilityClient(context)
            .getCapability(WearCapabilities.WATCH, CapabilityClient.FILTER_REACHABLE)
            .await()
            .nodes
        return (connected + capable).distinctBy { it.id }
    }

    private suspend fun appOn(node: Node): WatchApp {
        val reply = hello(node) ?: return WatchApp.Missing
        return when (val compatibility = compatibilityWith(reply.protocolVersion)) {
            PeerCompatibility.COMPATIBLE -> WatchApp.Installed
            else -> WatchApp.Mismatch(compatibility)
        }
    }

    // rethrow leaves a failure to the caller, which tells it from an answer.
    private suspend fun hello(node: Node, rethrow: Boolean = false): HelloReply? = withTimeoutOrNull(HELLO_TIMEOUT_MS) {
        val request = HelloRequest(versionCode = BuildConfig.VERSION_CODE.toLong())
        try {
            val bytes = Wearable.getMessageClient(context)
                .sendRequest(node.id, WearPaths.HELLO, WearCodec.encode(HelloRequest.serializer(), request))
                .await()
            WearCodec.decode(HelloReply.serializer(), bytes)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (rethrow) throw failure
            Log.i(TAG, "No hello from ${node.displayName}: ${failure.javaClass.simpleName}")
            null
        }
    }

    private companion object {
        const val TAG = "CueWatchPeers"
        const val HELLO_TIMEOUT_MS = 5_000L

        // Within the budget of a broadcast's step, which also measures and puts.
        const val QUICK_TIMEOUT_MS = 2_000L
        const val REMOTE_TIMEOUT_MS = 10_000L
    }
}

// replies holds each connected node's answer, null for one that gave none in time.
internal fun reachabilityOf(connected: Int, replies: List<PeerCompatibility?>): Boolean? = when {
    connected == 0 -> false
    PeerCompatibility.COMPATIBLE in replies -> true
    null in replies -> null
    else -> false
}
