package app.cue.launcher.tv.helper

import app.cue.launcher.tv.continuewatching.YOUTUBE_MIN_DURATION_MS
import kotlin.math.abs

// One profile's YouTube, put together from two halves that each lack what the other has (design
// §5.1, review D4): the log names the video but not where it stands, the media session says where it
// stands but not which video it is. Times compare by the wall clock, the log's own time against the
// moment a change arrived; the order Cobalt does the two in is not known.
//
// A wrong name or place told is worse than none, so a navigation's video is a guess until the
// alternatives are ruled out; HelperTrackerOracleTest holds the tracker to never telling another's:
// - the first metadata of a length the launcher keeps that changed after the navigation's line, or at
//   most a moment before it, are the guess; anything shorter is an ad and is never named. Metadata
//   that may have been its video and did not become the guess leave the navigation unnamed;
// - metadata changed a moment before the next navigation's line are that one's, never this one's;
// - other metadata are an ad, which ends the guess's run where it stood; only longer ones replace a
//   guess not yet confirmed (a pre-roll ad gives way to its video; a mid-roll ad is taken to be
//   shorter than the video it is in);
// - the guess is confirmed by coming back after an ad within the session, or by having shown for half
//   a minute when the navigation or the session ends or YouTube leaves the screen — the next video's
//   metadata are taken never to come that far ahead of its line. Until then nothing of it is told, a
//   pause included;
// - metadata already shown when the helper first looks name nothing.
// Open: leaving during a pre-roll ad of two minutes or more after half a minute of it names the ad.
// Each event returns what to tell the launcher. Runs on the helper's one thread.
@Suppress("TooManyFunctions", "ReturnCount") // one per event and the steps they share; early for no change
internal class HelperTracker(private val silentAfter: Int = SILENT_AFTER) {

    init {
        require(silentAfter in 0 until KEPT_SILENT_TITLES) { "silentAfter must stay under $KEPT_SILENT_TITLES" }
    }

    enum class Play { Playing, Stopped, Other }

    data class Playback(val play: Play, val positionMs: Long, val updatedElapsed: Long, val speed: Float)

    data class Clock(val wallMillis: Long, val elapsedMillis: Long) {
        fun elapsedAt(wallMillis: Long): Long = elapsedMillis - (this.wallMillis - wallMillis)

        val offset: Long get() = wallMillis - elapsedMillis
    }

    data class Video(
        val id: String,
        val title: String,
        val channel: String?,
        val positionMs: Long,
        val durationMs: Long,
        val atMillis: Long,
    )

    sealed interface Out {
        data class Watched(val video: Video) : Out

        data object Silent : Out
    }

    private data class Nav(val videoId: String?, val wallMillis: Long)

    // late: already shown when the session was first looked at, so when it changed is not known.
    private data class Meta(
        val title: String,
        val channel: String?,
        val durationMs: Long,
        val wallMillis: Long,
        val late: Boolean,
    ) {
        fun sameAs(other: Meta?): Boolean =
            other != null && title == other.title && channel == other.channel && durationMs == other.durationMs

        val kept: Boolean get() = durationMs >= YOUTUBE_MIN_DURATION_MS
    }

    // runSince: when it began to show this time, null while anything else shows; interrupted: an ad
    // showed after that run within the session; held: where it stood when that run ended, told once it
    // is confirmed.
    private data class Guess(
        val id: String,
        val meta: Meta,
        val runSince: Long?,
        val confirmed: Boolean,
        val formedAt: Long = runSince ?: meta.wallMillis,
        val interrupted: Boolean = false,
        val held: Video? = null,
    )

    private data class Seen(val wallMillis: Long, val playback: Playback)

    private var nav: Nav? = null
    private val recentNavs = ArrayDeque<Pair<Long, String?>>()
    private var guess: Guess? = null

    // Metadata the launcher would keep showed under the navigation without becoming its guess, or were
    // already shown at the first look: they may have been its video, so whatever comes later may be an
    // ad in it, and nothing else becomes its guess.
    private var spent = false

