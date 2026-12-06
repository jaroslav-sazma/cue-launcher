package app.cue.launcher.tv.settings

import androidx.datastore.core.DataStore
import app.cue.launcher.tv.news.CountrySettings
import app.cue.launcher.tv.news.NewsCountries
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TvSettingsCountryTest {

    @Test
    fun `the list is kept only for the key it was fetched with`() = runTest {
        val store = MemoryStore(TvSettings(newsKey = SEALED))
        val settings = TvSettingsRepository(store)

        settings.storeNewsCountries(COUNTRIES, SealedSecret("other", "key"))
        assertNull(settings.newsCountries())

        settings.storeNewsCountries(COUNTRIES, SEALED)
        assertEquals(COUNTRIES, settings.newsCountries())
    }

    @Test
    fun `removing the key drops the list, and the choice stays the profile's`() = runTest {
        val store = MemoryStore(TvSettings(newsKey = SEALED, newsCountries = COUNTRIES))
        val settings = TvSettingsRepository(store)
        settings.setNewsCountry("de")

        settings.clearNewsKey()

        assertEquals(CountrySettings("de", null), settings.newsCountrySettings.first())
        assertEquals("de", settings.chosenNewsCountry())
    }

    @Test
    fun `the stored key saved again keeps its seal and its list, and is no longer marked turned down`() = runTest {
        val store = MemoryStore(TvSettings(newsKey = SEALED, newsKeyRejected = true, newsCountries = COUNTRIES))
        val settings = TvSettingsRepository(store)
        var seals = 0

        val seal = { plain: String ->
            seals++
            SealedSecret("new", plain)
        }

        val saved = settings.setNewsKey(KEY, seal = seal, open = ::openFake)

        assertEquals(NewsKeySave.Unchanged, saved)
        assertEquals(0, seals)
        val stored = store.data.first()
        assertEquals(SEALED, stored.newsKey)
        assertEquals(COUNTRIES, stored.newsCountries)
        assertFalse(stored.newsKeyRejected)
    }

    @Test
    fun `another key is sealed and drops the list kept for the old one`() = runTest {
        val store = MemoryStore(TvSettings(newsKey = SEALED, newsCountries = COUNTRIES))
        val settings = TvSettingsRepository(store)

        val saved = settings.setNewsKey("other", seal = { SealedSecret("new", it) }, open = ::openFake)

        assertEquals(NewsKeySave.Stored, saved)
        assertEquals(SealedSecret("new", "other"), store.data.first().newsKey)
        assertNull(store.data.first().newsCountries)
    }

    @Test
    fun `a key the Keystore cannot seal stores nothing`() = runTest {
        val store = MemoryStore(TvSettings(newsKey = SEALED, newsCountries = COUNTRIES))
        val settings = TvSettingsRepository(store)

        assertEquals(NewsKeySave.Failed, settings.setNewsKey("other", seal = { null }, open = ::openFake))
        assertEquals(SEALED, store.data.first().newsKey)
        assertEquals(COUNTRIES, store.data.first().newsCountries)
    }

    @Test
    fun `a refused request drops the list only for the key it was asked with`() = runTest {
        val store = MemoryStore(TvSettings(newsKey = SEALED, newsCountries = COUNTRIES))
        val settings = TvSettingsRepository(store)

        settings.dropNewsCountries(SealedSecret("other", "key"))
        assertEquals(COUNTRIES, settings.newsCountries())

        settings.dropNewsCountries(SEALED)
        assertNull(settings.newsCountries())
    }

    @Test
    fun `the Inputs row starts off and follows its switch`() = runTest {
        val settings = TvSettingsRepository(MemoryStore(TvSettings()))
        assertFalse(settings.inputsRow.first())

        settings.setInputsRow(true)

        assertEquals(true, settings.inputsRow.first())
    }

    @Test
    fun `settings stored before either setting read with their defaults`() = runTest {
        val read = TvSettingsSerializer.readFrom("""{"accent":1}""".byteInputStream())

        assertNull(read.newsCountry)
        assertNull(read.newsCountries)
        assertFalse(read.inputsRow)
    }

    private class MemoryStore(initial: TvSettings) : DataStore<TvSettings> {
        private val state = MutableStateFlow(initial)

        override val data: Flow<TvSettings> = state

        override suspend fun updateData(transform: suspend (t: TvSettings) -> TvSettings): TvSettings =
            transform(state.value).also { state.value = it }
    }

    private companion object {
        const val KEY = "abc123"
        val SEALED = SealedSecret("iv", "data")

        fun openFake(sealed: SealedSecret): String? = if (sealed == SEALED) KEY else sealed.data
        val COUNTRIES = NewsCountries(mapOf("cz" to listOf("netflix")), fetchedAt = 1L)
    }
}
