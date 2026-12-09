package app.cue.launcher.tv.helper

import app.cue.launcher.tv.helper.HelperTracker.Play
import app.cue.launcher.tv.helper.HelperTracker.Playback
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

// A YouTube for TV the tracker cannot see into, for HelperTrackerOracleTest: one viewer's evening of
// videos (short ones, unavailable ones, ones sharing a title or a length), pre-roll and mid-roll ads,
// pauses, seeks, double speed, autoplay, browsing, Home and coming back, a glance away while a video
// plays on, with the helper restarting, logcat restarting and the wall clock jumping — turned into
// what the helper would receive: the log's navigations, YouTube leaving and coming back to the screen
// and the session's changes in either order a few seconds apart, some further, and the true positions
// they come from. The session ends with Cobalt's player, on Home and now and then on leaving a video.
// What it promises, and the tracker relies on:
// - every navigation is logged, in order; a video's metadata show from at most ten seconds before its
//   navigation's line, or at most twenty after it;
// - one session's changes arrive in the order they happen; an item's playing state comes within
//   0.8 s of its metadata;
// - an ad shows once per navigation; a mid-roll ad (videos of eight minutes or more) is shorter than
//   its video;
// - nobody leaves during a pre-roll ad of two minutes or more once it has shown for 20 s;
// - a session that comes back without a navigation shows the video it was left on;
// - a session that outlives Home says that it stopped, and YouTube leaving the screen is seen then;
// - a video that plays on while YouTube is away neither ends nor reaches an ad meanwhile;
// - different videos never share title, channel and length all three;
// - a viewer acts no sooner than five seconds after anything started;
// - the helper does not restart while lines logged before the clock was set back would read as recent.
internal class TrackerWorld(seed: Int) {

    data class Clip(val id: String?, val title: String, val channel: String, val durationMs: Long)

    sealed interface Input {
        val at: Long
    }

    data class Navigation(override val at: Long, val loggedAt: Long, val videoId: String?) : Input

    data class Metadata(override val at: Long, val clip: Clip?) : Input

    data class State(override val at: Long, val playback: Playback) : Input

    data class Destroyed(override val at: Long) : Input

    data class Left(override val at: Long) : Input

    data class Returned(override val at: Long) : Input

    data class HelperRestart(override val at: Long) : Input

    data class LogRestart(override val at: Long) : Input

    class Episode(val video: Clip, val startAt: Long) {
        var endAt = Long.MAX_VALUE
        var playedMs = 0L
        var finalPositionMs = 0L
        var leftHome = false
    }

    private class Item(
        val clip: Clip,
        var positionMs: Long,
        var sinceAt: Long,
        val rate: Float,
        val startedAt: Long,
        val preRoll: Boolean,
    ) {
        var playing = true
        var skipAt: Long? = null

        fun positionAt(at: Long): Long =
            if (playing) min(clip.durationMs, positionMs + ((at - sinceAt) * rate).toLong()) else positionMs

        fun endAt(): Long = sinceAt + ((clip.durationMs - positionMs) / rate).toLong()
    }

    private val random = Random(seed)
    val catalog: List<Clip> = catalog()
    val inputs = ArrayList<Input>()
    val reached = HashMap<String, Long>()
    val episodes = ArrayList<Episode>()
    private val offsets = mutableListOf(0L to 0L)

    private var t = 0L
    private var calmFrom = 0L
    private var lastLogged = Long.MIN_VALUE
    private var lastNavArrival = Long.MIN_VALUE
    private var adCount = 0
    private var midRollNext = false
    private var noRestartUntil = Long.MIN_VALUE
    private var lastSessionArrival = Long.MIN_VALUE

    private var sessionUp = false
    private var routeVideo: Clip? = null
    private var onRoute = false
    private var on: Item? = null
    private val queue = ArrayDeque<Clip>()
    private val cues = ArrayList<Long>()
    private val resume = HashMap<String, Long>()
    private var episode: Episode? = null
    private var rate = 1f

    fun wallAt(elapsed: Long): Long = BASE_WALL + elapsed + offsets.last { it.first <= elapsed }.second

    fun generate(steps: Int): List<Input> {
        repeat(steps) {
            step()
            if (chance(RESTART_CHANCE)) restart(t + between(0, 2_000))
            if (chance(LOG_RESTART_CHANCE)) inputs += LogRestart(t + between(0, 2_000))
        }
        while (sessionUp && on?.let { it.preRoll && it.clip.durationMs >= TWO_MINUTES } == true) {
            t = max(t, on!!.endAt())
            freeze(t)
            startNext(t)
        }
        t = max(t, calmFrom)
        if (sessionUp) home()
        return inputs.sortedBy { it.at }
    }