    // The changes of metadata of the last seconds, each with the guess as it stood before it: a
    // navigation logged a moment after some takes them for its own, ends the guess where the first
    // began and goes through them again — unless that first one was the first change under this
    // navigation with no guess before it, which may as well be this one's video: then they are
    // neither's.
    private data class Change(val meta: Meta?, val at: Long, val before: Guess?, val first: Boolean)

    private val changes = ArrayDeque<Change>()
    private var changedUnderNav = false

    // The previous navigation's guess as it ended: its metadata are never the next one's video, and
    // coming back to its id while they still show pairs them again. lastOwn: surely that navigation's —
    // confirmed, or changed within a moment of its line — and so no early sign of the next one's.
    private var last: Guess? = null
    private var lastOwn = false

    // What the session shows, and the video of the navigation it changed under.
    private var meta: Meta? = null
    private var metaUnder: String? = null
    private val states = ArrayDeque<Seen>()
    private var clockOffset: Long? = null
    private var lastSent: Pair<String, Long>? = null

    // Whether the log has named any route at all, and the titles the session moved through while it had
    // not, an interlude dropped once the session comes back to the title before it. silentFrom: when the
    // session had moved on far enough; told once no line came for as long as a video's line may lag
    // behind its metadata.
    private var navigationSeen = false
    private val silentTitles = ArrayList<String>()
    private var silentFrom: Long? = null

    // A line logcat brings again — the ones its restart begins from — is no new navigation, and neither
    // is an older line; a wall clock set back moves what is kept back with it (followClock). A line
    // from ahead of now was logged before the clock was set back, which a first read cannot follow.
    fun navigated(videoId: String?, wallMillis: Long, now: Clock): List<Out> {
        followClock(now)
        if (!newLine(videoId, wallMillis, now)) return emptyList()
        navigationSeen = true
        silentTitles.clear()
        silentFrom = null
        val watch = Nav(videoId, wallMillis)
        val shown = meta
        if (shown != null && shown.late && wallMillis <= shown.wallMillis) {
            replayed(watch)
            return emptyList()
        }
        return switchedTo(watch, shown, now)
    }

    // The previous navigation ends where the changes the new one takes for its own began, or at its
    // line; the new one goes through those changes again, or looks at what has shown since before.
    private fun switchedTo(watch: Nav, shown: Meta?, now: Clock): List<Out> {
        val previous = nav
        val taken = changes.filter { it.at >= watch.wallMillis - BEFORE_MILLIS }
        val first = taken.firstOrNull()
        val out = ArrayList<Out>(1)
        val endWall = minOf(first?.at ?: watch.wallMillis, watch.wallMillis)
        ended(previous, if (first != null) first.before else guess, endWall, now)?.let(out::add)
        val neither = first != null && first.before == null && first.first && previous?.videoId != null
        nav = watch
        spent = false
        guess = null
        changes.clear()
        changedUnderNav = false
        when {
            first == null -> shownAt(watch, shown)
            neither -> spent = taken.any { it.meta?.kept == true }
            else -> taken.forEach { change -> showing(change.meta, change.at, now)?.let(out::add) }
        }
        if (first != null) metaUnder = watch.videoId
        return out
    }

    private fun newLine(videoId: String?, wallMillis: Long, now: Clock): Boolean {
        val key = wallMillis to videoId
        if (key in recentNavs || wallMillis > now.wallMillis + CLOCK_JUMP_MILLIS) return false
        if (wallMillis <= (nav?.wallMillis ?: Long.MIN_VALUE)) return false
        recentNavs.addLast(key)
        while (recentNavs.size > KEPT_NAVS) recentNavs.removeFirst()
        return true
    }

    // What the session showed since before a navigation that took no change for its own.
    private fun shownAt(watch: Nav, shown: Meta?) {
        guess = shown?.let { fresh(it, since = watch.wallMillis) }
        spent = guess == null && shown != null && mayBeItsVideo(shown, watch.videoId, watch.wallMillis)
    }

    fun metadata(title: String?, channel: String?, durationMs: Long, late: Boolean, now: Clock): List<Out> {
        followClock(now)
        val next = title?.takeIf { it.isNotBlank() }?.let { Meta(it, channel, durationMs, now.wallMillis, late) }
        if (next == null && meta == null) return emptyList()
        if (next != null && next.sameAs(meta)) return emptyList()
        meta = next
        metaUnder = nav?.videoId?.takeUnless { late }
        val out = ArrayList<Out>(1)
        if (next != null && late) spent = true
        showing(next, now.wallMillis, now)?.let(out::add)
        if (next != null && !navigationSeen && next.kept) movedOn(next.title, now.wallMillis)
        silentDue(now)?.let(out::add)
        return out
    }

