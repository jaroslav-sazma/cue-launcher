package app.cue.launcher.tv.home

import android.content.Context
import android.content.pm.PackageManager
import android.database.SQLException
import android.os.UserManager
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cue.launcher.tv.adb.AdbLink
import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.adb.ExecOutcome
import app.cue.launcher.tv.continuewatching.YoutubeHistory
import app.cue.launcher.tv.helper.BootSwitch
import app.cue.launcher.tv.helper.HelperControl
import app.cue.launcher.tv.helper.HelperFeatures
import app.cue.launcher.tv.helper.HelperStart
import app.cue.launcher.tv.helper.HelperStarter
import app.cue.launcher.tv.helper.HelperState
import app.cue.launcher.tv.helper.awaitRunning
import app.cue.launcher.tv.helper.bootReceiverEnabled
import app.cue.launcher.tv.helper.running
import app.cue.launcher.tv.homeservice.AndroidHomeService
import app.cue.launcher.tv.homeservice.AutoStart
import app.cue.launcher.tv.homeservice.HomeServiceSystem
import app.cue.launcher.tv.homeservice.LIST_USERS
import app.cue.launcher.tv.homeservice.allowStartCommand
import app.cue.launcher.tv.homeservice.autoStartCommand
import app.cue.launcher.tv.homeservice.enabledIn
import app.cue.launcher.tv.homeservice.rebindCommand
import app.cue.launcher.tv.homeservice.refusedUsersOf
import app.cue.launcher.tv.homeservice.userIdsOf
import app.cue.launcher.tv.settings.TvSettingsRepository
import app.cue.launcher.tv.system.SystemRoute
import app.cue.launcher.tv.system.intentOf
import app.cue.launcher.tv.system.openFirst
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The adb key goes once nothing needs it: never while YouTube is on or its switch cannot be read, nor
// while the home switch's Allow is asked and not through. A cancelled confirmation page takes only a
// key that never got through; one that did goes when YouTube is switched off, or with YouTube off
// once the Allow got through or was dropped with the home switch.
internal fun keyUnneeded(youtube: Boolean?, allowAsked: Boolean, declined: Boolean, everConnected: Boolean?): Boolean =
    youtube == false && !allowAsked && (!declined || everConnected == false)

// What switching YouTube off leaves to undo.
internal fun interface FeatureCleanup {
    suspend fun youtubeOff()
}

// Switching off needs no adb (design B2): the main profile stops the helper over its binder and drops
// the boot receiver; a secondary profile only tells the helper it wants nothing more. Then the history
// goes, with the YouTube titles hidden from it (design §5.3). Trap: the composition's scope may be
// cancelled under it, so it finishes regardless.
internal class HelperCleanup(
    private val helper: HelperControl,
    private val boot: BootSwitch,
    private val mainProfile: Boolean,
    private val history: suspend () -> Unit = {},
) : FeatureCleanup {
    override suspend fun youtubeOff() = withContext(NonCancellable) {
        if (mainProfile) {
            boot.follow(bootReceiverEnabled(mainProfile = true, youtube = false))
            helper.stop()
        } else {
            helper.setFeatures(HelperFeatures.NONE)
        }
        history()
    }
}

private suspend fun YoutubeHistory.clearOrWarn() {
    try {
        clear()
    } catch (failure: SQLException) {
        Log.w(TAG, "The YouTube history could not be deleted (${failure.javaClass.simpleName})")
    }
}

