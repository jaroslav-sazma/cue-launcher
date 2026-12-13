package app.cue.launcher.watch.place

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import app.cue.launcher.wearcontract.WatchFix
import app.cue.launcher.wearcontract.WatchFixLimits
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface WatchLocation {

    data class Found(val fix: WatchFix) : WatchLocation

    data object PermissionMissing : WatchLocation

    data object LocationOff : WatchLocation

    data object NotFound : WatchLocation

    // A fix too rough to lead back to the car (WatchFixLimits), or one that does not say how rough.
    data object Imprecise : WatchLocation
}

// One fix for one tap, as the phone's PlaceReader takes it: no updates are subscribed to, and the
// screen that asked cancels the request when it stops. The fused provider takes the phone's location
// while the phone is connected and the watch's own GPS otherwise. Unlike the phone's own tile, the
// watch needs the precise location: a car is not found by a point kilometres off.
class WatchLocator(private val context: Context) {

    fun precise(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    fun approximate(): Boolean = granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    suspend fun read(): WatchLocation {
        val manager = context.getSystemService(LocationManager::class.java)
        return when {
            manager == null -> WatchLocation.NotFound
            !precise() -> WatchLocation.PermissionMissing
            !manager.isLocationEnabled -> WatchLocation.LocationOff
            else -> fix(manager)
        }
    }

    private suspend fun fix(manager: LocationManager): WatchLocation = try {
        withTimeoutOrNull(FIX_TIMEOUT_MS + FIX_GRACE_MS) { currentLocation(manager) }
            ?.let { location ->
                locationOf(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    accuracyMeters = location.accuracy.takeIf { location.hasAccuracy() },
                    ageMillis = location.elapsedRealtimeAgeMillis,
                    now = System.currentTimeMillis(),
                )
            }
            ?: WatchLocation.NotFound
    } catch (_: SecurityException) {
        WatchLocation.PermissionMissing
    }

    private suspend fun currentLocation(manager: LocationManager): Location? {
        val provider = locationProviderOf(manager::hasProvider) ?: return null
        val request = LocationRequest.Builder(0L)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setDurationMillis(FIX_TIMEOUT_MS)
            .build()
        return suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            try {
                manager.getCurrentLocation(provider, request, signal, context.mainExecutor) { location ->
                    if (continuation.isActive) continuation.resume(location)
                }
            } catch (revoked: SecurityException) {
                continuation.resumeWithException(revoked)
            }
        }
    }

    companion object {
        // Both, as the system ignores a request for the precise one alone; the wearer may still
        // grant only the approximate one, which the screen then explains.
        val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

        private const val FIX_TIMEOUT_MS = 20_000L
        private const val FIX_GRACE_MS = 1_000L
    }
}

// getCurrentLocation throws for a provider the watch lacks; a watch with neither finds no place.
internal fun locationProviderOf(hasProvider: (String) -> Boolean): String? =
    listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull(hasProvider)

// The age comes from the fix's elapsed-realtime stamp, so a wall clock set wrong neither ages a fresh
// fix nor freshens a held one; fixedAt is then stated by the watch's wall clock for the phone.
internal fun locationOf(
    latitude: Double,
    longitude: Double,
    accuracyMeters: Float?,
    ageMillis: Long,
    now: Long,
): WatchLocation = when {
    ageMillis > WatchFixLimits.MAX_AGE_MILLIS -> WatchLocation.NotFound
    accuracyMeters == null || accuracyMeters > WatchFixLimits.MAX_ACCURACY_METERS -> WatchLocation.Imprecise
    else -> WatchLocation.Found(
        WatchFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracyMeters,
            fixedAt = now - ageMillis.coerceAtLeast(0L),
        ),
    )
}
