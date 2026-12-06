package app.cue.launcher.tv.home

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WatchNextAccessTest {

    @Test
    fun `a first dialog dismissed with Back is asked again`() {
        assertFalse(isPermanentlyDenied(granted = false, rationale = false, deniedOnce = false))
    }

    @Test
    fun `a first denial is asked again`() {
        assertFalse(isPermanentlyDenied(granted = false, rationale = true, deniedOnce = false))
    }

    @Test
    fun `a denial after an earlier one leads to the settings`() {
        assertTrue(isPermanentlyDenied(granted = false, rationale = false, deniedOnce = true))
    }

    @Test
    fun `a dialog dismissed with Back after a denial is asked again`() {
        assertFalse(isPermanentlyDenied(granted = false, rationale = true, deniedOnce = true))
    }

    @Test
    fun `a grant is never a denial`() {
        assertFalse(isPermanentlyDenied(granted = true, rationale = false, deniedOnce = true))
    }
}
