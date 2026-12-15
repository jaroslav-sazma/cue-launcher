package app.cue.launcher.watch.benchmark

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.cue.launcher.watch.WatchApplication
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.WatchSemantic
import app.cue.launcher.wearcontract.WearCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

// BENCHMARK BUILDS ONLY: what BenchmarkSeedReceiver does.
object BenchmarkSeed {

    fun seed(app: Context, intent: Intent, pending: BroadcastReceiver.PendingResult) {
        val delay = intent.getLongExtra(DELAY_EXTRA, Long.MIN_VALUE)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                File(app.filesDir, BENCHMARK_PHONE_FILE).createNewFile()
                val delayFile = File(app.filesDir, BENCHMARK_DELAY_FILE)
                if (delay == Long.MIN_VALUE) delayFile.delete() else delayFile.writeText(delay.toString())
                val content = seedContent(System.currentTimeMillis())
                val stored = (app as WatchApplication).graph.contentStore
                    .store(WearCodec.encode(WatchContent.serializer(), content))
                Log.i(TAG, "Seeded ${content.entries.size} entries, stored $stored, phone's delay $delay")
            } finally {
                pending.finish()
            }
        }
    }

    private const val TAG = "CueBenchmarkSeed"
    private const val DELAY_EXTRA = "delay"
}

internal fun seedContent(now: Long): WatchContent {
    val entries = listOf(
        entry(
            "door", "Front door", WatchLayout.TEXT_TWO_ICONS, "Front door", "–",
            "Lock" to "lock", "Open" to "door-open", haLive = true,
        ),
        entry(
            "home", "Home", WatchLayout.FOUR_ICONS, null, null,
            "Lights" to "lightbulb-group", "Heating" to "radiator", "Blinds" to "blinds", "Music" to "music",
            haLive = true,
        ),
        entry("dnd", "Do Not Disturb", WatchLayout.ICON_TEXT, null, null, "Do Not Disturb" to "minus-circle"),
        entry(
            "standup", "Stand-up", WatchLayout.TEXT_ONLY, "Stand-up in room 4", "08:20–08:35",
            "Details" to "account-group",
        ),
        entry(
            "parking", "Parking", WatchLayout.TEXT_TWO_ICONS, "Level 2, spot 14", null,
            "Show" to "map-marker", "Forget" to "delete",
        ),
        entry("gym", "Gym", WatchLayout.ICON_TEXT, null, null, "Start workout" to "dumbbell"),
        entry("mac", "Mac", WatchLayout.TEXT_TWO_ICONS, "MacBook", "Unlocked", "Lock" to "laptop", "Sleep" to "sleep"),
        entry(
            "garden", "Garden", WatchLayout.FOUR_ICONS, null, null,
            "Sprinkler" to "sprinkler", "Lamp" to "lamp", "Gate" to "gate", "Pump" to "water-pump",
        ),
        entry("commute", "Commute", WatchLayout.TEXT_ONLY, "Train at 7:42", "Platform 3", "Route" to "train"),
        entry("focus", "Focus", WatchLayout.ICON_TEXT, null, null, "Focus mode" to "target"),
        entry(
            "climate", "Climate", WatchLayout.TEXT_TWO_ICONS, "Living room", "–",
            "Warmer" to "thermometer", "Car" to "car-door", haLive = true,
        ),
    )
    return WatchContent(
        generatedAt = now,
        horizonEnd = now + HORIZON_MILLIS,
        entries = entries.mapIndexed { order, entry -> entry.copy(order = order) },
    )
}

@Suppress("LongParameterList")
private fun entry(
    id: String,
    name: String,
    layout: WatchLayout,
    text: String?,
    text2: String?,
    vararg items: Pair<String, String>,
    haLive: Boolean = false,
) = WatchContentEntry(
    scenarioId = id,
    order = 0,
    name = name,
    isStatic = true,
    validFrom = 0L,
    layout = layout,
    text = text,
    text2 = text2,
    semantic = WatchSemantic.UNSPECIFIED,
    items = items.mapIndexed { index, (label, glyph) ->
        WatchContentItem(index, label, itemKey = "$id-$index", glyphs = listOf(glyph), run = WatchRunClass.PHONE)
    },
    haLive = haLive,
)

private const val HORIZON_MILLIS = 48 * 3_600_000L
