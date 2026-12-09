package app.cue.launcher.tv.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cue.launcher.tv.R
import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.continuewatching.YoutubeTrouble
import app.cue.launcher.tv.helper.HelperState
import app.cue.launcher.tv.homeservice.AutoStart

// The two switches that each bring one exception to "nothing runs while the screen is away"
// (design §7.1). Both start off and are turned on only past their confirmation page.
enum class TvFeature(val page: SettingsPage) {
    YoutubeResume(SettingsPage.ConfirmYoutube),
    DefaultHome(SettingsPage.ConfirmHome),
}

internal fun isConfirmation(page: SettingsPage): Boolean = page in confirmations

private val confirmations = setOf(
    SettingsPage.ConfirmYoutube,
    SettingsPage.ConfirmHome,
    SettingsPage.ConfirmAutoStart,
    SettingsPage.HomeConsent,
)

// The home switch as the system has it: on is the accessibility service enabled in the TV's settings.
internal data class HomeView(
    val enabled: Boolean,
    val connected: Boolean,
    // The few seconds a started screen gives the system to connect an enabled service are over.
    val waited: Boolean,
    val autoStart: AutoStart,
    // Allow it with USB debugging was confirmed and has not been tried through yet.
    val asked: Boolean = false,
    // ... and its last attempt could not finish; Try again tries it once more.
    val allowFailed: Boolean = false,
)

// What a switch says under it.
sealed interface FeatureStatus {
    data object Off : FeatureStatus

    // On, and nothing has been tried yet in this process; for the home switch, its service connected.
    data object On : FeatureStatus

    data object Checking : FeatureStatus

    data object Starting : FeatureStatus

    // The helper's binder is held and alive, in either profile.
    data object Running : FeatureStatus

    // ... but YouTube shows videos its log never names: a version the helper cannot read (design M11).
    data object NoVideo : FeatureStatus

    // ... but the TV refuses the helper its media sessions.
    data object Unreadable : FeatureStatus

    // It did not answer once started, or it ended since.
    data object HelperStopped : FeatureStatus

    data class AwaitingApproval(val fingerprint: String) : FeatureStatus

    data object DebuggingOff : FeatureStatus

    data object NotApproved : FeatureStatus

    // Allowed once, without Always allow, so the next connection was refused.
    data object NotRemembered : FeatureStatus

    data object Expired : FeatureStatus

    data object Failed : FeatureStatus

    // A secondary profile has no adb of its own: only the main one can start the helper.
    data object MainProfileFirst : FeatureStatus

    // The home switch's service is enabled, but the system has not connected it.
    data object NotRunningYet : FeatureStatus

    // ... and whether the TV lets the launcher start on its own cannot be told; the main profile can
    // allow it all the same.
    data object MayBeBlocked : FeatureStatus

    // ... because the TV keeps the launcher from starting on its own; the main profile can allow it.
    data object AutoStartBlocked : FeatureStatus

    data object AutoStartInMainProfile : FeatureStatus

    // The service is connected, but the TV keeps the launcher from starting on its own, so after the
    // TV's restart it will not be; the main profile can allow it.
    data object OnUntilRestart : FeatureStatus

    data object OnUntilRestartInMainProfile : FeatureStatus

    // Allowing it with USB debugging got through to the TV but could not finish.
    data object AutoStartFailed : FeatureStatus
}

// The helper's binder is the truth while it lives. Short of it the main profile says why adb or the
// helper is not there, and a secondary profile that the main one has to start it.
internal fun featureStatusOf(
    on: Boolean,
    mainProfile: Boolean,
    link: AdbLinkState,
    helper: HelperState,
    trouble: YoutubeTrouble = YoutubeTrouble.None,
): FeatureStatus {
    val stopped = helper == HelperState.Stopped
    return when {
        !on -> FeatureStatus.Off
        helper == HelperState.Running -> when (trouble) {
            YoutubeTrouble.None -> FeatureStatus.Running
            YoutubeTrouble.Silent -> FeatureStatus.NoVideo
            YoutubeTrouble.Unreadable -> FeatureStatus.Unreadable
        }
        !mainProfile -> FeatureStatus.MainProfileFirst
        helper == HelperState.Starting || helper == HelperState.Replaced -> FeatureStatus.Starting
        else -> linkStatusOf(
            link,
            unknown = if (stopped) FeatureStatus.HelperStopped else FeatureStatus.On,
            ready = if (stopped) FeatureStatus.HelperStopped else FeatureStatus.Starting,
        )
    }
}