    fun playback(playback: Playback, now: Clock): List<Out> {
        followClock(now)
        val before = states.lastOrNull()?.playback?.play
        states.addLast(Seen(now.wallMillis, playback))
        while (states.size > KEPT_STATES) states.removeFirst()
        playsAgain(playback, now)
        return listOfNotNull(paused(playback, before, now), silentDue(now))
    }

    // The guess outlives the session: the next one may show the video again, which is no coming back
    // after an ad — a new session may begin with the pre-roll again.
    fun destroyed(now: Clock): List<Out> {
        followClock(now)
        val out = ArrayList<Out>(1)
        guess?.let { current ->
            close(current, now.wallMillis, settle = 0, now)?.let(out::add)
            guess = current.copy(runSince = null, confirmed = confirms(current, now.wallMillis), interrupted = false)
        }
        meta = null
        states.clear()
        changes.clear()
        changedUnderNav = false
        silentDue(now)?.let(out::add)
        return out
    }

    // YouTube left the screen: as at the session's end, the guess tells where it stands and its run ends,
    // for time away is no time shown; the session may live on, though, and play the guess again.
    fun left(now: Clock): List<Out> {
        followClock(now)
        val out = ArrayList<Out>(1)
        guess?.let { current ->
            close(current, now.wallMillis, settle = 0, now)?.let(out::add)
            guess = current.copy(runSince = null, confirmed = confirms(current, now.wallMillis))
        }
        silentDue(now)?.let(out::add)
        return out
    }

    // YouTube back on the screen with the guess playing on as it was left: a session that never stopped
    // says nothing new, so the run goes on from now, from the state it last said within the guess's
    // metadata, which is taken again as of now.
    fun returned(now: Clock) {
        followClock(now)
        val current = guess ?: return
        val shown = meta ?: return
        val seen = states.lastOrNull() ?: return
        if (current.runSince != null || !current.meta.sameAs(shown) || seen.playback.play != Play.Playing) return
        if (seen.wallMillis < shown.wallMillis - SETTLE_MILLIS) return
        guess = current.copy(runSince = now.wallMillis)
        states.addLast(Seen(now.wallMillis, seen.playback))
        while (states.size > KEPT_STATES) states.removeFirst()
    }

    // Only left ends a run while the session still shows the guess's metadata.
    private fun playsAgain(playback: Playback, now: Clock) {
        val current = guess ?: return
        if (current.runSince == null && playback.play == Play.Playing && current.meta.sameAs(meta)) {
            guess = current.copy(runSince = now.wallMillis)
        }
    }

    // A pause or a stop of a confirmed video tells where it stands; it stays paired, for it may go on.
    private fun paused(playback: Playback, before: Play?, now: Clock): Out? {
        val current = guess ?: return null
        val since = current.runSince ?: return null
        if (!current.confirmed || playback.play != Play.Stopped || before == Play.Stopped) return null
        return record(current, since, now.wallMillis, settle = 0, now)?.let(::told)
    }

    // The navigation's guess as it stood at endWall, which the next navigation takes over from.
    private fun ended(previous: Nav?, ending: Guess?, endWall: Long, now: Clock): Out? {
        ending ?: return null
        val out = close(ending, endWall, SETTLE_MILLIS, now)
        val confirmed = confirms(ending, endWall)
        last = ending.copy(confirmed = confirmed)
        lastOwn = confirmed ||
            previous != null && abs(ending.meta.wallMillis - previous.wallMillis) <= BEFORE_MILLIS
        return out
    }

    // What the session shows at a navigation that made no guess of it: metadata that changed shortly
    // before may be the navigation's video arrived early, and so may metadata already shown under its
    // id; only the previous video's own are surely not.
    private fun mayBeItsVideo(shown: Meta, videoId: String?, wallMillis: Long): Boolean {
        if (!shown.kept || isPrevious(shown, videoId)) return false
        return shown.late || shown.wallMillis >= wallMillis - AHEAD_MILLIS || metaUnder == videoId
    }

