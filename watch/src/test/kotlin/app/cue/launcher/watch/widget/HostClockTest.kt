package app.cue.launcher.watch.widget

import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.RemoteTimeVariables
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The widget switches its entries by the host's epoch second, which Remote Compose keeps internal.
// When a Remote Compose update renames or drops the getter, this fails the build: the widget would
// still draw, but only what holds at each render, and keep showing it until the next one.
class HostClockTest {

    @Test
    fun `the host's epoch second is still reachable`() {
        val getter = RemoteTimeVariables::class.java.methods.firstOrNull { it.name == HostClock.GETTER }

        assertNotNull(getter) {
            "RemoteTimeVariables has no ${HostClock.GETTER} any more; look for its public successor"
        }
        assertTrue(RemoteInt::class.java.isAssignableFrom(getter!!.returnType))
        assertNotNull(HostClock.epochSecond())
    }
}
