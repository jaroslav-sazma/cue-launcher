package app.cue.launcher.watchbaselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WatchBaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    private val device: UiDevice
        get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun seed() {
        device.seedStack()
    }

    @Test
    fun startup() = rule.collect(
        packageName = WATCH_PACKAGE,
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait(stackIntent())
        device.awaitStack()
    }

    // The stack scrolled through and back, then opened again from the widget while it shows, which
    // scrolls it back to the top.
    @Test
    fun stack() = rule.collect(
        packageName = WATCH_PACKAGE,
        includeInStartupProfile = false,
    ) {
        pressHome()
        startActivityAndWait(stackIntent())
        device.awaitStack()
        device.awaitLiveState()
        device.scrollStack()
        device.scrollStack()
        startActivityAndWait(stackIntent())
        device.awaitStack()
    }
}
