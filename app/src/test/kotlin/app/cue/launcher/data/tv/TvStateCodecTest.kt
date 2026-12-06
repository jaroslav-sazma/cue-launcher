package app.cue.launcher.data.tv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TvStateCodecTest {

    private fun decode(text: String) = TvStateCodec.decode(Json.parseToJsonElement(text).jsonObject)

    @Test
    fun `the state a TV answers gives the editor its apps, genres, accents and country`() {
        val state = checkNotNull(
            decode(
                """
                {"type":"state","v":1,"configVersion":12,"tv":"Living room","profile":{"name":"Main profile","kid":false},
                 "launcher":{"version":"1.3.0","code":12},
                 "apps":[{"package":"org.jellyfin.androidtv","label":"Jellyfin","banner":true}],
                 "genres":[{"id":"comedy","name":"Comedy"}],
                 "accents":["#F2EEE9","#8FD3C4"],
                 "country":{"chosen":null,"tv":"cz","applied":"cz","supported":["cz","de"]},
                 "scenes":{"count":2,"digest":"0011223344556677","manual":{"id":"movie","until":null}}}
                """,
            ),
        )

        assertEquals(12L, state.configVersion)
        assertEquals("Jellyfin", state.labelOf("org.jellyfin.androidtv"))
        assertEquals("Comedy", state.genreName("comedy"))
        assertEquals(listOf("cz", "de"), state.country.supported)
        assertEquals(TvManualScene("movie", until = null), state.manual)
    }

    @Test
    fun `whatever has the wrong shape is left out rather than thrown`() {
        val state = checkNotNull(
            decode(
                """
                {"configVersion":3,"tv":7,"apps":[1,{"label":"no package"},{"package":"a.b"}],
                 "accents":["red","#12345G","#123456"],"country":{"tv":"CZE","supported":"all"},
                 "scenes":{"manual":"movie"}}
                """,
            ),
        )

        assertEquals("", state.tvName)
        assertEquals(listOf(TvApp("a.b", "a.b", banner = false)), state.apps)
        assertEquals(listOf("#123456"), state.accents)
        assertNull(state.country.tv)
        assertNull(state.country.supported)
        assertNull(state.manual)
        assertNull(decode("""{"configVersion":"3"}"""))
    }
}
