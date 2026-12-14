package app.cue.launcher.watch

import android.content.Context
import java.io.File

// BENCHMARK BUILDS ONLY — benchmarkRelease and nonMinifiedRelease, which the baseline profile plugin
// derives from release; the release build has its own twin in src/releaseHooks. After
// BenchmarkSeedReceiver has run, the widget and the stack take a phone as present, so the journeys
// profile the stack the way a paired watch shows it.
object DebugHooks {

    fun phoneInRange(context: Context): Boolean? =
        if (File(context.filesDir, BENCHMARK_PHONE_FILE).exists()) true else null
}

internal const val BENCHMARK_PHONE_FILE = "benchmark_phone_in_range"
