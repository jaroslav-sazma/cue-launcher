package app.cue.conventions

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register

class LicenseAssetsConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) = with(target) {
        val licenseAssets = tasks.register<LicenseAssets>("licenseAssets") {
            texts.from(rootProject.file("LICENSE"), rootProject.file("NOTICE"), rootProject.fileTree("LICENSES"))
            output.set(layout.buildDirectory.dir("generated/licenseAssets"))
        }
        pluginManager.withPlugin("com.android.application") {
            extensions.configure<ApplicationAndroidComponentsExtension> {
                onVariants { variant ->
                    variant.sources.assets?.addGeneratedSourceDirectory(licenseAssets, LicenseAssets::output)
                }
            }
        }
    }
}