// The home switch needs neither adb nor the helper, unless the TV may block the launcher's start
// (design §6.3): then the main profile offers to allow it with USB debugging, and once that is under
// way the row says how the link goes, as YouTube's does.
internal fun homeStatusOf(home: HomeView?, mainProfile: Boolean, link: AdbLinkState): FeatureStatus = when {
    home == null || !home.enabled -> FeatureStatus.Off
    home.connected -> connectedStatusOf(home, mainProfile, link)
    !home.waited -> FeatureStatus.On
    home.autoStart == AutoStart.Allowed -> FeatureStatus.NotRunningYet
    !mainProfile && home.autoStart == AutoStart.Blocked -> FeatureStatus.AutoStartInMainProfile
    !mainProfile -> FeatureStatus.NotRunningYet
    else -> allowStatusOf(home, link)
}

// A connected service on a TV that blocks the launcher's start is offered the Allow too, as the TV's
// restart would leave it unbound.
private fun connectedStatusOf(home: HomeView, mainProfile: Boolean, link: AdbLinkState): FeatureStatus = when {
    home.autoStart != AutoStart.Blocked -> FeatureStatus.On
    !mainProfile -> FeatureStatus.OnUntilRestartInMainProfile
    else -> allowStatusOf(home, link)
}

private fun allowStatusOf(home: HomeView, link: AdbLinkState): FeatureStatus = when {
    home.asked && home.allowFailed -> linkStatusOf(link, FeatureStatus.AutoStartFailed, FeatureStatus.AutoStartFailed)
    home.asked -> linkStatusOf(link, unknown = notAllowedOf(home), ready = FeatureStatus.Checking)
    else -> notAllowedOf(home)
}

private fun notAllowedOf(home: HomeView): FeatureStatus = when {
    home.connected -> FeatureStatus.OnUntilRestart
    home.autoStart == AutoStart.Blocked -> FeatureStatus.AutoStartBlocked
    else -> FeatureStatus.MayBeBlocked
}

private fun linkStatusOf(link: AdbLinkState, unknown: FeatureStatus, ready: FeatureStatus): FeatureStatus =
    when (link) {
        AdbLinkState.Unknown -> unknown
        AdbLinkState.Connecting -> FeatureStatus.Checking
        AdbLinkState.Ready -> ready
        is AdbLinkState.AwaitingApproval -> FeatureStatus.AwaitingApproval(link.fingerprint)
        AdbLinkState.DebuggingOff -> FeatureStatus.DebuggingOff
        AdbLinkState.NotApproved -> FeatureStatus.NotApproved
        AdbLinkState.NotRemembered -> FeatureStatus.NotRemembered
        AdbLinkState.Expired -> FeatureStatus.Expired
        AdbLinkState.Failed -> FeatureStatus.Failed
    }

// What the switches ask of the store and the system. YouTube's on happens only from its confirmation
// page; approve() and allowAutoStart() are the calls that may put the TV's dialog on screen. The home
// switch is the system's: on and off open its settings, unless the service can switch itself off.
internal interface FeatureActions {
    fun switchYoutube(on: Boolean)

    fun approve()

    // done gets the key's fingerprint, or null when the Keystore could not make the key.
    fun fingerprint(done: (String?) -> Unit)

    // A confirmation page that showed the key was cancelled.
    fun keyDeclined()

    fun openDeveloperOptions(): Boolean

    fun openHomeSettings(): Boolean