// The switches' work for one home screen. Every connection to adbd runs in one job of the screen's
// scope, which the screen's stop cancels: nothing here outlives the started screen. Only the main
// profile connects and starts the helper — only its dialog can be confirmed; a secondary profile
// talks to the helper the main one started, over the binder its hello brought. The home switch is
// read from the system at every start and whenever the settings show.
@Suppress("LongParameterList", "TooManyFunctions") // the seams the JVM tests replace; a call per action and event
internal class ScreenFeatures(
    private val system: DeveloperOptions,
    private val homeService: HomeServiceSystem,
    private val scope: CoroutineScope,
    private val settings: TvSettingsRepository,
    private val adb: AdbLink,
    private val helper: HelperControl,
    private val starter: HelperStarter,
    private val boot: BootSwitch,
    val mainProfile: Boolean,
    private val cleanup: FeatureCleanup = HelperCleanup(helper, boot, mainProfile),
    private val warn: (String, IOException) -> Unit = { what, failure ->
        Log.w(TAG, "$what (${failure.javaClass.simpleName})")
    },
    private val note: (String) -> Unit = { Log.w(TAG, it) },
    // The system's app ops answer over binder, never on the main thread.
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val helloGraceMillis: Long = HELLO_GRACE_MILLIS,
    private val connectWaitMillis: Long = CONNECT_WAIT_MILLIS,
) : FeatureActions {
    private var job: Job? = null
    private var watch: Job? = null
    private var wait: Job? = null

    // Trap: the scope is the composition's, which outlives onStop, and a store's write or read may
    // end after it; a connection asked for then would put the TV's dialog over another app.
    private var started = false

    private var waited = false
    private var asked = false
    private var allowFailed = false
    private var autoStart = AutoStart.Unknown

    // YouTube's helper allowed the start once already for this screen.
    private var granted = false

    // Counts the confirmation pages that asked for the key.
    private var keyAsks = 0

    private val mutableHome = MutableStateFlow<HomeView?>(null)
    val home: StateFlow<HomeView?> = mutableHome.asStateFlow()

    override fun switchYoutube(on: Boolean) {
        scope.launch { if (on) youtubeOn() else youtubeOff() }
    }

    // The dialog still waiting is left to the user rather than asked for twice. A switch turned off
    // again before the read is the off's to finish: no dialog for it.
    private suspend fun youtubeOn() {
        if (!settings.storeYoutube(on = true, warn)) return
        if (settings.youtubeOrNull(warn) != true) return
        if (mainProfile) boot.follow(bootReceiverEnabled(mainProfile = true, youtube = true))
        when {
            helper.running -> helper.setFeatures(HelperFeatures.of(youtube = true))
            mainProfile && adb.state.value !is AdbLinkState.AwaitingApproval -> connectToApprove()
        }
    }

    // A connection the home switch's Allow asked for is its own, and goes on. Once stored, the rest is
    // done even when the screen's scope ends under it.
    private suspend fun youtubeOff() = withContext(NonCancellable) {
        val asks = keyAsks
        if (!settings.storeYoutube(on = false, warn)) return@withContext
        if (!asked) disconnect()
        cleanup.youtubeOff()
        forgetUnneededKey(declined = false, asks)
    }

    override fun approve() {
        if (asked && allowFailed) {
            allowFailed = false
            refreshHome()
        }
        connectToApprove()
    }

    override fun fingerprint(done: (String?) -> Unit) {
        keyAsks++
        scope.launch { done(adb.fingerprint()) }
    }

    override fun keyDeclined() {
        val asks = keyAsks
        scope.launch { forgetUnneededKey(declined = true, asks) }
    }

    // Decided inside the link's turn, so no attempt is under way, and only while no page has asked for
    // the key since: one may be showing its fingerprint.
    private suspend fun forgetUnneededKey(declined: Boolean, asks: Int) {
        if (!mainProfile) return
        val forgot = adb.forgetKey {
            keyAsks == asks && keyUnneeded(settings.youtubeOrNull(warn), asked, declined, everConnected())
        }
        if (forgot) note("The adb key was deleted")
    }

    private suspend fun everConnected(): Boolean? = try {
        settings.adbConnectedAt() != null
    } catch (failure: IOException) {
        null.also { warn("The last connection could not be read", failure) }
    }

    override fun openDeveloperOptions(): Boolean = system.open()

    override fun openHomeSettings(): Boolean = homeService.openSettings()

    // An Allow still asked is dropped with the switch, and with it what kept the key from going.
    override fun disableHome(): Boolean {
        if (asked) {
            asked = false
            val asks = keyAsks
            scope.launch { forgetUnneededKey(declined = false, asks) }
        }
        allowFailed = false
        return homeService.disable().also { if (it) forgetConsent() }
    }

    override fun allowAutoStart() {
        asked = true
        allowFailed = false
        refreshHome()
        connectToApprove()
    }

    override fun consentHome() {
        scope.launch {
            try {
                settings.recordHomeConsent()
            } catch (failure: IOException) {
                warn("The consent could not be stored", failure)
            }
        }
    }

    // The consent goes with the service: switched off here, or found off at a start.
    private fun forgetConsent() {
        scope.launch {
            try {
                settings.clearHomeConsent()
            } catch (failure: IOException) {
                warn("The consent could not be cleared", failure)
            }
        }
    }

    val developerOptionsOffered: Boolean get() = mainProfile && system.offered()

    // A start reads the home switch and whether the TV lets the launcher start, gives its service a few
    // seconds to connect, and brings the helper back when YouTube is on in the main profile and its
    // binder is missing — first waiting briefly for the hello a helper still running sends once this
    // process is in front — and otherwise keeps the adb authorization alive: it lapses after 7 days
    // without a connection, so a start that finds the last one older than two signs in again, without
    // the key and so without a dialog.
    fun onStart() {
        started = true
        waitForConnection()
        scope.launch { lookUpAutoStart() }
        if (mutableHome.value?.enabled == false) forgetConsent()
        follow()
        if (!mainProfile) return
        scope.launch {
            val youtube = settings.youtubeOrNull(warn) ?: return@launch
            boot.follow(bootReceiverEnabled(mainProfile = true, youtube = youtube))
            if (!youtube || !started) return@launch
            connect {
                if (helper.awaitRunning(helloGraceMillis)) adb.refreshIfStale() else startHelper()
            }
        }
    }

    // The settings' main page reads the home switch again whenever it shows. With YouTube on it tells
    // the truth about it rather than "On", checked when it shows while neither the link nor the helper
    // is known — after a stop cut the start's own attempt short.
    fun watchFromSettings(shown: Boolean, youtube: Boolean) {
        if (!shown) return
        refreshHome()
        if (waited) scope.launch { lookUpAutoStart() }
        if (youtube && mainProfile && unknown) connect { adb.check() }
    }

    private val unknown get() = job?.isActive != true && adb.state.value == AdbLinkState.Unknown && !helper.running

    fun onStop() {
        started = false
        watch?.cancel()
        watch = null
        wait?.cancel()
        wait = null
        disconnect()
    }

    // Confirm or Try again: whatever is still due once the key is accepted — the helper for YouTube, the
    // start the home switch's Allow asked for. A page that asks for the key after the user's step keeps
    // it from that step's deletion.
    private fun connectToApprove() {
        val asks = keyAsks
        connect { approveAndStart(asks) }
    }

    private suspend fun approveAndStart(asks: Int) {
        if (!mainProfile || adb.approve() != AdbLinkState.Ready) return
        if (!helper.running && settings.youtubeOrNull(warn) == true) startHelper()
        if (asked) allowStart(asks)
    }

    // YouTube's helper is started at boot by a receiver that a TV with AUTO_START does not call until it
    // is allowed. Only the grant: an op this TV does not know is refused harmlessly, so Unknown is
    // granted too, and once the TV answered, refused or not, not again for this screen; binding the home
    // switch's service anew is left to its own Allow, which the user chose.
    private suspend fun startHelper() {
        if (starter.start() != HelperStart.Started || asked || granted) return
        if (withContext(io) { homeService.autoStart() } != AutoStart.Allowed) {
            granted = grant(rebind = false) != Grant.NotSent
        }
    }

    // The home switch's Allow: the grant, and the service in this profile bound anew if it is enabled
    // and not connected. Whether it took the next look at the system tells; one that could not finish,
    // or that the TV refused, stays asked, for Try again. Allowed once, the start needs the key no more:
    // with YouTube off it goes.
    private suspend fun allowStart(asks: Int) {
        allowFailed = grant(rebind = !homeService.connected.value) != Grant.Allowed
        if (!allowFailed) asked = false
        lookUpAutoStart()
        waitForConnection()
        if (!allowFailed) withContext(NonCancellable) { forgetUnneededKey(declined = false, asks) }
    }

    // For every profile at once; any profile the TV refused it for makes it Refused.
    private suspend fun grant(rebind: Boolean): Grant {
        val listing = adb.exec(LIST_USERS)
        val users = (listing as? ExecOutcome.Done)?.output?.let(::userIdsOf).orEmpty()
        val grant = autoStartCommand(users, homeService.service.packageName)
        val again = rebindCommand(homeService.enabledServices(), homeService.service, homeService.user)
            .takeIf { rebind }
        val outcome = grant?.let { adb.exec(allowStartCommand(it, again)) }
        val refused = (outcome as? ExecOutcome.Done)?.output?.let(::refusedUsersOf).orEmpty()
        val failure = when {
            listing is ExecOutcome.Unavailable -> "the users could not be listed"
            grant == null -> "no user was listed"
            outcome is ExecOutcome.Unavailable -> "the command could not run"
            refused.isNotEmpty() -> "the TV refused it for user ${refused.joinToString()}"
            else -> null
        }
        failure?.let { note("Allowing the start failed: $it (${adb.state.value::class.simpleName})") }
        return when {
            outcome !is ExecOutcome.Done -> Grant.NotSent
            refused.isNotEmpty() -> Grant.Refused
            else -> Grant.Allowed
        }
    }

    private enum class Grant { Allowed, Refused, NotSent }

    private fun refreshHome() {
        val enabled = enabledIn(homeService.enabledServices(), homeService.service)
        val connected = homeService.connected.value
        val shown = if (enabled) autoStart else AutoStart.Unknown
        mutableHome.value = HomeView(enabled, connected, waited, shown, asked, allowFailed)
    }

    // Read with the service connected too: a TV that blocks the start would not bind it after its
    // restart.
    private suspend fun lookUpAutoStart() {
        if (!enabledIn(homeService.enabledServices(), homeService.service)) return
        autoStart = withContext(io) { homeService.autoStart() }
        refreshHome()
    }

    // The service connects on its own; only after this long does a missing connection say so.
    private fun waitForConnection() {
        waited = false
        refreshHome()
        wait?.cancel()
        wait = scope.launch {
            delay(connectWaitMillis)
            lookUpAutoStart()
            waited = true
            refreshHome()
        }
    }

    // While the screen is started: the service connecting or going, and a helper that says hello —
    // an update's first start meets the previous build's helper, which its hello then sends away, and
    // starts this build's own. A service that goes gets the start's few seconds to connect again: the
    // system unbinds services for a moment too (uiautomator's dump does).
    private fun follow() {
        if (watch?.isActive == true) return
        watch = scope.launch {
            launch {
                var was = homeService.connected.value
                homeService.connected.collect { connected ->
                    val lost = was && !connected
                    was = connected
                    when {
                        !started -> Unit
                        lost -> waitForConnection()
                        else -> refreshHome()
                    }
                }
            }
            helper.state.collect { state ->
                if (started && state == HelperState.Replaced && mainProfile) {
                    if (settings.youtubeOrNull(warn) == true) connect { startHelper() }
                }
            }
        }
    }

    private fun connect(block: suspend () -> Unit) {
        if (!started) return
        job?.cancel()
        job = scope.launch { block() }
    }

    private fun disconnect() {
        job?.cancel()
        job = null
    }

    private companion object {
        const val HELLO_GRACE_MILLIS = 2_000L
        const val CONNECT_WAIT_MILLIS = 5_000L
    }
}

