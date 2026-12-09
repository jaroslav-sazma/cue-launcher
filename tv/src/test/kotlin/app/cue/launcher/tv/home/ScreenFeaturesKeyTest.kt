package app.cue.launcher.tv.home

import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.adb.AdbVectors
import app.cue.launcher.tv.adb.FakeAdbd
import app.cue.launcher.tv.helper.HelperState
import app.cue.launcher.tv.home.ScreenFeaturesTest.Companion.NOW
import app.cue.launcher.tv.home.ScreenFeaturesTest.Companion.RECENT
import app.cue.launcher.tv.home.ScreenFeaturesTest.Companion.SHELL_SAYS
import app.cue.launcher.tv.home.ScreenFeaturesTest.Screen
import app.cue.launcher.tv.homeservice.AutoStart
import app.cue.launcher.tv.settings.TvSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// When the screen's switches leave the adb key unneeded, on ScreenFeaturesTest's screen.
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenFeaturesKeyTest {

    @Test
    fun `YouTube off in the main profile deletes the key with its last connection, and nothing makes it again`() =
        runTest {
            val screen = Screen(this, RECENT, helper = HelperState.Running)

            screen.features.switchYoutube(on = false)
            advanceUntilIdle()

            assertEquals(1, screen.keys.deleted)
            assertNull(screen.store.state.value.adbConnectedAt)
            assertEquals(AdbLinkState.NotApproved, screen.adb.check())
            assertTrue(screen.dialled.isEmpty())
            assertEquals(0, screen.keys.created)
        }

    @Test
    fun `YouTube off keeps the key while the home switch's Allow has not got through, and Try again takes it`() =
        runTest {
            val screen = allowWithoutUsers()

            screen.features.switchYoutube(on = false)
            advanceUntilIdle()

            assertTrue(screen.keys.present)
            assertEquals(NOW, screen.store.state.value.adbConnectedAt)

            screen.features.approve()
            advanceUntilIdle()

            assertFalse(screen.features.home.value!!.asked)
            assertFalse(screen.keys.present, "Try again got through: the key went with YouTube off")
            assertNull(screen.store.state.value.adbConnectedAt)
        }

    @Test
    fun `YouTube switched off during an Allow loses the key once the home switch drops the Allow`() = runTest {
        val screen = allowWithoutUsers()
        screen.features.switchYoutube(on = false)
        advanceUntilIdle()
        assertTrue(screen.keys.present)

        screen.features.disableHome()
        advanceUntilIdle()

        assertFalse(screen.keys.present)
        assertNull(screen.store.state.value.adbConnectedAt)
    }

    @Test
    fun `an Allow that got through with YouTube off deletes the key, one that failed or with YouTube on keeps it`() =
        runTest {
            val approving = FakeAdbd(trusted = null, approves = true)
            val refusing = listOf(approving, shellSaying(SHELL_SAYS), shellSaying("CUE_FAIL:10"))
            val cases = listOf(
                Triple(TvSettings(), emptyList<FakeAdbd>(), false),
                Triple(TvSettings(), refusing, true),
                Triple(TvSettings(youtubeResume = true), emptyList(), true),
            )
            cases.forEach { (settings, adbds, kept) ->
                val screen = Screen(this, settings, adbds = adbds, helper = HelperState.Running)
                screen.service.enable(connected = false)
                screen.service.autoStart = AutoStart.Blocked
                screen.features.onStart()
                advanceUntilIdle()

                screen.features.allowAutoStart()
                advanceUntilIdle()

                assertEquals(kept, screen.keys.present) { "$settings ${adbds.size}" }
                assertEquals(kept, screen.store.state.value.adbConnectedAt != null) { "$settings ${adbds.size}" }
                screen.features.onStop()
            }
        }

    @Test
    fun `a page that asks for the key during an Allow keeps the key it shows`() = runTest {
        val screen = Screen(this, TvSettings())
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()
        advanceUntilIdle()

        screen.features.allowAutoStart()
        screen.features.fingerprint {}
        advanceUntilIdle()

        assertFalse(screen.features.home.value!!.asked)
        assertTrue(screen.keys.present)
    }

    @Test
    fun `a cancelled page takes the key it made, unless it ever got through or YouTube is on`() = runTest {
        val used = TvSettings(adbConnectedAt = NOW - 1000)
        mapOf(TvSettings() to false, used to true, TvSettings(youtubeResume = true) to true)
            .forEach { (settings, kept) ->
                val screen = Screen(this, settings)
                screen.features.fingerprint {}
                screen.features.keyDeclined()
                advanceUntilIdle()
                assertEquals(kept, screen.keys.present) { "$settings" }
            }
    }

    @Test
    fun `a page that asks for the key again before the deletion keeps the key it shows`() = runTest {
        val screen = Screen(this, TvSettings())
        var shown: String? = null

        screen.features.fingerprint {}
        screen.features.keyDeclined()
        screen.features.fingerprint { shown = it }
        advanceUntilIdle()

        assertTrue(screen.keys.present)
        assertEquals(AdbVectors.fingerprint, shown)
    }

    @Test
    fun `a secondary profile has no key to delete`() = runTest {
        val screen = Screen(this, TvSettings(youtubeResume = true), main = false, helper = HelperState.Running)

        screen.features.keyDeclined()
        screen.features.switchYoutube(on = false)
        advanceUntilIdle()

        assertEquals(0, screen.keys.deleted)
    }

    // YouTube on and the home switch's Allow asked, approved, and failed for want of users: asked still.
    private fun TestScope.allowWithoutUsers(): Screen {
        val noUsers = FakeAdbd(AdbVectors.publicKey)
        val adbds = listOf(FakeAdbd(trusted = null, approves = true), noUsers)
        val screen = Screen(this, RECENT, adbds = adbds, helper = HelperState.Running)
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()
        advanceUntilIdle()
        screen.features.allowAutoStart()
        advanceUntilIdle()
        assertEquals(FeatureStatus.AutoStartFailed, screen.homeStatus())
        return screen
    }

    private fun shellSaying(output: String) = FakeAdbd(AdbVectors.publicKey, prints = listOf(output))
}
