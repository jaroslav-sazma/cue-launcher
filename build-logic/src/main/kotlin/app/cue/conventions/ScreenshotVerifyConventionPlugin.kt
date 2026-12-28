package app.cue.conventions

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

class ScreenshotVerifyConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) = with(target) {
        val verify = tasks.register<VerifyScreenshots>("verifyDebugScreenshots") {
            group = "verification"
            description = "Fails on a screenshot whose colors differ from its reference beyond rounding."
            dependsOn(VALIDATE)
            results.set(layout.buildDirectory.dir("test-results/$VALIDATE"))
            imageRoot.set(rootDir)
            references.set(layout.projectDirectory.dir("src/screenshotTestDebug/reference"))
            channelTolerance.set(2)
            updateTask.set("updateDebugScreenshotTest")
        }
        // The plugin's task compares pixel by pixel, so its verdict is left to the check above, which
        // follows it however it was started; a run of it alone would otherwise pass on any mismatch.
        tasks.withType<Test>().matching { it.name == VALIDATE }.configureEach {
            ignoreFailures = true
            finalizedBy(verify)
        }
        pluginManager.withPlugin("com.android.application") {
            tasks.named("check") { dependsOn(verify) }
        }
    }

    private companion object {
        const val VALIDATE = "validateDebugScreenshotTest"
    }
}
