package app.cue.launcher.tvbaselineprofile

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

// The journeys drive the home screen with the remote's keys only, so they hold on any TV state:
// without the listings permission the Continue row shows its access card, which scrolls and
// focuses through the same row code as titles do. OK is pressed only on the header's tabs and its
// gear, never inside a page — on a tab it drops focus into the page's content, so ↑ brings it
// back to the header before the walk moves on — and each leg ends with a check that the launcher
// is still the window in front, which fails the run instead of profiling a wrong screen.

internal fun tvHomeIntent(): Intent = Intent(Intent.ACTION_MAIN)
    .setClassName(TV_PACKAGE, "app.cue.launcher.tv.HomeActivity")
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

internal fun UiDevice.awaitCue() {
    check(wait(Until.hasObject(By.pkg(TV_PACKAGE).depth(0)), LAUNCH_TIMEOUT_MS)) { "Cue: did not draw" }
    SystemClock.sleep(SETTLE_MS)
}

// Along the Continue row and back — held-arrow pacing, pinned-left scrolling, the step by index —
// then down through the rows to the dock and up again.
internal fun UiDevice.rowsRoundTrip() {
    repeat(ROW_STEPS) { step(KeyEvent.KEYCODE_DPAD_RIGHT) }
    repeat(ROW_STEPS) { step(KeyEvent.KEYCODE_DPAD_LEFT) }
    repeat(COLUMN_STEPS) { step(KeyEvent.KEYCODE_DPAD_DOWN) }
    repeat(COLUMN_STEPS) { step(KeyEvent.KEYCODE_DPAD_UP) }
    assertCueInFront()
}

// The header's pages — a fresh install has no key, so Discover's tab is away and the walk is
// Home and Apps — and back to Home's rows. OK on a tab drops focus into the page; it settles
// there before ↑ goes back up, or the ↑ would land on nothing and the walk would press OK on the
// grid's first tile instead of a tab.
internal fun UiDevice.pagesRoundTrip() {
    step(KeyEvent.KEYCODE_DPAD_UP)
    step(KeyEvent.KEYCODE_DPAD_RIGHT)
    step(KeyEvent.KEYCODE_DPAD_CENTER)
    settle()
    step(KeyEvent.KEYCODE_DPAD_UP)
    step(KeyEvent.KEYCODE_DPAD_LEFT)
    step(KeyEvent.KEYCODE_DPAD_CENTER)
    settle()
    assertCueInFront()
}

// The settings panel over the glass, walked once down its rows and closed; no row is entered.
internal fun UiDevice.settingsRoundTrip() {
    step(KeyEvent.KEYCODE_DPAD_UP)
    repeat(2) { step(KeyEvent.KEYCODE_DPAD_RIGHT) }
    step(KeyEvent.KEYCODE_DPAD_CENTER)
    settle()
    repeat(4) { step(KeyEvent.KEYCODE_DPAD_DOWN) }
    step(KeyEvent.KEYCODE_BACK)
    step(KeyEvent.KEYCODE_DPAD_DOWN)
    assertCueInFront()
}

private fun UiDevice.assertCueInFront() {
    check(wait(Until.hasObject(By.pkg(TV_PACKAGE).depth(0)), SETTLE_MS)) { "the walk left the launcher" }
}

// A fixed pace on purpose: waitForIdle returns the moment the main thread is free, which on the
// optimised build is before a page switch has placed focus, and a key pressed then falls on
// nothing (measured: ↑ dropped after opening Apps, and OK then launched the grid's first tile).
private fun UiDevice.step(keyCode: Int) {
    pressKeyCode(keyCode)
    SystemClock.sleep(STEP_MS)
}

private fun settle() = SystemClock.sleep(SETTLE_MS)

internal const val TV_PACKAGE = "app.cue.launcher"
private const val LAUNCH_TIMEOUT_MS = 15_000L
private const val STEP_MS = 400L
private const val SETTLE_MS = 1_500L
private const val ROW_STEPS = 6
private const val COLUMN_STEPS = 3
