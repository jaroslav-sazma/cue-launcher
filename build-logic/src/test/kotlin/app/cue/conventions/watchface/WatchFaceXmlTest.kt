package app.cue.conventions.watchface

import app.cue.conventions.watchface.WatchFaceExpressionsTest.Companion.DESIGN
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.hypot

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
    fun `the weather shows its icon and temperature, or the missing ones without data`() {
        val readouts = Mode.entries.map { mode ->
            document.all("Group").single { it.getAttribute("name") == "readouts_${mode.name.lowercase()}" }
        }

        readouts.forEach { group ->
            val weather = group.children("Condition").first()
            fun shown(available: Double, condition: Double = 6.0, day: Double = 1.0, unit: Double = 1.0): List<String> {
                val evaluator = ExpressionEvaluator(
                    mapOf(
                        "[WEATHER.IS_AVAILABLE]" to available,
                        "[WEATHER.CONDITION]" to condition,
                        "[WEATHER.IS_DAY]" to day,
                        "[WEATHER.TEMPERATURE_UNIT]" to unit,
                    ),
                )
                return visible(weather, evaluator).map { leaf ->
                    if (leaf.tagName == "Image") leaf.getAttribute("resource") else leaf.textContent.trim()
                }
            }

            assertEquals(listOf("w_rain", "%d°"), shown(available = 1.0))
            assertEquals(listOf("w_rain", "%d°F"), shown(available = 1.0, unit = 2.0))
            assertEquals(listOf("w_clear_day", "%d°"), shown(available = 1.0, condition = 1.0))
            assertEquals(listOf("w_clear_night", "%d°"), shown(available = 1.0, condition = 1.0, day = 0.0))
            assertEquals(listOf("w_unknown", "%d°"), shown(available = 1.0, condition = 0.0))
            assertEquals(listOf("w_unknown", "--°"), shown(available = 0.0, unit = 2.0))
        }
    }

    @Test
    fun `no expression negates or chains, as the watch's runtime may not take it`() {
        val expressions = document.all("Expression").map { it.textContent } +
            document.all("Transform").map { it.getAttribute("value") } +
            document.all("Parameter").map { it.getAttribute("expression") }

        expressions.forEach { expression ->
            assertFalse(Regex("!(?!=)").containsMatchIn(expression)) { expression }
            assertFalse("&&" in expression || "||" in expression) { expression }
        }
    }

    @Test
    fun `the second hand jumps without an animation`() {
        val seconds = document.all("SecondHand")

        assertTrue(seconds.isNotEmpty())
        seconds.forEach { assertTrue(it.all("Tick").isEmpty() && it.all("Sweep").isEmpty()) }
    }

    @Test
    fun `the rotation is read in the scene, never a configuration of its own there`() {
        val inScene = document.all("ListConfiguration").filter { it.parentNode.nodeName != "UserConfigurations" }

        assertEquals(emptyList<Element>(), inScene)
    }

    @Test
    fun `the edge shade turns black at the display's edge and leaves the readouts clear`() {
        val gradient = document.all("RadialGradient").single()
        val colors = gradient.getAttribute("colors").split(' ')
        val positions = gradient.getAttribute("positions").split(' ').map(String::toDouble)

        val radius = gradient.getAttribute("radius").toDouble()
        val center = design.size / 2.0
        val corners = design.info.texts.values.flatMap { listOf(it.x to it.y, it.right to it.y + it.h, it.x to it.y + it.h, it.right to it.y) } +
            design.info.icons.values.flatMap { listOf(it.x to it.y, it.x + it.w to it.y + it.h, it.x to it.y + it.h, it.x + it.w to it.y) }
        val readouts = corners.maxOf { (x, y) -> hypot(x - center, y - center) }

        assertEquals(colors.size, positions.size)
        assertEquals(design.size / 2.0, radius)
        assertEquals("#FF000000", colors.last())
        assertEquals(1.0, positions.last())
        positions.zipWithNext().forEach { (a, b) -> assertEquals(positions[1], b - a, 1e-3) }
        colors.zip(positions).filter { (_, position) -> position * radius <= readouts }
            .forEach { (color, position) -> assertEquals("#00", color.take(3)) { "at r ${position * radius}" } }
        val lastClear = positions[colors.indexOfFirst { !it.startsWith("#00") } - 1] * radius
        assertTrue(lastClear >= readouts) { "the shade fades in from r $lastClear, inside the readouts' r $readouts" }
    }

    @Test
    fun `ambient mode has no second hand and no glass`() {
        val ambient = document.all("Group").single { it.getAttribute("name") == "ambient" }
        val resources = ambient.all("Image").map { it.getAttribute("resource") } +
            ambient.all("MinuteHand").map { it.getAttribute("resource") }

        assertTrue(ambient.all("SecondHand").isEmpty())
        assertTrue(ambient.all("RadialGradient").isEmpty())
        assertFalse(attributes(ambient).contains("MILLISECOND"))
        assertTrue(resources.none { it.startsWith("ring_") || it.startsWith("dial_") }) { "$resources" }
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

    // The images and texts the runtime draws: in each Condition the first Compare that holds, or its
    // Default.
    private fun visible(element: Element, evaluator: ExpressionEvaluator): List<Element> = when (element.tagName) {
        "Image", "Font" -> listOf(element)
        "Condition" -> {
            val expressions = element.children("Expressions").single().children("Expression")
                .associate { it.getAttribute("name") to it.textContent }
            val branch = element.children("Compare")
                .firstOrNull { evaluator.evaluate(expressions.getValue(it.getAttribute("expression"))) != 0.0 }
                ?: element.children("Default").singleOrNull()
            branch?.let { visible(it, evaluator) }.orEmpty()
        }
        else -> element.children("*").flatMap { visible(it, evaluator) }
    }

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
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { tag == "*" || it.tagName == tag }
    }
}