    private fun isPrevious(shown: Meta, videoId: String?): Boolean =
        lastOwn && shown.sameAs(last?.meta) && last?.id != videoId

    // What the session shows from `at` on.
    private fun showing(next: Meta?, at: Long, now: Clock): Out? {
        val current = guess
        changes.addLast(Change(next, at, current, first = !changedUnderNav))
        changedUnderNav = true
        while (changes.first().at < at - KEPT_CHANGES_MILLIS) changes.removeFirst()
        if (current != null && next != null && next.sameAs(current.meta)) return shownAgain(current, at)
        val (ended, out) = current?.let { runEnded(it, at, now) } ?: (null to null)
        guess = when {
            next == null || !next.kept -> ended
            ended == null -> fresh(next, since = at)
            ended.yieldsTo(next) -> Guess(ended.id, next, runSince = at, confirmed = false)
            else -> ended
        }
        if (next != null && passedOver(next)) spent = true
        return out
    }

    // The guess's run ends where it stood at `at`: a confirmed guess tells it, one not yet holds it.
    private fun runEnded(current: Guess, at: Long, now: Clock): Pair<Guess, Out?> {
        val since = current.runSince ?: return current to null
        val held = record(current, since, at, SETTLE_MILLIS, now)
        val ended = current.copy(runSince = null, interrupted = true)
        return if (current.confirmed) ended to held?.let(::told) else ended.copy(held = held) to null
    }

    private fun passedOver(shown: Meta): Boolean =
        shown.kept && guess?.meta !== shown && !isPrevious(shown, nav?.videoId)

    // Back after an ad within the session confirms the guess, once it is too old to be the next
    // navigation's early: what it held is told.
    private fun shownAgain(current: Guess, at: Long): Out? {
        val back = current.interrupted && !current.confirmed && at - current.formedAt >= AHEAD_MILLIS
        guess = current.copy(runSince = at, confirmed = current.confirmed || back, interrupted = false, held = null)
        return if (back) current.held?.let(::told) else null
    }

    // A guess not yet confirmed that showed within this session gives way to longer metadata.
    private fun Guess.yieldsTo(next: Meta): Boolean =
        !confirmed && (interrupted || runSince != null) && next.durationMs > meta.durationMs

    private fun fresh(shown: Meta, since: Long): Guess? {
        val watch = nav ?: return null
        val id = watch.videoId ?: return null
        if (spent || !shown.kept) return null
        val previous = last
        if (previous != null && previous.meta.sameAs(shown)) {
            return if (previous.id == id && lastOwn) Guess(id, shown, since, previous.confirmed) else null
        }
        val fits = !shown.late && shown.wallMillis >= watch.wallMillis - BEFORE_MILLIS
        return if (fits) Guess(id, shown, since, confirmed = false) else null
    }

    // A line the first look's replay of the log brings. What was found already shown may be the
    // previous video's, its line just logged and its own metadata not come yet, or an ad in the video:
    // nothing is named under it.
    private fun replayed(watch: Nav) {
        nav = watch
        spent = true
        guess = null
        changes.clear()
        changedUnderNav = false
    }

    private fun confirms(ended: Guess, endWall: Long): Boolean {
        val since = ended.runSince ?: return ended.confirmed
        return ended.confirmed || endWall - since >= AHEAD_MILLIS
    }

    // The navigation or the session ends: the guess tells where it stood if it showed up to then and is,
    // or now becomes, confirmed.
    private fun close(ended: Guess, endWall: Long, settle: Long, now: Clock): Out? {
        val since = ended.runSince ?: return null
        if (!confirms(ended, endWall)) return null
        return record(ended, since, endWall, settle, now)?.let(::told)
    }

