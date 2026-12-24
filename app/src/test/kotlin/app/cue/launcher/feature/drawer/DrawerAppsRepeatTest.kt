package app.cue.launcher.feature.drawer

import android.os.UserHandle
import app.cue.launcher.data.layout.ComponentRef
import app.cue.launcher.system.AppListStamp
import app.cue.launcher.system.InstalledApp
import app.cue.launcher.system.SearchableApp
import app.cue.launcher.system.StampedApps
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class DrawerAppsRepeatTest {

    private val stamp = AppListStamp<UserHandle>(changes = 1, ownSwitches = 0, sequence = 40, profiles = emptyList())

    private fun app(label: String, englishLabel: String? = null) = SearchableApp(
        app = InstalledApp(ComponentRef("test.$label", "test.$label.Main", userSerial = 0), label),
        englishLabel = englishLabel,
    )

    @Test
    fun `an English system's second copy of the same read is dropped, so the index is built once`() = runTest {
        val first = StampedApps(listOf(app("Maps"), app("Camera")), stamp)
        val second = StampedApps(listOf(app("Maps"), app("Camera")), stamp)

        val passed = flowOf(first, second).withoutRepeats().toList()

        assertEquals(1, passed.size)
        assertSame(first, passed.single())
    }

    @Test
    fun `English labels added by the second copy go through`() = runTest {
        val first = StampedApps(listOf(app("Mapy")), stamp)
        val named = StampedApps(listOf(app("Mapy", englishLabel = "Maps")), stamp)

        assertEquals(listOf(first, named), flowOf(first, named).withoutRepeats().toList())
    }

    @Test
    fun `a later read of the same apps still goes through, as it carries a new stamp`() = runTest {
        val first = StampedApps(listOf(app("Maps")), stamp)
        val later = StampedApps(listOf(app("Maps")), stamp.copy(changes = 2))

        assertEquals(listOf(first, later), flowOf(first, later).withoutRepeats().toList())
    }
}
