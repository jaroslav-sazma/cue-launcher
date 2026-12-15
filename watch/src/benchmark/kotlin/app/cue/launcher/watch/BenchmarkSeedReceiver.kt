package app.cue.launcher.watch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.cue.launcher.watch.benchmark.BenchmarkSeed

// BENCHMARK BUILDS ONLY, behind DUMP so only adb sends it. Stores a content as a paired phone would
// send it — a stack of every layout, long enough to scroll, three of its cards showing Home
// Assistant states — and makes DebugHooks answer as that phone, so the journeys need no phone; the
// release APK has neither this nor its manifest entry. The phone's answers come after the delay in
// milliseconds given as delay (300 when none is), and never with -1:
//   adb shell am broadcast -f 0x20 -n app.cue.launcher/app.cue.launcher.watch.BenchmarkSeedReceiver --el delay 1500
// The work is BenchmarkSeed's, in the package the baseline profile leaves out.
class BenchmarkSeedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        BenchmarkSeed.seed(context.applicationContext, intent, goAsync())
    }
}
