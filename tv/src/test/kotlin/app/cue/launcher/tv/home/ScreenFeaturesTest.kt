package app.cue.launcher.tv.home

import androidx.datastore.core.DataStore
import app.cue.launcher.tv.adb.AdbChannel
import app.cue.launcher.tv.adb.AdbLink
import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.adb.AdbMessage
import app.cue.launcher.tv.adb.AdbTimeouts
import app.cue.launcher.tv.adb.AdbVectors
import app.cue.launcher.tv.adb.FakeAdbKeys
import app.cue.launcher.tv.adb.FakeAdbd
import app.cue.launcher.tv.helper.FakeHelper
import app.cue.launcher.tv.helper.HelperFeatures
import app.cue.launcher.tv.helper.HelperStarter
import app.cue.launcher.tv.helper.HelperState
import app.cue.launcher.tv.homeservice.AutoStart
import app.cue.launcher.tv.homeservice.HomeServiceSystem
import app.cue.launcher.tv.homeservice.LIST_USERS
import app.cue.launcher.tv.homeservice.ServiceName
import app.cue.launcher.tv.manage.TvConfigTest.MemoryStore
import app.cue.launcher.tv.settings.TvSettings
import app.cue.launcher.tv.settings.TvSettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenFeaturesTest {

    @Test
    fun `with both switches off a start connects to nothing and keeps the boot receiver off`() = runTest {
        val screen = Screen(this, TvSettings(adbConnectedAt = null))

        screen.features.onStart()
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
        assertTrue(screen.helper.calls.isEmpty())
        assertEquals(listOf(false), screen.boot)
        assertFalse(screen.features.home.value!!.enabled)
    }

    @Test
    fun `the home switch alone connects to nothing and starts no helper`() = runTest {
        val screen = Screen(this, TvSettings(adbConnectedAt = null))
        screen.service.enable(connected = true)

        screen.features.onStart()
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
        assertTrue(screen.helper.calls.isEmpty())
        assertEquals(listOf(false), screen.boot)
        assertEquals(FeatureStatus.On, homeStatusOf(screen.features.home.value, true, AdbLinkState.Unknown))
    }

    @Test
    fun `the home switch is read from the system at every start and whenever the settings show`() = runTest {
        val screen = Screen(this, TvSettings())
        screen.features.onStart()
        advanceUntilIdle()
        assertFalse(screen.features.home.value!!.enabled)

        screen.features.onStop()
        screen.service.enable(connected = true)
        screen.features.onStart()
        assertTrue(screen.features.home.value!!.enabled)

        screen.service.setting = null
        screen.features.watchFromSettings(shown = true, youtube = false)
        assertFalse(screen.features.home.value!!.enabled)
        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `an enabled service gets a few seconds to connect before the row says it is not running`() = runTest {
        val screen = Screen(this, TvSettings())
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Unknown

        screen.features.onStart()
        advanceTimeBy(WAIT_MILLIS - 1)
        assertEquals(FeatureStatus.On, screen.homeStatus())

        advanceTimeBy(2)
        assertEquals(FeatureStatus.MayBeBlocked, screen.homeStatus())

        screen.service.connected.value = true
        runCurrent()
        assertEquals(FeatureStatus.On, screen.homeStatus())
    }

    @Test
    fun `a TV that lets the launcher start leaves only the advice to switch the service off and on`() = runTest {
        val screen = Screen(this, TvSettings())
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Allowed

        screen.features.onStart()
        advanceUntilIdle()

        assertEquals(FeatureStatus.NotRunningYet, screen.homeStatus())
    }

    @Test
    fun `the app ops are read off the screen's thread, at the start, after the wait and when the settings show`() =
        runTest {
            val io = MarkingDispatcher()
            val screen = Screen(this, TvSettings(), featuresIo = io)
            screen.service.enable(connected = false)
            screen.service.autoStart = AutoStart.Blocked

            screen.features.onStart()
            assertTrue(screen.service.lookUps.isEmpty())
            advanceUntilIdle()
            screen.features.watchFromSettings(shown = true, youtube = false)
            advanceUntilIdle()

            assertEquals(listOf(true, true, true), screen.service.lookUps)
            assertEquals(FeatureStatus.AutoStartBlocked, screen.homeStatus())
        }

    @Test
    fun `a connected service on a TV that blocks the start is warned of at once, until an Allow gets through`() =
        runTest {
            val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = true)))
            screen.service.enable(connected = true)
            screen.service.autoStart = AutoStart.Blocked

            screen.features.onStart()
            runCurrent()
            assertEquals(FeatureStatus.OnUntilRestart, screen.homeStatus())

            screen.service.autoStart = AutoStart.Allowed
            screen.features.allowAutoStart()
            advanceTimeBy(1)
            assertEquals(FeatureStatus.On, screen.homeStatus())
            assertFalse("put secure" in screen.execs.last(), "the connected service is not bound anew")
        }

    @Test
    fun `off asks the running service to switch itself off, and the row follows it`() = runTest {
        val screen = Screen(this, TvSettings())
        screen.service.enable(connected = true)
        screen.features.onStart()
        advanceUntilIdle()

        assertTrue(screen.features.disableHome())
        runCurrent()

        assertEquals(listOf("disable"), screen.service.calls)
        assertFalse(screen.features.home.value!!.enabled)
        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `off without a connected service is left to the system's settings`() = runTest {
        val screen = Screen(this, TvSettings())
        screen.service.enable(connected = false)
        screen.features.onStart()

        assertFalse(screen.features.disableHome())
        assertTrue(screen.features.openHomeSettings())

        assertEquals(listOf("disable", "settings"), screen.service.calls)
    }

    @Test
    fun `Allow offers the key, allows AUTO_START for every user and binds the service anew`() = runTest {
        val approving = FakeAdbd(trusted = null, approves = true)
        val screen = Screen(this, TvSettings(), adbds = listOf(approving))
        screen.service.enable(connected = false, others = TALKBACK)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()
        advanceUntilIdle()
        assertEquals(FeatureStatus.AutoStartBlocked, screen.homeStatus())

        screen.features.allowAutoStart()
        assertTrue(screen.features.home.value!!.asked)
        advanceUntilIdle()

        assertEquals(1, approving.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).size)
        val put = "settings --user 0 put secure enabled_accessibility_services"
        val rebind = "$put '$TALKBACK' >/dev/null 2>&1; $put '$TALKBACK:$SERVICE' >/dev/null 2>&1"
        assertEquals(listOf(LIST_USERS, "$TRAP; $GRANT; $rebind"), screen.execs)
        assertFalse(screen.features.home.value!!.asked)
        assertTrue(screen.helper.calls.isEmpty())
    }

    @Test
    fun `Allow that cannot finish says so and is logged, and Try again goes through it again`() = runTest {
        val noUsers = FakeAdbd(AdbVectors.publicKey)
        val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = true), noUsers))
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()
        advanceUntilIdle()

        screen.features.allowAutoStart()
        advanceUntilIdle()

        assertEquals(listOf(LIST_USERS), screen.execs)
        assertEquals(FeatureStatus.AutoStartFailed, screen.homeStatus())
        assertEquals(listOf("Allowing the start failed: no user was listed (Ready)"), screen.notes)

        screen.features.approve()
        advanceUntilIdle()

        assertEquals(listOf(LIST_USERS, LIST_USERS, "$TRAP; $GRANT; ${rebindOf(SERVICE)}"), screen.execs)
        assertFalse(screen.features.home.value!!.asked)
        assertEquals(FeatureStatus.AutoStartBlocked, screen.homeStatus())
    }

    @Test
    fun `Allow on a TV that cannot tell whether it blocks the start is offered and runs all the same`() = runTest {
        val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = true)))
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Unknown
        screen.features.onStart()
        advanceUntilIdle()
        assertEquals(FeatureStatus.MayBeBlocked, screen.homeStatus())

        screen.features.allowAutoStart()
        advanceUntilIdle()

        assertEquals(listOf(LIST_USERS, "$TRAP; $GRANT; ${rebindOf(SERVICE)}"), screen.execs)
    }

    @Test
    fun `a connected service is not bound anew`() = runTest {
        val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = true)))
        screen.service.enable(connected = true)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()

        screen.features.allowAutoStart()
        advanceUntilIdle()

        assertFalse("put secure" in screen.execs.last())
    }

    @Test
    fun `Allow that is not approved says so under the home row and allows nothing`() = runTest {
        val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = false)))
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()
        advanceUntilIdle()

        screen.features.allowAutoStart()
        advanceUntilIdle()

        assertTrue(screen.execs.isEmpty())
        assertEquals(FeatureStatus.NotApproved, screen.homeStatus())
    }

    @Test
    fun `YouTube's helper started on a TV that blocks the start allows it too, without the home switch`() = runTest {
        val screen = Screen(this, RECENT, hello = true)
        screen.service.autoStart = AutoStart.Blocked

        screen.features.onStart()
        advanceUntilIdle()

        assertEquals(listOf(COMMAND, LIST_USERS, "$TRAP; $GRANT"), screen.execs)
    }

    @Test
    fun `YouTube's helper allows the start where the TV cannot tell, and never rebinds the home switch's service`() =
        runTest {
            val screen = Screen(this, RECENT, hello = true)
            screen.service.enable(connected = false)
            screen.service.autoStart = AutoStart.Unknown

            screen.features.onStart()
            advanceUntilIdle()

            assertEquals(listOf(COMMAND, LIST_USERS, "$TRAP; $GRANT"), screen.execs)
            assertFalse(screen.features.home.value!!.asked)
        }

    @Test
    fun `YouTube's helper leaves a start the TV allows alone`() = runTest {
        val screen = Screen(this, RECENT, hello = true)
        screen.service.autoStart = AutoStart.Allowed

        screen.features.onStart()
        advanceUntilIdle()

        assertEquals(listOf(COMMAND), screen.execs)
    }

    @Test
    fun `the disclosure's Confirm is stored without a boot, and only on the TV`() = runTest {
        val screen = Screen(this, TvSettings())

        screen.features.consentHome()
        advanceUntilIdle()

        assertTrue(screen.store.state.value.homeConsent)
        assertNull(screen.store.state.value.homeBoot)
        assertEquals(0, screen.store.state.value.configVersion)
        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `the consent goes when Cue switches the service off, and when a start finds it off`() = runTest {
        val screen = Screen(this, TvSettings(homeConsent = true, homeBoot = BOOT))
        screen.service.enable(connected = false)
        screen.features.onStart()
        advanceUntilIdle()
        assertFalse(screen.features.disableHome())
        advanceUntilIdle()
        assertTrue(screen.store.state.value.homeConsent, "a service that could not switch itself off is still on")

        screen.service.connected.value = true
        assertTrue(screen.features.disableHome())
        advanceUntilIdle()
        assertFalse(screen.store.state.value.homeConsent)
        assertNull(screen.store.state.value.homeBoot, "the boot goes with the consent")

        screen.store.state.value = TvSettings(homeConsent = true)
        screen.features.onStop()
        screen.features.onStart()
        advanceUntilIdle()
        assertFalse(screen.store.state.value.homeConsent)
    }

    @Test
    fun `a service the system unbinds for a moment gets the few seconds to connect again`() = runTest {
        val screen = Screen(this, TvSettings())
        screen.service.enable(connected = true)
        screen.service.autoStart = AutoStart.Unknown
        screen.features.onStart()
        advanceUntilIdle()

        screen.service.connected.value = false
        runCurrent()
        assertEquals(FeatureStatus.On, screen.homeStatus())
        advanceTimeBy(WAIT_MILLIS - 1)
        assertEquals(FeatureStatus.On, screen.homeStatus())

        screen.service.connected.value = true
        advanceUntilIdle()
        assertEquals(FeatureStatus.On, screen.homeStatus())

        screen.service.connected.value = false
        advanceUntilIdle()
        assertEquals(FeatureStatus.MayBeBlocked, screen.homeStatus())
    }

    @Test
    fun `Allow the TV refuses for a user says it could not finish, and is logged`() = runTest {
        val approving = FakeAdbd(trusted = null, approves = true)
        val screen = Screen(this, TvSettings(), listOf(approving, shellSaying(SHELL_SAYS), shellSaying("CUE_FAIL:10")))
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()
        advanceUntilIdle()

        screen.features.allowAutoStart()
        advanceUntilIdle()

        assertEquals(listOf(LIST_USERS, "$TRAP; $GRANT; ${rebindOf(SERVICE)}"), screen.execs)
        assertTrue(screen.features.home.value!!.asked)
        assertEquals(FeatureStatus.AutoStartFailed, screen.homeStatus())
        assertEquals(listOf("Allowing the start failed: the TV refused it for user 10 (Ready)"), screen.notes)
    }

    @Test
    fun `YouTube's helper allows the start at most once per screen, whatever the TV answered`() = runTest {
        listOf(SHELL_SAYS, "CUE_FAIL:0\n").forEach { answer ->
            val adbds = listOf(FakeAdbd(AdbVectors.publicKey), shellSaying(SHELL_SAYS), shellSaying(answer))
            val screen = Screen(this, RECENT, adbds, hello = true)
            screen.service.autoStart = AutoStart.Blocked
            screen.features.onStart()
            advanceUntilIdle()

            screen.helper.state.value = HelperState.Replaced
            runCurrent()
            advanceUntilIdle()
            screen.features.onStop()
            screen.helper.state.value = HelperState.Stopped
            screen.features.onStart()
            advanceUntilIdle()

            assertEquals(listOf(COMMAND, LIST_USERS, "$TRAP; $GRANT", COMMAND, COMMAND), screen.execs) { answer }
            screen.features.onStop()
        }
    }

    @Test
    fun `a secondary profile never connects for the home switch`() = runTest {
        val screen = Screen(this, TvSettings(), main = false)
        screen.service.enable(connected = false)
        screen.service.autoStart = AutoStart.Blocked
        screen.features.onStart()

        screen.features.allowAutoStart()
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
        val status = homeStatusOf(screen.features.home.value, mainProfile = false, AdbLinkState.Unknown)
        assertEquals(FeatureStatus.AutoStartInMainProfile, status)
    }

    @Test
    fun `with YouTube on and the helper running, a start refreshes a stale authorization by signature only`() =
        runTest {
            val settings = TvSettings(youtubeResume = true, adbConnectedAt = NOW - AdbLink.REFRESH_AFTER_MILLIS)
            val screen = Screen(this, settings, helper = HelperState.Running)

            screen.features.onStart()
            advanceUntilIdle()

            val adbd = screen.dialled.single()
            assertTrue(adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
            assertTrue(screen.execs.isEmpty())
            assertEquals(listOf(true), screen.boot)
        }

    @Test
    fun `with the helper running and a recent connection a start connects to nothing`() = runTest {
        val screen = Screen(this, RECENT, helper = HelperState.Running)

        screen.features.onStart()
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `a start without the helper waits for the hello of one still running`() = runTest {
        val screen = Screen(this, RECENT)

        screen.features.onStart()
        advanceTimeBy(GRACE_MILLIS / 2)
        screen.helper.state.value = HelperState.Running
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `a start without the helper starts it after the grace, by signature only`() = runTest {
        val screen = Screen(this, RECENT, hello = true)

        screen.features.onStart()
        advanceUntilIdle()

        val adbd = screen.dialled.single()
        assertTrue(adbd.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
        assertEquals(listOf(COMMAND), screen.execs)
        assertEquals(HelperState.Running, screen.helper.state.value)
        assertEquals(listOf("starting"), screen.helper.calls)
    }

    @Test
    fun `a helper that never says hello is shown as stopped`() = runTest {
        val screen = Screen(this, RECENT)

        screen.features.onStart()
        advanceUntilIdle()

        assertEquals(listOf(COMMAND), screen.execs)
        assertEquals(HelperState.Stopped, screen.helper.state.value)
        assertEquals(AdbLinkState.Ready, screen.adb.state.value)
    }

    @Test
    fun `a stop before the start's read ends connects to nothing`() = runTest {
        val screen = Screen(this, TvSettings(youtubeResume = true, adbConnectedAt = NOW - AdbLink.REFRESH_AFTER_MILLIS))

        screen.features.onStart()
        screen.features.onStop()
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `Confirm stores the switch, offers the key and then starts the helper by signature`() = runTest {
        val approving = FakeAdbd(trusted = null, approves = true)
        val screen = Screen(this, TvSettings(), adbds = listOf(approving, FakeAdbd(AdbVectors.publicKey)), hello = true)
        screen.features.onStart()
        advanceUntilIdle()

        screen.features.switchYoutube(on = true)
        advanceUntilIdle()

        assertTrue(screen.store.state.value.youtubeResume)
        assertEquals(1, approving.sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).size)
        assertTrue(screen.dialled[1].sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
        assertEquals(listOf(COMMAND), screen.execs)
        assertEquals(HelperState.Running, screen.helper.state.value)
        assertEquals(listOf(false, true), screen.boot)
    }

    @Test
    fun `Confirm with the helper running tells it YouTube is on`() = runTest {
        val screen = Screen(this, TvSettings(adbConnectedAt = NOW - 1000), helper = HelperState.Running)
        screen.features.onStart()

        screen.features.switchYoutube(on = true)
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
        assertEquals(listOf("features ${HelperFeatures.YOUTUBE}"), screen.helper.calls)
    }

    @Test
    fun `a stop between the store and the connection keeps the switch and dials nothing`() = runTest {
        val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = true)))
        screen.features.onStart()
        advanceUntilIdle()
        screen.store.afterUpdate = { screen.features.onStop() }

        screen.features.switchYoutube(on = true)
        advanceUntilIdle()

        assertTrue(screen.store.state.value.youtubeResume)
        assertTrue(screen.dialled.isEmpty())
        assertEquals(AdbLinkState.Unknown, screen.adb.state.value)
    }

    @Test
    fun `a switch turned off again before the read raises no dialog`() = runTest {
        val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = true)))
        screen.features.onStart()
        advanceUntilIdle()
        screen.store.afterUpdate = {
            screen.store.afterUpdate = null
            screen.store.state.value = TvSettings()
        }

        screen.features.switchYoutube(on = true)
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
        assertEquals(listOf(false), screen.boot)
        assertEquals(AdbLinkState.Unknown, screen.adb.state.value)
    }

    @Test
    fun `a switch that cannot be stored dials nothing`() = runTest {
        val screen = Screen(this, TvSettings(), adbds = listOf(FakeAdbd(trusted = null, approves = true)))
        screen.features.onStart()
        screen.store.failing = true

        screen.features.switchYoutube(on = true)
        screen.features.switchYoutube(on = false)
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
        assertEquals(0, screen.cleaned)
    }

    @Test
    fun `switching off stores it at once and hands the rest to the cleanup`() = runTest {
        val screen = Screen(this, TvSettings(youtubeResume = true), recordCleanup = true)

        screen.features.switchYoutube(on = false)
        advanceUntilIdle()

        assertFalse(screen.store.state.value.youtubeResume)
        assertEquals(1, screen.cleaned)
        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `YouTube off deletes the history once the helper that writes it is stopped, even if it was not running`() =
        runTest {
            val screen = Screen(this, TvSettings(youtubeResume = true))

            screen.features.switchYoutube(on = false)
            advanceUntilIdle()

            assertEquals(listOf("stop", HISTORY_DELETED), screen.helper.calls)
        }

    @Test
    fun `YouTube off still deletes the history when the screen's scope ends under it`() = runTest {
        val helper = FakeHelper(HelperState.Running)
        var deleted = false
        val cleanup = HelperCleanup(helper, { delay(1_000) }, mainProfile = true) { deleted = true }

        val off = launch { cleanup.youtubeOff() }
        advanceTimeBy(500)
        off.cancel()
        advanceUntilIdle()

        assertTrue(deleted)
        assertEquals(listOf("stop"), helper.calls)
    }

    @Test
    fun `YouTube off in the main profile stops the helper over its binder and drops the boot receiver`() =
        runTest {
            val screen = Screen(this, TvSettings(youtubeResume = true), helper = HelperState.Running)

            screen.features.switchYoutube(on = false)
            advanceUntilIdle()

            assertEquals(listOf("stop", HISTORY_DELETED), screen.helper.calls)
            assertEquals(HelperState.Stopped, screen.helper.state.value)
            assertEquals(listOf(false), screen.boot)
            assertTrue(screen.dialled.isEmpty())
        }

    @Test
    fun `switching YouTube off ends the dialog's wait`() = runTest {
        val adbd = FakeAdbd(trusted = null, approves = false).apply { blocksWhenIdle = true }
        val settings = TvSettings(youtubeResume = true, adbConnectedAt = NOW - 1000)
        val screen = Screen(this, settings, listOf(adbd), io = Dispatchers.IO, helper = HelperState.Running)
        screen.features.onStart()
        advanceUntilIdle()

        screen.features.approve()
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { screen.adb.state.first { it is AdbLinkState.AwaitingApproval } }
        }
        screen.features.switchYoutube(on = false)
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { screen.adb.state.first { it !is AdbLinkState.AwaitingApproval } }
        }

        assertTrue(adbd.closed)
        assertEquals(AdbLinkState.Unknown, screen.adb.state.value)
    }

    @Test
    fun `a secondary profile stores its switch and never connects`() = runTest {
        val screen = Screen(this, TvSettings(adbConnectedAt = null), main = false)

        screen.features.onStart()
        screen.features.switchYoutube(on = true)
        screen.features.approve()
        screen.features.watchFromSettings(shown = true, youtube = true)
        advanceUntilIdle()

        assertTrue(screen.store.state.value.youtubeResume)
        assertTrue(screen.dialled.isEmpty())
        assertFalse(screen.features.developerOptionsOffered)
        assertTrue(screen.boot.isEmpty())
        assertFalse("stop" in screen.helper.calls)
    }

    @Test
    fun `a secondary profile's switch reaches the helper the main profile started`() = runTest {
        val screen = Screen(this, TvSettings(), main = false, helper = HelperState.Running)

        screen.features.switchYoutube(on = true)
        advanceUntilIdle()
        screen.features.switchYoutube(on = false)
        advanceUntilIdle()

        assertEquals(listOf("features ${HelperFeatures.YOUTUBE}", "features 0", HISTORY_DELETED), screen.helper.calls)
        assertTrue(screen.dialled.isEmpty())
    }

    @Test
    fun `a helper of another build sent away is started again while the screen is started`() = runTest {
        val screen = Screen(this, RECENT, helper = HelperState.Running)
        screen.features.onStart()
        advanceUntilIdle()
        screen.hello = true

        screen.helper.state.value = HelperState.Replaced
        runCurrent()
        advanceUntilIdle()

        assertEquals(listOf(COMMAND), screen.execs)
        assertEquals(HelperState.Running, screen.helper.state.value)
    }

    @Test
    fun `the settings check the link only while neither it nor the helper is known`() = runTest {
        val screen = Screen(this, RECENT, helper = HelperState.Running)
        screen.features.onStart()
        advanceUntilIdle()

        screen.features.watchFromSettings(shown = true, youtube = true)
        advanceUntilIdle()
        assertTrue(screen.dialled.isEmpty())

        screen.helper.state.value = HelperState.Stopped
        screen.features.watchFromSettings(shown = true, youtube = false)
        advanceUntilIdle()
        assertTrue(screen.dialled.isEmpty())
        screen.features.watchFromSettings(shown = true, youtube = true)
        advanceUntilIdle()
        screen.features.watchFromSettings(shown = true, youtube = true)
        advanceUntilIdle()

        assertEquals(1, screen.dialled.size)
        assertTrue(screen.dialled.single().sentOf(AdbMessage.AUTH, AdbMessage.AUTH_RSAPUBLICKEY).isEmpty())
        assertTrue(screen.execs.isEmpty())
    }

    @Test
    fun `nothing connects while the screen is stopped`() = runTest {
        val screen = Screen(this, RECENT)

        screen.features.approve()
        screen.features.allowAutoStart()
        screen.features.watchFromSettings(shown = true, youtube = true)
        advanceUntilIdle()

        assertTrue(screen.dialled.isEmpty())
    }

    // A DataStore whose write can fail, or be followed by whatever the test does in between.
    internal class Store(initial: TvSettings) : DataStore<TvSettings> {
        private val memory = MemoryStore(initial)
        val state get() = memory.state
        var afterUpdate: (() -> Unit)? = null
        var failing = false

        override val data: Flow<TvSettings> = memory.data

        override suspend fun updateData(transform: suspend (t: TvSettings) -> TvSettings): TvSettings {
            if (failing) throw IOException("Disk full")
            return memory.updateData(transform).also { afterUpdate?.invoke() }
        }
    }

    // The system's side of the home switch: its settings' list, the service's connection, and the
    // service switching itself off as the real one does, which takes it off the list.
    internal class FakeHomeService : HomeServiceSystem {
        override val service = ServiceName(PACKAGE, CLASS)
        override val user = 0
        override val connected = MutableStateFlow(false)
        var setting: String? = null
        // A TV that lets the launcher start, unless a test says otherwise.
        var autoStart = AutoStart.Allowed
        val calls = ArrayList<String>()

        // Each read of the app ops: whether it ran on the screen's io dispatcher.
        val lookUps = ArrayList<Boolean>()

        fun enable(connected: Boolean, others: String? = null) {
            setting = listOfNotNull(others, SERVICE).joinToString(":")
            this.connected.value = connected
        }

        override fun enabledServices(): String? = setting

        override fun autoStart(): AutoStart {
            lookUps += MarkingDispatcher.inside.get()
            return autoStart
        }

        override fun disable(): Boolean {
            calls += "disable"
            if (!connected.value) return false
            setting = null
            connected.value = false
            return true
        }

        override fun openSettings(): Boolean {
            calls += "settings"
            return true
        }
    }

    // Each dial takes the next daemon; past the list, one that trusts the test key and answers every
    // command as the shell would, its users included. hello makes a started helper answer, as the
    // provider's hello does.
    @Suppress("LongParameterList")
    internal class Screen(
        scope: TestScope,
        initial: TvSettings,
        adbds: List<FakeAdbd> = emptyList(),
        main: Boolean = true,
        io: CoroutineDispatcher = Dispatchers.Unconfined,
        helper: HelperState = HelperState.Unknown,
        var hello: Boolean = false,
        recordCleanup: Boolean = false,
        featuresIo: CoroutineDispatcher = MarkingDispatcher(),
    ) {
        val notes = ArrayList<String>()
        val store = Store(initial)
        val settings = TvSettingsRepository(store)
        val dialled = ArrayList<FakeAdbd>()
        var cleaned = 0
        val boot = ArrayList<Boolean>()
        val helper = FakeHelper(helper)
        val service = FakeHomeService()
        private val queued = ArrayDeque(adbds)
        val keys = FakeAdbKeys()
        val adb = AdbLink(
            dialer = { dial() },
            debuggingOn = { true },
            keys = keys,
            keyName = { "cue@test" },
            memory = settings,
            clock = { NOW },
            io = io,
            timeouts = AdbTimeouts(authMillis = 10, approvalMillis = 60, execMillis = 30),
            warn = {},
        )
        val execs: List<String>
            get() = dialled.flatMap { adbd ->
                adbd.sentOf(AdbMessage.OPEN).map { it.payload.decodeToString().removeSuffix("\u0000") }
            }.filter { it != "exec:${AdbLink.CHECK_COMMAND}" }.map { it.removePrefix("exec:") }
        private val starter = HelperStarter(adb, this.helper, { COMMAND.also { if (hello) this.helper.answer() } })
        val features = ScreenFeatures(
            system = object : DeveloperOptions {
                override fun offered() = true

                override fun open() = true
            },
            homeService = service,
            // The composition's scope, on the test's scheduler but outside its job: the watch a start
            // keeps while the screen is started would otherwise hold the test open.
            scope = CoroutineScope(scope.coroutineContext.minusKey(Job) + SupervisorJob()),
            settings = settings,
            adb = adb,
            helper = this.helper,
            starter = starter,
            boot = { boot += it },
            mainProfile = main,
            cleanup = if (recordCleanup) {
                FeatureCleanup { cleaned++ }
            } else {
                HelperCleanup(this.helper, { boot += it }, main) { this.helper.calls += HISTORY_DELETED }
            },
            warn = { _, _ -> },
            note = { notes += it },
            io = featuresIo,
            helloGraceMillis = GRACE_MILLIS,
            connectWaitMillis = WAIT_MILLIS,
        )

        fun homeStatus(): FeatureStatus = homeStatusOf(features.home.value, true, adb.state.value)

        private fun dial(): AdbChannel =
            (queued.removeFirstOrNull() ?: FakeAdbd(AdbVectors.publicKey, prints = listOf(SHELL_SAYS))).also {
                dialled += it
            }
    }

    // Runs what it is given at once, marked as running on it.
    internal class MarkingDispatcher : CoroutineDispatcher() {
        override fun isDispatchNeeded(context: CoroutineContext) = true

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            val before = inside.get()
            inside.set(true)
            try {
                block.run()
            } finally {
                inside.set(before)
            }
        }

        companion object {
            val inside: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }
        }
    }

    private fun shellSaying(output: String) = FakeAdbd(AdbVectors.publicKey, prints = listOf(output))

    private fun rebindOf(setting: String): String {
        val put = "settings --user 0 put secure enabled_accessibility_services"
        return "$put '' >/dev/null 2>&1; $put '$setting' >/dev/null 2>&1"
    }

    // Shared with ScreenFeaturesKeyTest, which runs on the same screen.
    internal companion object {
        const val NOW = 1_800_000_000_000L
        const val BOOT = 7
        const val GRACE_MILLIS = 2_000L
        const val WAIT_MILLIS = 5_000L
        const val COMMAND = "start-the-helper"
        const val HISTORY_DELETED = "history deleted"
        const val PACKAGE = "app.cue.launcher.tv.debug"
        const val CLASS = "app.cue.launcher.tv.homeservice.CueHomeService"
        const val SERVICE = "$PACKAGE/$CLASS"
        const val TRAP = "trap '' HUP PIPE"
        const val GRANT = "pm path --user 0 $PACKAGE >/dev/null 2>&1 && " +
            "{ cmd appops set --user 0 $PACKAGE AUTO_START allow >/dev/null 2>&1 || echo CUE_FAIL:0; }; " +
            "pm path --user 10 $PACKAGE >/dev/null 2>&1 && " +
            "{ cmd appops set --user 10 $PACKAGE AUTO_START allow >/dev/null 2>&1 || echo CUE_FAIL:10; }"
        const val TALKBACK = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
        const val SHELL_SAYS = "uid=2000(shell) gid=2000(shell)\nUsers:\n\tUserInfo{0:Owner:c13} running\n" +
            "\tUserInfo{10:Daughter:410}\n"

        // YouTube on, and the authorization recent enough to leave alone.
        val RECENT = TvSettings(youtubeResume = true, adbConnectedAt = NOW - 1000)
    }
}
