package app.cue.launcher.watch.tap

import android.app.Application
import android.app.KeyguardManager
import app.cue.launcher.watch.datalayer.PhoneLink
import app.cue.launcher.watch.datalayer.PhoneTaps
import app.cue.launcher.watch.datalayer.TapResult
import app.cue.launcher.watch.datalayer.WatchContentStore
import app.cue.launcher.wearcontract.WatchPlaceRequest
import app.cue.launcher.wearcontract.WatchTap
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

// What every tap of the app's screens needs.
@SingleIn(AppScope::class)
@Inject
class TapRunner(
    private val application: Application,
    private val store: WatchContentStore,
    private val phone: PhoneTaps,
    private val link: PhoneLink,
) {

    // The route, and the tap stamped with when the phone made the content it was drawn from.
    suspend fun routed(tap: WatchTap): Pair<WatchTap, TapRoute> {
        val content = store.content()
        val stamped = content?.let { tap.copy(generatedAt = it.generatedAt) } ?: tap
        return stamped to routeOf(content, stamped)
    }

    // The question a confirmation asks, also when the phone asked for it on content the watch had not
    // seen protected yet.
    suspend fun confirmRouteOf(tap: WatchTap): TapRoute.Confirm {
        val content = store.content()
        return routeOf(content, tap) as? TapRoute.Confirm
            ?: TapRoute.Confirm(content?.entries?.firstOrNull { it.scenarioId == tap.scenarioId }?.name.orEmpty(), null)
    }

    // A confirmation on the wrist proves the wearer of an unlocked watch meant it; a watch anyone can
    // pick up and use proves nothing, so without a screen lock nothing is confirmed here.
    fun watchSecure(): Boolean = application.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    suspend fun send(tap: WatchTap): TapResult = phone.run(tap)

    suspend fun openOnPhone(tap: WatchTap): TapResult = phone.openOnPhone(tap)

    suspend fun place(request: WatchPlaceRequest): TapResult = phone.place(request)

    suspend fun refreshContent() {
        link.refreshAfterTap()
    }
}
