package app.cue.launcher.tv.helper

import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.manage.TvConfigTest.MemoryStore
import app.cue.launcher.tv.settings.TvSettings
import app.cue.launcher.tv.settings.TvSettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HelperBootTest {

    @Test
    fun `YouTube on starts the helper and keeps the boot receiver`() = runTest {
        val boot = Boot(TvSettings(youtubeResume = true)) { helper.answer().let { HelperStart.Started } }

        boot.run()

        assertEquals(1, boot.starts)
        assertEquals(listOf(true), boot.receiver)
        assertEquals(listOf("starting"), boot.helper.calls)
    }

    @Test
    fun `a switch turned off between the retries ends them`() = runTest {
        val boot = Boot(TvSettings(youtubeResume = true)) {
            store.state.value = TvSettings()
            HelperStart.NoLink(AdbLinkState.DebuggingOff)
        }

        boot.run()

        assertEquals(1, boot.starts)
        assertEquals(listOf(true), boot.receiver)
    }

    @Test
    fun `adbd not there yet is retried while the switch stays on`() = runTest {
        val boot = Boot(TvSettings(youtubeResume = true)) {
            if (starts < 3) {
                HelperStart.NoLink(AdbLinkState.DebuggingOff)
            } else {
                helper.answer().let { HelperStart.Started }
            }
        }

        boot.run()

        assertEquals(3, boot.starts)
    }

    @Test
    fun `with YouTube off nothing is started and the receiver goes off`() = runTest {
        val boot = Boot(TvSettings()) { HelperStart.Started }

        boot.run()

        assertEquals(0, boot.starts)
        assertEquals(listOf(false), boot.receiver)
    }

    @Test
    fun `a secondary profile starts nothing and keeps its receiver off`() = runTest {
        val boot = Boot(TvSettings(youtubeResume = true)) { HelperStart.Started }

        boot.run(main = false)

        assertEquals(0, boot.starts)
        assertEquals(listOf(false), boot.receiver)
    }

    private class Boot(initial: TvSettings, private val outcome: suspend Boot.() -> HelperStart) {
        val store = MemoryStore(initial)
        val helper = FakeHelper()
        val receiver = ArrayList<Boolean>()
        var starts = 0
            private set

        suspend fun run(main: Boolean = true) {
            HelperBoot(
                settings = TvSettingsRepository(store),
                helper = helper,
                start = {
                    starts++
                    helper.starting()
                    outcome()
                },
                receiver = { receiver += it },
                warn = { _, _ -> },
            ).run(main)
        }
    }
}
