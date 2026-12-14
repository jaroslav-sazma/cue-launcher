package app.cue.launcher.watch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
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

// BENCHMARK BUILDS ONLY, behind DUMP so only adb sends it. Stores a content as a paired phone would
// send it — a stack of every layout, long enough to scroll — and makes DebugHooks take the phone as
// present, so the journeys need no phone; the release APK has neither this nor its manifest entry:
//   adb shell am broadcast -f 0x20 -n app.cue.launcher/app.cue.launcher.watch.BenchmarkSeedReceiver
class BenchmarkSeedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                File(app.filesDir, BENCHMARK_PHONE_FILE).createNewFile()
                val content = seedContent(System.currentTimeMillis())
                val stored = (app as WatchApplication).graph.contentStore
                    .store(WearCodec.encode(WatchContent.serializer(), content))
                Log.i(TAG, "Seeded ${content.entries.size} entries, stored $stored")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "CueBenchmarkSeed"
    }
}

private fun seedContent(now: Long): WatchContent {
    val entries = listOf(
        entry(
            "door", "Front door", WatchLayout.TEXT_TWO_ICONS, "Front door", "Unlocked",
            "Lock" to "lock", "Open" to "door-open",
        ),
        entry(
            "home", "Home", WatchLayout.FOUR_ICONS, null, null,
            "Lights" to "lightbulb-group", "Heating" to "radiator", "Blinds" to "blinds", "Music" to "music",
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
            "climate", "Climate", WatchLayout.TEXT_TWO_ICONS, "Living room", "21.5 °C",
            "Warmer" to "thermometer", "Car" to "car-door",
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
)

private const val HORIZON_MILLIS = 48 * 3_600_000L
