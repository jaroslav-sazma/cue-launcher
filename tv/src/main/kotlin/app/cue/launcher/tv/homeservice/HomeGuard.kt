package app.cue.launcher.tv.homeservice

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Intent
import android.view.KeyEvent

// Marks a start of the launcher that brings it back over Google TV's home rather than answering a
// Home press, so the screen counts it as no press (2× Home).
internal const val RESCUE_EXTRA = "cue.rescue"

// Marks a Home press made with the launcher in front (HomeGuard.inCue): the press brings the screen
// back from nowhere else, so its rows stay where they were.
internal const val IN_CUE_EXTRA = "cue.in_cue"

// The elapsedRealtime of the Home press a start of the home service answers. Trap: the system holds
// the starts of a screen stopped under a screensaver and hands them over at once, so only the press's
// own time tells 2× Home from presses seconds apart.
internal const val PRESSED_AT_EXTRA = "cue.pressed_at"

internal data class HomeStartExtras(val pressedAt: Long = 0L, val rescue: Boolean = false, val inCue: Boolean = false)

internal fun homeStartExtrasOf(intent: Intent): HomeStartExtras =
    homeStartExtrasOf(intent::getLongExtra, intent::getBooleanExtra)

// Trap: the screen is exported, so any app can start it with extras of its own. Reading one unparcels
// the bundle, and while values of unknown classes stay lazy, a malformed parcel throws
// (BadParcelableException); such a start reads as one without extras rather than ending the launcher.
@Suppress("TooGenericExceptionCaught")
internal fun homeStartExtrasOf(
    long: (String, Long) -> Long,
    flag: (String, Boolean) -> Boolean,
): HomeStartExtras = try {
    HomeStartExtras(
        pressedAt = long(PRESSED_AT_EXTRA, 0L),
        rescue = flag(RESCUE_EXTRA, false),
        inCue = flag(IN_CUE_EXTRA, false),
    )
} catch (_: RuntimeException) {
    HomeStartExtras()
}

// The time a Home start counts at: its press's, never later than now; without one, its arrival's.
internal fun pressTimeOf(pressedAt: Long, nowMillis: Long): Long =
    if (pressedAt in 1..nowMillis) pressedAt else nowMillis

// A start of the screen that may bring it back from another app (TvHomeState.onHomeIntent's
// returning): the Home key's HOME intent, not the launcher's entry in the app list, nor a Home the
// service marked IN_CUE_EXTRA. categories as Intent.getCategories gives them, null for none.
internal fun isHomeReturn(categories: Set<String>?, inCue: Boolean): Boolean =
    categories.orEmpty().contains(Intent.CATEGORY_HOME) && !inCue

// Trap: a screensaver runs in this framework activity under its own app's package, but Google TV's
// ambient mode reports only its panes (android.widget.FrameLayout), which isPane skips, so what it
// stands over stays in front; a screensaver that does report the activity is Front.Dream.
internal const val DREAM_ACTIVITY = "android.service.dreams.DreamActivity"

// How long the service waits, once connected at the TV's start, for a window to tell what is in
// front; none means a front that was there before it connected, Google TV's home as a rule.
internal const val START_WAIT_MS = 2_000L

// Google TV's launcher as the Assistant's results use it; not a public API. A version that names its
// activities otherwise leaves the service only Home: no Assistant mode, no rescue.
internal object GoogleTv {
    const val PACKAGE = "com.google.android.apps.tv.launcherx"

    // Trap: the Assistant starts LauncherDeepLink, an activity-alias, and a window event names the
    // alias's target instead, the gateway its other deep links share too.
    const val DEEP_LINK = "$PACKAGE.gateway.LauncherDeepLink"
    const val GATEWAY = "com.google.apps.tiktok.nav.gateway.GatewayActivity"
    const val HOME = "$PACKAGE.home.HomeActivity"
    const val TITLE = "$PACKAGE.entity.EntityActivity"

    // Windows that stand over whatever is in front without replacing it: the Assistant's own panel and
    // the system's volume and dialogs.
    val OVERLAYS = setOf("com.google.android.katniss", "com.android.systemui")
}

internal enum class HomeMode { Normal, Assistant }

// What is in front, as the window events tell it: Unknown until the first one after the service
// connects.
internal enum class Front { Unknown, Cue, GoogleTvHome, GoogleTvTitle, GoogleTvOther, Dream, App }

// Wake: Home with a screensaver in front, which has to end first (HomeGuard.wake). Dismiss: Home over
// a screensaver that started over the launcher, which only ends it — by the owner's choice no press,
// so the screen comes back as it was.
internal enum class HomeAction { None, Home, Wake, Dismiss, Rescue }

