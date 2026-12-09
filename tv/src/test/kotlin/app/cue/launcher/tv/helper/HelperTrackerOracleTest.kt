package app.cue.launcher.tv.helper

import app.cue.launcher.tv.helper.HelperTracker.Out
import app.cue.launcher.tv.helper.HelperTracker.Playback
import app.cue.launcher.tv.helper.HelperTracker.Video
import app.cue.launcher.tv.helper.TrackerWorld.Input
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

// The tracker against worlds it cannot see into (TrackerWorld): whatever it tells must be a video's own
// name, channel and length, of a video that played, at a place no further than it was watched to. How
// much of the watching it tells is measured, not required in full; the line it prints says how much.
class HelperTrackerOracleTest {

    @Test
    fun `whatever the tracker tells is a played video's own, never past where it was watched to`() {
        val runs = (1..SEEDS).map(::run)
        val violations = runs.flatMap { it.violations }
        val counted = runs.sumOf { it.counted }
        val recalled = runs.sumOf { it.recalled }
        val accurate = runs.sumOf { it.accurate }
        val leftHome = runs.sumOf { it.leftHome }
        val prompt = runs.sumOf { it.prompt }
        println(
            "HelperTrackerOracle: $SEEDS worlds, ${runs.sumOf { it.told }} records told, ${violations.size} wrong, " +
                "$recalled of $counted watches of 30 s or more told (${percent(recalled, counted)}), " +
                "$accurate within 5 s of where they ended (${percent(accurate, counted)}); " +
                "$prompt of $leftHome left with Home told so within 2 s (${percent(prompt, leftHome)})",
        )

        assertEquals(emptyList<String>(), violations.take(SHOWN_VIOLATIONS))
        assertEquals(0, runs.sumOf { it.silent }, "a log that names every route is never silent")
        assertTrue(recalled * PERCENT >= counted * MIN_RECALL_PERCENT, "recall fell to ${percent(recalled, counted)}")
        assertTrue(prompt * PERCENT >= leftHome * MIN_PROMPT_PERCENT, "Home told ${percent(prompt, leftHome)}")
    }

    @Suppress("LongParameterList")
    private class Run(
        val violations: List<String>,
        val told: Int,
        val counted: Int,
        val recalled: Int,
        val accurate: Int,
        val silent: Int,
        val leftHome: Int,
        val prompt: Int,
    )

    private fun run(seed: Int): Run {
        val world = TrackerWorld(seed)
        val feed = Feed(world).apply { world.generate(STEPS).forEach(::receive) }
        val violations = feed.told.mapNotNull { (at, video) ->
            violation(world, video)?.let { "seed $seed at $at: $it" }
        }
        val counted = world.episodes.filter {
            it.video.durationMs >= TrackerWorld.TWO_MINUTES && it.playedMs >= HALF_MINUTE &&
                it.finalPositionMs >= HALF_MINUTE
        }
        val told = counted.map { episode ->
            feed.told.filter { (at, video) ->
                video.id == episode.video.id && at in episode.startAt..episode.endAt + SLACK
            }
        }
        val accurate = counted.zip(told).count { (episode, records) -> endsAccurate(episode, records, SLACK) }
        // What the row shows by the time the launcher is up after Home.
        val leftHome = counted.zip(told).filter { (episode, _) -> episode.leftHome }
        val prompt = leftHome.count { (episode, records) -> endsAccurate(episode, records, PROMPT) }
        return Run(
            violations,
            feed.told.size,
            counted.size,
            told.count { it.isNotEmpty() },
            accurate,
            feed.silent,
            leftHome.size,
            prompt,
        )
    }

    private fun endsAccurate(episode: TrackerWorld.Episode, records: List<Pair<Long, Video>>, within: Long): Boolean {
        val last = records.lastOrNull { (at, _) -> at <= episode.endAt + within }?.second ?: return false
        return abs(last.positionMs - episode.finalPositionMs) <= SLACK / 2
    }

