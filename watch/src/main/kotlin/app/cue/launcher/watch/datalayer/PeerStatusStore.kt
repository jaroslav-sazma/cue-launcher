package app.cue.launcher.watch.datalayer

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import app.cue.launcher.wearcontract.PeerCompatibility
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

enum class PeerStatus { UNKNOWN, READY, APP_MISSING, PHONE_OUTDATED, WATCH_OUTDATED }

fun peerStatusOf(compatibility: PeerCompatibility): PeerStatus = when (compatibility) {
    PeerCompatibility.COMPATIBLE -> PeerStatus.READY
    PeerCompatibility.PEER_OUTDATED -> PeerStatus.PHONE_OUTDATED
    PeerCompatibility.SELF_OUTDATED -> PeerStatus.WATCH_OUTDATED
}

@SingleIn(AppScope::class)
@Inject
class PeerStatusStore(application: Application) {

    private val preferences = application.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun status(): PeerStatus =
        preferences.getString(KEY, null)?.let { name -> PeerStatus.entries.firstOrNull { it.name == name } }
            ?: PeerStatus.UNKNOWN

    // True when it changed what the widget shows.
    fun record(status: PeerStatus): Boolean {
        if (status == PeerStatus.UNKNOWN || status == status()) return false
        preferences.edit { putString(KEY, status.name) }
        return true
    }

    private companion object {
        const val FILE = "watch_peer"
        const val KEY = "status"
    }
}
