package app.cue.launcher.tv.home

import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.XmlText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

// Through the real strings.xml files, so a wrong Czech plural or a missing translation fails here;
// only a key the default marks translatable="false" may be absent from values-cs.
class FilterTextsTest {

    @ParameterizedTest
    @CsvSource(
        "1, 1 rozkoukaný, 1 novinka",
        "3, 3 rozkoukané, 3 novinky",
        "5, 5 rozkoukaných, 5 novinek",
        "13, 13 rozkoukaných, 13 novinek",
        "22, 22 rozkoukaných, 22 novinek",
    )
    fun `Czech counts agree with their number`(count: Int, continueText: String, newsText: String) {
        assertEquals(continueText, filterCountText(text(FilterRow.Continue, count), czech))
        assertEquals(newsText, filterCountText(text(FilterRow.News, count), czech))
    }

    @Test
    fun `English counts read the same in every number`() {
        assertEquals("1 in progress", filterCountText(text(FilterRow.Continue, 1), english))
        assertEquals("8 in progress", filterCountText(text(FilterRow.Continue, 8), english))
        assertEquals("1 new title", filterCountText(text(FilterRow.News, 1), english))
        assertEquals("21 new titles", filterCountText(text(FilterRow.News, 21), english))
    }

    @Test
    fun `the filter card's hero names the row, the choice and the count, and offers Back only to clear`() {
        val active = filterCardHeroOf(text(FilterRow.Continue, 3, "Netflix"), active = true, czech)
        val idle = filterCardHeroOf(text(FilterRow.Continue, 8, "Vše"), active = false, czech)

        assertEquals("Filtr řádku Pokračovat", active.kicker)
        assertEquals("Netflix", active.title)
        assertEquals(listOf("3 rozkoukané"), active.meta)
        assertEquals(
            listOf("OK" to "Otevřít filtr", "→" to "Zpět do řádku", "Back" to "Zrušit filtr"),
            active.hints.map { it.key to it.label },
        )
        assertEquals(listOf("OK", "→"), idle.hints.map { it.key })
    }

    @Test
    fun `the panel's hero says how many titles the choice leaves and that the row already shows them`() {
        val hero = filterPanelHeroOf(text(FilterRow.Continue, 3, "Netflix"), czech)

        assertEquals("Filtr · Netflix", hero.kicker)
        assertEquals("3 rozkoukané", hero.title)
        assertEquals(listOf("Řádek se mění hned při pohybu"), hero.meta)
        assertEquals(listOf("↑↓", "→ nebo OK", "Back"), hero.hints.map { it.key })
        assertEquals("→ or OK", filterPanelHeroOf(text(FilterRow.Continue, 3, "Netflix"), english).hints[1].key)
    }

    @Test
    fun `a Czech key the default marks untranslatable comes from there, a missing translation fails`() {
        assertEquals("→", czech.string(R.string.tv_hint_right))
        val untranslated = XmlText.czechWithout("tv_filter_hint_choose")
        assertThrows(IllegalStateException::class.java) { untranslated.string(R.string.tv_filter_hint_choose) }
    }

    @Test
    fun `the Continue panel heads its groups once and marks the short choice with the clock`() {
        val home = TvHomeStateFixture.home()
        home.filters.open(FilterRow.Continue)

        val content = requireNotNull(filterPanelContentOf(home, czech))

        assertEquals("Filtr řádku", content.kicker)
        assertEquals("Pokračovat", content.title)
        assertEquals(
            listOf("Vše", "Netflix", "Jellyfin", "Do 30 minut", "Seriály"),
            content.lines.map { it.label },
        )
        assertEquals(listOf(null, "Služba", null, "Na kolik máš čas", null), content.lines.map { it.group })
        assertEquals(listOf(null, null, null, "clock-outline", null), content.lines.map { it.glyph })
    }

    @Test
    fun `the News panel marks the profile's default genre`() {
        val home = TvHomeStateFixture.home()
        home.filters.open(FilterRow.News)

        val content = requireNotNull(filterPanelContentOf(home, czech))

        assertEquals("Novinky", content.title)
        assertEquals(listOf("Všechny žánry", "comedy-name", "crime-name"), content.lines.map { it.label })
        assertEquals(listOf(null, "výchozí", null), content.lines.map { it.mark })
        assertEquals(1, content.selected)
    }

    private fun text(row: FilterRow, count: Int, choice: String = "x") =
        RowFilterText(row, if (row == FilterRow.Continue) "Pokračovat" else "Novinky", choice, count)

    private companion object {
        val czech = XmlText.czech
        val english = XmlText.english
    }
}