    private fun step() {
        val item = on
        when {
            !sessionUp -> comeBack()
            !onRoute || item == null -> idle()
            item.clip.id == null -> adStep(item)
            else -> videoStep(item)
        }
    }

    // On a page other than a video's, or on a video that never plays.
    private fun idle() {
        t = max(t + between(3_000, 60_000), calmFrom)
        if (chance(0.2)) home() else watch(pick())
    }

    private fun comeBack() {
        val away = logUniform(10_000, 2 * 60 * 60_000)
        if (away > 20_000 && chance(0.2)) jump(t + away / 2)
        if (chance(0.15)) restart(t + away * 3 / 4)
        t += away
        inputs += Returned(t)
        val video = routeVideo
        if (onRoute && video != null && chance(0.4)) {
            sessionUp = true
            queue.clear()
            queue += video
            startNext(t)
        } else {
            watch(pick())
        }
    }

    private fun videoStep(item: Item) {
        val actAt = max(t + logUniform(5_000, 6 * 60_000), calmFrom)
        if (!item.playing) {
            t = actAt
            when {
                chance(0.7) -> play(item, playing = true)
                else -> leave()
            }
            return
        }
        val cue = cues.firstOrNull { it > item.positionAt(t) }
        val cueAt = cue?.let { item.sinceAt + ((it - item.positionMs) / item.rate).toLong() }
        val endAt = item.endAt()
        when {
            cueAt != null && cueAt <= min(actAt, endAt) -> midRoll(item, cueAt, cue)
            endAt <= actAt -> autoplay(item, endAt)
            else -> {
                t = actAt
                act(item)
            }
        }
    }

    private fun act(item: Item) {
        when (random.nextInt(10)) {
            0, 1, 2 -> play(item, playing = false)
            3 -> seek(item)
            4 -> if (item.rate == 1f && chance(0.2)) rate(item) else seek(item)
            5 -> if (chance(GLANCE_CHANCE)) glance(item) else leave()
            else -> leave()
        }
    }

    // Something else takes the screen for a while — the TV's settings, an input — and the video plays on
    // under it, saying nothing new when YouTube is back; never across its end or a mid-roll ad.
    private fun glance(item: Item) {
        val cue = cues.firstOrNull { it > item.positionAt(t) }
        val cueAt = cue?.let { item.sinceAt + ((it - item.positionMs) / item.rate).toLong() } ?: Long.MAX_VALUE
        val back = t + logUniform(2_000, 3 * 60_000)
        if (back + CALM >= min(cueAt, item.endAt())) return seek(item)
        inputs += Left(t + between(0, 500))
        inputs += Returned(back)
        t = back
    }

    private fun adStep(item: Item) {
        val long = item.clip.durationMs >= TWO_MINUTES
        val endAt = max(t, min(item.skipAt ?: Long.MAX_VALUE, if (item.playing) item.endAt() else Long.MAX_VALUE))
        val actAt = max(t + logUniform(2_000, 60_000), calmFrom)
        val mayLeave = !(item.preRoll && long) || actAt - item.startedAt < 20_000
        if (endAt <= actAt) {
            t = endAt
            freeze(t)
            startNext(t + between(0, 500))
            return
        }
        t = actAt
        when {
            !item.playing -> play(item, playing = true)
            chance(0.3) -> play(item, playing = false)
            mayLeave && chance(0.3) -> leave()
            else -> {
                t = if (item.playing) max(t, item.endAt()) else t
                freeze(t)
                startNext(t + between(0, 500))
            }
        }
    }

    private fun leave() {
        when (random.nextInt(10)) {
            0, 1 -> browse()
            2, 3, 4 -> home()
            else -> watch(pick())
        }
    }

    private fun pick(): Clip? = when {
        chance(0.05) -> null
        chance(0.15) && routeVideo != null -> routeVideo
        else -> catalog[random.nextInt(catalog.size)]
    }

    // Cobalt's session lives as long as its player, which a new video may build anew.
    private fun watch(video: Clip?) {
        val switchAt = t
        stopWhatPlays(switchAt)
        if (on != null && chance(PLAYER_ENDS_CHANCE)) inputs += Destroyed(session(switchAt + between(0, 300)))
        val (navAfter, metaAfter) = if (video == null) between(0, 3_000) to 0L else navigationAndMetadata()
        log(video?.id ?: "gone${(adCount++).toString().padStart(GONE_DIGITS, '0')}", switchAt + navAfter)
        onRoute = true
        routeVideo = video
        queue.clear()
        on = null
        if (video == null) {
            calmFrom = max(calmFrom, lastLogged + CALM)
            return
        }
        sessionUp = true
        rate = if (chance(0.15)) 2f else 1f
        cues.clear()
        if (video.durationMs >= MID_ROLL_MIN) cues += listOf(video.durationMs * 2 / 5, video.durationMs * 3 / 4)
        val ads = preRoll()
        val first = switchAt + metaAfter
        if (ads.isNotEmpty() && chance(0.2)) {
            meta(first, video)
            queue += ads + video
            startNext(first + between(500, 2_000))
        } else {
            queue += ads + video
            startNext(first)
        }
        calmFrom = max(calmFrom, lastLogged + CALM)
    }