private suspend fun TvSettingsRepository.youtubeOrNull(warn: (String, IOException) -> Unit): Boolean? = try {
    youtubeResume.first()
} catch (failure: IOException) {
    warn("The switch could not be read", failure)
    null
}

private suspend fun TvSettingsRepository.storeYoutube(on: Boolean, warn: (String, IOException) -> Unit): Boolean =
    try {
        setYoutubeResume(on)
        true
    } catch (failure: IOException) {
        warn("The switch could not be stored", failure)
        false
    }

internal fun screenFeaturesOf(context: Context, scope: CoroutineScope, services: TvHomeServices): ScreenFeatures {
    val main = context.isMainProfile()
    return ScreenFeatures(
        system = SystemDeveloperOptions(context),
        homeService = AndroidHomeService(context),
        scope = scope,
        settings = services.settings,
        adb = services.adb,
        helper = services.helper,
        starter = HelperStarter.of(services.adb, services.helper, services.helperBuild),
        boot = services.bootSwitch,
        mainProfile = main,
        cleanup = HelperCleanup(services.helper, services.bootSwitch, main, services.youtubeHistory::clearOrWarn),
    )
}

// The TV's main profile is the system user, the one whose "Allow USB debugging?" can be confirmed.
internal fun Context.isMainProfile(): Boolean = getSystemService(UserManager::class.java)?.isSystemUser != false

