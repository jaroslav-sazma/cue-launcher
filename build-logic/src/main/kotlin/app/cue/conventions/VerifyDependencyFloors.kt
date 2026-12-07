package app.cue.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

// The resolved version cannot tell whether a floor still matters, as it is the floor's own release
// for as long as the floor wins. What decides is the highest version the libraries request without
// it: once that reaches the floor, the floor changes nothing and is only left to be forgotten.
abstract class VerifyDependencyFloors : DefaultTask() {

    @get:Input
    abstract val floors: ListProperty<DependencyFloor>

    @get:Input
    abstract val graph: Property<ResolvedComponentResult>

    @get:Input
    abstract val floorsFile: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val components = reachable(graph.get())
        val findings = floors.get().map { floor -> floor to pointless(floor, components) }
        val stale = findings.mapNotNull { (floor, reason) -> reason?.let { "${floor.module} ${floor.version}: $it" } }
        if (stale.isNotEmpty()) {
            throw GradleException(
                "A dependency floor in ${floorsFile.get()} no longer does anything:\n" +
                    stale.joinToString("\n") { "  $it" } +
                    "\nRemove the floor, and what the documentation says about it.",
            )
        }
        report.get().asFile.writeText(
            findings.joinToString("\n") { (floor, _) -> "${floor.module} ${floor.version} (${floor.because})" },
        )
    }

    private fun pointless(floor: DependencyFloor, components: Collection<ResolvedComponentResult>): String? {
        val component = components.firstOrNull { it.module() == floor.module }
            ?: return "no library brings it any more"
        val requests = component.dependents
            .filterNot { it.isConstraint }
            .mapNotNull { dependent ->
                val version = (dependent.requested as? ModuleComponentSelector)?.version ?: return@mapNotNull null
                version.numbers()?.let { Triple(dependent.from.id.displayName, version, it) }
            }
        val highest = requests.maxWithOrNull { a, b -> compare(a.third, b.third) } ?: return null
        val floorNumbers = floor.version.numbers() ?: return null
        return if (compare(highest.third, floorNumbers) >= 0) "${highest.first} asks for ${highest.second} itself" else null
    }

    private fun reachable(root: ResolvedComponentResult): Collection<ResolvedComponentResult> {
        val seen = linkedMapOf(root.id to root)
        val queue = ArrayDeque(listOf(root))
        while (queue.isNotEmpty()) {
            queue.removeFirst().dependencies.filterIsInstance<ResolvedDependencyResult>()
                .map { it.selected }
                .filter { seen.putIfAbsent(it.id, it) == null }
                .forEach(queue::addLast)
        }
        return seen.values
    }

    private fun ResolvedComponentResult.module(): String? =
        (id as? ModuleComponentIdentifier)?.let { "${it.group}:${it.module}" }

    // Only the leading numbers count: Guava's -android and -jre are one release line. A range or a
    // dynamic version yields null and leaves the floor standing.
    private fun String.numbers(): List<Int>? =
        substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }

    private fun compare(a: List<Int>, b: List<Int>): Int =
        (0 until maxOf(a.size, b.size)).map { (a.getOrNull(it) ?: 0).compareTo(b.getOrNull(it) ?: 0) }
            .firstOrNull { it != 0 } ?: 0
}
