package app.cue.launcher.tvbaselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvBaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    private val device: UiDevice
        get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun startup() = rule.collect(
        packageName = TV_PACKAGE,
        includeInStartupProfile = true,
    ) {
        device.pressHome()
        startActivityAndWait(tvHomeIntent())
        device.awaitCue()
    }

    @Test
    fun firstInteractions() = rule.collect(
        packageName = TV_PACKAGE,
        includeInStartupProfile = false,
    ) {
        device.pressHome()
        startActivityAndWait(tvHomeIntent())
        device.awaitCue()
        device.rowsRoundTrip()
        device.pagesRoundTrip()
        device.settingsRoundTrip()
    }
}
