package app.cue.launcher.wearcontract

import kotlinx.serialization.Serializable

// A tap on an item that reads the place on the watch (WatchContentItem.readsPlace), sent on
// WearPaths.PLACE and answered with a WatchTapReply. It names the item as WatchTap does, and the
// phone checks it the same way. Without a fix it only asks whether the phone would take a place for
// that item now, so the watch neither asks for its location nor waits for a fix in vain; with one,
// the phone checks again, saves the place as its own remember_place would, then runs the item's
// other actions.
@Serializable
data class WatchPlaceRequest(
    val protocolVersion: Int = WearProtocol.VERSION,
    val scenarioId: String,
    val itemIndex: Int,
    val itemKey: String? = null,
    val fix: WatchFix? = null,
)

// One location fix of the watch: degrees, the accuracy in metres, and when it was taken, by the
// watch's wall clock. The accuracy is optional on the wire only: a fix without one is never saved.
@Serializable
data class WatchFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float? = null,
    val fixedAt: Long,
)

// What the watch sends at all. The age is measured on the watch by the fix's elapsed-realtime stamp,
// which no wall clock moves, and fixedAt is derived from it there.
object WatchFixLimits {
    // Past this the place could be another street, which leads nobody back to the car.
    const val MAX_ACCURACY_METERS = 150f

    const val MAX_AGE_MILLIS = 2 * 60_000L
}

// A fix the phone saves: a real point, known to be precise enough, stamped around now. The age is
// the watch's check; this window only tolerates the two wall clocks drifting apart.
fun WatchFix.isPlausibleAt(now: Long): Boolean =
    latitude.isFinite() && longitude.isFinite() &&
        latitude in -MAX_LATITUDE..MAX_LATITUDE && longitude in -MAX_LONGITUDE..MAX_LONGITUDE &&
        accuracyMeters != null && accuracyMeters in 0f..WatchFixLimits.MAX_ACCURACY_METERS &&
        fixedAt in now - CLOCK_SKEW_MILLIS..now + CLOCK_SKEW_MILLIS

private const val MAX_LATITUDE = 90.0
private const val MAX_LONGITUDE = 180.0
private const val CLOCK_SKEW_MILLIS = 15 * 60_000L