    private fun violation(world: TrackerWorld, video: Video): String? {
        val clip = world.catalog.firstOrNull { it.id == video.id }
        val reached = world.reached[video.id]
        return when {
            clip == null || reached == null -> "told a video that never played: $video"
            video.title != clip.title || video.channel != clip.channel || video.durationMs != clip.durationMs ->
                "told $video, which is $clip"
            video.positionMs > reached + TOLERANCE -> "told $video past ${reached / 1_000} s"
            else -> null
        }
    }

    // The helper as it receives the world: a new tracker on a restart, which looks at the session as it
    // stands and reads the log of the last ten minutes again; logcat restarting brings its last line again.
    private class Feed(private val world: TrackerWorld) {
        val told = ArrayList<Pair<Long, Video>>()
        var silent = 0
        private var tracker = HelperTracker()
        private var sessionUp = false
        private var shown: TrackerWorld.Clip? = null
        private var lastState: Playback? = null
        private var lastLine: TrackerWorld.Navigation? = null
        private val delivered = HashSet<TrackerWorld.Navigation>()

        fun receive(input: Input) {
            val now = HelperTracker.Clock(world.wallAt(input.at), input.at)
            when (input) {
                is TrackerWorld.Navigation -> if (delivered.add(input)) navigate(input, now)
                is TrackerWorld.Metadata -> {
                    sessionUp = true
                    shown = input.clip
                    take(input.at, tracker.metadata(input.clip, late = false, now))
                }
                is TrackerWorld.State -> {
                    sessionUp = true
                    lastState = input.playback
                    take(input.at, tracker.playback(input.playback, now))
                }
                is TrackerWorld.Destroyed -> {
                    sessionUp = false
                    shown = null
                    lastState = null
                    take(input.at, tracker.destroyed(now))
                }
                is TrackerWorld.Left -> take(input.at, tracker.left(now))
                is TrackerWorld.Returned -> tracker.returned(now)
                is TrackerWorld.HelperRestart -> restart(input.at, now)
                is TrackerWorld.LogRestart -> lastLine?.let { navigate(it, now) }
            }
        }

        private fun restart(at: Long, now: HelperTracker.Clock) {
            tracker = HelperTracker()
            if (sessionUp) {
                take(at, tracker.metadata(shown, late = true, now))
                lastState?.let { take(at, tracker.playback(it, now)) }
            }
            val since = now.wallMillis - REPLAY_MILLIS
            world.inputs.filterIsInstance<TrackerWorld.Navigation>()
                .filter { it.loggedAt <= at && world.wallAt(it.loggedAt) >= since }
                .sortedBy { it.loggedAt }
                .forEach { line ->
                    delivered += line
                    navigate(line, now)
                }
        }

        private fun navigate(line: TrackerWorld.Navigation, now: HelperTracker.Clock) {
            lastLine = line
            take(now.elapsedMillis, tracker.navigated(line.videoId, world.wallAt(line.loggedAt), now))
        }

        private fun HelperTracker.metadata(clip: TrackerWorld.Clip?, late: Boolean, now: HelperTracker.Clock) =
            metadata(clip?.title, clip?.channel, clip?.durationMs ?: 0, late, now)

        private fun take(at: Long, out: List<Out>) {
            out.forEach {
                when (it) {
                    is Out.Watched -> told += at to it.video
                    Out.Silent -> silent++
                }
            }
        }
    }

    private fun percent(part: Int, whole: Int) = "${if (whole == 0) 0 else part * PERCENT / whole} %"

    private companion object {
        const val SEEDS = 10_000
        const val STEPS = 40
        const val SHOWN_VIOLATIONS = 10
        const val HALF_MINUTE = 30_000L
        const val SLACK = 10_000L
        const val PROMPT = 2_000L

        // What a playing state carried on to the moment the end was learned adds: the next item's line
        // or metadata come up to 3.8 s after the switch, at up to twice the speed.
        const val TOLERANCE = 8_000L
        const val REPLAY_MILLIS = 10 * 60_000L
        const val PERCENT = 100

        // Measured at 64 %: what the safety costs is watched, not given away unnoticed.
        const val MIN_RECALL_PERCENT = 60

        // Measured at 64 %, and at 53 % with the leaving unseen: a record waiting for the next
        // navigation is one the row lacks after Home.
        const val MIN_PROMPT_PERCENT = 60
    }
}
