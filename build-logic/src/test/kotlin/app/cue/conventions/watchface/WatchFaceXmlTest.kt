package app.cue.conventions.watchface

import app.cue.conventions.watchface.WatchFaceExpressionsTest.Companion.DESIGN
import app.cue.conventions.watchface.WatchFaceExpressionsTest.Companion.reading
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

class WatchFaceXmlTest {

    private val design = WatchFaceDesign.load(DESIGN)
    private val live = WatchFaceXml(design, Sources.LIVE)
    private val document = parse(live.render())

    @Test
    fun `every image the face draws is in the design`() {
        val images = GenerateWatchFace.IMAGE_DIRECTORIES
            .flatMap { DESIGN.resolve(it).listFiles().orEmpty().toList() }
            .map { it.nameWithoutExtension }
            .toSet()

        assertEquals(emptySet<String>(), live.resources - images)
        assertTrue(live.resources.containsAll(setOf("plate_r10", "plate_r0", "plate_rm10")))
    }

    @Test
    fun `every rotation switch offers the three rotations, and every turned group follows the setting`() {
        val switches = document.all("Condition").filter { condition ->
            condition.children("Expressions").single().children("Expression").any { "CONFIGURATION.rotation" in it.textContent }
        }
        val turns = document.all("Transform").filter { it.getAttribute("target") == "angle" }

        assertTrue(switches.isNotEmpty())
        switches.forEach { assertEquals(3, it.children("Compare").size) }
        assertTrue(turns.size >= 4) { "only ${turns.size} turned groups" }
        design.rotations.forEach { rotation ->
            val evaluator = ExpressionEvaluator(mapOf("[CONFIGURATION.rotation]" to rotation.id.toDouble()))
            turns.forEach { assertEquals(rotation.angle.toDouble(), evaluator.evaluate(it.getAttribute("value"))) }
        }
        val angles = document.all("Group").mapNotNull { it.getAttribute("angle").ifEmpty { null } }.toSet()
        assertTrue(design.rotations.map { it.angle.toString() }.containsAll(angles)) { "$angles" }
    }

    @Test
    fun `the temperature names Fahrenheit only, and exactly one branch holds`() {
        val conditions = document.all("Condition").filter { condition ->
            condition.children("Expressions").single().children("Expression")
                .any { it.getAttribute("name") == "temperature_fahrenheit" }
        }

        assertEquals(design.depths.size + 1, conditions.size)
        conditions.forEach { condition ->
            val expressions = condition.children("Expressions").single().children("Expression")
            fun shown(available: Double, unit: Double): String {
                val evaluator = ExpressionEvaluator(
                    mapOf("[WEATHER.IS_AVAILABLE]" to available, "[WEATHER.TEMPERATURE_UNIT]" to unit),
                )
                val holding = expressions.filter { evaluator.evaluate(it.textContent) != 0.0 }.map { it.getAttribute("name") }
                assertTrue(holding.size <= 1) { "$holding" }
                val branch = holding.singleOrNull()
                    ?.let { name -> condition.children("Compare").single { it.getAttribute("expression") == name } }
                    ?: condition.children("Default").single()
                return branch.all("Font").single().textContent.trim()
            }

            assertEquals("%d°", shown(available = 1.0, unit = 1.0))
            assertEquals("%d°F", shown(available = 1.0, unit = 2.0))
            assertEquals("--°", shown(available = 0.0, unit = 2.0))
        }
    }

    @Test
    fun `the second hand jumps without an animation`() {
        val seconds = document.all("SecondHand")

        assertTrue(seconds.isNotEmpty())
        seconds.forEach { assertTrue(it.all("Tick").isEmpty() && it.all("Sweep").isEmpty()) }
    }

    @Test
    fun `the rotation never becomes a nested configuration`() {
        val nested = document.all("ListConfiguration")
            .filter { it.parentNode.nodeName != "UserConfigurations" }
            .map { it.getAttribute("id") }
            .toSet()

        assertEquals(setOf("depth"), nested)
    }

    @Test
    fun `the glare shows only while the depth is on`() {
        val options = document.all("ListConfiguration").single { it.parentNode.nodeName != "UserConfigurations" }
            .children("ListOption")
            .associate { option -> option.getAttribute("id") to option.all("Image").map { it.getAttribute("resource") } }

        assertEquals(design.depths.map { it.id }.toSet(), options.keys)
        design.depths.forEach { depth -> assertEquals(depth.k > 0, "glare" in options.getValue(depth.id)) }
    }