internal interface DeveloperOptions {
    fun offered(): Boolean

    fun open(): Boolean
}

internal class SystemDeveloperOptions(private val context: Context) : DeveloperOptions {
    override fun offered(): Boolean = context.packageManager
        .resolveActivity(intentOf(SystemRoute.DeveloperOptions), PackageManager.ResolveInfoFlags.of(0)) != null

    override fun open(): Boolean = context.openFirst(listOf(SystemRoute.DeveloperOptions)) != null
}

// YouTube's switch as stored, the home switch as the system has it, the link's and the helper's state,
// followed while the screen is started; a start brings the helper back or signs in again when the
// authorization needs it, and a stop ends whatever connection is under way.
@Composable
internal fun FeatureEffects(state: TvHomeState, services: TvHomeServices, control: ScreenFeatures) {
    // Trap: read here, in the composition, and not inside the SideEffect: a state read only there is
    // not observed, and a change of the link or the helper alone would never reach the switches.
    val youtube = services.settings.youtubeResume.collectAsStateWithLifecycle(null).value
    val home = control.home.collectAsStateWithLifecycle().value
    val link = services.adb.state.collectAsStateWithLifecycle().value
    val helper = services.helper.state.collectAsStateWithLifecycle().value
    val consent = services.settings.homeConsent.collectAsStateWithLifecycle(null).value
    val trouble = services.youtubeHistory.trouble.collectAsStateWithLifecycle().value
    SideEffect { state.features.accept(youtube, home, link, helper, consent, trouble) }
    LaunchedEffect(control) { state.features.profile(control.mainProfile, control.developerOptionsOffered) }
    LifecycleStartEffect(control) {
        control.onStart()
        onStopOrDispose { control.onStop() }
    }
    val settingsShown = (state.panel as? HeaderPanel.Settings)?.page == SettingsPage.Main
    LaunchedEffect(settingsShown, youtube) { control.watchFromSettings(settingsShown, youtube == true) }
}

private const val TAG = "CueTvFeatures"
