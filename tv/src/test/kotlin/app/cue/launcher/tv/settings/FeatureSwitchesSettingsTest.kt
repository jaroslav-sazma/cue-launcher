package app.cue.launcher.tv.settings

import app.cue.launcher.tv.manage.TvConfigTest.MemoryStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class FeatureSwitchesSettingsTest {

    @Test
    fun `YouTube starts off, and so does a store written before it existed`() = runTest {
        assertFalse(TvSettingsRepository(MemoryStore(TvSettings())).youtubeResume.first())

        val old = TvSettingsSerializer.readFrom(ByteArrayInputStream("""{"accent":1,"inputsRow":true}""".toByteArray()))

        assertFalse(old.youtubeResume)
        assertNull(old.adbConnectedAt)
    }

    @Test
    fun `the home switch stored by an earlier build is dropped, since the system's settings hold it now`() =
        runTest {
            val earlier = """{"youtubeResume":true,"defaultHome":true,"homeSetUpDone":true}"""

            val read = TvSettingsSerializer.readFrom(ByteArrayInputStream(earlier.toByteArray()))
            val written = ByteArrayOutputStream().also { TvSettingsSerializer.writeTo(read, it) }.toString()

            assertTrue(read.youtubeResume)
            assertFalse("defaultHome" in written || "homeSetUpDone" in written) { written }
        }

    @Test
    fun `YouTube's switch survives the file`() = runTest {
        val store = MemoryStore(TvSettings())
        val settings = TvSettingsRepository(store)

        settings.setYoutubeResume(true)
        assertTrue(settings.youtubeResume.first())

        val file = ByteArrayOutputStream().also { TvSettingsSerializer.writeTo(store.state.value, it) }
        val read = TvSettingsSerializer.readFrom(ByteArrayInputStream(file.toByteArray()))
        assertEquals(true, read.youtubeResume)
    }

    @Test
    fun `the switch, the consent and the last connection are not what a phone edits, so they move no version`() =
        runTest {
            val store = MemoryStore(TvSettings())
            val settings = TvSettingsRepository(store)
            assertFalse(settings.homeConsent.first())

            settings.setYoutubeResume(true)
            settings.recordHomeConsent()
            settings.recordAdbConnected(42)

            assertEquals(0, store.state.value.configVersion)
            assertTrue(settings.homeConsent.first())
            assertEquals(42L, settings.adbConnectedAt())

            settings.clearHomeConsent()
            assertFalse(settings.homeConsent.first())
            assertEquals(0, store.state.value.configVersion)
        }

    @Test
    fun `the home service's boot is kept only with the consent, and each connection swaps it`() = runTest {
        val store = MemoryStore(TvSettings())
        val settings = TvSettingsRepository(store)

        assertNull(settings.swapHomeBoot(5), "no consent, no boot")
        assertNull(store.state.value.homeBoot)

        settings.recordHomeConsent()
        assertNull(settings.swapHomeBoot(5), "the consent keeps no boot of its own")
        assertEquals(5, settings.swapHomeBoot(5), "the service's own boot")
        assertEquals(5, settings.swapHomeBoot(6), "the TV started again")
        assertEquals(6, store.state.value.homeBoot)
        assertEquals(6, settings.swapHomeBoot(6))

        settings.clearHomeConsent()
        assertNull(store.state.value.homeBoot)
        assertNull(settings.swapHomeBoot(7))
        assertNull(store.state.value.homeBoot)
    }
}