    @Test
    fun `only a depth above Off tilts, and Off never reads the accelerometer`() {
        val trees = depthTrees()

        design.depths.forEach { depth ->
            val tree = trees.getValue(depth.id)
            assertEquals(depth.k > 0, tree.all("Gyro").isNotEmpty()) { depth.key }
            assertEquals(depth.k > 0, "ACCELEROMETER" in tree.textContent + attributes(tree)) { depth.key }
        }
    }

    @Test
    fun `at full tilt the layers move by the design's amounts`() {
        val medium = design.depths.single { it.key == "medium" }
        val tree = depthTrees().getValue(medium.id)
        val fullTilt = ExpressionEvaluator(
            mapOf(
                "[ACCELEROMETER_ANGLE_X]" to reading(Tilt.NEUTRAL_X + Tilt.SIGN_X * Tilt.FULL_TILT),
                "[ACCELEROMETER_ANGLE_Y]" to reading(Tilt.NEUTRAL_Y),
            ),
        )
        fun gyro(group: String) = tree.all("Group").first { it.getAttribute("name") == group }
            .children("Gyro").single()

        assertEquals(12.0, fullTilt.evaluate(gyro("dial").getAttribute("x")), 1e-9)
        assertEquals(0.0, fullTilt.evaluate(gyro("dial").getAttribute("y")), 1e-9)
        assertEquals(4.5, fullTilt.evaluate(gyro("ring").getAttribute("x")), 1e-9)
        assertEquals(4.5, fullTilt.evaluate(gyro("hands").getAttribute("x")), 1e-9)
        val glare = tree.all("PartImage").single { it.children("Image").single().getAttribute("resource") == "glare" }
        assertEquals(-180.0, fullTilt.evaluate(glare.children("Gyro").single().getAttribute("x")), 1e-9)
        val glint = tree.all("PartImage").first { "plate_edge_glint" in it.children("Image").single().getAttribute("resource") }
        assertEquals("", glint.getAttribute("alpha"))
        assertEquals((0.44 - 0.22 * 1.5) * 255, fullTilt.evaluate(glint.children("Gyro").single().getAttribute("alpha")), 1e-9)
    }

    @Test
    fun `ambient mode has no second hand, no motion and no glass`() {
        val ambient = document.all("Group").single { it.getAttribute("name") == "ambient" }
        val resources = ambient.all("Image").map { it.getAttribute("resource") } +
            ambient.all("MinuteHand").map { it.getAttribute("resource") }

        assertTrue(ambient.all("SecondHand").isEmpty())
        assertTrue(ambient.all("Gyro").isEmpty())
        assertFalse((ambient.textContent + attributes(ambient)).contains("ACCELEROMETER"))
        assertFalse(attributes(ambient).contains("MILLISECOND"))
        assertTrue(resources.none { it.startsWith("ring_") || it == "glare" || it.startsWith("dial_") }) { "$resources" }
    }

    @Test
    fun `the verify face stands still at the renders' time`() {
        val verify = parse(WatchFaceXml(design, Sources.VERIFY).render())
        val hands = verify.all("Group").first { it.getAttribute("name") == "frozen_hour" }
            .children("PartImage")
            .associate { it.children("Image").single().getAttribute("resource") to it.getAttribute("angle").toDouble() }

        assertTrue(verify.all("AnalogClock").isEmpty())
        assertEquals(FrozenTime(10, 10, 48).hourAngle, hands.getValue("hour"), 1e-3)
        assertEquals(64.8, hands.getValue("minute"), 1e-3)
        assertEquals(288.0, hands.getValue("second"), 1e-3)
        assertFalse(verify.documentElement.textContent.contains("[HOUR_0_23]"))
        val weekdays = verify.all("Expressions")
            .map { it.children("Expression") }
            .first { expressions -> expressions.any { it.getAttribute("name") == "weekday_2" } }
        val shown = weekdays.single { ExpressionEvaluator().evaluate(it.textContent) != 0.0 }
        assertEquals("weekday_2", shown.getAttribute("name"))
    }

    private fun depthTrees(): Map<String, Element> =
        document.all("ListConfiguration").single { it.parentNode.nodeName != "UserConfigurations" }
            .children("ListOption")
            .associate { it.getAttribute("id") to it }

    private fun attributes(element: Element): String =
        element.all("*").joinToString(" ") { child ->
            (0 until child.attributes.length).joinToString(" ") { child.attributes.item(it).nodeValue }
        }

    private fun parse(xml: String): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())

    private fun Document.all(tag: String) = documentElement.all(tag)

    private fun Element.all(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.children(tag: String): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { it.tagName == tag }
    }
}