    // In either order a few seconds apart; now and then the metadata long after the line (loading),
    // or the line well after the metadata.
    private fun navigationAndMetadata(): Pair<Long, Long> = when (random.nextInt(20)) {
        in 0..12 -> between(0, 3_000) to between(0, 3_000)
        in 13..15 -> between(0, 1_000) to between(3_500, 20_000)
        in 16..17 -> between(0, 500).let { meta -> meta + between(3_500, 10_000) to meta }
        else -> between(0, 800) to between(0, 800)
    }

    private fun preRoll(): List<Clip> {
        if (!chance(0.35)) return emptyList()
        return List(if (chance(0.3)) 2 else 1) { ad(longest = Long.MAX_VALUE) }
    }

    private fun ad(longest: Long): Clip {
        val long = chance(0.4)
        val duration = if (long) between(150_000, 300_000) else between(6_000, 90_000)
        val index = adCount++
        return Clip(null, "Ad $index", "Advertiser $index", min(duration, longest))
    }

    private fun midRoll(item: Item, at: Long, cue: Long) {
        t = at
        freeze(at)
        cues.remove(cue)
        resume[item.clip.id!!] = item.positionMs
        queue.addFirst(item.clip)
        queue.addFirst(ad(longest = item.clip.durationMs - 1))
        midRollNext = true
        startNext(at + between(0, 300))
    }

    private fun autoplay(item: Item, at: Long) {
        t = at
        freeze(at)
        item.playing = false
        resume[item.clip.id!!] = 0
        if (chance(0.3)) state(at, item)
        t += between(0, 8_000)
        watch(pick())
    }

    private fun browse() {
        stopWhatPlays(t)
        if (on != null && chance(PLAYER_ENDS_CHANCE)) {
            inputs += Destroyed(session(t + between(0, 300)))
            on = null
        }
        log(null, t + between(0, 1_000))
        onRoute = false
        routeVideo = null
        calmFrom = max(calmFrom, lastLogged + CALM)
    }

    // YouTube leaves the screen and its session ends a moment later — or lingers, paused. The helper
    // now and then misses the leaving, but not of a session that lingers.
    private fun home() {
        val lingers = chance(LINGER_CHANCE)
        episode?.leftHome = true
        stopWhatPlays(t, stopState = if (lingers) 1.0 else 0.6)
        if (lingers || chance(LEFT_SEEN_CHANCE)) inputs += Left(t + between(0, 1_000))
        if (!lingers) inputs += Destroyed(session(t + between(200, 1_000)))
        t += 1_000
        sessionUp = false
        on = null
        queue.clear()
    }

    // What plays stops where it stands, and the episode with it; the session may say so.
    private fun stopWhatPlays(at: Long, stopState: Double = 0.4) {
        val item = on
        if (item != null) {
            freeze(at)
            item.clip.id?.let { resume[it] = item.positionMs }
            if (item.playing) {
                item.playing = false
                if (chance(stopState)) state(at + between(0, 200), item)
            }
        }
        episode?.let { it.endAt = at }
        episode = null
    }

    private fun startNext(at: Long) {
        val clip = queue.removeFirstOrNull() ?: return
        val id = clip.id
        val position = if (id == null) 0L else resume[id]?.takeIf { it < clip.durationMs - 10_000 } ?: 0L
        val skippable = id == null && clip.durationMs >= TWO_MINUTES && chance(0.6)
        val skipAt = if (skippable) at + between(5_000, 15_000) else null
        val preRoll = id == null && !midRollNext
        val item = Item(clip, position, at, if (id == null) 1f else rate, at, preRoll)
        item.skipAt = skipAt
        midRollNext = false
        on = item
        t = at
        if (id != null && episode == null) episode = Episode(clip, at).also(episodes::add)
        val metaAt = at + between(0, 800)
        val stateAt = at + between(0, 800)
        val shown = clip.takeUnless { id == null && chance(0.1) }
        if (metaAt <= stateAt) meta(metaAt, shown)
        state(stateAt, item)
        if (metaAt > stateAt) meta(metaAt, shown)
        calmFrom = max(calmFrom, at + CALM)
    }

