package app.cue.launcher.watch.place

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.SystemClock
import app.cue.launcher.wearcontract.FixOutcome
import app.cue.launcher.wearcontract.FixProgress
import app.cue.launcher.wearcontract.FixReading
import app.cue.launcher.wearcontract.FixSource
import app.cue.launcher.wearcontract.PlaceFixLimits
import app.cue.launcher.wearcontract.WatchFix
import app.cue.launcher.wearcontract.searchFix
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.concurrent.Executor

sealed interface WatchLocation {

    data class Found(val fix: WatchFix) : WatchLocation

    data object PermissionMissing : WatchLocation

    data object LocationOff : WatchLocation

    data object NotFound : WatchLocation

    data class Imprecise(val accuracyMeters: Int) : WatchLocation
}

// One search per tap, as the phone's PlaceReader runs it: fresh fixes from the fused provider, which
// takes the phone's location while the phone is connected, and beside it from the watch's own
// satellites, the best of them kept (FixSearch). The screen that asked cancels it when it stops.
class WatchLocator(private val context: Context) {

    fun precise(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    fun approximate(): Boolean = granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    suspend fun read(saveNow: ReceiveChannel<Unit>, onProgress: (FixProgress) -> Unit): WatchLocation {
        val manager = context.getSystemService(LocationManager::class.java)
        val providers = manager?.let { locationProvidersOf(it::hasProvider) }.orEmpty()
        return when {
            manager == null || providers.isEmpty() -> WatchLocation.NotFound
            !precise() -> WatchLocation.PermissionMissing
            !manager.isLocationEnabled -> WatchLocation.LocationOff
            else -> try {
                val fixes = ProviderFixes(manager, providers, context.mainExecutor)
                val outcome = searchFix(fixes, SystemClock.elapsedRealtime(), saveNow, onProgress)
                val location = locationOf(outcome, SystemClock.elapsedRealtime(), System.currentTimeMillis())
                // Location switched off during the search only shows as no fix, or no better one.
                val short = location is WatchLocation.NotFound || location is WatchLocation.Imprecise
                if (short && !manager.isLocationEnabled) WatchLocation.LocationOff else location
            } catch (_: SecurityException) {
                WatchLocation.PermissionMissing
            }
        }
    }

    companion object {
        // Both, as the system ignores a request for the precise one alone; the wearer may still
        // grant only the approximate one, which the screen then explains.
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

// Updates every second, so a held fix the system replays is at most that old, and FixSearch drops it
// anyway. The duration ends the request on the system's side even if the removal never ran. read()
// checked the precise location and catches the SecurityException of one revoked since.
private class ProviderFixes(
    private val manager: LocationManager,
    private val providers: List<String>,
    private val executor: Executor,
) : FixSource {

    private var listener: LocationListener? = null

    @SuppressLint("MissingPermission")
    override fun start(onFix: (FixReading) -> Unit) {
        val listener = LocationListener { location -> onFix(location.reading()) }
        this.listener = listener
        val request = LocationRequest.Builder(UPDATE_INTERVAL_MS)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setMinUpdateIntervalMillis(0L)
            .setDurationMillis(PlaceFixLimits.SEARCH_MILLIS + REQUEST_GRACE_MS)
            .build()
        providers.forEach { provider -> manager.requestLocationUpdates(provider, request, executor, listener) }
    }

    override fun stop() {
        listener?.let(manager::removeUpdates)
    }
}

private const val UPDATE_INTERVAL_MS = 1_000L
private const val REQUEST_GRACE_MS = 2_000L

private fun Location.reading() = FixReading(
    latitude = latitude,
    longitude = longitude,
    accuracyMeters = accuracy.takeIf { hasAccuracy() },
    elapsedRealtimeMillis = elapsedRealtimeMillis,
)

// requestLocationUpdates throws for a provider the watch lacks; a watch with neither finds no place.
internal fun locationProvidersOf(hasProvider: (String) -> Boolean): List<String> =
    listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER).filter(hasProvider)

// fixedAt is the watch's wall clock less the fix's elapsed-realtime age, so a wall clock set wrong
// neither ages a fresh fix nor freshens a held one.
internal fun locationOf(outcome: FixOutcome, elapsedNow: Long, now: Long): WatchLocation = when (outcome) {
    FixOutcome.NotFound -> WatchLocation.NotFound
    is FixOutcome.Imprecise -> WatchLocation.Imprecise(outcome.accuracyMeters)
    is FixOutcome.Found -> WatchLocation.Found(
        WatchFix(
            latitude = outcome.fix.latitude,
            longitude = outcome.fix.longitude,
            accuracyMeters = outcome.fix.accuracyMeters,
            fixedAt = now - (elapsedNow - outcome.fix.elapsedRealtimeMillis).coerceAtLeast(0L),
        ),
    )
}
