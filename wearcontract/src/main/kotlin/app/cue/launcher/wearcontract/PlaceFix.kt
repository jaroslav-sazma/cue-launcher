package app.cue.launcher.wearcontract

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil

// How remember_place reads a place, on the phone and on the watch alike. It lives here because the
// phone holds the watch's fix to the same cut-off as its own. The accuracy is the radius of 68 %
// confidence that Location.getAccuracy() reports.
object PlaceFixLimits {
    // A fix this tight ends the search at once: satellites under open sky.
    const val PRECISE_METERS = 10f

    // Past this the point can be on the other side of a street or of a car park's entrance, so the
    // place is not saved at all.
    const val USABLE_METERS = 50f

    const val SEARCH_MILLIS = 30_000L
}

// Elapsed realtime, not a wall clock: FixSearch compares it with the search's start.
data class FixReading(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val elapsedRealtimeMillis: Long,
)

data class FixProgress(val accuracyMeters: Int?, val usable: Boolean)

sealed interface FixOutcome {

    data class Found(val fix: FixReading) : FixOutcome

    data class Imprecise(val accuracyMeters: Int) : FixOutcome

    data object NotFound : FixOutcome
}

// The best fix of one search. A fix taken before the search started never counts: the system may
// hand over a held one first, and a place is where the user stands now, not where the device last
// knew itself to be. Neither does one that does not say how precise it is.
class FixSearch(private val startedAt: Long) {

    var best: FixReading? = null
        private set

    private var bestAccuracy: Float? = null

    // True once the search can end. An equal fix replaces the held one, being the newer.
    fun offer(fix: FixReading): Boolean {
        val accuracy = fix.accuracyMeters
        if (accuracy != null && counts(fix, accuracy) && accuracy <= (bestAccuracy ?: Float.MAX_VALUE)) {
            best = fix
            bestAccuracy = accuracy
        }
        return precise
    }

    val precise: Boolean get() = within(PlaceFixLimits.PRECISE_METERS)

    val usable: Boolean get() = within(PlaceFixLimits.USABLE_METERS)

    val progress: FixProgress get() = FixProgress(bestAccuracy?.let(::roundedMeters), usable)

    fun outcome(): FixOutcome {
        val fix = best
        val accuracy = bestAccuracy
        return when {
            fix == null || accuracy == null -> FixOutcome.NotFound
            usable -> FixOutcome.Found(fix)
            else -> FixOutcome.Imprecise(roundedMeters(accuracy))
        }
    }

    private fun within(meters: Float): Boolean = bestAccuracy?.let { it <= meters } == true

    private fun counts(fix: FixReading, accuracy: Float): Boolean =
        accuracy.isFinite() && accuracy >= 0f && fix.elapsedRealtimeMillis >= startedAt &&
            fix.latitude in -MAX_LATITUDE..MAX_LATITUDE && fix.longitude in -MAX_LONGITUDE..MAX_LONGITUDE
}

// One search, fed with every fix the providers deliver: it ends with a precise fix, with the user's
// "save now" while the best fix is usable — the screens offer it only then — or when the time runs
// out. Cancelling the caller gives it up.
suspend fun searchFix(
    startedAt: Long,
    fixes: ReceiveChannel<FixReading>,
    saveNow: ReceiveChannel<Unit>,
    onProgress: (FixProgress) -> Unit,
    windowMillis: Long = PlaceFixLimits.SEARCH_MILLIS,
): FixOutcome {
    val search = FixSearch(startedAt)
    withTimeoutOrNull(windowMillis) {
        do {
            val done = select {
                fixes.onReceive { fix ->
                    search.offer(fix)
                    onProgress(search.progress)
                    search.precise
                }
                saveNow.onReceive { search.usable }
            }
        } while (!done)
    }
    return search.outcome()
}

// The system's location updates behind a search. stop() has to undo whatever start() asked for, also
// after start() threw halfway through its providers.
interface FixSource {

    fun start(onFix: (FixReading) -> Unit)

    fun stop()
}

// The updates are removed however the search ends: a fix, the time, a cancel or a throw.
suspend fun searchFix(
    source: FixSource,
    startedAt: Long,
    saveNow: ReceiveChannel<Unit>,
    onProgress: (FixProgress) -> Unit,
    windowMillis: Long = PlaceFixLimits.SEARCH_MILLIS,
): FixOutcome {
    val fixes = Channel<FixReading>(Channel.UNLIMITED)
    return try {
        source.start { fix -> fixes.trySend(fix) }
        searchFix(startedAt, fixes, saveNow, onProgress, windowMillis)
    } finally {
        source.stop()
    }
}

// Rounded up, so a place said to be within 10 m is never 10.4 m off.
fun roundedMeters(accuracyMeters: Float): Int = ceil(accuracyMeters.toDouble()).toInt().coerceAtLeast(1)

private const val MAX_LATITUDE = 90.0
private const val MAX_LONGITUDE = 180.0