    // False when the service is not connected to switch itself off.
    fun disableHome(): Boolean

    fun allowAutoStart()

    // The user confirmed the home switch's disclosure.
    fun consentHome()
}

internal object NoFeatureActions : FeatureActions {
    override fun switchYoutube(on: Boolean) = Unit

    override fun approve() = Unit

    override fun fingerprint(done: (String?) -> Unit) = Unit

    override fun keyDeclined() = Unit

    override fun openDeveloperOptions(): Boolean = false

    override fun openHomeSettings(): Boolean = false

    override fun disableHome(): Boolean = false

    override fun allowAutoStart() = Unit

    override fun consentHome() = Unit
}

// youtube, home and homeConsent are null until read. The link's and the helper's state are one for
// both switches, so what they ask of the user is shown once (attention). showPage shows a page of the
// settings, opening them if they are not shown; leavePage shows the main page instead of that page,
// only while it is the one shown; shownPage is the page shown, null while the settings are closed.
@Suppress("TooManyFunctions") // one per thing the settings' rows and pages do
@Stable
internal class FeatureSwitchesState(
    private val actions: FeatureActions = NoFeatureActions,
    private val showPage: (SettingsPage) -> Unit = {},
    private val leavePage: (SettingsPage) -> Unit = {},
    private val shownPage: () -> SettingsPage? = { null },
    private val say: (Int) -> Unit = {},
) {
    var youtube: Boolean? by mutableStateOf(null)
        private set

    var home: HomeView? by mutableStateOf(null)
        private set

    var link: AdbLinkState by mutableStateOf(AdbLinkState.Unknown)
        private set

    var helper: HelperState by mutableStateOf(HelperState.Unknown)
        private set

    var mainProfile: Boolean by mutableStateOf(true)
        private set

    var developerOptions: Boolean by mutableStateOf(false)
        private set

    // Null until a confirmation page has asked for the key; KEY_MISSING when there is none.
    var fingerprint: String? by mutableStateOf(null)
        private set

    var homeConsent: Boolean? by mutableStateOf(null)
        private set

    var youtubeTrouble: YoutubeTrouble by mutableStateOf(YoutubeTrouble.None)
        private set

    // The system's accessibility settings were opened from here, so a return shows the settings again.
    private var sentAway = false

    // ... to turn the home switch on.
    private var sentToEnable = false

    // Back from turning it on, on a TV that turns out to block the launcher's start, the main profile
    // is offered the Allow page at once, as the service would not be bound after the TV's restart;
    // due until the TV's answer is read, the user leaves the main page or the next return.
    private var allowDue = false

    // The disclosure was put up for the service running without consent; again only once that ends,
    // or at the screen's next return.
    private var consentAsked = false

    // Trap: the consent is written asynchronously, and a screen stopped before the store's new value
    // reached it reads the old one at its return; so a Confirm counts from here until it arrives.
    private var consentGiven = false

    private var keyAsks = 0

    @Suppress("LongParameterList") // one per state the screen follows
    fun accept(
        youtube: Boolean?,
        home: HomeView?,
        link: AdbLinkState,
        helper: HelperState,
        homeConsent: Boolean? = null,
        youtubeTrouble: YoutubeTrouble = YoutubeTrouble.None,
    ) {
        this.youtube = youtube
        this.home = home
        this.link = link
        this.helper = helper
        this.homeConsent = homeConsent
        this.youtubeTrouble = youtubeTrouble
        attentionFocus.follow()
        if (homeConsent == true) {
            consentGiven = false
            if (consentAsked) leavePage(SettingsPage.HomeConsent)
        }
        if (!runsWithoutConsent) consentAsked = false
        askConsent()
        offerAllow()
    }

    // The screen in front again: back from the accessibility settings opened here, the main page shows
    // with focus on the home switch, its new state read; a service that runs without the user's
    // Confirm (enabled straight in the system's settings) has the disclosure put up first.
    fun resumed() {
        allowDue = sentAway && sentToEnable
        if (sentAway) {
            sentAway = false
            sentToEnable = false
            // Through the disclosure's page, so the main page focuses the home switch's row.
            showPage(SettingsPage.ConfirmHome)
            showPage(SettingsPage.Main)
        }
        consentAsked = false
        askConsent()
        offerAllow()
    }

    // Trap: the TV's answer is read after the return, and may come late; by then the user may be on
    // another page, which it must not replace.
    private fun offerAllow() {
        if (!allowDue) return
        val onMain = shownPage() == SettingsPage.Main
        val home = home?.takeIf { it.enabled }
        val autoStart = home?.autoStart ?: AutoStart.Unknown
        if (onMain && autoStart == AutoStart.Unknown) return
        allowDue = false
        val blocked = autoStart == AutoStart.Blocked && home?.asked == false
        if (onMain && mainProfile && blocked) askAutoStart()
    }

    private val runsWithoutConsent: Boolean
        get() = home?.connected == true && homeConsent == false && !consentGiven

    private fun askConsent() {
        if (consentAsked || !runsWithoutConsent) return
        consentAsked = true
        showPage(SettingsPage.HomeConsent)
    }

    fun profile(main: Boolean, developerOptions: Boolean) {
        mainProfile = main
        this.developerOptions = developerOptions
    }

    fun isOn(feature: TvFeature): Boolean? = when (feature) {
        TvFeature.YoutubeResume -> youtube
        TvFeature.DefaultHome -> home?.enabled
    }

    fun status(feature: TvFeature): FeatureStatus = when (feature) {
        TvFeature.YoutubeResume -> featureStatusOf(youtube == true, mainProfile, link, helper, youtubeTrouble)
        TvFeature.DefaultHome -> homeStatusOf(home, mainProfile, link)
    }

    // On goes through the confirmation page. YouTube goes off at once, without one; the home switch's
    // service switches itself off, or the system's settings open where it is not running.
    fun toggle(feature: TvFeature) {
        when (isOn(feature)) {
            true -> when (feature) {
                TvFeature.YoutubeResume -> actions.switchYoutube(on = false)
                TvFeature.DefaultHome -> if (actions.disableHome()) consentGiven = false else openHomeSettings()
            }
            false -> {
                showPage(feature.page)
                if (feature == TvFeature.YoutubeResume) askForKey()
            }
            null -> Unit
        }
    }

    fun confirm(page: SettingsPage) {
        showPage(SettingsPage.Main)
        when (page) {
            SettingsPage.ConfirmYoutube -> actions.switchYoutube(on = true)
            SettingsPage.ConfirmHome -> {
                consentHome()
                openHomeSettings()
                sentToEnable = sentAway
            }
            SettingsPage.HomeConsent -> consentHome()
            SettingsPage.ConfirmAutoStart -> actions.allowAutoStart()
            else -> Unit
        }
    }

    // Cancel, and Back on a confirmation. The disclosure of a service already running without the
    // user's Confirm switches it off.
    fun cancel(page: SettingsPage) {
        showPage(SettingsPage.Main)
        if (page == SettingsPage.HomeConsent) actions.disableHome() else left(page)
    }

    // A page that showed the key, left without its Confirm — by Cancel, Back, Home or the settings
    // closing — may leave the key unneeded. Not by the screen's stop: the detour to Developer options
    // stops it, and the page opened again on the way back shows the same key.
    fun left(page: SettingsPage) {
        val showedKey = page == SettingsPage.ConfirmYoutube || page == SettingsPage.ConfirmAutoStart
        if (showedKey && mainProfile) actions.keyDeclined()
    }

    private fun consentHome() {
        consentGiven = true
        actions.consentHome()
    }

    fun askAutoStart() {
        showPage(SettingsPage.ConfirmAutoStart)
        askForKey()
    }

    fun retry() {
        actions.approve()
    }

    fun openDeveloperOptions() {
        if (!actions.openDeveloperOptions()) say(R.string.tv_toast_developer_options_failed)
    }

    // The key is made on its first need, which is a confirmation page's fingerprint. Trap: a key may
    // have been deleted since a page last showed it, so the page starts blank, and only the answer to
    // its own ask fills it.
    private fun askForKey() {
        if (!mainProfile) return
        val ask = ++keyAsks
        fingerprint = null
        actions.fingerprint { if (ask == keyAsks) fingerprint = it ?: KEY_MISSING }
    }

    private fun openHomeSettings() {
        sentAway = actions.openHomeSettings()
        if (!sentAway) say(R.string.tv_toast_accessibility_failed)
    }

    val attention: FeatureStatus? get() = attentionOwner?.let(::status)

    // What is asked of the user, under the row it holds up; the first one, when both are. While focus is
    // in it, only that one shows, as attentionFocus holds it.
    fun attentionUnder(feature: TvFeature): FeatureStatus? = if (attentionFocus.holder != null) {
        attentionFocus.shownUnder(feature)
    } else {
        attention.takeIf { attentionOwner == feature }
    }

    val attentionFocus = AttentionFocus(::status, ::attentionUnder)

    private val attentionOwner: TvFeature?
        get() = TvFeature.entries.firstOrNull { status(it).asksUser }

    // NotRunningYet's advice has nothing to focus, so it never holds focus as the others do.
    private val FeatureStatus.asksUser: Boolean
        get() = offersRetry || this is FeatureStatus.AwaitingApproval || this == FeatureStatus.NotRunningYet
}

