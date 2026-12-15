package app.cue.launcher.watch.datalayer

import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.concurrent.futures.await
import androidx.core.net.toUri
import androidx.wear.remote.interactions.RemoteActivityHelper
import app.cue.launcher.wearcontract.WatchOpenLink
import app.cue.launcher.wearcontract.WatchOpenReply
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import app.cue.launcher.wearcontract.WatchTapReply
import app.cue.launcher.wearcontract.WatchTapResult
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import com.google.android.gms.wearable.Wearable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

sealed interface TapResult {
    data object Done : TapResult

    // The phone wants its screen for the item, or the wearer's confirmation first: the content the
    // tap was made on is older than the phone's scenario.
    data object NeedsScreen : TapResult

    data object NeedsConfirmation : TapResult

    data class Failed(val reason: TapFailure) : TapResult
}

enum class TapFailure {
    PHONE_AWAY,
    UNAVAILABLE,
    STALE,
    OPEN_PHONE,
    HA_NOT_CONFIGURED,
    HA_UNREACHABLE,
    HA_REJECTED,
    HA_TIMEOUT,
    MAC_NOT_PAIRED,
    MAC_UNREACHABLE,
    LOCATION_OFF,
    PLACE_NOT_FOUND,
    PLACE_NOT_AWAITED,

    // Remembering the place on the watch: its location access refused, its location off, no fix, a
    // fix too rough to find the car by.
    LOCATION_DENIED,
    WATCH_LOCATION_OFF,
    WATCH_PLACE_NOT_FOUND,
    WATCH_PLACE_IMPRECISE,
    TARGET_MISSING,
    TIMEOUT,
    NO_SCREEN_LOCK,
    FAILED,
}

// What a tap needs of the Data Layer. Each call throws whatever Play services throws.
internal interface TapChannel {

    // The phone to ask: the one the app last found connected, unless fresh, otherwise the Data
    // Layer's, nearby first; null when none is connected.
    suspend fun phoneNode(fresh: Boolean): String?

    // A request to the phone failed: the next lookup asks the Data Layer.
    fun forget(nodeId: String)

    suspend fun request(nodeId: String, path: String, payload: ByteArray): ByteArray

    // A BROWSABLE VIEW of the link, started on the phone by its Wear OS app.
    suspend fun openOnPhone(nodeId: String, uri: String)
}

internal class TapTimeouts(
    // Past the phone's own budget for the step; the phone's lookup counts in it.
    val tap: Long = 8_000L,
    val token: Long = 6_000L,
    val remote: Long = 6_000L,
)

// A tap goes to the phone at once or not at all: nothing is queued for a phone out of range, which
// would run the action whenever it came back.
@Suppress("TooGenericExceptionCaught")
@SingleIn(AppScope::class)
class PhoneTaps internal constructor(
    private val channel: TapChannel,
    private val packageName: String,
    private val timeouts: TapTimeouts = TapTimeouts(),
    private val log: (String) -> Unit = { Log.i(TAG, it) },
) {

    @Inject
    constructor(application: Application, link: PhoneLink) : this(
        WearTapChannel(application, link),
        application.packageName,
    )

    suspend fun run(tap: WatchTap): TapResult = replied(ask(WearPaths.TAP, encoded(tap), timeouts.tap))

    // The place the watch read for an item that remembers it, or without a fix the question whether
    // the phone would take one now; within the same budget as a tap.
    suspend fun place(request: WatchPlaceRequest): TapResult =
        replied(ask(WearPaths.PLACE, WearCodec.encode(WatchPlaceRequest.serializer(), request), timeouts.tap))

    private fun replied(answer: Answer): TapResult = when (answer) {
        Answer.Away -> TapResult.Failed(TapFailure.PHONE_AWAY)
        Answer.Late -> TapResult.Failed(TapFailure.TIMEOUT)
        is Answer.Bytes -> tapResultOf(WearCodec.decode(WatchTapReply.serializer(), answer.bytes)?.result)
    }

    private fun encoded(tap: WatchTap): ByteArray = WearCodec.encode(WatchTap.serializer(), tap)

    // The phone hands out a single-use link for the item, which its Wear OS app then opens there,
    // waking the screen.
    suspend fun openOnPhone(tap: WatchTap): TapResult {
        val answer = ask(WearPaths.OPEN_TOKEN, encoded(tap), timeouts.token)
        val bytes = answer as? Answer.Bytes
        val reply = bytes?.let { WearCodec.decode(WatchOpenReply.serializer(), it.bytes) }
        val token = reply?.token?.takeIf { reply.result == WatchTapResult.OK }
        return when {
            answer == Answer.Away -> TapResult.Failed(TapFailure.PHONE_AWAY)
            bytes == null || token == null -> tapResultOf(reply?.result?.takeIf { it != WatchTapResult.OK })
            startOnPhone(bytes.nodeId, token) -> TapResult.Done
            else -> TapResult.Failed(TapFailure.FAILED)
        }
    }

    // A request nobody answers would leave the future waiting forever.
    private suspend fun startOnPhone(nodeId: String, token: String): Boolean = withTimeoutOrNull(timeouts.remote) {
        try {
            channel.openOnPhone(nodeId, WatchOpenLink.uri(packageName, token))
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            log("The phone did not open the item: ${failure.javaClass.simpleName}")
            false
        }
    } ?: false

    // The lookup of the phone counts in the timeout too. Late only while a request is out: before
    // that, and after one the phone did not take, nothing can have run. A request the remembered
    // phone does not take goes once more to the one the Data Layer names, if that is another.
    private suspend fun ask(path: String, request: ByteArray, timeoutMs: Long): Answer {
        var sent = false
        return withTimeoutOrNull(timeoutMs) {
            suspend fun send(node: String): Answer.Bytes? {
                sent = true
                return attempt(node, path, request).also { sent = false }
            }
            val node = lookup(fresh = false) ?: return@withTimeoutOrNull Answer.Away
            send(node) ?: run {
                channel.forget(node)
                lookup(fresh = true)?.takeIf { it != node }?.let { send(it) }
            } ?: Answer.Away
        } ?: if (sent) Answer.Late else Answer.Away
    }

    private suspend fun lookup(fresh: Boolean): String? = try {
        channel.phoneNode(fresh)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        log("No phone for the tap: ${failure.javaClass.simpleName}")
        null
    }

    private suspend fun attempt(node: String, path: String, request: ByteArray): Answer.Bytes? = try {
        Answer.Bytes(node, channel.request(node, path, request))
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        log("The phone did not take the tap: ${failure.javaClass.simpleName}")
        null
    }

    private sealed interface Answer {
        class Bytes(val nodeId: String, val bytes: ByteArray) : Answer

        data object Away : Answer

        data object Late : Answer
    }

    private companion object {
        const val TAG = "CueWatchTap"
    }
}

