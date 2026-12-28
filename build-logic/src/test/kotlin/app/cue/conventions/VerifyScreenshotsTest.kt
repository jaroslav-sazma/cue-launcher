package app.cue.conventions

import org.gradle.api.GradleException
import org.gradle.kotlin.dsl.register
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class VerifyScreenshotsTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `a whole image off by the tolerance passes, even when the plugin reports a mismatch`() {
        image("references/tile.png", 0xFF101010)
        image("rendered.png", 0xFF12100E)
        results(failure = MISMATCH)

        assertDoesNotThrow { verify().verify() }
    }

    @ParameterizedTest
    @ValueSource(longs = [0xFC101010, 0xFF131010, 0xFF101310, 0xFF101013])
    fun `a single pixel over the tolerance in any channel fails`(color: Long) {
        image("references/tile.png", 0xFF101010)
        image("rendered.png", 0xFF101010) { setRGB(3, 2, color.toInt()) }
        results()

        val message = assertThrows<GradleException> { verify().verify() }.message.orEmpty()

        assertTrue("tile_dark: differing pixels: 1, by up to 3 of 255" in message, message)
        assertTrue("updateDebugScreenshotTest" in message, message)
    }

    @Test
    fun `another size fails`() {
        image("references/tile.png", 0xFF101010)
        image("rendered.png", 0xFF101010, height = 5)
        results(failure = MISMATCH)

        val message = assertThrows<GradleException> { verify().verify() }.message.orEmpty()

        assertTrue("8×5 instead of 8×4" in message, message)
    }

    @Test
    fun `a missing reference fails`() {
        image("rendered.png", 0xFF101010)
        results()

        val message = assertThrows<GradleException> { verify().verify() }.message.orEmpty()

        assertTrue("no reference image" in message, message)
    }

    @Test
    fun `a missing rendered image fails`() {
        image("references/tile.png", 0xFF101010)
        results()

        val message = assertThrows<GradleException> { verify().verify() }.message.orEmpty()

        assertTrue("no rendered image" in message, message)
    }

    @Test
    fun `any other failure than a mismatch fails, even with matching images`() {
        image("references/tile.png", 0xFF101010)
        image("rendered.png", 0xFF101010)
        results(failure = """<failure type="java.lang.AssertionError" message="Render failed"/>""")

        val message = assertThrows<GradleException> { verify().verify() }.message.orEmpty()

        assertTrue("tile_dark: Render failed" in message, message)
    }

    @Test
    fun `a reference no preview was rendered for fails`() {
        image("references/tile.png", 0xFF101010)
        image("references/gone.png", 0xFF101010)
        image("rendered.png", 0xFF101010)
        results()

        val message = assertThrows<GradleException> { verify().verify() }.message.orEmpty()

        assertTrue("gone.png: no preview was rendered" in message, message)
        assertFalse("tile" in message, message)
    }

    @Test
    fun `no result at all fails`() {
        assertThrows<GradleException> { verify().verify() }
    }

    private fun image(name: String, color: Long, height: Int = 4, draw: BufferedImage.() -> Unit = {}) {
        val image = BufferedImage(8, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) for (x in 0 until image.width) image.setRGB(x, y, color.toInt())
        ImageIO.write(image.apply(draw), "png", dir.resolve(name).apply { parentFile.mkdirs() })
    }

    private fun results(failure: String = "") {
        dir.resolve("results").apply { mkdirs() }.resolve("TEST-preview.xml").writeText(
            """
            <testsuite name="Preview Screenshot Test Engine">
                <testcase name="tile_dark" classname="TilePreviews">
                    <properties>
                        <property name="PreviewScreenshot.refImagePath" value="references/tile.png"/>
                        <property name="PreviewScreenshot.newImagePath" value="rendered.png"/>
                    </properties>
                    $failure
                </testcase>
            </testsuite>
            """.trimIndent(),
        )
    }

    private fun verify(): VerifyScreenshots {
        val project = ProjectBuilder.builder().withProjectDir(dir.resolve("project")).build()
        return project.tasks.register<VerifyScreenshots>("verifyDebugScreenshots") {
            results.set(dir.resolve("results"))
            imageRoot.set(dir)
            references.set(dir.resolve("references"))
            channelTolerance.set(2)
            updateTask.set("updateDebugScreenshotTest")
        }.get()
    }

    private companion object {
        const val MISMATCH =
            """<failure type="com.android.tools.screenshot.ImageComparisonAssertionError" message="Image does not match."/>"""
    }
}
