package app.cue.launcher.watch.benchmark

import android.content.Context
import app.cue.launcher.watch.BuildConfig
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchHaCardState
import app.cue.launcher.wearcontract.WatchHaItemState
import app.cue.launcher.wearcontract.WatchHaReply
import app.cue.launcher.wearcontract.WatchHaRequest
import app.cue.launcher.wearcontract.WearCodec
import app.cue.launcher.wearcontract.WearPaths
import app.cue.launcher.wearcontract.helloReply
import com.google.android.gms.wearable.Node
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

// BENCHMARK BUILDS ONLY, behind the benchmark DebugHooks. Everything the made-up phone does lives in
// this package, which the baseline profile leaves out (baselineProfile's filter in the module's
// build): a release app never runs it.
object BenchmarkPhone : Node {

    override fun getDisplayName(): String = "Benchmark phone"

    override fun getId(): String = "benchmark"

    override fun isNearby(): Boolean = true

    fun nodes(context: Context): List<Node> = if (seeded(context)) listOf(this) else emptyList()

    // The phone takes the delay the seed set (half for the hello, half for the content) or never
    // answers.
    suspend fun answer(context: Context, path: String, request: ByteArray): ByteArray? {
        if (!seeded(context)) return null
        return when (path) {
            WearPaths.HELLO -> answerAfter(context) { helloReply(BuildConfig.VERSION_CODE.toLong()) }
            WearPaths.CONTENT_REQUEST -> answerAfter(context) {
                WearCodec.encode(WatchContent.serializer(), seedContent(System.currentTimeMillis()))
            }
            WearPaths.HA_STATES -> {
                delay(HA_DELAY_MS)
                WearCodec.decode(WatchHaRequest.serializer(), request)?.let { haReply(it, haReplies.incrementAndGet()) }
            }
            else -> null
        }
    }

    private suspend fun answerAfter(context: Context, answer: () -> ByteArray): ByteArray {
        val total = File(context.filesDir, BENCHMARK_DELAY_FILE).takeIf(File::exists)?.readText()?.trim()?.toLongOrNull()
            ?: DEFAULT_DELAY_MS
        if (total < 0) awaitCancellation()
        delay(total / 2)
        return answer()
    }

    private fun seeded(context: Context) = File(context.filesDir, BENCHMARK_PHONE_FILE).exists()

    private val haReplies = AtomicInteger()

    private const val DEFAULT_DELAY_MS = 300L
    private const val HA_DELAY_MS = 120L
}

// Every few answers one card's state changes and another's text, as a house would; the rest stay.
private fun haReply(request: WatchHaRequest, count: Int): ByteArray {
    val cards = request.cards.map { card ->
        WatchHaCardState(
            scenarioId = card.scenarioId,
            text2 = when (card.scenarioId) {
                "climate" -> "21.${count % TENTHS} °C"
                "door" -> "Locked"
                else -> null
            },
            items = card.itemKeys.mapIndexed { index, key ->
                val on = card.scenarioId != "home" || index != 0 || (count / LIGHT_EVERY) % 2 == 0
                WatchHaItemState(
                    index = index,
                    itemKey = key,
                    state = if (card.scenarioId == "door") "locked" else if (on) "on" else "off",
                    active = on,
                )
            },
        )
    }
    return WearCodec.encode(WatchHaReply.serializer(), WatchHaReply(cards = cards))
}

internal const val BENCHMARK_PHONE_FILE = "benchmark_phone_in_range"
internal const val BENCHMARK_DELAY_FILE = "benchmark_phone_delay"
private const val TENTHS = 10
private const val LIGHT_EVERY = 3
