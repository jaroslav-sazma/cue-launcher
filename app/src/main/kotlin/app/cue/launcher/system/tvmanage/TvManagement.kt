package app.cue.launcher.system.tvmanage

import android.app.Application
import android.os.Build
import android.provider.Settings
import android.util.Log
import app.cue.launcher.data.tv.PairedTv
import app.cue.launcher.data.tv.TvConfig
import app.cue.launcher.data.tv.TvKeySealer
import app.cue.launcher.data.tv.TvPairsRepository
import app.cue.launcher.data.tv.TvSyncRules
import app.cue.launcher.engine.WallClock
import app.cue.launcher.system.localNetworkGranted
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

// Where a TV stood at the last attempt to reach it, for as long as the screen is open.
enum class TvReach { CHECKING, REACHABLE, UNREACHABLE, MISMATCH, NO_LOCAL_NETWORK }

sealed interface TvPairResult {
    data class Paired(val pairId: String) : TvPairResult

    data object Expired : TvPairResult

    data object Full : TvPairResult

    data object Failed : TvPairResult

    data object Unreachable : TvPairResult

    data object Mismatch : TvPairResult

    data object NotSealed : TvPairResult

    data object NoLocalNetwork : TvPairResult
}

enum class TvCallResult {
    DONE,
    UNREACHABLE,
    FORGOTTEN,
    MISMATCH,
    UNKNOWN_SCENE,
    NOT_SWITCHABLE,
    FAILED,
    NO_LOCAL_NETWORK,
}

// The protocol's ends of a manual switch.
enum class TvManualDuration(val wire: String) {
    ONE_HOUR("one-hour"),
    THREE_HOURS("three-hours"),
    UNTIL_MIDNIGHT("until-midnight"),
    UNTIL_OFF("until-off"),
}

