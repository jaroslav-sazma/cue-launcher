package app.cue.launcher.system.tvmanage

import android.app.Application
import android.net.nsd.DiscoveryRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap

// The TVs that advertise the management service on this network right now, looked for only when a
// saved address no longer answers, for a few seconds, and never again until the next attempt: the
// discovery and every resolver stop with the flow. An advertisement says where to look and nothing
// more; only the handshake says whether the TV there knows this phone, and an address outside the
// home network's ranges is not even tried.
@Inject
class TvDiscovery(private val application: Application) {

    suspend fun find(): List<TvEndpoint> {
        val found = ArrayList<TvEndpoint>()
        withTimeoutOrNull(SEARCH_MILLIS) { endpoints().toList(found) }
        return found.distinct()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun endpoints() = callbackFlow {
        val manager = application.getSystemService(NsdManager::class.java)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val resolving = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                val name = info.serviceName ?: return
                if (resolving.containsKey(name)) return
                val callback = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceUpdated(resolved: NsdServiceInfo) {
                        resolved.hostAddresses.filterIsInstance<Inet4Address>()
                            .firstOrNull { LocalAddress.isLocal(it.address) }?.hostAddress
                            ?.let { trySend(TvEndpoint(it, resolved.port)) }
                    }

                    override fun onServiceLost() = Unit

                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        Log.i(TAG, "A TV did not resolve ($errorCode)")
                    }

                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
                resolving[name] = callback
                runCatching { manager.registerServiceInfoCallback(info, EXECUTOR, callback) }
                    .onFailure { resolving.remove(name) }
            }

            override fun onServiceLost(info: NsdServiceInfo) = Unit

            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.i(TAG, "No search for TVs ($errorCode)")
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        val started = try {
            manager.discoverServices(DiscoveryRequest.Builder(SERVICE_TYPE).build(), EXECUTOR, discovery)
            true
        } catch (cause: RuntimeException) {
            Log.w(TAG, "No search for TVs (${cause::class.java.simpleName})")
            close()
            false
        }
        awaitClose {
            resolving.values.forEach { val _ = runCatching { manager.unregisterServiceInfoCallback(it) } }
            if (started) {
                val _ = runCatching { manager.stopServiceDiscovery(discovery) }
            }
        }
    }

    private companion object {
        const val SERVICE_TYPE = "_cuetv._tcp"
        const val SEARCH_MILLIS = 3_000L
        const val TAG = "CueTv"
        val EXECUTOR = Dispatchers.IO.asExecutor()
    }
}
