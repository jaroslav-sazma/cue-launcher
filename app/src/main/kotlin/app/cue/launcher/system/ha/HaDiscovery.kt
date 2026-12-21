package app.cue.launcher.system.ha

import android.app.Application
import android.net.nsd.DiscoveryRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.PatternMatcher
import android.util.Log
import app.cue.launcher.data.ha.HA_SERVICE_TYPE
import app.cue.launcher.data.ha.HA_TXT_NAME
import app.cue.launcher.data.ha.HA_TXT_UUID
import app.cue.launcher.data.ha.HaInstance
import app.cue.launcher.data.ha.haInstanceOf
import app.cue.launcher.engine.WallClock
import app.cue.launcher.system.WifiConditions
import app.cue.launcher.system.localNetworkGranted
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import kotlin.coroutines.resume

// Android 17 hands local network access out per service: an instance the user picked in the system
// picker can be reached without the blanket ACCESS_LOCAL_NETWORK permission. The same discovery
// answers "is my instance on this network", which is what the SSID list was needed for.
@SingleIn(AppScope::class)
@Inject
class HaDiscovery(
    private val application: Application,
    private val clock: WallClock,
    private val wifiConditions: WifiConditions,
) {

    private val seen = HaPresenceMemory(PRESENCE_FRESH_MILLIS, ABSENCE_HOLD_MILLIS)

    fun localNetworkGranted(): Boolean = localNetworkGranted(application)

    suspend fun pick(): HaInstance? {
        val wifi = currentWifi()
        val request = request(DiscoveryRequest.FLAG_SHOW_PICKER) { setDisplayNameAttribute(HA_TXT_NAME) }
        val found = request?.let { withTimeoutOrNull(PICKER_TIMEOUT_MILLIS) { resolve(it) } }
        val instance = found?.let(::instanceOf) ?: return null
        if (currentWifi() == wifi) seen.remember(instance.uuid, wifi, visible = true, clock.nowMillis())
        return instance
    }

    // Only services the user already approved are reported, so this cannot be used to sniff the
    // network — it answers one question about one instance the user picked themselves. An answer
    // that arrives after the Wi-Fi changed under it counts for neither network, and without a Wi-Fi
    // handle no change could be told, so nothing counts.
    suspend fun visible(uuid: String, wifi: Long?, awayAddress: Boolean): Boolean = when (wifi) {
        null -> false
        else -> seen.remembered(uuid, wifi, clock.nowMillis()) ?: discovered(uuid, wifi, awayAddress)
    }

    private suspend fun discovered(uuid: String, wifi: Long, awayAddress: Boolean): Boolean {
        val request = request(DiscoveryRequest.FLAG_USER_APPROVED_ONLY) {
            setAttributeFilters(mapOf(HA_TXT_UUID to PatternMatcher(uuid, PatternMatcher.PATTERN_LITERAL)))
        }
        val found = request?.let { withTimeoutOrNull(PRESENCE_TIMEOUT_MILLIS) { resolve(it) } }
        val visible = found != null && currentWifi() == wifi
        return visible.also { seen.remember(uuid, wifi, it, clock.nowMillis(), backOff = awayAddress) }
    }

    fun forget() = seen.forget()

    private suspend fun currentWifi(): Long? = wifiConditions.observe().first().wifi?.networkHandle

    @Suppress("TooGenericExceptionCaught")
    private inline fun request(
        flags: Long,
        build: DiscoveryRequest.Builder.() -> Unit,
    ): DiscoveryRequest? = try {
        DiscoveryRequest.Builder(HA_SERVICE_TYPE).setFlags(flags).apply(build).build()
    } catch (cause: Exception) {
        Log.w(TAG, "Discovery request was refused (${cause::class.java.simpleName})")
        null
    }

    // The answer is a snapshot: the callback is dropped as soon as the service resolves, times out or
    // the caller goes away, so nothing keeps listening on the network in the background.
    private suspend fun resolve(request: DiscoveryRequest): NsdServiceInfo? {
        val manager = application.getSystemService(NsdManager::class.java) ?: return null
        var registered: NsdManager.ServiceInfoCallback? = null
        return try {
            suspendCancellableCoroutine { continuation ->
                val callback = object : NsdManager.ServiceInfoCallback {
                    private var answered = false

                    override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                        if (answered) return
                        answered = true
                        continuation.resume(serviceInfo)
                    }

                    override fun onServiceLost() = Unit

                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        if (answered) return
                        answered = true
                        Log.i(TAG, "Discovery did not start: $errorCode")
                        continuation.resume(null)
                    }

                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
                runCatching { manager.registerServiceInfoCallback(request, DISPATCHER, callback) }
                    .onSuccess { registered = callback }
                    .onFailure { cause ->
                        Log.w(TAG, "Discovery was refused (${cause::class.java.simpleName})")
                        continuation.resume(null)
                    }
            }
        } finally {
            val _ = registered?.let { runCatching { manager.unregisterServiceInfoCallback(it) } }
        }
    }

    private fun instanceOf(info: NsdServiceInfo): HaInstance = haInstanceOf(
        serviceName = info.serviceName.orEmpty(),
        attributes = info.attributes.orEmpty(),
        host = info.hostname ?: info.hostAddresses.filterIsInstance<Inet4Address>()
            .firstOrNull()?.hostAddress.orEmpty(),
        port = info.port,
    )

    private companion object {

        val DISPATCHER = Dispatchers.IO.asExecutor()

        const val PICKER_TIMEOUT_MILLIS = 120_000L

        // A responder on the same network answers in a fraction of this; the rest of the wait only
        // ever confirms that nothing is going to answer, and it sits in front of the first call of
        // every scenario that reads a state and of every tap. A "visible" holds the half minute
        // below. So does a "not visible", unless the away address can carry the calls meanwhile and
        // the instance was never seen on this Wi-Fi: on a foreign one the wait would otherwise come
        // back every half minute for an instance that is not there. The hold grows only to five
        // minutes, since a stale "not at home" keeps the home address unused while it lasts — after
        // a first lookup that missed on coming home, or an instance restarting on that Wi-Fi.
        const val PRESENCE_TIMEOUT_MILLIS = 1_200L

        const val PRESENCE_FRESH_MILLIS = 30_000L

        val ABSENCE_HOLD_MILLIS = listOf(30_000L, 30_000L, 60_000L, 120_000L, 300_000L)

        const val TAG = "HaDiscovery"
    }
}