internal enum class KeyVerdict(val consumed: Boolean, val action: HomeAction) {
    Pass(consumed = false, action = HomeAction.None),
    Swallow(consumed = true, action = HomeAction.None),
    SwallowHome(consumed = true, action = HomeAction.Home),
    SwallowWake(consumed = true, action = HomeAction.Wake),
    SwallowDismiss(consumed = true, action = HomeAction.Dismiss),
    SwallowRescue(consumed = true, action = HomeAction.Rescue),
}

// The home service's decisions (design §6.1). Contract: every key of the TV passes through onKey on
// the main thread, and the system waits for its answer, so it compares and assigns and nothing more —
// no I/O, no allocation, no lock; what it asks for is started after it has returned. Nothing acts
// without the user's consent, which the service keeps in consent.
internal class HomeGuard(private val ownPackage: String) {
    var consent = false

    var mode = HomeMode.Normal
        private set

    var front = Front.Unknown
        private set

    // What a screensaver in front stands over.
    private var underDream = Front.Unknown

    // A screensaver shows, as the system says. Trap: Google TV's own (dreamx's Backdrop) reports only
    // its panes, so no window tells it, and what it stands over stays in front. Its end leaves what
    // it stood over in front, whether or not a window says so.
    var dreaming = false
        set(value) {
            field = value
            if (!value && front == Front.Dream) front = underDream
        }

    // Cue: in front, or under the screensaver in front.
    val inCue: Boolean
        get() = front == Front.Cue || front == Front.Dream && underDream == Front.Cue

    // elapsedRealtime of the Assistant's last gateway or results window; its mode ends this long
    // after, as no window may ever tell that the results are gone.
    private var assistantAt = 0L

    // A Home press decided on its way down: its repeats and its release go the same way, whatever the
    // consent does meanwhile — the system acts on a lone release.
    private var homeHeld = false

    // A Back press swallowed on its way down, so its repeats and its release are too.
    private var backHeld = false

    // Connected at the TV's start or after the launcher's own restart, the first window decides.
    private var starting = false

    // Home, short or long, never reaches the system: its release opens the launcher as a Home press.
    fun onKey(keyCode: Int, action: Int, repeatCount: Int): KeyVerdict = when (keyCode) {
        KeyEvent.KEYCODE_BACK -> back(action, repeatCount)
        KeyEvent.KEYCODE_HOME -> home(action, repeatCount)
        else -> KeyVerdict.Pass
    }

