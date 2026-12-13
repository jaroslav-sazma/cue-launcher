package app.cue.conventions.watchface

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.awt.Font
import java.awt.font.FontRenderContext
import java.io.File
import kotlin.math.sin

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

    @ParameterizedTest
    @ValueSource(strings = ["00:00", "08:15", "11:08", "21:47", "23:59"])
    fun `exactly one image is chosen per position and the hours keep two digits`(time: String) {
        val (hour, minute) = time.split(':').map(String::toDouble)
        val evaluator = ExpressionEvaluator(mapOf("[HOUR_0_23]" to hour, "[MINUTE]" to minute))
        val shown = Expressions.digits(design.digits, "fill", Sources.LIVE).map { slot ->
            slot.filter { evaluator.evaluate(it.expression) != 0.0 }.map { it.value }.single()
        }

        assertEquals(time.replace(":", ""), shown.joinToString(""))
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 7, 42, 100, 1000, 9999, 12345, 100000, 123456, 999999])
    fun `the icon sits its gap left of the number at any width`(value: Int) {
        val x = ExpressionEvaluator(mapOf("[STEP_COUNT]" to value.toDouble()))
            .evaluate(Expressions.iconX(118.0, "[STEP_COUNT]", 6.0, 21.0))

        assertEquals(118 - Expressions.textWidth(value.toString()) - 6 - 21, x, 1e-6)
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

    @ParameterizedTest
    @ValueSource(doubles = [-90.0, -35.0, -2.0, 0.0, 12.5, 35.0, 62.0, 90.0])
    fun `the accelerometer reading turns back into degrees`(degrees: Double) {
        val angle = ExpressionEvaluator(mapOf("[ACCELEROMETER_ANGLE_Y]" to reading(degrees)))
            .evaluate(Tilt.degrees("[ACCELEROMETER_ANGLE_Y]"))

        assertEquals(degrees, angle, 1e-9)
    }

    @Test
    fun `a reading beyond gravity stays a right angle`() {
        val scale = Tilt.G_SCALE ?: return
        val angle = ExpressionEvaluator(mapOf("[ACCELEROMETER_ANGLE_X]" to scale + 3))
            .evaluate(Tilt.degrees("[ACCELEROMETER_ANGLE_X]"))

        assertEquals(90.0, angle, 1e-9)
    }

    @Test
    fun `the tilt is still at the neutral angle and inside the dead zone, and stops at full tilt`() {
        fun tx(degrees: Double) = ExpressionEvaluator(mapOf("[ACCELEROMETER_ANGLE_X]" to reading(degrees))).evaluate(Tilt.tx)
        val neutral = Tilt.NEUTRAL_X

        assertEquals(0.0, tx(neutral), 1e-12)
        assertEquals(0.0, tx(neutral + Tilt.DEAD_ZONE / 2), 1e-12)
        assertEquals(Tilt.SIGN_X.toDouble(), tx(neutral + Tilt.FULL_TILT), 1e-9)
        assertEquals(Tilt.SIGN_X.toDouble(), tx(neutral + 2 * Tilt.FULL_TILT))
        assertEquals((Tilt.FULL_TILT / 2 - Tilt.DEAD_ZONE) / (Tilt.FULL_TILT - Tilt.DEAD_ZONE), tx(neutral + Tilt.FULL_TILT / 2) * Tilt.SIGN_X, 1e-9)
    }

    @Test
    fun `the tilt leaves the dead zone without a jump`() {
        fun ty(degrees: Double) = ExpressionEvaluator(mapOf("[ACCELEROMETER_ANGLE_Y]" to reading(degrees))).evaluate(Tilt.ty)
        val edge = Tilt.NEUTRAL_Y - Tilt.DEAD_ZONE

        assertEquals(0.0, ty(edge), 1e-12)
        assertEquals(0.1 / (Tilt.FULL_TILT - Tilt.DEAD_ZONE), ty(edge - 0.1) * -Tilt.SIGN_Y, 1e-9)
        assertEquals(-Tilt.SIGN_Y.toDouble(), ty(Tilt.NEUTRAL_Y - Tilt.FULL_TILT), 1e-9)
        assertEquals(Tilt.SIGN_Y.toDouble(), ty(Tilt.NEUTRAL_Y + Tilt.FULL_TILT), 1e-9)
    }

    companion object {
        fun reading(degrees: Double) = Tilt.G_SCALE?.let { it * sin(Math.toRadians(degrees)) } ?: degrees

        val DESIGN: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { it.resolve("watchface/design") }
            .first { it.resolve("scene.json").isFile }
    }
}
