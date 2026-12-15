package app.cue.launcher.system.watch

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import app.cue.launcher.data.settings.SettingsRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

@SingleIn(AppScope::class)
@Inject
class WatchSeen(settings: SettingsRepository) :
    WatchSeenCache(
        stored = { settings.watchSeen.first() },
        store = { settings.setWatchSeen() },
        clear = { settings.clearWatchSeen() },
    )

// The last content put, so a process woken for an event does not put the same content again, with
// what it was made of, so a notification that changed none of it builds nothing, and what the widget
// draws of it, so the next put is urgent only when that changed.
@SingleIn(AppScope::class)
@Inject
class WatchPutFile(private val application: Application) : WatchPutMemory {

    private val preferences by lazy { application.getSharedPreferences(FILE, Context.MODE_PRIVATE) }

    override fun last(): WatchPut? {
        val hash = preferences.getString(KEY_HASH, null) ?: return null
        return WatchPut(
            hash = hash,
            at = preferences.getLong(KEY_AT, 0L),
            inputs = preferences.getString(KEY_INPUTS, null),
            drawn = preferences.getString(KEY_DRAWN, null),
        )
    }

    override fun remember(put: WatchPut) {
        preferences.edit {
            putString(KEY_HASH, put.hash).putLong(KEY_AT, put.at)
            if (put.inputs == null) remove(KEY_INPUTS) else putString(KEY_INPUTS, put.inputs)
            if (put.drawn == null) remove(KEY_DRAWN) else putString(KEY_DRAWN, put.drawn)
        }
    }

    fun forget() {
        preferences.edit(commit = true) { clear() }
    }

    private companion object {
        const val FILE = "watch_mirror"
        const val KEY_HASH = "hash"
        const val KEY_AT = "at"
        const val KEY_INPUTS = "inputs"
        const val KEY_DRAWN = "drawn"
    }
}

// When the user last closed each scenario's tile on the phone. The engine keeps no trace of a close
// — the activation is simply gone — yet the watch replays a set time by the clock and would bring
// the closed tile back. Only with a watch seen, and only as long as a replay reaches back. A close
// replaces the one before it: whatever an earlier close ended was over by the later one, so the
// replay never needs it to get the time from now on right.
@SingleIn(AppScope::class)
@Inject
class WatchDismissals(
    private val application: Application,
    private val seen: WatchSeen,
) {

    private val preferences by lazy { application.getSharedPreferences(FILE, Context.MODE_PRIVATE) }

    private val revision = MutableStateFlow(0)

    val changes: StateFlow<Int> = revision.asStateFlow()

    suspend fun record(scenarioId: String, at: Long) {
        if (seen.ruledOut || !seen.read()) return
        preferences.edit { putLong(scenarioId, at) }
        revision.value++
    }

    fun recent(now: Long): Map<String, Long> {
        val all = preferences.all.mapNotNull { (id, at) -> (at as? Long)?.let { id to it } }.toMap()
        val (kept, stale) = all.entries.partition { it.value >= now - KEPT_MILLIS }
        if (stale.isNotEmpty()) preferences.edit { stale.forEach { remove(it.key) } }
        return kept.associate { it.key to it.value }
    }

    fun forget() {
        preferences.edit(commit = true) { clear() }
        revision.value++
    }

    private companion object {
        const val FILE = "watch_dismissals"

        // Past the replay's reach of a week and a day.
        const val KEPT_MILLIS = 9 * 24 * 3_600_000L
    }
}