    // The wall clock set to another time — NTP after boot — moves every time kept by as much, so that
    // what comes after compares with it; the elapsed clock goes on regardless.
    private fun followClock(now: Clock) {
        val before = clockOffset
        clockOffset = now.offset
        val shift = now.offset - (before ?: return)
        if (abs(shift) < CLOCK_JUMP_MILLIS) return
        nav = nav?.let { it.copy(wallMillis = it.wallMillis + shift) }
        meta = meta?.shifted(shift)
        guess = guess?.shifted(shift)
        val moved = changes.map {
            it.copy(meta = it.meta?.shifted(shift), at = it.at + shift, before = it.before?.shifted(shift))
        }
        changes.clear()
        changes.addAll(moved)
        silentFrom = silentFrom?.plus(shift)
        val kept = states.map { it.copy(wallMillis = it.wallMillis + shift) }
        states.clear()
        states.addAll(kept)
    }

    private fun Meta.shifted(shift: Long) = copy(wallMillis = wallMillis + shift)

    private fun Guess.shifted(shift: Long) =
        copy(meta = meta.shifted(shift), runSince = runSince?.plus(shift), formedAt = formedAt + shift)

    private fun movedOn(title: String, at: Long) {
        val index = silentTitles.indexOf(title)
        if (index >= 0) {
            while (silentTitles.size > index + 1) silentTitles.removeAt(silentTitles.lastIndex)
            if (silentTitles.size <= silentAfter) silentFrom = null
            return
        }
        silentTitles += title
        // The first silentAfter stay: coming back to one of them is what ends the interlude.
        if (silentTitles.size > KEPT_SILENT_TITLES) silentTitles.removeAt(silentAfter)
        if (silentTitles.size > silentAfter && silentFrom == null) silentFrom = at
    }

    private fun silentDue(now: Clock): Out? {
        val from = silentFrom ?: return null
        if (now.wallMillis - from < AHEAD_MILLIS) return null
        silentFrom = null
        return Out.Silent
    }

    // The video as it stood at endWall, from the last state of its run short of the settle before
    // endWall — what the next item sent just ahead of its metadata. A playing state up to the settle
    // before the run's own metadata is its start; the previous item's stop is no playing state. Nothing
    // when no state came.
    private fun record(video: Guess, since: Long, endWall: Long, settle: Long, now: Clock): Video? {
        val seen = states.lastOrNull {
            it.wallMillis in since..endWall - settle ||
                it.wallMillis in since - SETTLE_MILLIS until since && it.playback.play == Play.Playing
        } ?: return null
        val position = seen.playback.positionAt(now.elapsedAt(endWall), video.meta.durationMs)
        return Video(video.id, video.meta.title, video.meta.channel, position, video.meta.durationMs, endWall)
    }

    // Nothing when that is what was told last.
    private fun told(video: Video): Out? {
        val sent = lastSent
        if (sent != null && sent.first == video.id && abs(sent.second - video.positionMs) < SAME_MILLIS) return null
        lastSent = video.id to video.positionMs
        return Out.Watched(video)
    }

    companion object {
        // Video titles the session moved on from while the log named no route.
        const val SILENT_AFTER = 2

        // The helper runs in 16 MB: a log that never names a route must not grow the titles for good.
        const val KEPT_SILENT_TITLES = 32
        private const val KEPT_STATES = 8
        private const val KEPT_NAVS = 16
        private const val SAME_MILLIS = 1_000L
        private const val BEFORE_MILLIS = 3_000L
        private const val SETTLE_MILLIS = 1_000L

        // The furthest a video's metadata may change ahead of its navigation's line: a guess that showed
        // this long is no next video's, and metadata this recent at a navigation may be its video.
        private const val AHEAD_MILLIS = 30_000L
        private const val CLOCK_JUMP_MILLIS = 2_000L

        // Long enough for a navigation's line to come after the changes it takes for its own.
        private const val KEPT_CHANGES_MILLIS = 10_000L
    }
}

// Where playback stands at elapsed: a playing session moves on at its speed from its last update;
// never before the start, nor past the end of a video of known length.
internal fun HelperTracker.Playback.positionAt(elapsed: Long, durationMs: Long): Long {
    val moved = if (play == HelperTracker.Play.Playing) {
        ((elapsed - updatedElapsed).coerceAtLeast(0) * speed).toLong()
    } else {
        0L
    }
    val at = (positionMs + moved).coerceAtLeast(0L)
    return if (durationMs > 0) at.coerceAtMost(durationMs) else at
}
