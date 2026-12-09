package app.cue.launcher.tv.system

import android.content.ActivityNotFoundException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SystemRoutesTest {

    @Test
    fun `search tries Google TV's search, then the assistant, then web search`() {
        assertEquals(listOf(SystemRoute.GlobalSearch, SystemRoute.Assist, SystemRoute.WebSearch), searchRoutes)
    }

    @Test
    fun `switching a profile tries Google TV's chooser before the settings`() {
        val settings = listOf(SystemRoute.ProfileSettings, SystemRoute.AccountSettings, SystemRoute.Settings)

        assertEquals(listOf(SystemRoute.ProfileChooser) + settings, switchProfileRoutes)
        assertEquals(settings, manageProfilesRoutes)
    }

    @Test
    fun `the first route that starts wins and the rest are not tried`() {
        val tried = mutableListOf<SystemRoute>()

        val opened = firstStarted(searchRoutes, { it }) { route ->
            tried += route
            if (route == SystemRoute.GlobalSearch) throw ActivityNotFoundException("no search")
        }

        assertEquals(SystemRoute.Assist, opened)
        assertEquals(listOf(SystemRoute.GlobalSearch, SystemRoute.Assist), tried)
    }

    @Test
    fun `a handler that refuses the caller counts as none`() {
        val opened = firstStarted(manageProfilesRoutes, { it }) { route ->
            if (route != SystemRoute.Settings) throw SecurityException("not for you")
        }

        assertEquals(SystemRoute.Settings, opened)
    }

    @Test
    fun `nothing that starts is reported for the toast`() {
        assertNull(firstStarted(searchRoutes, { it }) { throw ActivityNotFoundException("nothing") })
    }
}