    private fun play(item: Item, playing: Boolean) {
        freeze(t)
        item.playing = playing
        state(t, item)
    }

    private fun seek(item: Item) {
        freeze(t)
        item.positionMs = between(0, item.clip.durationMs - 10_000)
        item.clip.id?.let { reached[it] = max(reached[it] ?: 0, item.positionMs) }
        state(t, item)
    }

    private fun rate(item: Item) {
        freeze(t)
        val faster = Item(item.clip, item.positionMs, t, 2f, item.startedAt, item.preRoll)
        on = faster
        state(t, faster)
    }

    // The position up to `at`, into what was reached and played.
    private fun freeze(at: Long) {
        val item = on ?: return
        val position = item.positionAt(at)
        val id = item.clip.id
        if (id != null) {
            reached[id] = max(reached[id] ?: 0, position)
            episode?.let {
                if (item.playing) it.playedMs += position - item.positionMs
                it.finalPositionMs = position
            }
        }
        item.positionMs = position
        item.sinceAt = at
    }

    private fun state(at: Long, item: Item) {
        val position = item.positionAt(at)
        val play = if (item.playing) Play.Playing else Play.Stopped
        val speed = if (item.playing) item.rate else 0f
        inputs += State(session(at + between(0, 200)), Playback(play, position, at, speed))
    }

    private fun meta(at: Long, clip: Clip?) {
        inputs += Metadata(session(at), clip)
    }

    // One session's changes arrive in the order they happen.
    private fun session(at: Long): Long = max(at, lastSessionArrival + 1).also { lastSessionArrival = it }

    private fun log(videoId: String?, at: Long) {
        val logged = max(at, lastLogged + 500)
        val arrival = max(logged + between(0, 1_500), lastNavArrival + 1)
        lastLogged = logged
        lastNavArrival = arrival
        inputs += Navigation(arrival, logged, videoId)
    }

    // Set back, the clock makes the lines logged before it look recent to a first read of the log, which
    // takes them by their time (a limit of the helper's): no restart while they would.
    private fun jump(at: Long) {
        val shift = (if (chance(0.5)) -1 else 1) * logUniform(10 * 60_000, 2 * 60 * 60_000)
        offsets += at to (offsets.last().second + shift)
        if (shift < 0) noRestartUntil = max(noRestartUntil, at - shift + REPLAY + 60_000)
    }

    private fun restart(at: Long) {
        if (at > noRestartUntil) inputs += HelperRestart(at)
    }

    // Titles, lengths and channels drawn from small pools, so that videos share any two of them.
    private fun catalog(): List<Clip> {
        val clips = ArrayList<Clip>()
        while (clips.size < CATALOG_SIZE) {
            val clip = Clip(
                "video${clips.size.toString().padStart(VIDEO_DIGITS, '0')}",
                TITLES[random.nextInt(TITLES.size)],
                CHANNELS[random.nextInt(CHANNELS.size)],
                DURATIONS[random.nextInt(DURATIONS.size)],
            )
            if (clips.none { it.copy(id = null) == clip.copy(id = null) }) clips += clip
        }
        return clips
    }

    private fun chance(p: Double) = random.nextDouble() < p

    private fun between(from: Long, to: Long): Long = if (to <= from) from else random.nextLong(from, to + 1)

    private fun between(from: Int, to: Int): Long = between(from.toLong(), to.toLong())

    private fun logUniform(from: Int, to: Int): Long =
        exp(random.nextDouble(ln(from.toDouble()), ln(to.toDouble()))).toLong()

    companion object {
        const val BASE_WALL = 1_760_000_000_000L
        const val TWO_MINUTES = 120_000L
        private const val CALM = 5_000L
        private const val REPLAY = 10 * 60_000L
        private const val MID_ROLL_MIN = 8 * 60_000L
        private const val CATALOG_SIZE = 8
        private const val VIDEO_DIGITS = 6
        private const val GONE_DIGITS = 7
        private const val GLANCE_CHANCE = 0.5
        private const val LINGER_CHANCE = 0.25
        private const val LEFT_SEEN_CHANCE = 0.9
        private const val PLAYER_ENDS_CHANCE = 0.5
        private const val RESTART_CHANCE = 0.03
        private const val LOG_RESTART_CHANCE = 0.03
        private val TITLES = listOf("Morning news", "Lecture", "Cats", "Live set", "Review")
        private val CHANNELS = listOf("Channel One", "Channel Two")
        private val DURATIONS = listOf(45_000L, 90_000L, 180_000L, 360_000L, 600_000L, 1_500_000L)
    }
}
