package app.cue.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.w3c.dom.Element
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

// Layoutlib rounds colors by one step differently on Linux and on macOS, on about a fifth of an
// image, while a changed typeface moves half a percent of it. The screenshot plugin's own threshold
// counts differing pixels, so it cannot tell the two apart; the size of the difference can.
@UntrackedTask(because = "the images it compares are named only in the results it reads")
abstract class VerifyScreenshots : DefaultTask() {

    @get:Internal
    abstract val results: DirectoryProperty

    @get:Internal
    abstract val imageRoot: DirectoryProperty

    @get:Internal
    abstract val references: DirectoryProperty

    @get:Input
    abstract val channelTolerance: Property<Int>

    @get:Input
    abstract val updateTask: Property<String>

    @TaskAction
    fun verify() {
        val reports = results.get().asFile.listFiles { file -> file.extension == "xml" }.orEmpty().sorted()
        val cases = reports.flatMap(::testCases)
        if (cases.isEmpty()) {
            throw GradleException("No screenshot was rendered: ${results.get().asFile} holds no result.")
        }
        val compared = cases.mapNotNull { it.file("refImagePath") }.toSet()
        val unused = references.get().asFile.walk().filter { it.extension == "png" && it !in compared }.sorted()
        val problems = cases.mapNotNull { case -> problemOf(case)?.let { "  ${case.getAttribute("name")}: $it" } } +
            unused.map { "  ${it.name}: no preview was rendered for this reference; delete it if the preview is gone" }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The screenshots do not match their references:\n" +
                    problems.joinToString("\n") +
                    "\nIf the change of the look is intended, run ./gradlew ${updateTask.get()} and check the new " +
                    "images before committing them.",
            )
        }
        logger.lifecycle("${cases.size} screenshots match their references.")
    }

    private fun testCases(report: File): List<Element> =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(report).documentElement.elements("testcase")

    private fun problemOf(case: Element): String? {
        val broken = (case.elements("failure") + case.elements("error"))
            .firstOrNull { !it.getAttribute("type").endsWith(".ImageComparisonAssertionError") }
        if (broken != null) return broken.getAttribute("message").lineSequence().first().ifBlank { "failed to render" }
        val reference = case.image("refImagePath") ?: return "no reference image"
        val rendered = case.image("newImagePath") ?: return "no rendered image"
        return difference(reference, rendered)
    }

    private fun Element.file(property: String): File? =
        elements("property").firstOrNull { it.getAttribute("name") == "PreviewScreenshot.$property" }
            ?.let { imageRoot.get().asFile.resolve(it.getAttribute("value")) }

    private fun Element.image(property: String): BufferedImage? =
        file(property)?.takeIf(File::isFile)?.let(ImageIO::read)

    private fun difference(reference: BufferedImage, rendered: BufferedImage): String? {
        if (reference.width != rendered.width || reference.height != rendered.height) {
            return "${rendered.width}×${rendered.height} instead of ${reference.width}×${reference.height}"
        }
        val differences = reference.pixels().asSequence().zip(rendered.pixels().asSequence(), ::channelDifference)
            .filter { it > channelTolerance.get() }
            .toList()
        if (differences.isEmpty()) return null
        return "differing pixels: ${differences.size}, by up to ${differences.max()} of 255"
    }

    private fun BufferedImage.pixels(): IntArray = getRGB(0, 0, width, height, null, 0, width)

    private fun channelDifference(one: Int, other: Int): Int =
        CHANNEL_SHIFTS.maxOf { abs((one ushr it and CHANNEL_MASK) - (other ushr it and CHANNEL_MASK)) }

    private companion object {
        val CHANNEL_SHIFTS = listOf(24, 16, 8, 0)
        const val CHANNEL_MASK = 0xFF
    }
}

private fun Element.elements(tag: String): List<Element> {
    val nodes = getElementsByTagName(tag)
    return (0 until nodes.length).map { nodes.item(it) as Element }
}
