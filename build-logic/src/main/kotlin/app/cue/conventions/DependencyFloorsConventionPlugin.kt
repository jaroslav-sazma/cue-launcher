package app.cue.conventions

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import java.io.Serializable

data class DependencyFloor(val module: String, val version: String, val because: String) : Serializable

// A floor raises a dependency the app gets only through other libraries to its first fixed release.
// Each one is declared here once: the constraint comes from it, and so does the check that fails
// once the libraries ask for that release themselves, or no longer bring the module at all.
class DependencyFloors(private val dependencies: DependencyHandler) {
    internal val declared = mutableListOf<DependencyFloor>()

    fun floor(module: String, version: String, because: String) {
        declared += DependencyFloor(module, version, because)
        dependencies.constraints.add("implementation", "$module:$version") {
            version { require(version) }
            because(because)
        }
    }
}

class DependencyFloorsConventionPlugin : Plugin<Project> {

    override fun apply(target: Project) = with(target) {
        val floors = DependencyFloors(dependencies)
        extensions.add(DependencyFloors::class.java, "dependencyFloors", floors)
        pluginManager.withPlugin("com.android.application") {
            extensions.configure<ApplicationAndroidComponentsExtension> {
                onVariants(selector().withBuildType("release")) { variant ->
                    val name = variant.name.replaceFirstChar(Char::uppercaseChar)
                    tasks.register<VerifyDependencyFloors>("verify${name}DependencyFloors") {
                        group = "verification"
                        description = "Fails on a dependency floor the resolved graph no longer needs."
                        this.floors.set(provider { floors.declared.toList() })
                        graph.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent)
                        floorsFile.set(buildFile.relativeTo(rootDir).invariantSeparatorsPath)
                        report.set(layout.buildDirectory.file("reports/dependency-floors/${variant.name}.txt"))
                    }
                    tasks.named("check") { dependsOn("verify${name}DependencyFloors") }
                }
            }
        }
    }
}
