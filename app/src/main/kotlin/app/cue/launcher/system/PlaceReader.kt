package app.cue.launcher.system

import android.annotation.SuppressLint
import android.app.Application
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
import app.cue.launcher.wearcontract.roundedMeters
import app.cue.launcher.wearcontract.searchFix
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.selects.select
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

sealed interface PlaceReading {

    data class Found(val latitude: Double, val longitude: Double, val accuracyMeters: Int? = null) : PlaceReading

    // Also without the precise location: the approximate one alone is kilometres off.
    data object PermissionMissing : PlaceReading

    data object LocationOff : PlaceReading

    data object NotFound : PlaceReading

    data class Imprecise(val accuracyMeters: Int) : PlaceReading

    data object Cancelled : PlaceReading
}

sealed interface PlaceSearch {

    data object Idle : PlaceSearch

    data class Locating(val progress: FixProgress) : PlaceSearch

    data class Saving(val accuracyMeters: Int?) : PlaceSearch

    data class Saved(val accuracyMeters: Int) : PlaceSearch
}

// One search per tap, only while the home screen that asked is started: the tile cancels it when the
// home screen stops, and the updates are removed with it. A second tap replaces the first search.
// A Found reading leaves the search Saving until settle(), so the banner stays up through the save.
@SingleIn(AppScope::class)
@Inject
class PlaceReader(private val application: Application) {

    private val state = MutableStateFlow<PlaceSearch>(PlaceSearch.Idle)
    val search: StateFlow<PlaceSearch> = state.asStateFlow()

    private class Controls {
        val saveNow = Channel<Unit>(Channel.CONFLATED)
        val cancel = Channel<Unit>(Channel.CONFLATED)
    }

    private val current = AtomicReference<Controls?>(null)

    suspend fun read(): PlaceReading {
        val manager = application.getSystemService(LocationManager::class.java)
        return when {
            manager == null -> PlaceReading.NotFound
            !fineLocationGranted(application) -> PlaceReading.PermissionMissing
            !manager.isLocationEnabled -> PlaceReading.LocationOff
            else -> locationProvidersOf(manager::hasProvider)
                .takeIf { it.isNotEmpty() }
                ?.let { providers -> locate(manager, providers) }
                ?: PlaceReading.NotFound
        }
    }

    fun saveNow() {
        current.get()?.saveNow?.trySend(Unit)
    }

    // Ends only the search: the tap's other actions still run.
    fun cancel() {
        current.get()?.cancel?.trySend(Unit)
    }

    // Trap: the save runs NonCancellable, so it can end after the home screen stopped and dismissed
    // the search; only a search still Saving may turn into Saved, or a stale banner would greet the
    // next start.
    fun settle(savedAccuracy: Int?) {
        state.update {
            if (it is PlaceSearch.Saving) savedAccuracy?.let(PlaceSearch::Saved) ?: PlaceSearch.Idle else it
        }
    }

    fun dismiss() {
        state.update { if (it is PlaceSearch.Saving || it is PlaceSearch.Saved) PlaceSearch.Idle else it }
    }

    private suspend fun locate(manager: LocationManager, providers: List<String>): PlaceReading {
        val controls = Controls()
        current.set(controls)
        state.value = PlaceSearch.Locating(FixProgress(accuracyMeters = null, usable = false))
        var reading: PlaceReading = PlaceReading.NotFound
        return try {
            reading = coroutineScope {
                val search = async {
                    val fixes = ProviderFixes(manager, providers, application.mainExecutor)
                    searchFix(fixes, SystemClock.elapsedRealtime(), controls.saveNow, ::progress)
                }
                select {
                    search.onAwait { outcome -> readingOf(outcome) }
                    controls.cancel.onReceive {
                        search.cancel()
                        PlaceReading.Cancelled
                    }
                }
            }
            // Location switched off during the search only shows as no fix, or no better one.
            val short = reading is PlaceReading.NotFound || reading is PlaceReading.Imprecise
            if (short && !manager.isLocationEnabled) reading = PlaceReading.LocationOff
            reading
        } catch (_: SecurityException) {
            PlaceReading.PermissionMissing
        } finally {
            // A later tap's search has taken over the state otherwise.
            if (current.compareAndSet(controls, null)) {
                val found = reading as? PlaceReading.Found
                state.update {
                    when {
                        it !is PlaceSearch.Locating -> it
                        found != null -> PlaceSearch.Saving(found.accuracyMeters)
                        else -> PlaceSearch.Idle
                    }
                }
            }
        }
    }

    private fun progress(progress: FixProgress) {
        state.value = PlaceSearch.Locating(progress)
    }
}

private fun readingOf(outcome: FixOutcome): PlaceReading = when (outcome) {
    is FixOutcome.Found -> outcome.fix.let { fix ->
        PlaceReading.Found(fix.latitude, fix.longitude, fix.accuracyMeters?.let(::roundedMeters))
    }
    is FixOutcome.Imprecise -> PlaceReading.Imprecise(outcome.accuracyMeters)
    FixOutcome.NotFound -> PlaceReading.NotFound
}

// Fresh fixes from the fused provider and, beside it, straight from the satellites: the fused one may
// open with a fix from Wi-Fi or the cell network, tens or hundreds of metres off, while the satellites
// settle. Updates are asked for every second, so a held fix the system replays is at most that old
// (LocationManager.requestLocationUpdates), and FixSearch drops it anyway. The duration ends the
// request on the system's side even if the removal never ran. The caller checked the precise location
// and catches the SecurityException of one revoked since.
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
        providers.forEach { provider ->
            manager.requestLocationUpdates(provider, request, executor, listener)
        }
    }

    override fun stop() {
        listener?.let(manager::removeUpdates)
    }
}

private fun Location.reading() = FixReading(
    latitude = latitude,
    longitude = longitude,
    accuracyMeters = accuracy.takeIf { hasAccuracy() },
    elapsedRealtimeMillis = elapsedRealtimeMillis,
)

// requestLocationUpdates throws for a provider the device lacks; a device with neither finds no place.
internal fun locationProvidersOf(hasProvider: (String) -> Boolean): List<String> =
    listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER).filter(hasProvider)

private const val UPDATE_INTERVAL_MS = 1_000L
private const val REQUEST_GRACE_MS = 2_000L