// The phone's side of managing TVs. Nothing here runs on its own: every contact is a call the TV
// screen makes while it is open — opening it, Save, Sync, a switch, an unpair — and leaving the screen
// cancels it, which closes its sockets and stops any search for the TV on the network. Edits are kept
// on the phone until a contact carries them over; there is no background sync.
@Suppress("TooManyFunctions") // one entry per thing the TV screen does
@SingleIn(AppScope::class)
@Inject
class TvManagement(
    private val application: Application,
    private val pairs: TvPairsRepository,
    private val sealer: TvKeySealer,
    private val discovery: TvDiscovery,
    private val clock: WallClock,
) {

    private val contacts = Mutex()
    private val reachState = MutableStateFlow<Map<String, TvReach>>(emptyMap())

    val tvs: Flow<List<PairedTv>> = pairs.tvs

    val reach: StateFlow<Map<String, TvReach>> = reachState.asStateFlow()

    fun localNetworkGranted(): Boolean = localNetworkGranted(application)

    @Suppress("ReturnCount") // one answer per way a pairing can end
    suspend fun pair(offer: PairingOffer): TvPairResult {
        if (!localNetworkGranted()) return TvPairResult.NoLocalNetwork
        val outcome = withSockets { link, sockets -> blocking(sockets) { link.pair(offer, phoneName()) } }
        val paired = when (outcome) {
            is PairOutcome.Paired -> outcome
            PairOutcome.Expired -> return TvPairResult.Expired
            PairOutcome.Full -> return TvPairResult.Full
            PairOutcome.Failed -> return TvPairResult.Failed
            PairOutcome.Unreachable -> return TvPairResult.Unreachable
            PairOutcome.Mismatch -> return TvPairResult.Mismatch
        }
        val sealed = withContext(Dispatchers.IO) { sealer.seal(paired.pairKey) }
        paired.pairKey.fill(0)
        if (sealed == null) return TvPairResult.NotSealed
        pairs.add(
            PairedTv(
                pairId = paired.pairId,
                key = sealed,
                host = offer.host,
                port = offer.port,
                tvName = paired.hello.tvName.ifEmpty { offer.tvName },
                profileName = paired.hello.profileName.ifEmpty { offer.profileName },
                kid = paired.hello.kid,
                pairedAt = clock.nowMillis(),
            ),
        )
        sync(paired.pairId)
        return TvPairResult.Paired(paired.pairId)
    }

    suspend fun syncAll() {
        pairs.current().forEach { sync(it.pairId) }
    }

    // Null when the TV was not reached.
    suspend fun sync(pairId: String): TvSyncFlow.Result? {
        var outcome: TvSyncFlow.Result? = null
        contact(
            pairId,
            talk = { tv, session -> TvSyncFlow.run(tv, session, ::openNewsKey, clock.nowMillis()) },
            settled = { tv, result ->
                outcome = result
                settle(tv, result.tv)
            },
        )
        return outcome
    }

    suspend fun edit(pairId: String, transform: (TvConfig) -> TvConfig) {
        pairs.update(pairId) { tv -> tv.config?.let { TvSyncRules.edited(tv, transform(it)) } ?: tv }
    }

    suspend fun setNewsKey(pairId: String, key: String): Boolean {
        val sealed = withContext(Dispatchers.IO) { sealer.seal(key.encodeToByteArray()) } ?: return false
        pairs.update(pairId) { TvSyncRules.keyEntered(it, sealed) }
        return true
    }

    suspend fun removeNewsKey(pairId: String) {
        pairs.update(pairId, TvSyncRules::keyRemoved)
    }

    // Straight to the TV or not at all: a switch that arrived later would be a surprise.
    suspend fun activate(pairId: String, sceneId: String, duration: TvManualDuration): TvCallResult =
        switch(pairId) {
            put("scene", sceneId)
            put("duration", duration.wire)
        }

    suspend fun switchOff(pairId: String): TvCallResult = switch(pairId) { put("off", true) }

    suspend fun unpair(pairId: String): TvCallResult {
        var answer: JsonObject? = null
        val reached = contact(pairId, talk = { _, session -> session.request("unpair") }) { _, reply -> answer = reply }
        val result = when {
            reached != TvCallResult.DONE -> reached
            answer?.type != "ok" -> TvCallResult.FAILED
            else -> TvCallResult.DONE
        }
        if (result == TvCallResult.DONE) forget(pairId)
        return result
    }

    // Only on this phone: the TV keeps listing it until it is removed there.
    suspend fun forget(pairId: String) {
        pairs.remove(pairId)
        reachState.update { it - pairId }
    }

    private suspend fun switch(pairId: String, members: JsonObjectBuilder.() -> Unit): TvCallResult {
        var answer: JsonObject? = null
        val reached = contact(
            pairId,
            talk = { _, session ->
                session.request("scene-activate", buildJsonObject(members)) to
                    session.request("state").takeIf { it.type == "state" }
            },
        ) { tv, (reply, state) ->
            answer = reply
            settle(tv, tv.copy(state = state?.toString() ?: tv.state, lastContact = clock.nowMillis()))
        }
        val reply = answer
        return when {
            reached != TvCallResult.DONE -> reached
            reply == null -> TvCallResult.FAILED
            reply.type == "ok" -> TvCallResult.DONE
            reply.code == "unknown-scene" -> TvCallResult.UNKNOWN_SCENE
            reply.code == "not-switchable" -> TvCallResult.NOT_SWITCHABLE
            else -> TvCallResult.FAILED
        }
    }

    // One contact at a time, from opening the session to its bye. The stored address is tried first;
    // a TV that moved is looked for on the network and its new address kept.
    private suspend fun <T> contact(
        pairId: String,
        talk: (PairedTv, TvSession) -> T,
        settled: suspend (PairedTv, T) -> Unit,
    ): TvCallResult =
        contacts.withLock {
            val tv = pairs.find(pairId) ?: return@withLock TvCallResult.FAILED
            if (!localNetworkGranted()) {
                setReach(pairId, TvReach.NO_LOCAL_NETWORK)
                return@withLock TvCallResult.NO_LOCAL_NETWORK
            }
            setReach(pairId, TvReach.CHECKING)
            val key = withContext(Dispatchers.IO) { sealer.open(tv.key) }
            if (key == null) {
                setReach(pairId, TvReach.UNREACHABLE)
                return@withLock TvCallResult.FAILED
            }
            try {
                withSockets { link, sockets -> reachOut(tv, key, link, sockets, talk, settled) }
            } finally {
                key.fill(0)
            }
        }

    @Suppress("ReturnCount", "LongParameterList")
    private suspend fun <T> reachOut(
        tv: PairedTv,
        key: ByteArray,
        link: TvLink,
        sockets: Sockets,
        talk: (PairedTv, TvSession) -> T,
        settled: suspend (PairedTv, T) -> Unit,
    ): TvCallResult {
        val stored = TvEndpoint(tv.host, tv.port)
        var outcome = blocking(sockets) { link.open(stored, key) }
        var endpoint = stored
        if (outcome == OpenOutcome.Unreachable) {
            for (found in discovery.find().filterNot { it == stored }) {
                val tried = blocking(sockets) { link.open(found, key) }
                if (tried is OpenOutcome.Opened) {
                    outcome = tried
                    endpoint = found
                    break
                }
            }
        }
        val opened = when (outcome) {
            is OpenOutcome.Opened -> outcome
            OpenOutcome.Rejected -> {
                pairs.update(tv.pairId, TvSyncRules::forgotten)
                setReach(tv.pairId, TvReach.REACHABLE)
                return TvCallResult.FORGOTTEN
            }
            OpenOutcome.Mismatch -> {
                setReach(tv.pairId, TvReach.MISMATCH)
                return TvCallResult.MISMATCH
            }
            OpenOutcome.Unreachable -> {
                setReach(tv.pairId, TvReach.UNREACHABLE)
                return TvCallResult.UNREACHABLE
            }
        }
        val moved = if (endpoint == stored) tv else tv.copy(host = endpoint.host, port = endpoint.port)
        return try {
            val value = blocking(sockets) { opened.session.use { session -> talk(moved, session) } }
            settled(moved, value)
            setReach(tv.pairId, TvReach.REACHABLE)
            TvCallResult.DONE
        } catch (failure: IOException) {
            Log.i(TAG, "A TV contact ended: ${failure.message}")
            setReach(tv.pairId, TvReach.UNREACHABLE)
            TvCallResult.UNREACHABLE
        }
    }

    // The contact's result over the stored entry; an edit made while it ran is newer than anything it
    // carried, so the edit stays and waits for the next contact.
    private suspend fun settle(before: PairedTv, after: PairedTv) {
        pairs.update(before.pairId) { stored ->
            val editedMeanwhile = stored.draft != before.draft || stored.newsKey != before.newsKey ||
                stored.removeKey != before.removeKey
            if (editedMeanwhile) {
                after.copy(
                    draft = stored.draft,
                    newsKey = stored.newsKey,
                    removeKey = stored.removeKey,
                    mark = stored.mark,
                )
            } else {
                after
            }
        }
    }

    private fun openNewsKey(tv: PairedTv): String? = tv.newsKey?.let(sealer::open)?.decodeToString()

    private fun setReach(pairId: String, reach: TvReach) {
        reachState.update { it + (pairId to reach) }
    }

    private fun phoneName(): String =
        runCatching { Settings.Global.getString(application.contentResolver, Settings.Global.DEVICE_NAME) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private class Sockets {
        private val open = CopyOnWriteArrayList<Socket>()

        fun add(socket: Socket) {
            open += socket
        }

        fun closeAll() {
            open.forEach { val _ = runCatching { it.close() } }
            open.clear()
        }
    }

    // Every socket a contact opened is closed when it ends, however it ends.
    private suspend fun <T> withSockets(block: suspend (TvLink, Sockets) -> T): T {
        val sockets = Sockets()
        return try {
            block(TvLink(onSocket = sockets::add), sockets)
        } finally {
            sockets.closeAll()
        }
    }

    // Trap: a blocking socket ignores the coroutine's cancellation, so leaving the screen closes the
    // sockets to free the thread at once rather than after the read timeout.
    private suspend fun <T> blocking(sockets: Sockets, call: () -> T): T = coroutineScope {
        val work = async(Dispatchers.IO) { call() }
        try {
            work.await()
        } catch (cancelled: CancellationException) {
            sockets.closeAll()
            throw cancelled
        }
    }

    private companion object {
        const val TAG = "CueTv"
    }
}

private val JsonObject.code: String?
    get() = (this["code"] as? JsonPrimitive)?.takeIf { it.isString }?.content
