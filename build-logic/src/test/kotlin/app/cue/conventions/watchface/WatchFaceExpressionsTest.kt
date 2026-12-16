package app.cue.conventions.watchface

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.awt.Font
import java.awt.font.FontRenderContext
import java.io.File

class WatchFaceExpressionsTest {

    private val design = WatchFaceDesign.load(DESIGN)

    @Test
    fun `the digits stand in two fixed columns whatever the time`() {
        val positions = Expressions.digits(design.digits, "fill", Sources.LIVE)

        assertEquals(listOf("h0", "h1", "m0", "m1"), positions.map { it.first().slot })
        positions.forEach { slot -> assertEquals(1, slot.map { it.x to it.y }.distinct().size) { slot.first().slot } }
        assertEquals(222 - 173.499 / 2 - 4, positions[0].first().x, 1e-9)
        assertEquals(362 - 173.499 / 2 - 4, positions[1].first().x, 1e-9)
        assertEquals(positions[0].first().x, positions[2].first().x)
        assertEquals(positions[1].first().x, positions[3].first().x)
        assertEquals(195 - 204.139, positions[0].first().y, 1e-9)
        assertEquals(456 - 204.139, positions[2].first().y, 1e-9)
        assertEquals(182, positions[0].first().width)
    }

    @Test
    fun `the shadow digits are wider by their blur but centred on the same columns`() {
        val fill = Expressions.digits(design.digits, "fill", Sources.LIVE)[0].first()
        val shadow = Expressions.digits(design.digits, "shadow", Sources.LIVE)[0].first()

        assertEquals(218, shadow.width)
        assertEquals(fill.x + fill.width / 2.0, shadow.x + shadow.width / 2.0, 0.5)
    }

    @Test
    fun `exactly one image is chosen per position at every minute, and the hours keep two digits`() {
        val positions = Expressions.digits(design.digits, "fill", Sources.LIVE)

        (0 until 24 * 60).forEach { time ->
            val evaluator = ExpressionEvaluator(mapOf("[HOUR_0_23]" to (time / 60).toDouble(), "[MINUTE]" to (time % 60).toDouble()))
            val shown = positions.map { slot ->
                slot.filter { evaluator.evaluate(it.expression) != 0.0 }.map { it.value }.single()
            }

            assertEquals("%02d%02d".format(time / 60, time % 60), shown.joinToString(""))
        }
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 7, 42, 100, 1000, 9999, 12345, 100000, 123456, 999999])
    fun `the icon sits its gap left of the number at any width`(value: Int) {
        val x = ExpressionEvaluator(mapOf("[STEP_COUNT]" to value.toDouble()))
            .evaluate(Expressions.iconX(118.0, "[STEP_COUNT]", 6, 6.0, 21.0))

        assertEquals(118 - Expressions.textWidth(value.toString()) - 6 - 21, x, 1e-6)
    }

    @Test
    fun `a readout's width is exact for every number of up to its digits`() {
        WatchFaceXml.READOUT_DIGITS.values.toSet().forEach { digits ->
            val samples = (0 until 1000) + listOf(1000, 9999, 10000, 99999, 100000, 999999)
            samples.filter { it.toString().length <= digits }.forEach { value ->
                val width = ExpressionEvaluator(mapOf("[SOURCE]" to value.toDouble()))
                    .evaluate(Expressions.numberWidth("[SOURCE]", digits))

                assertEquals(Expressions.textWidth(value.toString()), width, 1e-6) { "$value in $digits digits" }
            }
        }
    }

    @Test
    fun `the advance table is the font's`() {
        val font = Font.createFont(Font.TRUETYPE_FONT, DESIGN.resolve("fonts/cuesans_text25.ttf")).deriveFont(25f)
        val context = FontRenderContext(null, true, true)

        Expressions.TEXT25.forEach { (char, advance) ->
            val measured = font.createGlyphVector(context, char.toString()).getGlyphMetrics(0).advance
            assertEquals(advance, measured.toDouble(), 0.01) { "advance of $char" }
        }
    }

    companion object {
        val DESIGN: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { it.resolve("watchface/design") }
            .first { it.resolve("scene.json").isFile }
    }
}
