package app.cue.launcher.watch.datalayer

import android.app.Application
import android.util.Log
import app.cue.launcher.watch.DebugHooks
import app.cue.launcher.wearcontract.PeerCompatibility
import app.cue.launcher.wearcontract.WatchHaCard
import app.cue.launcher.wearcontract.WatchHaReply
import app.cue.launcher.wearcontract.WatchHaRequest
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import app.cue.launcher.wearcontract.compatibilityWith
import com.google.android.gms.wearable.Wearable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

// One request for the Home Assistant states of the cards on screen, to the phone the app found;
// null when it did not answer in time, or not in this protocol.
@Suppress("TooGenericExceptionCaught")
@SingleIn(AppScope::class)
class PhoneHaStates internal constructor(
    private val request: suspend (nodeId: String, payload: ByteArray) -> ByteArray,
    private val timeoutMs: Long = TIMEOUT_MS,
    private val log: (String) -> Unit = { Log.i(TAG, it) },
) {

    @Inject
    constructor(application: Application) : this(
        request = { nodeId, payload ->
            DebugHooks.phoneAnswer(application, WearPaths.HA_STATES, payload)
                ?: Wearable.getMessageClient(application).sendRequest(nodeId, WearPaths.HA_STATES, payload).await()
        },
    )

    suspend fun read(nodeId: String, cards: List<WatchHaCard>): WatchHaReply? {
        val payload = WearCodec.encode(WatchHaRequest.serializer(), WatchHaRequest(cards = cards))
        var failed = false
        val bytes = withTimeoutOrNull(timeoutMs) {
            try {
                request(nodeId, payload)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                failed = true
                log("No Home Assistant states from the phone: ${failure.javaClass.simpleName}")
                null
            }
        }
        if (bytes == null && !failed) log("No Home Assistant states from the phone within $timeoutMs ms")
        return bytes?.let { WearCodec.decode(WatchHaReply.serializer(), it) }
            ?.takeIf { compatibilityWith(it.protocolVersion) == PeerCompatibility.COMPATIBLE }
    }

    private companion object {
        const val TAG = "CueWatchHa"

        // Past the phone's own budget of two and a half seconds, inside the three between requests.
        const val TIMEOUT_MS = 3_000L
    }
}
