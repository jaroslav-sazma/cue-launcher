package app.cue.launcher.tv.helper

import android.media.session.MediaController
import android.media.session.MediaSession
import android.os.Handler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class HelperMediaTest {

    @Test
    fun `a first look that fails unfollows the sessions it began to follow, once`() {
        val sessions = FailingSessions()
        val media = HelperMedia(sessions, handlerWithoutLooper(), user = 10, target = "t", events = NoEvents)

        assertThrows<IllegalStateException> { media.start() }
        media.stop()

        assertEquals(listOf(10), sessions.followed)
        assertEquals(1, sessions.unfollowed.size)
        assertSame(sessions.handle, sessions.unfollowed.single())
    }

    private class FailingSessions : MediaSessions {
        val handle = Any()
        val followed = ArrayList<Int>()
        val unfollowed = ArrayList<Any>()

        override fun mediaSessions(user: Int): List<MediaSession.Token> = error("hidden API refused")

        override fun followMediaSessions(user: Int, onChange: () -> Unit): Any = handle.also { followed += user }

        override fun unfollowMediaSessions(handle: Any) {
            unfollowed += handle
        }

        override fun mediaController(token: MediaSession.Token): MediaController = error("not reached")
    }

    private object NoEvents : HelperMedia.Events {
        override fun metadata(user: Int, title: String?, channel: String?, durationMs: Long, late: Boolean) = Unit

        override fun playback(user: Int, playback: HelperTracker.Playback) = Unit

        override fun destroyed(user: Int) = Unit

        override fun appeared(user: Int) = Unit

        override fun unreadable(user: Int) = Unit
    }

    // The JVM's android.jar has no working Handler; the failed start never posts to it.
    private fun handlerWithoutLooper(): Handler {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe")
            .apply { isAccessible = true }.get(null)
        return unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Handler::class.java)
            as Handler
    }
}
