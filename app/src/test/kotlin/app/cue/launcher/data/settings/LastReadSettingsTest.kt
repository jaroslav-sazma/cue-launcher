package app.cue.launcher.data.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LastReadSettingsTest {

    private val stored = LauncherSettings(layoutLocked = true, stackHintSeen = true)
    private val repository = SettingsRepository(MemorySettingsStore(stored))

    @Test
    fun `nothing is known before the settings are read`() {
        assertNull(repository.lastRead)
    }

    @Test
    fun `reading the settings keeps the last value read`() = runTest {
        repository.settings.first()
        assertEquals(stored, repository.lastRead)

        repository.setLayoutLocked(false)
        repository.settings.first()

        assertEquals(stored.copy(layoutLocked = false), repository.lastRead)
    }
}
