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

// A fix the phone saves: a real point, known to be precise enough (PlaceFixLimits), stamped around
// now. Only a fix taken after the search began is sent, which the watch checks by the fix's
// elapsed-realtime stamp (FixSearch); this window only tolerates the two wall clocks drifting apart.
fun WatchFix.isPlausibleAt(now: Long): Boolean =
    isPointAt(now) && accuracyMeters != null && accuracyMeters in 0f..PlaceFixLimits.USABLE_METERS

// A real point, stamped around now, only too rough to save. A watch from before the precise search
// (Watch 1.0.2 and older) still sends fixes up to 150 m; it is answered as a place not found, which it
// knows, rather than as a failure.
fun WatchFix.isImpreciseAt(now: Long): Boolean =
    isPointAt(now) && accuracyMeters != null && accuracyMeters.isFinite() &&
        accuracyMeters > PlaceFixLimits.USABLE_METERS

private fun WatchFix.isPointAt(now: Long): Boolean =
    latitude.isFinite() && longitude.isFinite() &&
        latitude in -MAX_LATITUDE..MAX_LATITUDE && longitude in -MAX_LONGITUDE..MAX_LONGITUDE &&
        fixedAt in now - CLOCK_SKEW_MILLIS..now + CLOCK_SKEW_MILLIS

private const val MAX_LATITUDE = 90.0
private const val MAX_LONGITUDE = 180.0
private const val CLOCK_SKEW_MILLIS = 15 * 60_000L
