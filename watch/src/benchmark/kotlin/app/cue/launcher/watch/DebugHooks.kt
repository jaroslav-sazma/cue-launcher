package app.cue.launcher.watch

import android.content.Context
import app.cue.launcher.watch.benchmark.BenchmarkPhone
import com.google.android.gms.wearable.Node

// BENCHMARK BUILDS ONLY — benchmarkRelease and nonMinifiedRelease, which the baseline profile plugin
// derives from release; the release build has its own twin in src/releaseHooks. After
// BenchmarkSeedReceiver has run, the Data Layer finds a phone that answers the hello, the content
// request and the Home Assistant states as Cue: on a paired phone would (BenchmarkPhone), so the
// journeys run the real start path: only the phone's answers are made up, never a call skipped.
// Nothing but delegation here, so the profile's filter can leave this class out by its name.
object DebugHooks {

    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter")
    fun phoneInRange(context: Context): Boolean? = null

    fun phoneNodes(context: Context): List<Node> = BenchmarkPhone.nodes(context)

    suspend fun phoneAnswer(context: Context, path: String, request: ByteArray): ByteArray? =
        BenchmarkPhone.answer(context, path, request)
}
