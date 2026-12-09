package app.cue.launcher.tv.helper

import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.util.Log

// The YouTube switch's work in the helper, for the profiles that have it on: the target's log lines,
// its media sessions and its leaving the screen, put together per profile, and what that tells handed
// to the profile's launcher. Nothing of it runs while no profile has the switch on. Runs on the
// helper's thread; the log's reader only posts to it.
@Suppress("TooManyFunctions") // one per event of the log and the sessions, and the steps they share
internal class HelperYoutube(
    private val system: HelperSystem,
    private val handler: Handler,
    private val target: String,
    private val deliver: (user: Int, method: String, extras: Bundle) -> Unit,
) : HelperMedia.Events {
    private val log = HelperLog { line -> handler.post { onLine(line) } }
    private val media = HashMap<Int, HelperMedia>()
    private val trackers = HashMap<Int, HelperTracker>()
    private var users: Set<Int> = emptySet()

    // Looked up again whenever a session of the target appears: a target installed, or installed again
    // under another uid, is read without the helper starting again.
    private var targetAppId: Int? = null

    fun follow(next: Set<Int>) {
        if (next == users) return
        (users - next).forEach { user ->
            media.remove(user)?.stop()
            trackers -= user
        }
        users = next
        if (targetAppId == null) targetAppId = appIdOrNull()
        (next - media.keys).forEach(::watch)
        readLog()
        if (next.isNotEmpty()) Log.i(TAG, "Following $target in profiles $next")
    }

    fun stop() {
        follow(emptySet())
    }

    // Stored before it starts, so a failure stops what the start registered; the profile then goes
    // without sessions until its next follow, and its launcher says so.
    @Suppress("TooGenericExceptionCaught") // a hidden API may fail in any way; that profile goes without sessions
    private fun watch(user: Int) {
        val sessions = HelperMedia(system, handler, user, target, this)
        media[user] = sessions
        try {
            sessions.start()
        } catch (failure: ReflectiveOperationException) {
            notFollowed(user, failure.cause?.javaClass?.simpleName)
        } catch (failure: RuntimeException) {
            notFollowed(user, failure.javaClass.simpleName)
        }
    }

    private fun notFollowed(user: Int, why: String?) {
        Log.w(TAG, "Sessions of profile $user are not followed ($why)")
        media.remove(user)?.stop()
        unreadable(user)
    }

    private fun readLog() {
        val appId = targetAppId
        val uids = appId?.let { id -> users.sorted().map { HelperProtocol.uidOf(it, id) } }.orEmpty()
        log.follow(uids, System.currentTimeMillis() - REPLAY_MILLIS)
    }

    private fun appIdOrNull(): Int? = try {
        system.packageUid(target, HelperProtocol.MAIN_USER)?.let(HelperProtocol::appIdOf)
    } catch (failure: ReflectiveOperationException) {
        null.also { Log.w(TAG, "$target could not be looked up (${failure.cause?.javaClass?.simpleName})") }
    }

    private fun onLine(line: String) {
        val appId = targetAppId ?: return
        val navigation = cobaltNavigationOf(line, appId)?.takeIf { it.user in users } ?: return
        told(navigation.user, tracker(navigation.user).navigated(navigation.videoId, navigation.wallMillis, now()))
    }

    fun left(uid: Int) {
        targetUser(uid)?.let { user -> told(user, tracker(user).left(now())) }
    }

    fun returned(uid: Int) {
        targetUser(uid)?.let { user -> tracker(user).returned(now()) }
    }

    private fun targetUser(uid: Int): Int? =
        HelperProtocol.userOf(uid).takeIf { HelperProtocol.appIdOf(uid) == targetAppId && it in users }

    override fun metadata(user: Int, title: String?, channel: String?, durationMs: Long, late: Boolean) {
        if (user in users) told(user, tracker(user).metadata(title, channel, durationMs, late, now()))
    }

    override fun playback(user: Int, playback: HelperTracker.Playback) {
        if (user in users) told(user, tracker(user).playback(playback, now()))
    }

    override fun destroyed(user: Int) {
        if (user in users) told(user, tracker(user).destroyed(now()))
    }

    override fun appeared(user: Int) {
        val appId = appIdOrNull() ?: return
        if (appId == targetAppId) return
        Log.i(TAG, "$target is now app $appId")
        targetAppId = appId
        readLog()
    }

    override fun unreadable(user: Int) {
        if (user in users) deliver(user, HelperProtocol.METHOD_YOUTUBE_UNREADABLE, Bundle())
    }

    private fun tracker(user: Int): HelperTracker = trackers.getOrPut(user) { HelperTracker() }

    private fun told(user: Int, out: List<HelperTracker.Out>) {
        out.forEach { said ->
            when (said) {
                is HelperTracker.Out.Watched -> deliver(user, HelperProtocol.METHOD_YOUTUBE, said.video.toBundle())
                HelperTracker.Out.Silent -> {
                    Log.i(TAG, "Profile $user: $target shows videos, but its log names none")
                    deliver(user, HelperProtocol.METHOD_YOUTUBE_SILENT, Bundle())
                }
            }
        }
    }

    private fun HelperTracker.Video.toBundle() = Bundle().apply {
        putString(HelperProtocol.KEY_VIDEO_ID, id)
        putString(HelperProtocol.KEY_TITLE, title)
        putString(HelperProtocol.KEY_CHANNEL, channel)
        putLong(HelperProtocol.KEY_POSITION, positionMs)
        putLong(HelperProtocol.KEY_DURATION, durationMs)
        putLong(HelperProtocol.KEY_AT, atMillis)
    }

    private fun now() = HelperTracker.Clock(System.currentTimeMillis(), SystemClock.elapsedRealtime())

    private companion object {
        const val TAG = "CueTvHelper"

        // How far back a first read looks for the route the target is on; a TV's busy log keeps less.
        const val REPLAY_MILLIS = 10 * 60_000L
    }
}
