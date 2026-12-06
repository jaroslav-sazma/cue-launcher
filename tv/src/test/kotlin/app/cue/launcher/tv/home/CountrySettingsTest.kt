package app.cue.launcher.tv.home

import app.cue.launcher.tv.R
import app.cue.launcher.tv.news.CatalogCountry
import app.cue.launcher.tv.news.CountrySettings
import app.cue.launcher.tv.news.NewsCatalog
import app.cue.launcher.tv.news.NewsCountries
import app.cue.launcher.tv.news.cacheShownFor
import app.cue.launcher.tv.news.catchUpDue
import app.cue.launcher.tv.news.newsCatalogOf
import app.cue.launcher.tv.settings.Stored
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.util.Locale

// Settings → Catalogue country, and how the News row follows the country that applies.
class CountrySettingsTest {

    @Nested
    inner class Row {

        @Test
        fun `without a usable key the row is greyed whatever the settings hold`() {
            assertEquals(CountryRowState.NeedsKey, countryRowStateOf(keyUsable = false, catalog = null))
            assertEquals(CountryRowState.NeedsKey, countryRowStateOf(false, catalog("cz", supported = CZ_DE)))
        }

        @Test
        fun `with a key it waits for the list, asks for a choice, or names the country`() {
            assertEquals(CountryRowState.Loading, countryRowStateOf(true, null))
            assertEquals(CountryRowState.Loading, countryRowStateOf(true, catalog("cz", supported = null)))
            assertEquals(CountryRowState.Choose, countryRowStateOf(true, catalog("us", supported = CZ_DE)))
            assertEquals(
                CountryRowState.Country("cz", byTv = true),
                countryRowStateOf(true, catalog("cz", supported = CZ_DE)),
            )
            assertEquals(
                CountryRowState.Country("de", byTv = false),
                countryRowStateOf(true, catalog("cz", chosen = "de", supported = CZ_DE)),
            )
        }
    }

    @Nested
    inner class Choosing {

        @Test
        fun `the page waits for the list of countries`() {
            val home = settingsOpen(catalog("cz", supported = null))

            home.state.openCountryPage()

            assertEquals(home.actions.string(R.string.tv_toast_country_loading), home.state.toast.message?.text)
            assertEquals(SettingsPage.Main, (home.state.panel as HeaderPanel.Settings).page)
        }

        @Test
        fun `another country is stored and refreshed, and focus goes back to its row`() {
            val home = settingsOpen(catalog("cz", supported = CZ_DE))
            home.state.openCountryPage()

            home.state.chooseCountry("de")

            assertEquals(listOf<Pair<String?, Boolean>>("de" to true), home.actions.countries)
            val panel = home.state.panel as HeaderPanel.Settings
            assertEquals(SettingsPage.Main, panel.page)
            assertEquals(SettingsPage.Country, panel.cameFrom)
        }

        @Test
        fun `the country already in force costs no refresh, by name or by the TV`() {
            val home = settingsOpen(catalog("cz", supported = CZ_DE))

            home.state.chooseCountry("cz")
            home.state.chooseCountry(null)

            assertEquals(listOf<Pair<String?, Boolean>>("cz" to false, null to false), home.actions.countries)
        }

        @Test
        fun `a choice where one was due starts the first refresh`() {
            val home = settingsOpen(catalog("us", supported = CZ_DE))

            home.state.chooseCountry("cz")

            assertEquals(listOf<Pair<String?, Boolean>>("cz" to true), home.actions.countries)
        }

        @Test
        fun `Back from the page goes to the main one, onto the country's row`() {
            val home = settingsOpen(catalog("cz", supported = CZ_DE))
            home.state.openCountryPage()

            home.state.onBack()

            val panel = home.state.panel as HeaderPanel.Settings
            assertEquals(SettingsPage.Main, panel.page)
            assertEquals(SettingsPage.Country, panel.cameFrom)
        }

        @Test
        fun `the countries are named in the screen's language and in its order`() {
            val codes = listOf("de", "at", "cz")

            assertEquals(listOf("cz", "de", "at"), countryChoicesOf(codes, Locale.forLanguageTag("cs")).map { it.code })
            assertEquals(listOf("at", "cz", "de"), countryChoicesOf(codes, Locale.ENGLISH).map { it.code })
            assertEquals("Česko", countryName("cz", Locale.forLanguageTag("cs")))
        }
    }

    @Nested
    inner class Cache {

        @Test
        fun `the cache shows only under the country it was filled for`() {
            val cz = CatalogCountry.Resolved("cz", chosen = false)

            assertTrue(cacheShownFor(cz, Stored.Read("cz")))
            assertFalse(cacheShownFor(cz, Stored.Read("de")))
            assertFalse(cacheShownFor(cz, Stored.Read(null)))
            assertFalse(cacheShownFor(cz, Stored.Unread))
            assertFalse(cacheShownFor(CatalogCountry.NeedsChoice, Stored.Read("cz")))
            assertTrue(cacheShownFor(CatalogCountry.Pending("cz"), Stored.Read("cz")))
            assertFalse(cacheShownFor(null, Stored.Read("cz")))
        }

        @Test
        fun `a cache of another country asks for a run, a choice still due never does`() = runTest {
            val cz = CatalogCountry.Resolved("cz", chosen = true)

            assertEquals(true, catchUpDue(cz, Stored.Read("de")) { false })
            assertEquals(true, catchUpDue(cz, Stored.Read(null)) { false })
            assertEquals(false, catchUpDue(cz, Stored.Read("cz")) { false })
            assertEquals(true, catchUpDue(cz, Stored.Read("cz")) { true })
            assertNull(catchUpDue(CatalogCountry.NeedsChoice, Stored.Read("cz")) { true })
            assertNull(catchUpDue(cz, Stored.Unread) { true })
            assertNull(catchUpDue(null, Stored.Read("cz")) { true })
        }

        @Test
        fun `before the list is known a run is due only over a cache never filled`() = runTest {
            val pending = CatalogCountry.Pending("cz")

            assertEquals(true, catchUpDue(pending, Stored.Read("cz")) { true })
            assertEquals(false, catchUpDue(pending, Stored.Read("cz")) { false })
            assertEquals(false, catchUpDue(pending, Stored.Read("de")) { false })
            assertEquals(true, catchUpDue(CatalogCountry.Pending(null), Stored.Read(null)) { true })
            assertNull(catchUpDue(pending, Stored.Unread) { true })
        }
    }

    private fun settingsOpen(catalog: NewsCatalog): LauncherHome = LauncherHome().apply {
        state.newsCatalog = catalog
        state.openSettings(PanelReturn.Settings, SettingsPage.Main)
    }

    private fun catalog(tvCountry: String?, chosen: String? = null, supported: Set<String>?): NewsCatalog {
        val countries = supported?.let { codes -> NewsCountries(codes.associateWith { listOf("netflix") }, 0L) }
        return newsCatalogOf(CountrySettings(chosen, countries), tvCountry)
    }

    private companion object {
        val CZ_DE = setOf("cz", "de")
    }
}
