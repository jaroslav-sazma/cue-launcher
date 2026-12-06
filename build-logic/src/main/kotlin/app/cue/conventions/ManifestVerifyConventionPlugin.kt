package app.cue.conventions

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.register

// The allowlist lives in each app's build script, which the failure names.
abstract class MergedManifestAllowlist {
    abstract val allowedProviders: SetProperty<String>
    abstract val allowedInitializers: SetProperty<String>
    abstract val allowedExported: SetProperty<String>

    // Off: providers and startup initializers only. On: also every boot receiver not declared
    // disabled and every component exported without a permission outside allowedExported.
    abstract val checkComponents: Property<Boolean>
}

class ManifestVerifyConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) = with(target) {
        val allowlist = extensions.create<MergedManifestAllowlist>("mergedManifest").apply {
            allowedProviders.convention(emptySet())
            allowedInitializers.convention(emptySet())
            allowedExported.convention(emptySet())
            checkComponents.convention(false)
        }
        pluginManager.withPlugin("com.android.application") {
            extensions.configure<ApplicationAndroidComponentsExtension> {
                onVariants(selector().withBuildType("debug")) { variant ->
                    val name = variant.name.replaceFirstChar(Char::uppercaseChar)
                    val components = allowlist.checkComponents.get()
                    tasks.register<VerifyMergedManifest>("verify${name}MergedManifest") {
                        group = "verification"
                        description = if (components) {
                            "Fails on a startup initializer, an enabled boot receiver or an open export."
                        } else {
                            "Fails on a provider or startup initializer outside the allowlist."
                        }
                        manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                        ownPrefix.set("app.cue.launcher.")
                        allowedProviders.set(allowlist.allowedProviders)
                        allowedInitializers.set(allowlist.allowedInitializers)
                        allowedExported.set(allowlist.allowedExported)
                        checkComponents.set(components)
                        allowlistFile.set(buildFile.relativeTo(rootDir).invariantSeparatorsPath)
                        report.set(layout.buildDirectory.file("reports/manifest/${variant.name}-startup.txt"))
                    }
                }
            }
            tasks.named("check") { dependsOn("verifyDebugMergedManifest") }
        }
    }
}
