package app.cue.launcher.tv.notifications

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class AccessRouteTest {

    @Test
    fun `the launcher's own access page comes first`() {
        assertEquals(AccessRoute.Detail, accessRouteOf { true })
    }

    @Test
    fun `without its own page the list of listeners stands in`() {
        assertEquals(AccessRoute.List, accessRouteOf { it == AccessRoute.List })
    }

    @Test
    fun `a TV with neither screen leaves the adb way`() {
        assertNull(accessRouteOf { false })
    }
}
