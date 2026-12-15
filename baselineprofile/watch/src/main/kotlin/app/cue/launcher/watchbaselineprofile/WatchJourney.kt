package app.cue.launcher.watchbaselineprofile

import android.content.Intent
import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

// The journeys walk the stack a paired watch shows. With no phone to send it, the measured build's
// own BenchmarkSeedReceiver (src/benchmark of :watch, absent from the release APK) stores a content
// of every layout and makes the app's Data Layer calls find a phone that answers them, Home
// Assistant states included, so the start runs its real path; the shell holds the DUMP that guards
// it. The seed starts the process, so it is stopped again: a cold start stays cold.

internal fun UiDevice.seedStack() {
    executeShellCommand("am broadcast -f $INCLUDE_STOPPED_PACKAGES -n $WATCH_PACKAGE/$SEED_RECEIVER")
    SystemClock.sleep(SEED_MS)
    executeShellCommand("am force-stop $WATCH_PACKAGE")
}

// The widget's PendingIntent: the app at its first card, a stack already open scrolled back to it.
internal fun stackIntent(): Intent = Intent(Intent.ACTION_MAIN)
    .setClassName(WATCH_PACKAGE, "app.cue.launcher.watch.MainActivity")
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

// The skeleton gives way to the stack once the launch animation is over and the phone answered.
internal fun UiDevice.awaitStack() {
    check(wait(Until.hasObject(By.text(FIRST_CARD)), LAUNCH_TIMEOUT_MS)) { "the seeded stack did not draw" }
}

// The first card's Home Assistant state, which the phone answers once the stack shows.
internal fun UiDevice.awaitLiveState() {
    check(wait(Until.hasObject(By.text(LIVE_STATE)), LAUNCH_TIMEOUT_MS)) { "no Home Assistant state came" }
}

// Down the whole list and back up, at the pace of a flick, then a pause for the fling to settle.
internal fun UiDevice.scrollStack() {
    val x = displayWidth / 2
    val low = displayHeight * SWIPE_LOW / SWIPE_SCALE
    val high = displayHeight * SWIPE_HIGH / SWIPE_SCALE
    repeat(SWIPES) {
        swipe(x, low, x, high, SWIPE_STEPS)
        SystemClock.sleep(SETTLE_MS)
    }
    repeat(SWIPES) {
        swipe(x, high, x, low, SWIPE_STEPS)
        SystemClock.sleep(SETTLE_MS)
    }
}

internal const val WATCH_PACKAGE = "app.cue.launcher"
private const val SEED_RECEIVER = "app.cue.launcher.watch.BenchmarkSeedReceiver"
private const val INCLUDE_STOPPED_PACKAGES = "0x20"
private const val FIRST_CARD = "Front door"
private const val LIVE_STATE = "Locked"
private const val LAUNCH_TIMEOUT_MS = 15_000L
private const val SEED_MS = 2_000L
private const val SETTLE_MS = 600L
private const val SWIPES = 4
private const val SWIPE_STEPS = 8
private const val SWIPE_LOW = 3
private const val SWIPE_HIGH = 1
private const val SWIPE_SCALE = 4
