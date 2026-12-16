package app.cue.launcher.tv.homeservice

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import app.cue.launcher.tv.BuildConfig
import app.cue.launcher.tv.HomeActivity
import app.cue.launcher.tv.TvApplication
import app.cue.launcher.tv.settings.TvSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

// The home switch's accessibility service (design §6.1). Only the system binds it, and only while the
// user has it on in the TV's accessibility settings; while bound it is the one exception to nothing
// running in the background, and it reacts only to Home, Back on the Assistant's results, Google TV's
// home coming to front, the screen going off and the screensaver starting and stopping. Besides
// starting the launcher, all it does is one Back, to end a screensaver that Home is pressed over.
class CueHomeService : AccessibilityService() {
    private val guard by lazy { HomeGuard(packageName) }
    private val handler = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null

    // The last Home press's elapsedRealtime, for openOnHome, so the key path allocates nothing.
    private var pressedAt = 0L
    private val openOnHome = Runnable {
        // Trap: the system ends a screensaver when its own policy takes Home, which a swallowed Home
        // never reaches, and an activity started meanwhile stays under the screensaver. Back ends it,
        // and its window takes the key, so the Back reaches nothing under it.
        if (guard.wake()) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            if (BuildConfig.DEBUG) Log.d(TAG, "Home over a screensaver, in Cue ${guard.inCue}")
        }
        open(rescue = false, pressedAt)
    }
    private val endDream = Runnable {
        if (guard.wake()) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            if (BuildConfig.DEBUG) Log.d(TAG, "Home over a screensaver over Cue, ended only")
        }
    }
    private val openOnRescue = Runnable { open(rescue = true) }
    private val startWait = Runnable { post(guard.onStartWait()) }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> guard.onScreenOff()
                Intent.ACTION_DREAMING_STARTED -> guard.dreaming = true
                Intent.ACTION_DREAMING_STOPPED -> guard.dreaming = false
            }
        }
    }
    private var screenRegistered = false

    override fun onServiceConnected() {
        HomeServiceLink.connected(::disableSelf)
        if (!screenRegistered) {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_DREAMING_STARTED)
                addAction(Intent.ACTION_DREAMING_STOPPED)
            }
            registerReceiver(screen, filter, RECEIVER_NOT_EXPORTED)
            screenRegistered = true
        }
        val settings = (application as TvApplication).graph.settings
        scope?.cancel()
        scope = MainScope().apply {
            launch { settings.consent().collect { guard.consent = it } }
            launch { start(settings) }
        }
    }

    // The boot the service runs in is kept with the consent: at the connection, and when the consent
    // is given while it is connected, so the next boot finds it.
    private suspend fun start(settings: TvSettingsRepository) {
        val facts = withContext(Dispatchers.IO) { startFacts() }
        val current = facts.boot ?: return
        val previous = settings.keepBoot(current) ?: return
        val restarted = restartedInFront(facts.exits, facts.nowMillis, facts.bootedAtMillis)
        post(guard.onConnected(previous.value, current, restarted))
        handler.postDelayed(startWait, START_WAIT_MS)
        settings.consent().filter { it }.collect { settings.keepBoot(current) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val packageName = event.packageName?.toString()
        val className = event.className?.toString()
        val action = guard.onWindow(packageName, className, SystemClock.elapsedRealtime())
        // Debug builds only: the window class names of Google TV's versions are what the TV day checks.
        if (BuildConfig.DEBUG) Log.d(TAG, "window $packageName/$className: ${guard.mode} ${guard.front} $action")
        post(action)
    }

    override fun onInterrupt() = Unit

    // Trap: the system holds every key of the TV until this returns; see HomeGuard.
    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        val verdict = guard.onKey(event.keyCode, event.action, event.repeatCount)
        when (verdict.action) {
            HomeAction.None -> Unit
            HomeAction.Rescue -> handler.post(openOnRescue)
            HomeAction.Dismiss -> handler.post(endDream)
            HomeAction.Home, HomeAction.Wake -> {
                // The key's own time, on the clock the screen counts 2× Home by.
                pressedAt = SystemClock.elapsedRealtime() - (SystemClock.uptimeMillis() - event.eventTime)
                handler.post(openOnHome)
            }
        }
        return verdict.consumed
    }

    // Windows and the start only ever bring the launcher back; a press is the key's.
    private fun post(action: HomeAction) {
        if (action == HomeAction.Rescue) handler.post(openOnRescue)
    }

    // A HOME intent, so the screen counts a Home press as the system's own would be counted; a rescue
    // without its animation, as Google TV's home is already showing.
    private fun open(rescue: Boolean, pressedAt: Long = 0L) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setClass(this, HomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (rescue) intent.putExtra(RESCUE_EXTRA, true).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (!rescue && guard.inCue) intent.putExtra(IN_CUE_EXTRA, true)
        if (pressedAt > 0L) intent.putExtra(PRESSED_AT_EXTRA, pressedAt)
        startActivity(intent)
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        if (screenRegistered) {
            unregisterReceiver(screen)
            screenRegistered = false
        }
        scope?.cancel()
        scope = null
        HomeServiceLink.disconnected()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }
}

private const val TAG = "CueHomeService"

// The last exit and the one before it, which tells a crash in a loop.
private const val EXITS = 2

private class Kept(val value: Int?)

// Null when it could not be kept; its value null without the consent.
private suspend fun TvSettingsRepository.keepBoot(current: Int): Kept? = try {
    Kept(swapHomeBoot(current))
} catch (failure: IOException) {
    Log.w(TAG, "The boot count could not be kept (${failure.javaClass.simpleName})")
    null
}

private fun TvSettingsRepository.consent() =
    homeConsent.catch { failure -> if (failure is IOException) emit(false) else throw failure }

private class StartFacts(val boot: Int?, val exits: List<ProcessExit>, val nowMillis: Long, val bootedAtMillis: Long)

private fun Context.startFacts(): StartFacts {
    val exits = getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(packageName, 0, EXITS)
        .map { ProcessExit(it.reason, it.importance, it.timestamp) }
    val now = System.currentTimeMillis()
    return StartFacts(bootCountOf(this), exits, now, now - SystemClock.elapsedRealtime())
}

// The service runs in the launcher's process, so the home screen of its profile learns from here
// whether the system has connected it, and switches it off through it. Main thread only, as the
// service's callbacks are.
internal object HomeServiceLink {
    private val mutableConnected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = mutableConnected.asStateFlow()

    private var disable: (() -> Unit)? = null

    fun connected(disableSelf: () -> Unit) {
        disable = disableSelf
        mutableConnected.value = true
    }

    fun disconnected() {
        disable = null
        mutableConnected.value = false
    }

    // False when no service is connected to switch itself off.
    fun disableRunning(): Boolean = disable?.let { it() } != null
}