private class WearTapChannel(private val application: Application, private val link: PhoneLink) : TapChannel {

    override suspend fun phoneNode(fresh: Boolean): String? =
        link.rememberedPhone().takeUnless { fresh } ?: link.phoneCandidates().firstOrNull()?.id

    override fun forget(nodeId: String) = link.forgetPhone(nodeId)

    override suspend fun request(nodeId: String, path: String, payload: ByteArray): ByteArray =
        Wearable.getMessageClient(application).sendRequest(nodeId, path, payload).await()

    override suspend fun openOnPhone(nodeId: String, uri: String) {
        val intent = Intent(Intent.ACTION_VIEW, uri.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        RemoteActivityHelper(application).startRemoteActivity(intent, nodeId).await()
    }
}

// A reply that could not be read, or none, is a failure; a phone that wants something else of the
// tap says so.
fun tapResultOf(result: WatchTapResult?): TapResult = when (result) {
    WatchTapResult.OK -> TapResult.Done
    WatchTapResult.CONFIRM -> TapResult.NeedsConfirmation
    WatchTapResult.PHONE_SCREEN -> TapResult.NeedsScreen
    else -> TapResult.Failed(failureOf(result))
}

@Suppress("CyclomaticComplexMethod")
private fun failureOf(result: WatchTapResult?): TapFailure = when (result) {
    WatchTapResult.UNAVAILABLE -> TapFailure.UNAVAILABLE
    WatchTapResult.STALE -> TapFailure.STALE
    WatchTapResult.OPEN_PHONE -> TapFailure.OPEN_PHONE
    WatchTapResult.HA_NOT_CONFIGURED -> TapFailure.HA_NOT_CONFIGURED
    WatchTapResult.HA_UNREACHABLE -> TapFailure.HA_UNREACHABLE
    WatchTapResult.HA_REJECTED -> TapFailure.HA_REJECTED
    WatchTapResult.HA_TIMEOUT -> TapFailure.HA_TIMEOUT
    WatchTapResult.MAC_NOT_PAIRED -> TapFailure.MAC_NOT_PAIRED
    WatchTapResult.MAC_UNREACHABLE -> TapFailure.MAC_UNREACHABLE
    WatchTapResult.LOCATION_OFF -> TapFailure.LOCATION_OFF
    WatchTapResult.PLACE_NOT_FOUND -> TapFailure.PLACE_NOT_FOUND
    WatchTapResult.PLACE_NOT_AWAITED -> TapFailure.PLACE_NOT_AWAITED
    WatchTapResult.TARGET_MISSING -> TapFailure.TARGET_MISSING
    WatchTapResult.TIMEOUT -> TapFailure.TIMEOUT
    WatchTapResult.OK, WatchTapResult.CONFIRM, WatchTapResult.PHONE_SCREEN, WatchTapResult.FAILED, null ->
        TapFailure.FAILED
}