// The settings on a switch's page, opened as the header's gear opens them if they are not shown.
internal fun TvHomeState.showFeaturePage(page: SettingsPage) {
    if (panel is HeaderPanel.Settings) showSettingsPage(page) else openSettings(PanelReturn.Settings, page)
}

internal fun TvHomeState.leaveFeaturePage(page: SettingsPage) {
    if ((panel as? HeaderPanel.Settings)?.page == page) showSettingsPage(SettingsPage.Main)
}

internal val FeatureStatus.offersRetry: Boolean get() = this in needsUser

private val needsUser = setOf(
    FeatureStatus.DebuggingOff,
    FeatureStatus.NotApproved,
    FeatureStatus.NotRemembered,
    FeatureStatus.Expired,
    FeatureStatus.Failed,
    FeatureStatus.HelperStopped,
    FeatureStatus.MayBeBlocked,
    FeatureStatus.AutoStartBlocked,
    FeatureStatus.AutoStartFailed,
    FeatureStatus.OnUntilRestart,
)

private val underWay = setOf(FeatureStatus.Checking, FeatureStatus.Starting)

// The attention focus is in, held on screen until focus is back on its switch. Trap: a focused row
// that leaves the composition clears focus for the whole tree, and the list then scrolls to whatever
// the system focuses next, so the attention a Try again ends stays — showing what it said last —
// while the attempt is under way, keeps focus on Try again when it fails again, and goes only once
// focus has moved back to the switch (back, then returned).
@Stable
internal class AttentionFocus(
    private val status: (TvFeature) -> FeatureStatus,
    private val shown: (TvFeature) -> FeatureStatus?,
) {
    var holder: TvFeature? by mutableStateOf(null)
        private set

    private var held: FeatureStatus? by mutableStateOf(null)

    fun shownUnder(feature: TvFeature): FeatureStatus? =
        if (holder == feature) status(feature).takeIf { it.offersRetry } ?: held else null

    val back: TvFeature? get() = holder?.takeIf { status(it).let { now -> !now.offersRetry && now !in underWay } }

    fun focused(feature: TvFeature, focused: Boolean) {
        when {
            focused && holder != feature -> shown(feature)?.let {
                held = it
                holder = feature
            }
            !focused && holder == feature -> returned()
        }
    }

    // What a held attention asks of the user anew replaces what it said.
    fun follow() {
        val now = holder?.let(status)?.takeIf { it.offersRetry } ?: return
        held = now
    }

    fun returned() {
        holder = null
        held = null
    }
}

internal const val KEY_MISSING = ""
