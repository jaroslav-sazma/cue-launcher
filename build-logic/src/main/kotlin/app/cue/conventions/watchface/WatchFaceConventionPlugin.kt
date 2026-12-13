package app.cue.conventions.watchface

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register

class WatchFaceConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) = with(target) {
        val design = layout.projectDirectory.dir("design")
        fun generator(name: String, kind: FaceKind) = tasks.register<GenerateWatchFace>(name) {
            this.design.set(design)
            designFiles.from(design.asFileTree.matching { include(GenerateWatchFace.INPUTS) })
            this.kind.set(kind)
            output.set(layout.buildDirectory.dir("generated/watchFace/$name"))
        }
        val verify = generator("generateVerifyWatchFace", FaceKind.VERIFY)
        val live = generator("generateWatchFace", FaceKind.LIVE)
        pluginManager.withPlugin("com.android.application") {
            extensions.configure<ApplicationAndroidComponentsExtension> {
                onVariants { variant ->
                    val task = if (variant.buildType == VERIFY_BUILD_TYPE) verify else live
                    variant.sources.res?.addGeneratedSourceDirectory(task, GenerateWatchFace::output)
                }
            }
        }
    }

    companion object {
        const val VERIFY_BUILD_TYPE = "verify"
    }
}