    private fun home(action: Int, repeatCount: Int): KeyVerdict {
        if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) homeHeld = consent
        return when {
            !homeHeld -> KeyVerdict.Pass
            action != KeyEvent.ACTION_UP -> KeyVerdict.Swallow
            else -> {
                homeHeld = false
                mode = HomeMode.Normal
                wakePending = dreaming || front == Front.Dream
                when {
                    !wakePending -> KeyVerdict.SwallowHome
                    inCue -> KeyVerdict.SwallowDismiss
                    else -> KeyVerdict.SwallowWake
                }
            }
        }
    }

    // A Home released over a screensaver, which wake ends once the key has been answered.
    private var wakePending = false

    // After the key, before Back: whether a screensaver is still in front to take it. Trap: one that
    // had ended when the key came, its broadcast arriving only after, would leave the Back to what it
    // stood over; a broadcast queued before this call still counts.
    fun wake(): Boolean {
        val wakes = wakePending && (dreaming || front == Front.Dream)
        wakePending = false
        if (wakes) dreaming = false
        return wakes
    }

    // Back on the Assistant's results would close them over Google TV's home; it opens the launcher
    // instead. Back on a title's detail, or in an app opened from the results, goes on to it.
    private fun back(action: Int, repeatCount: Int): KeyVerdict {
        val press = action == KeyEvent.ACTION_DOWN && repeatCount == 0
        if (press) backHeld = false
        return when {
            backHeld -> {
                if (action == KeyEvent.ACTION_UP) backHeld = false
                KeyVerdict.Swallow
            }
            press && onResults -> {
                backHeld = true
                mode = HomeMode.Normal
                KeyVerdict.SwallowRescue
            }
            else -> KeyVerdict.Pass
        }
    }

    private val onResults: Boolean
        get() = consent && mode == HomeMode.Assistant && front == Front.GoogleTvHome

    // Google TV's home in front outside the Assistant's results — after standby, Back from an app it
    // started, another app's HOME — is replaced by the launcher. atMillis is elapsedRealtime.
    fun onWindow(packageName: String?, className: String?, atMillis: Long): HomeAction {
        if (packageName == null || packageName in GoogleTv.OVERLAYS || isPane(className)) return HomeAction.None
        val next = frontOf(packageName, className)
        if (next == Front.Dream && front != Front.Dream) underDream = front
        front = next
        followMode(className, atMillis)
        val started = starting && overGoogleTv
        starting = false
        val rescue = consent && front == Front.GoogleTvHome && mode == HomeMode.Normal
        return if (rescue || started) HomeAction.Rescue else HomeAction.None
    }

    private fun followMode(className: String?, atMillis: Long) {
        if (mode == HomeMode.Assistant && atMillis - assistantAt >= ASSISTANT_MS) mode = HomeMode.Normal
        when {
            front == Front.Cue -> mode = HomeMode.Normal
            front == Front.GoogleTvOther && (className == GoogleTv.GATEWAY || className == GoogleTv.DEEP_LINK) -> {
                mode = HomeMode.Assistant
                assistantAt = atMillis
            }
            front == Front.GoogleTvHome && mode == HomeMode.Assistant -> assistantAt = atMillis
        }
    }

    // Standby ends whatever the Assistant showed; the TV wakes to a home, not to its results.
    fun onScreenOff() {
        mode = HomeMode.Normal
        wakePending = false
        dreaming = false
    }

    // Once connected: the launcher opens after the TV's start, when the service connected in the boot
    // before this one, which previousBoot is only with the consent — not in the boot it is first
    // enabled in, nor in a later one where the user enabled it in the TV's settings — and after its
    // own restart from the front (restarted), in the same boot. Both only over Google TV's home or
    // nothing: a front still unknown waits for the first window, or for START_WAIT_MS (onStartWait).
    fun onConnected(previousBoot: Int?, currentBoot: Int?, restarted: Boolean): HomeAction {
        val booted = currentBoot != null && previousBoot == currentBoot - 1
        val again = restarted && currentBoot != null && previousBoot == currentBoot
        starting = (booted || again) && front == Front.Unknown
        return if ((booted || again) && overGoogleTv) HomeAction.Rescue else HomeAction.None
    }

    // No window came within START_WAIT_MS of the connection: what is in front was there before it.
    fun onStartWait(): HomeAction {
        val started = starting
        starting = false
        return if (started) HomeAction.Rescue else HomeAction.None
    }

    private val overGoogleTv: Boolean
        get() = front.isGoogleTv && mode == HomeMode.Normal

    private fun frontOf(packageName: String, className: String?): Front = when {
        className == DREAM_ACTIVITY -> Front.Dream
        packageName == ownPackage -> Front.Cue
        packageName == GoogleTv.PACKAGE -> when (className) {
            GoogleTv.HOME -> Front.GoogleTvHome
            GoogleTv.TITLE -> Front.GoogleTvTitle
            else -> Front.GoogleTvOther
        }
        else -> Front.App
    }
}

internal class ProcessExit(val reason: Int, val importance: Int, val atMillis: Long)

// Whether the launcher's process last ended while in front — an update, a crash, an ANR — moments ago
// in this boot (wall clock, as ApplicationExitInfo keeps it): the system then shows Google TV's home
// before the service is back to see it. exits are the latest first. Not after a second crash in a row,
// so a launcher that cannot start does not keep the TV in a loop; never after the user's force stop.
internal fun restartedInFront(exits: List<ProcessExit>, nowMillis: Long, bootedAtMillis: Long): Boolean {
    val last = exits.firstOrNull() ?: return false
    val inFront = last.reason in RESTART_REASONS && last.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    val recent = last.atMillis > bootedAtMillis && nowMillis - last.atMillis in 0..RESTART_MS
    val before = exits.getOrNull(1)
    val looping = before != null && last.reason in CRASHES && before.reason in CRASHES &&
        last.atMillis - before.atMillis < LOOP_MS
    return inFront && recent && !looping
}

private val CRASHES =
    setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)
private val RESTART_REASONS = CRASHES + ApplicationExitInfo.REASON_PACKAGE_UPDATED

private const val ASSISTANT_MS = 30 * 60 * 1_000L
private const val RESTART_MS = 30_000L
private const val LOOP_MS = 60_000L

// Trap: panes appearing inside a window, and a window going away after the next one came, send window
// events too, named by a view's class (android.widget.FrameLayout) rather than an activity's; taken
// for what is in front, Google TV's results would read as left, and Back on them would close them.
private fun isPane(className: String?): Boolean =
    className == null || className.startsWith("android.widget.") || className.startsWith("android.view.")

private val Front.isGoogleTv: Boolean
    get() = this == Front.GoogleTvHome || this == Front.GoogleTvTitle || this == Front.GoogleTvOther
