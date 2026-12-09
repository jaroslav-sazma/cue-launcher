package app.cue.launcher.tv.home

import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.continuewatching.YoutubeTrouble
import app.cue.launcher.tv.helper.HelperState
import app.cue.launcher.tv.homeservice.AutoStart
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FeatureSwitchesTest {

    @Test
    fun `YouTube off opens its confirmation and switches nothing on`() {
        val home = Home()

        home.state.features.toggle(TvFeature.YoutubeResume)

        assertEquals(SettingsPage.ConfirmYoutube, settings(home).page)
        assertEquals(TvTokens.Licenses.readingW, settings(home).width)
        assertEquals(listOf("fingerprint"), home.actions.calls)
        assertEquals("AA:BB", home.state.features.fingerprint)
    }

    @Test
    fun `YouTube's Confirm switches it on, leaves for the settings and focuses the switch's row again`() {
        val home = Home()
        home.state.features.toggle(TvFeature.YoutubeResume)

        home.state.features.confirm(SettingsPage.ConfirmYoutube)

        assertEquals(listOf("fingerprint", "youtube true"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)
        assertEquals(SettingsPage.ConfirmYoutube, settings(home).cameFrom)
    }

    @Test
    fun `Back on a confirmation is Cancel, the switch stays off and focus goes back to it`() {
        mapOf(TvFeature.YoutubeResume to listOf("key declined"), TvFeature.DefaultHome to emptyList()).forEach {
                (feature, calls) ->
            val home = Home()
            home.state.features.toggle(feature)
            home.actions.calls.clear()

            home.state.onBack()

            assertEquals(SettingsPage.Main, settings(home).page)
            assertEquals(feature.page, settings(home).cameFrom)
            assertEquals(calls, home.actions.calls) { "$feature" }
            assertEquals(TvTokens.Size.SidePanel.w, settings(home).width)
        }
    }

    @Test
    fun `cancelling a page that showed the key tells the screen, in the main profile only`() {
        listOf(SettingsPage.ConfirmYoutube, SettingsPage.ConfirmAutoStart).forEach { page ->
            val home = Home()
            home.state.features.cancel(page)
            assertEquals(listOf("key declined"), home.actions.calls) { "$page" }

            val secondary = Home()
            secondary.state.features.profile(main = false, developerOptions = false)
            secondary.state.features.cancel(page)
            assertTrue(secondary.actions.calls.isEmpty()) { "$page" }
        }
    }

    @Test
    fun `Home or the settings closing on a page that showed the key is its Cancel, the screen's stop is not`() {
        val exits = mapOf<String, (TvHomeState) -> Unit>(
            "home" to { it.onHomePressed() },
            "close" to { it.closePanel() },
            "stop" to { it.onStop(interactive = true) },
        )
        exits.forEach { (exit, leave) ->
            listOf(TvFeature.YoutubeResume, TvFeature.DefaultHome).forEach { feature ->
                val home = Home()
                home.state.features.toggle(feature)
                home.actions.calls.clear()

                leave(home.state)

                assertNull(home.state.panel) { "$exit $feature" }
                val declined = exit != "stop" && feature == TvFeature.YoutubeResume
                assertEquals(if (declined) listOf("key declined") else emptyList<String>(), home.actions.calls) {
                    "$exit $feature"
                }
            }
        }
        val start = Home(home = HOME_ON.copy(connected = false, autoStart = AutoStart.Blocked))
        start.state.features.askAutoStart()
        start.actions.calls.clear()
        start.state.onHomePressed()
        assertEquals(listOf("key declined"), start.actions.calls)
    }

    @Test
    fun `a page asked again starts blank, and only the answer to its own ask fills it`() {
        val home = Home()
        home.actions.answerLater = true
        home.state.features.toggle(TvFeature.YoutubeResume)
        val earlier = home.actions.pending.removeFirst()
        earlier("AA:BB")
        assertEquals("AA:BB", home.state.features.fingerprint)
        home.state.features.cancel(SettingsPage.ConfirmYoutube)

        home.state.features.toggle(TvFeature.YoutubeResume)
        assertNull(home.state.features.fingerprint)
        earlier("OLD")
        assertNull(home.state.features.fingerprint)
        home.actions.answers("CC:DD")

        assertEquals("CC:DD", home.state.features.fingerprint)
    }

    @Test
    fun `YouTube on goes off at once, without a page`() {
        val home = Home(youtube = true)

        home.state.features.toggle(TvFeature.YoutubeResume)

        assertEquals(listOf("youtube false"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)
    }

    @Test
    fun `the home switch off opens its short disclosure, without the key`() {
        val home = Home()

        home.state.features.toggle(TvFeature.DefaultHome)

        assertEquals(SettingsPage.ConfirmHome, settings(home).page)
        assertEquals(TvTokens.Licenses.readingW, settings(home).width)
        assertTrue(home.actions.calls.isEmpty())
        assertNull(home.state.features.fingerprint)
    }

    @Test
    fun `the disclosure's Confirm is the consent, opens the system's settings and comes back to the home row`() {
        val home = Home()
        home.state.features.toggle(TvFeature.DefaultHome)

        home.state.features.confirm(SettingsPage.ConfirmHome)

        assertEquals(listOf("consent home", "home settings"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)
        assertEquals(SettingsPage.ConfirmHome, settings(home).cameFrom)
        assertNull(home.state.toast.message)
    }

    @Test
    fun `back from the system's settings Cue sent the user to, the settings show again on the home row`() {
        val home = Home()
        home.state.features.toggle(TvFeature.DefaultHome)
        home.state.features.confirm(SettingsPage.ConfirmHome)
        home.state.onStop(interactive = true)
        assertNull(home.state.panel)

        home.state.features.resumed()

        assertEquals(SettingsPage.Main, settings(home).page)
        assertEquals(SettingsPage.ConfirmHome, settings(home).cameFrom)

        home.state.closePanel()
        home.state.onStop(interactive = true)
        home.state.features.resumed()
        assertNull(home.state.panel, "only the return from where Cue sent the user")
    }

    @Test
    fun `settings that did not open bring no settings back on return`() {
        val home = Home(home = HOME_ON.copy(connected = false))
        home.actions.serviceRunning = false
        home.actions.settingsOpen = false
        home.state.features.toggle(TvFeature.DefaultHome)
        home.state.onStop(interactive = true)

        home.state.features.resumed()

        assertNull(home.state.panel)
    }

    @Test
    fun `a service running without the user's Confirm puts the disclosure up, whose Confirm keeps it`() {
        val home = Home(home = HOME_ON, consent = false)
        assertEquals(SettingsPage.HomeConsent, settings(home).page)
        assertEquals(TvTokens.Licenses.readingW, settings(home).width)

        home.state.features.confirm(SettingsPage.HomeConsent)

        assertEquals(listOf("consent home"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)
        assertEquals(SettingsPage.HomeConsent, settings(home).cameFrom)
    }

    @Test
    fun `Cancel on that disclosure switches the service off, unlike Cancel on the one before the settings`() {
        val home = Home(home = HOME_ON, consent = false)

        home.state.features.cancel(SettingsPage.HomeConsent)

        assertEquals(listOf("disable home"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)

        home.actions.calls.clear()
        home.state.features.cancel(SettingsPage.ConfirmHome)
        assertTrue(home.actions.calls.isEmpty())
    }

    @Test
    fun `that disclosure is put up once while the service runs, and again at the screen's return`() {
        val home = Home(home = HOME_ON, consent = false)
        home.state.closePanel()

        home.state.features.accept(false, HOME_ON, AdbLinkState.Ready, HelperState.Unknown, homeConsent = false)
        assertNull(home.state.panel)

        home.state.onStop(interactive = true)
        home.state.features.resumed()
        assertEquals(SettingsPage.HomeConsent, settings(home).page)
    }

    @Test
    fun `a Confirm whose consent has not reached the screen yet puts no disclosure up at its return`() {
        val home = Home()
        home.state.features.toggle(TvFeature.DefaultHome)
        home.state.features.confirm(SettingsPage.ConfirmHome)
        home.state.onStop(interactive = true)

        home.state.features.accept(false, HOME_ON, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = false)
        home.state.features.resumed()
        assertEquals(SettingsPage.Main, settings(home).page)

        home.state.features.accept(false, HOME_ON, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = true)
        home.state.features.accept(false, HOME_ON, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = false)
        assertEquals(SettingsPage.HomeConsent, settings(home).page, "once arrived, the store alone tells")
    }

    @Test
    fun `a Confirm switched off from Cue no longer counts for a service enabled again in the system's settings`() {
        val home = Home()
        home.state.features.toggle(TvFeature.DefaultHome)
        home.state.features.confirm(SettingsPage.ConfirmHome)
        home.state.features.accept(false, HOME_ON, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = false)

        home.state.features.toggle(TvFeature.DefaultHome)
        home.state.features.accept(false, HOME_OFF, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = false)
        assertEquals(SettingsPage.Main, settings(home).page)
        home.state.features.accept(false, HOME_ON, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = false)

        assertEquals(SettingsPage.HomeConsent, settings(home).page)
    }

    @Test
    fun `the disclosure goes as soon as the consent arrives, and opens nothing that was closed`() {
        val home = Home(home = HOME_ON, consent = false)
        assertEquals(SettingsPage.HomeConsent, settings(home).page)

        home.state.features.accept(false, HOME_ON, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = true)

        assertEquals(SettingsPage.Main, settings(home).page)
        assertTrue(home.actions.calls.isEmpty())

        val closed = Home(home = HOME_ON, consent = false)
        closed.state.closePanel()
        closed.state.features.accept(false, HOME_ON, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = true)
        assertNull(closed.state.panel)
    }

    @Test
    fun `no disclosure for a service the user confirmed, one not running, or before the consent is read`() {
        listOf(
            HOME_ON to true,
            NOT_CONNECTED to false,
            HOME_ON to null,
        ).forEach { (view, consent) ->
            val home = Home(home = view, consent = consent)
            home.state.features.resumed()

            assertEquals(SettingsPage.Main, settings(home).page) { "$view, $consent" }
        }
    }

    @Test
    fun `settings that do not open say where to go instead`() {
        val home = Home()
        home.actions.settingsOpen = false
        home.state.features.toggle(TvFeature.DefaultHome)

        home.state.features.confirm(SettingsPage.ConfirmHome)

        assertEquals("${R.string.tv_toast_accessibility_failed}", home.state.toast.message?.text)
    }

    @Test
    fun `the home switch on asks the running service to switch itself off`() {
        val home = Home(home = HOME_ON)

        home.state.features.toggle(TvFeature.DefaultHome)

        assertEquals(listOf("disable home"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)
    }

    @Test
    fun `the home switch on with no service connected opens the system's settings instead`() {
        val home = Home(home = HOME_ON.copy(connected = false))
        home.actions.serviceRunning = false

        home.state.features.toggle(TvFeature.DefaultHome)

        assertEquals(listOf("disable home", "home settings"), home.actions.calls)
    }

    @Test
    fun `nothing happens before the switches are read`() {
        val home = Home(youtube = null, home = null)

        TvFeature.entries.forEach { home.state.features.toggle(it) }

        assertTrue(home.actions.calls.isEmpty())
        assertEquals(SettingsPage.Main, settings(home).page)
    }

    @Test
    fun `a secondary profile asks for no key`() {
        val home = Home()
        home.state.features.profile(main = false, developerOptions = false)

        home.state.features.toggle(TvFeature.YoutubeResume)

        assertEquals(SettingsPage.ConfirmYoutube, settings(home).page)
        assertTrue(home.actions.calls.isEmpty())
        assertNull(home.state.features.fingerprint)
    }

    @Test
    fun `a key the Keystore cannot make is shown as missing`() {
        val home = Home()
        home.actions.fingerprint = null

        home.state.features.toggle(TvFeature.YoutubeResume)

        assertEquals(KEY_MISSING, home.state.features.fingerprint)
    }

    @Test
    fun `Try again approves, and Developer options that do not open say so`() {
        val home = Home(youtube = true)

        home.state.features.retry()
        home.state.features.openDeveloperOptions()

        assertEquals(listOf("approve", "developer options"), home.actions.calls)
        assertEquals("${R.string.tv_toast_developer_options_failed}", home.state.toast.message?.text)
    }

    @Test
    fun `each switch shows the link's state while the helper is not known`() {
        fun main(link: AdbLinkState) = featureStatusOf(on = true, mainProfile = true, link, HelperState.Unknown)

        val off = featureStatusOf(on = false, mainProfile = true, AdbLinkState.Ready, HelperState.Running)
        assertEquals(FeatureStatus.Off, off)
        assertEquals(FeatureStatus.On, main(AdbLinkState.Unknown))
        assertEquals(FeatureStatus.Checking, main(AdbLinkState.Connecting))
        assertEquals(FeatureStatus.Starting, main(AdbLinkState.Ready))
        assertEquals(FeatureStatus.AwaitingApproval("AA:BB"), main(AdbLinkState.AwaitingApproval("AA:BB")))
        assertEquals(FeatureStatus.DebuggingOff, main(AdbLinkState.DebuggingOff))
        assertEquals(FeatureStatus.Expired, main(AdbLinkState.Expired))
        assertEquals(FeatureStatus.NotRemembered, main(AdbLinkState.NotRemembered))
        assertEquals(FeatureStatus.NotApproved, main(AdbLinkState.NotApproved))
        assertEquals(FeatureStatus.Failed, main(AdbLinkState.Failed))
    }

    @Test
    fun `the helper's binder is the truth in either profile`() {
        fun status(main: Boolean, link: AdbLinkState, helper: HelperState) = featureStatusOf(true, main, link, helper)

        assertEquals(FeatureStatus.Running, status(true, AdbLinkState.Expired, HelperState.Running))
        assertEquals(FeatureStatus.Running, status(false, AdbLinkState.Unknown, HelperState.Running))
        assertEquals(FeatureStatus.Starting, status(true, AdbLinkState.Ready, HelperState.Starting))
        assertEquals(FeatureStatus.Starting, status(true, AdbLinkState.Unknown, HelperState.Replaced))
        assertEquals(FeatureStatus.HelperStopped, status(true, AdbLinkState.Ready, HelperState.Stopped))
        assertEquals(FeatureStatus.HelperStopped, status(true, AdbLinkState.Unknown, HelperState.Stopped))
        assertEquals(FeatureStatus.DebuggingOff, status(true, AdbLinkState.DebuggingOff, HelperState.Stopped))
        assertEquals(FeatureStatus.MainProfileFirst, status(false, AdbLinkState.Unknown, HelperState.Stopped))
        assertEquals(FeatureStatus.MainProfileFirst, status(false, AdbLinkState.Ready, HelperState.Unknown))
        val off = featureStatusOf(on = false, mainProfile = false, AdbLinkState.Expired, HelperState.Stopped)
        assertEquals(FeatureStatus.Off, off)
    }

    @Test
    fun `a running helper whose YouTube names no video says the version is not supported, only while on`() {
        val switches = FeatureSwitchesState()

        switches.accept(true, null, AdbLinkState.Ready, HelperState.Running, youtubeTrouble = YoutubeTrouble.Silent)
        assertEquals(FeatureStatus.NoVideo, switches.status(TvFeature.YoutubeResume))

        switches.accept(true, null, AdbLinkState.Ready, HelperState.Starting, youtubeTrouble = YoutubeTrouble.Silent)
        assertEquals(FeatureStatus.Starting, switches.status(TvFeature.YoutubeResume))
        switches.accept(false, null, AdbLinkState.Ready, HelperState.Running, youtubeTrouble = YoutubeTrouble.Silent)
        assertEquals(FeatureStatus.Off, switches.status(TvFeature.YoutubeResume))
    }

    @Test
    fun `a running helper refused the TV's media sessions says YouTube cannot be read, only while on`() {
        val switches = FeatureSwitchesState()

        val unreadable = YoutubeTrouble.Unreadable

        switches.accept(true, null, AdbLinkState.Ready, HelperState.Running, youtubeTrouble = unreadable)
        assertEquals(FeatureStatus.Unreadable, switches.status(TvFeature.YoutubeResume))
        switches.accept(true, null, AdbLinkState.Ready, HelperState.Running)
        assertEquals(FeatureStatus.Running, switches.status(TvFeature.YoutubeResume))
        switches.accept(false, null, AdbLinkState.Ready, HelperState.Running, youtubeTrouble = unreadable)
        assertEquals(FeatureStatus.Off, switches.status(TvFeature.YoutubeResume))
    }

    @Test
    fun `the home switch is the service enabled in the system, on while it runs or may still connect`() {
        fun status(home: HomeView?) = homeStatusOf(home, mainProfile = true, AdbLinkState.Expired)

        assertEquals(FeatureStatus.Off, status(null))
        assertEquals(FeatureStatus.Off, status(HOME_ON.copy(enabled = false, connected = true)))
        assertEquals(FeatureStatus.On, status(HOME_ON))
        assertEquals(FeatureStatus.On, status(NOT_CONNECTED.copy(waited = false, autoStart = AutoStart.Blocked)))
        assertEquals(FeatureStatus.MayBeBlocked, status(NOT_CONNECTED))
        assertEquals(FeatureStatus.NotRunningYet, status(NOT_CONNECTED.copy(autoStart = AutoStart.Allowed)))
        val secondary = homeStatusOf(NOT_CONNECTED, mainProfile = false, AdbLinkState.Unknown)
        assertEquals(FeatureStatus.NotRunningYet, secondary)
    }

    @Test
    fun `a service not running says what to try, and where the start may be blocked offers to allow it`() {
        val notRunning = Home(home = NOT_CONNECTED.copy(autoStart = AutoStart.Allowed))
        assertEquals(FeatureStatus.NotRunningYet, notRunning.state.features.attentionUnder(TvFeature.DefaultHome))
        assertFalse(FeatureStatus.NotRunningYet.offersRetry)

        val unknown = Home(home = NOT_CONNECTED)
        assertEquals(FeatureStatus.MayBeBlocked, unknown.state.features.attentionUnder(TvFeature.DefaultHome))
        unknown.state.features.askAutoStart()
        assertEquals(SettingsPage.ConfirmAutoStart, settings(unknown).page)
    }

    @Test
    fun `an Allow that could not finish offers Try again, unless the link says why`() {
        val failed = NOT_CONNECTED.copy(autoStart = AutoStart.Blocked, asked = true, allowFailed = true)
        fun status(link: AdbLinkState) = homeStatusOf(failed, mainProfile = true, link)

        assertEquals(FeatureStatus.AutoStartFailed, status(AdbLinkState.Ready))
        assertEquals(FeatureStatus.AutoStartFailed, status(AdbLinkState.Unknown))
        assertEquals(FeatureStatus.Expired, status(AdbLinkState.Expired))
        assertEquals(FeatureStatus.Checking, status(AdbLinkState.Connecting))
        assertTrue(FeatureStatus.AutoStartFailed.offersRetry)
    }

    @Test
    fun `a TV that blocks the start offers USB debugging in the main profile and sends a secondary one there`() {
        val blocked = NOT_CONNECTED.copy(autoStart = AutoStart.Blocked)
        fun status(home: HomeView, main: Boolean = true, link: AdbLinkState = AdbLinkState.Unknown) =
            homeStatusOf(home, main, link)

        assertEquals(FeatureStatus.AutoStartBlocked, status(blocked))
        assertEquals(FeatureStatus.AutoStartBlocked, status(blocked, link = AdbLinkState.Expired))
        assertEquals(FeatureStatus.AutoStartInMainProfile, status(blocked, main = false))
        assertEquals(FeatureStatus.AutoStartInMainProfile, status(blocked.copy(asked = true), main = false))

        val asked = blocked.copy(asked = true)
        assertEquals(FeatureStatus.AutoStartBlocked, status(asked))
        assertEquals(FeatureStatus.Checking, status(asked, link = AdbLinkState.Connecting))
        assertEquals(FeatureStatus.Checking, status(asked, link = AdbLinkState.Ready))
        val awaiting = status(asked, link = AdbLinkState.AwaitingApproval("AA:BB"))
        assertEquals(FeatureStatus.AwaitingApproval("AA:BB"), awaiting)
        assertEquals(FeatureStatus.DebuggingOff, status(asked, link = AdbLinkState.DebuggingOff))
    }

    @Test
    fun `the block shows under the home row with its Allow, which goes through the key's confirmation`() {
        val home = Home(home = NOT_CONNECTED.copy(autoStart = AutoStart.Blocked))

        assertEquals(FeatureStatus.AutoStartBlocked, home.state.features.attentionUnder(TvFeature.DefaultHome))
        assertNull(home.state.features.attentionUnder(TvFeature.YoutubeResume))

        home.state.features.askAutoStart()
        assertEquals(SettingsPage.ConfirmAutoStart, settings(home).page)
        assertEquals(TvTokens.Licenses.readingW, settings(home).width)
        assertEquals("AA:BB", home.state.features.fingerprint)

        home.state.features.confirm(SettingsPage.ConfirmAutoStart)
        assertEquals(listOf("fingerprint", "allow auto start"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)
        assertEquals(SettingsPage.ConfirmAutoStart, settings(home).cameFrom)
    }

    @Test
    fun `Back on the start's confirmation allows nothing`() {
        val home = Home(home = NOT_CONNECTED.copy(autoStart = AutoStart.Blocked))
        home.state.features.askAutoStart()

        home.state.onBack()

        assertEquals(listOf("fingerprint", "key declined"), home.actions.calls)
        assertEquals(SettingsPage.Main, settings(home).page)
    }

    // The TCL bound the service while Cue ran, and refused it after the restart.
    @Test
    fun `a connected service on a TV that blocks the start warns of the restart and offers the Allow`() {
        val blocked = HOME_ON.copy(autoStart = AutoStart.Blocked)
        fun status(home: HomeView, main: Boolean = true, link: AdbLinkState = AdbLinkState.Unknown) =
            homeStatusOf(home, main, link)

        assertEquals(FeatureStatus.OnUntilRestart, status(blocked))
        assertEquals(FeatureStatus.OnUntilRestart, status(blocked.copy(waited = false)))
        assertEquals(FeatureStatus.OnUntilRestartInMainProfile, status(blocked, main = false))
        assertEquals(FeatureStatus.On, status(HOME_ON.copy(autoStart = AutoStart.Allowed)))
        assertEquals(FeatureStatus.On, status(HOME_ON), "a TV without the op, as before")

        val asked = blocked.copy(asked = true)
        assertEquals(FeatureStatus.OnUntilRestart, status(asked))
        assertEquals(FeatureStatus.Checking, status(asked, link = AdbLinkState.Ready))
        assertEquals(FeatureStatus.NotApproved, status(asked, link = AdbLinkState.NotApproved))
        assertEquals(FeatureStatus.AutoStartFailed, status(asked.copy(allowFailed = true)))
        assertTrue(FeatureStatus.OnUntilRestart.offersRetry)
        assertFalse(FeatureStatus.OnUntilRestartInMainProfile.offersRetry)

        val home = Home(home = blocked)
        assertEquals(FeatureStatus.OnUntilRestart, home.state.features.attentionUnder(TvFeature.DefaultHome))
        assertEquals(SettingsPage.Main, settings(home).page, "not put up outside the switch's turning on")
    }

    @Test
    fun `back from turning the home switch on, a TV that blocks the start puts the Allow page up at once`() {
        val home = Home()
        home.state.features.toggle(TvFeature.DefaultHome)
        home.state.features.confirm(SettingsPage.ConfirmHome)
        home.state.onStop(interactive = true)
        home.state.features.resumed()
        assertEquals(SettingsPage.Main, settings(home).page, "the TV's answer not read yet")

        home.state.features.found(HOME_ON.copy(autoStart = AutoStart.Blocked))

        assertEquals(SettingsPage.ConfirmAutoStart, settings(home).page)
        assertEquals(listOf("consent home", "home settings", "fingerprint"), home.actions.calls)
        home.state.features.cancel(SettingsPage.ConfirmAutoStart)
        home.state.features.found(HOME_ON.copy(autoStart = AutoStart.Blocked))
        assertEquals(SettingsPage.Main, settings(home).page, "once")
    }

    @Test
    fun `a TV's answer read late puts no Allow page over another page, nor once it was read`() {
        fun returned(): Home {
            val home = Home()
            home.state.features.toggle(TvFeature.DefaultHome)
            home.state.features.confirm(SettingsPage.ConfirmHome)
            home.state.onStop(interactive = true)
            home.state.features.resumed()
            return home
        }
        val elsewhere = returned()
        elsewhere.state.showSettingsPage(SettingsPage.ConfirmYoutube)
        elsewhere.state.features.found(HOME_ON.copy(autoStart = AutoStart.Blocked))
        assertEquals(SettingsPage.ConfirmYoutube, settings(elsewhere).page)
        elsewhere.state.showSettingsPage(SettingsPage.Main)
        elsewhere.state.features.found(HOME_ON.copy(autoStart = AutoStart.Blocked))
        assertEquals(SettingsPage.Main, settings(elsewhere).page, "dropped once another page showed")

        val allowed = returned()
        allowed.state.features.found(HOME_ON.copy(autoStart = AutoStart.Allowed))
        allowed.state.features.found(HOME_ON.copy(autoStart = AutoStart.Blocked))
        assertEquals(SettingsPage.Main, settings(allowed).page, "dropped once the answer was read")
    }

    @Test
    fun `no Allow page where the start is allowed or unknown, in a secondary profile, or back from turning it off`() {
        fun returned(autoStart: AutoStart, main: Boolean = true): HeaderPanel.Settings {
            val home = Home()
            home.state.features.profile(main = main, developerOptions = false)
            home.state.features.toggle(TvFeature.DefaultHome)
            home.state.features.confirm(SettingsPage.ConfirmHome)
            home.state.onStop(interactive = true)
            home.state.features.resumed()
            home.state.features.found(HOME_ON.copy(autoStart = autoStart))
            return settings(home)
        }
        assertEquals(SettingsPage.Main, returned(AutoStart.Allowed).page)
        assertEquals(SettingsPage.Main, returned(AutoStart.Unknown).page)
        assertEquals(SettingsPage.Main, returned(AutoStart.Blocked, main = false).page)

        val blocked = NOT_CONNECTED.copy(autoStart = AutoStart.Blocked)
        val off = Home(home = blocked)
        off.actions.serviceRunning = false
        off.state.features.toggle(TvFeature.DefaultHome)
        off.state.onStop(interactive = true)
        off.state.features.resumed()
        off.state.features.found(blocked)
        assertEquals(SettingsPage.Main, settings(off).page)
    }

    @Test
    fun `what the link or the helper asks of the user is said once, and only while a switch is on`() {
        val state = FeatureSwitchesState()
        state.accept(false, HOME_OFF, AdbLinkState.Expired, HelperState.Stopped)
        assertNull(state.attention)

        state.accept(true, HOME_ON, AdbLinkState.Expired, HelperState.Unknown)
        assertEquals(FeatureStatus.Expired, state.attention)

        state.accept(true, HOME_OFF, AdbLinkState.Ready, HelperState.Stopped)
        assertEquals(FeatureStatus.HelperStopped, state.attention)

        state.accept(true, HOME_OFF, AdbLinkState.Ready, HelperState.Running)
        assertNull(state.attention)

        state.profile(main = false, developerOptions = false)
        state.accept(true, HOME_OFF, AdbLinkState.Expired, HelperState.Stopped)
        assertNull(state.attention)
    }

    @Test
    fun `the link's trouble shows under the home row only once its Allow was confirmed`() {
        val state = FeatureSwitchesState()
        val blocked = NOT_CONNECTED.copy(autoStart = AutoStart.Blocked)

        state.accept(true, blocked, AdbLinkState.Expired, HelperState.Unknown)
        assertEquals(FeatureStatus.Expired, state.attentionUnder(TvFeature.YoutubeResume))
        assertNull(state.attentionUnder(TvFeature.DefaultHome))

        state.accept(false, blocked, AdbLinkState.Expired, HelperState.Unknown)
        assertEquals(FeatureStatus.AutoStartBlocked, state.attentionUnder(TvFeature.DefaultHome))

        state.accept(false, blocked.copy(asked = true), AdbLinkState.Expired, HelperState.Unknown)
        assertEquals(FeatureStatus.Expired, state.attentionUnder(TvFeature.DefaultHome))
    }

    @Test
    fun `an attention holding focus stays through the attempt and goes only once focus is back on its switch`() {
        val state = FeatureSwitchesState()
        val focus = state.attentionFocus
        fun accept(link: AdbLinkState, helper: HelperState) = state.accept(true, HOME_OFF, link, helper)

        accept(AdbLinkState.Ready, HelperState.Stopped)
        focus.focused(TvFeature.YoutubeResume, focused = true)
        assertNull(focus.back)

        accept(AdbLinkState.Connecting, HelperState.Unknown)
        assertEquals(FeatureStatus.Checking, state.status(TvFeature.YoutubeResume))
        assertEquals(FeatureStatus.HelperStopped, state.attentionUnder(TvFeature.YoutubeResume))
        assertNull(focus.back)

        accept(AdbLinkState.Ready, HelperState.Starting)
        assertEquals(FeatureStatus.HelperStopped, state.attentionUnder(TvFeature.YoutubeResume))
        assertNull(focus.back)

        accept(AdbLinkState.Ready, HelperState.Running)
        assertEquals(TvFeature.YoutubeResume, focus.back)
        assertEquals(FeatureStatus.HelperStopped, state.attentionUnder(TvFeature.YoutubeResume))

        // The switch row took focus: only now does the attention go.
        focus.focused(TvFeature.YoutubeResume, focused = false)
        assertNull(focus.back)
        assertNull(state.attentionUnder(TvFeature.YoutubeResume))
    }

    @Test
    fun `a Try again that fails again keeps the attention, and focus in it, saying the new reason`() {
        val state = FeatureSwitchesState()
        val focus = state.attentionFocus
        fun accept(link: AdbLinkState) = state.accept(true, HOME_OFF, link, HelperState.Unknown)

        accept(AdbLinkState.Expired)
        focus.focused(TvFeature.YoutubeResume, focused = true)
        accept(AdbLinkState.Connecting)
        accept(AdbLinkState.NotRemembered)
        assertEquals(FeatureStatus.NotRemembered, state.attentionUnder(TvFeature.YoutubeResume))
        assertNull(focus.back)

        accept(AdbLinkState.Connecting)
        assertEquals(FeatureStatus.NotRemembered, state.attentionUnder(TvFeature.YoutubeResume))
        assertNull(focus.back)
    }

    @Test
    fun `the TV's dialog sends focus to the switch before its fingerprint replaces Try again`() {
        val state = FeatureSwitchesState()
        val focus = state.attentionFocus
        fun accept(link: AdbLinkState) = state.accept(true, HOME_OFF, link, HelperState.Unknown)

        accept(AdbLinkState.Failed)
        focus.focused(TvFeature.YoutubeResume, focused = true)
        accept(AdbLinkState.AwaitingApproval("AA:BB"))
        assertEquals(TvFeature.YoutubeResume, focus.back)
        assertEquals(FeatureStatus.Failed, state.attentionUnder(TvFeature.YoutubeResume))

        focus.returned()
        assertEquals(FeatureStatus.AwaitingApproval("AA:BB"), state.attentionUnder(TvFeature.YoutubeResume))
    }

    @Test
    fun `a held attention is the only one until focus is back, then the other switch's shows`() {
        val state = FeatureSwitchesState()
        val focus = state.attentionFocus
        val blocked = NOT_CONNECTED.copy(autoStart = AutoStart.Blocked)
        fun accept(youtube: Boolean) = state.accept(youtube, blocked, AdbLinkState.Expired, HelperState.Stopped)

        accept(youtube = true)
        focus.focused(TvFeature.YoutubeResume, focused = true)

        accept(youtube = false)
        assertEquals(TvFeature.YoutubeResume, focus.back)
        assertEquals(FeatureStatus.Expired, state.attentionUnder(TvFeature.YoutubeResume))
        assertNull(state.attentionUnder(TvFeature.DefaultHome))

        focus.returned()
        assertNull(state.attentionUnder(TvFeature.YoutubeResume))
        assertEquals(FeatureStatus.AutoStartBlocked, state.attentionUnder(TvFeature.DefaultHome))
    }

    @Test
    fun `focus moved away from the attention by the user is not taken back`() {
        val state = FeatureSwitchesState()
        val focus = state.attentionFocus
        state.accept(true, HOME_OFF, AdbLinkState.Ready, HelperState.Stopped)
        focus.focused(TvFeature.YoutubeResume, focused = true)

        focus.focused(TvFeature.YoutubeResume, focused = false)
        state.accept(true, HOME_OFF, AdbLinkState.Ready, HelperState.Running)

        assertNull(focus.back)
    }

    private fun settings(home: Home): HeaderPanel.Settings = home.state.panel as HeaderPanel.Settings

    // The home switch as the screen reads it back, with YouTube off and the consent given.
    private fun FeatureSwitchesState.found(home: HomeView) =
        accept(false, home, AdbLinkState.Unknown, HelperState.Unknown, homeConsent = true)

    private class Home(youtube: Boolean? = false, home: HomeView? = HOME_OFF, consent: Boolean? = null) {
        val actions = FakeFeatures()
        val state = TvHomeStateFixture.home(actions)

        init {
            state.openSettings(PanelReturn.Settings, SettingsPage.Main)
            state.features.accept(youtube, home, AdbLinkState.Unknown, HelperState.Unknown, consent)
        }
    }

    private class FakeFeatures : FeatureActions {
        val calls = ArrayList<String>()
        var fingerprint: String? = "AA:BB"
        var settingsOpen = true
        var serviceRunning = true

        override fun switchYoutube(on: Boolean) {
            calls += "youtube $on"
        }

        override fun approve() {
            calls += "approve"
        }

        // With answerLater, each ask waits in pending until answers() or the test calls it.
        var answerLater = false
        val pending = ArrayList<(String?) -> Unit>()

        fun answers(fingerprint: String?) {
            pending.toList().forEach { it(fingerprint) }
            pending.clear()
        }

        override fun fingerprint(done: (String?) -> Unit) {
            calls += "fingerprint"
            if (answerLater) pending += done else done(fingerprint)
        }

        override fun keyDeclined() {
            calls += "key declined"
        }

        override fun openDeveloperOptions(): Boolean {
            calls += "developer options"
            return false
        }

        override fun openHomeSettings(): Boolean {
            calls += "home settings"
            return settingsOpen
        }

        override fun disableHome(): Boolean {
            calls += "disable home"
            return serviceRunning
        }

        override fun allowAutoStart() {
            calls += "allow auto start"
        }

        override fun consentHome() {
            calls += "consent home"
        }
    }

    private companion object {
        val HOME_OFF = HomeView(enabled = false, connected = false, waited = false, autoStart = AutoStart.Unknown)
        val HOME_ON = HomeView(enabled = true, connected = true, waited = true, autoStart = AutoStart.Unknown)
        val NOT_CONNECTED = HOME_ON.copy(connected = false)
    }
}
