package app.cue.launcher.system.reader

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock

// Trap: a destroyed WebView leaves Chromium's connection pool and its spare renderer behind, and
// WebView has no call that closes them; measured, 17 connections were open half a minute after the
// reader was left and two still after six minutes, the renderer alive throughout. So once a WebView
// has run in this process, the process ends a while after the last screen stopped, as the system's
// own cached-process kill would, and a return restores the screen from its saved state. Main thread
// only, apart from the bridge's calls and the work they or a stop leave running (the cookie store's
// flush), which hold the exit off.
// Trap: the cached apps freezer freezes the process ten seconds after it was left, and a frozen timer
// runs only at the thaw, which may be the reader coming back to the front. So the wait is shorter
// than the freezer's, a timer that runs late was frozen and only waits again, and nothing ends while
// the process is visible or the reader's task is, under an article's Custom Tab or a file picker.
object ReaderProcessExit {

    const val DELAY_MILLIS = 8_000L

    private const val LATE_MILLIS = 2_000L

    private const val HOLD_MAX_MILLIS = 60_000L

    private val main = Handler(Looper.getMainLooper())

    private val policy = ReaderExitPolicy(DELAY_MILLIS, LATE_MILLIS)

    private var context: Context? = null

    private var reader: ComponentName? = null

    private val exit = Runnable(::fire)

    fun started(activity: Activity) {
        context = activity.applicationContext
        reader = activity.componentName
        policy.started()
        main.removeCallbacks(exit)
    }

    fun stopped(changingConfigurations: Boolean) {
        if (policy.stopped(changingConfigurations, ReaderWebViews.loaded, now())) schedule()
    }

    fun <T> call(block: () -> T): T {
        policy.callStarted()
        return try {
            block()
        } finally {
            if (policy.callEnded(ReaderWebViews.loaded, now())) schedule()
        }
    }

    // For work a call leaves running after it answered, or a stop after it returned: it holds the exit
    // off as a call does, until the returned release runs, once or more, or HOLD_MAX_MILLIS has passed.
    fun hold(): () -> Unit {
        val held = policy.hold()
        val release = object : Runnable {
            override fun run() {
                main.removeCallbacks(this)
                if (held(ReaderWebViews.loaded, now())) schedule()
            }
        }
        main.postDelayed(release, HOLD_MAX_MILLIS)
        return release::run
    }

    private fun schedule() {
        main.removeCallbacks(exit)
        main.postDelayed(exit, DELAY_MILLIS)
    }

    private fun fire() {
        when (policy.fired(ReaderWebViews.loaded, now(), ::inSight)) {
            ReaderExitPolicy.Fired.NOTHING -> Unit
            ReaderExitPolicy.Fired.AGAIN -> schedule()
            ReaderExitPolicy.Fired.EXIT -> Process.killProcess(Process.myPid())
        }
    }

    private fun now(): Long = SystemClock.uptimeMillis()

    private fun inSight(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return true
        val tasks = context?.getSystemService(ActivityManager::class.java)?.appTasks.orEmpty()
        return tasks.any { task ->
            val info = try {
                task.taskInfo
            } catch (_: IllegalArgumentException) {
                null
            }
            info != null && info.baseIntent.component == reader && info.isVisible
        }
    }
}
