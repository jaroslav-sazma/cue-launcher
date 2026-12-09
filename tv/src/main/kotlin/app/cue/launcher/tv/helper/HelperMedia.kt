package app.cue.launcher.tv.helper

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.util.Log

// The media sessions of a profile, as the helper reaches them (HelperSystem).
internal interface MediaSessions {
    fun mediaSessions(user: Int): List<MediaSession.Token>

    fun followMediaSessions(user: Int, onChange: () -> Unit): Any

    fun unfollowMediaSessions(handle: Any)

    fun mediaController(token: MediaSession.Token): MediaController
}

// One profile's session of the target, followed from the moment it appears: what it shows, where it
// stands, and its end, which YouTube brings within a second of leaving the screen (design §5.1). A
// change of the profile's sessions looks for it again. Everything arrives on the helper's thread.
internal class HelperMedia(
    private val system: MediaSessions,
    private val handler: Handler,
    private val user: Int,
    private val target: String,
    private val events: Events,
) {
    interface Events {
        // late: the session already showed it when it was first looked at.
        fun metadata(user: Int, title: String?, channel: String?, durationMs: Long, late: Boolean)

        fun playback(user: Int, playback: HelperTracker.Playback)

        fun destroyed(user: Int)

        fun appeared(user: Int)

        fun unreadable(user: Int)
    }

    private var listener: Any? = null
    private var token: MediaSession.Token? = null
    private var controller: MediaController? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            report(metadata, late = false)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            state?.let(::report)
        }

        override fun onSessionDestroyed() {
            forget()
            events.destroyed(user)
        }
    }

    // A first look that fails leaves nothing registered behind it; the failure is the caller's.
    @Suppress("TooGenericExceptionCaught") // whatever the first look throws undoes the registration
    fun start() {
        listener = system.followMediaSessions(user) { handler.post(::lookSafely) }
        try {
            look(late = true)
        } catch (failure: Exception) {
            stop()
            throw failure
        }
    }

    @Suppress("TooGenericExceptionCaught") // a dead session or a hidden API failing ends this look, not the helper
    fun stop() {
        val handle = listener ?: return
        listener = null
        forget()
        try {
            system.unfollowMediaSessions(handle)
        } catch (failure: ReflectiveOperationException) {
            Log.w(TAG, "Sessions of profile $user could not be unfollowed (${failure.cause?.javaClass?.simpleName})")
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Sessions of profile $user could not be unfollowed (${failure.javaClass.simpleName})")
        }
    }

    @Suppress("TooGenericExceptionCaught") // a dead session or a hidden API failing ends this look, not the helper
    private fun lookSafely() {
        try {
            look(late = false)
        } catch (failure: ReflectiveOperationException) {
            Log.w(TAG, "Sessions of profile $user could not be read (${failure.cause?.javaClass?.simpleName})")
            events.unreadable(user)
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Sessions of profile $user could not be read (${failure.javaClass.simpleName})")
            events.unreadable(user)
        }
    }

    private fun look(late: Boolean) {
        if (listener == null) return
        val found = system.mediaSessions(user).firstNotNullOfOrNull { candidate ->
            system.mediaController(candidate).takeIf { it.packageName == target }
        }
        if (found?.sessionToken != token) attach(found, late)
    }

    // Trap: YouTube makes its session inactive a moment before it destroys it, and an inactive session
    // drops out of the list, so its end mostly shows here, with onSessionDestroyed never reaching the
    // callback taken off by then.
    private fun attach(found: MediaController?, late: Boolean) {
        val ended = token != null
        forget()
        if (ended) events.destroyed(user)
        if (found == null) return
        token = found.sessionToken
        controller = found
        found.registerCallback(callback, handler)
        events.appeared(user)
        report(found.metadata, late)
        found.playbackState?.let(::report)
    }

    private fun forget() {
        controller?.unregisterCallback(callback)
        controller = null
        token = null
    }

    private fun report(metadata: MediaMetadata?, late: Boolean) {
        events.metadata(
            user,
            title = metadata?.text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            channel = metadata?.text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            late = late,
        )
    }

    private fun report(state: PlaybackState) {
        val play = when (state.state) {
            PlaybackState.STATE_PLAYING -> HelperTracker.Play.Playing
            PlaybackState.STATE_PAUSED, PlaybackState.STATE_STOPPED, PlaybackState.STATE_NONE,
            PlaybackState.STATE_ERROR,
            -> HelperTracker.Play.Stopped
            else -> HelperTracker.Play.Other
        }
        events.playback(
            user,
            HelperTracker.Playback(play, state.position, state.lastPositionUpdateTime, state.playbackSpeed),
        )
    }

    private fun MediaMetadata.text(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> getString(key)?.takeIf { it.isNotBlank() } }

    private companion object {
        const val TAG = "CueTvHelper"
    }
}
