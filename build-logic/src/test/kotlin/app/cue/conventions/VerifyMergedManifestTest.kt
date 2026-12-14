package app.cue.conventions

import org.gradle.api.GradleException
import org.gradle.kotlin.dsl.register
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class VerifyMergedManifestTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `a forbidden component fails the check`() {
        val failure = assertThrows<GradleException> { verify(manifestWith(SEED), forbidden = setOf(SEED)).verify() }

        assertTrue(SEED in failure.message.orEmpty())
    }

    @Test
    fun `a manifest without the forbidden component passes`() {
        assertDoesNotThrow { verify(manifestWith(OTHER), forbidden = setOf(SEED)).verify() }
    }

    private fun manifestWith(receiver: String): File = dir.resolve("AndroidManifest.xml").apply {
        writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="app.cue.launcher">
                <application>
                    <receiver android:name="$receiver" android:exported="true"
                        android:permission="android.permission.DUMP" />
                </application>
            </manifest>
            """.trimIndent(),
        )
    }

    private fun verify(manifest: File, forbidden: Set<String>): VerifyMergedManifest {
        val project = ProjectBuilder.builder().withProjectDir(dir.resolve("project")).build()
        return project.tasks.register<VerifyMergedManifest>("verifyReleaseMergedManifest") {
            this.manifest.set(manifest)
            ownPrefix.set("app.cue.launcher.")
            allowedProviders.set(emptySet())
            allowedInitializers.set(emptySet())
            allowedExported.set(emptySet())
            checkComponents.set(true)
            this.forbidden.set(forbidden)
            allowlistFile.set("watch/build.gradle.kts")
            report.set(dir.resolve("report.txt"))
        }.get()
    }

    private companion object {
        const val SEED = "app.cue.launcher.watch.BenchmarkSeedReceiver"
        const val OTHER = "app.cue.launcher.watch.SomeReceiver"
    }
}
