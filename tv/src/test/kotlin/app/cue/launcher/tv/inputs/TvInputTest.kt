package app.cue.launcher.tv.inputs

import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.text.Collator
import java.util.Locale

class TvInputTest {

    @Test
    fun `passthrough inputs and the TV's own tuners make the row, channel apps do not`() {
        assertTrue(isRowInput(true, TvInputInfo.TYPE_HDMI, systemApp = true, hidden = false, parentId = null))
        assertTrue(isRowInput(true, TvInputInfo.TYPE_COMPONENT, systemApp = false, hidden = false, parentId = null))
        assertTrue(isRowInput(false, TvInputInfo.TYPE_TUNER, systemApp = true, hidden = false, parentId = null))
        assertFalse(isRowInput(false, TvInputInfo.TYPE_TUNER, systemApp = false, hidden = false, parentId = null))
        assertFalse(isRowInput(false, TvInputInfo.TYPE_OTHER, systemApp = true, hidden = false, parentId = null))
    }

    @Test
    fun `an input hidden in the TV's settings, or a device behind a port, is left out`() {
        assertFalse(isRowInput(true, TvInputInfo.TYPE_HDMI, systemApp = true, hidden = true, parentId = null))
        assertFalse(isRowInput(true, TvInputInfo.TYPE_HDMI, systemApp = true, hidden = false, parentId = "hdmi1"))
    }

    @Test
    fun `each kind has its glyph, an unknown type the plain one`() {
        assertEquals(InputKind.Hdmi, inputKindOf(TvInputInfo.TYPE_HDMI))
        assertEquals(InputKind.Tuner, inputKindOf(TvInputInfo.TYPE_TUNER))
        assertEquals(InputKind.Other, inputKindOf(TYPE_UNKNOWN))
        assertEquals("video-input-hdmi", InputKind.Hdmi.glyph)
        assertEquals("video-input-antenna", InputKind.Tuner.glyph)
        assertEquals("television", InputKind.Other.glyph)
    }

    @Test
    fun `the TV's input state maps to what the hero says`() {
        assertEquals(InputConnection.Connected, inputConnectionOf(TvInputManager.INPUT_STATE_CONNECTED))
        assertEquals(InputConnection.Standby, inputConnectionOf(TvInputManager.INPUT_STATE_CONNECTED_STANDBY))
        assertEquals(InputConnection.Disconnected, inputConnectionOf(TvInputManager.INPUT_STATE_DISCONNECTED))
    }

    @Test
    fun `a passthrough input is switched to by its channel, a tuner by its channels and then its app`() {
        val hdmi = TvInput("hw/hdmi1", "HDMI 1", InputKind.Hdmi, passthrough = true, packageName = "tv.input")
        val tuner = TvInput("tv/antenna", "Antenna", InputKind.Tuner, passthrough = false, packageName = "tv.tuner")

        assertEquals(listOf(InputTarget.Passthrough("hw/hdmi1")), inputTargetsOf(hdmi))
        assertEquals(
            listOf(InputTarget.Channels("tv/antenna"), InputTarget.App("tv.tuner")),
            inputTargetsOf(tuner),
        )
    }

    @Test
    fun `tuners come first, then the labels in order with numbers by value`() {
        val inputs = listOf(
            input("hdmi10", "HDMI 10"),
            input("hdmi2", "HDMI 2"),
            input("av", "AV"),
            input("tuner", "Anténa", InputKind.Tuner),
            input("hdmi1", "HDMI 1"),
        )

        val sorted = sortedInputs(inputs, Collator.getInstance(Locale.forLanguageTag("cs")))

        assertEquals(listOf("tuner", "av", "hdmi1", "hdmi2", "hdmi10"), sorted.map { it.id })
    }

    private fun input(id: String, label: String, kind: InputKind = InputKind.Hdmi) =
        TvInput(id, label, kind, passthrough = kind != InputKind.Tuner, packageName = "tv.input")

    private companion object {
        const val TYPE_UNKNOWN = 4242
    }
}
