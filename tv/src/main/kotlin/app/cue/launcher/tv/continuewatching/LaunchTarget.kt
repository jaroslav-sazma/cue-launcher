package app.cue.launcher.tv.continuewatching

internal sealed interface LaunchTarget {
    data class DeepLink(val intentUri: String) : LaunchTarget

    data class App(val packageName: String) : LaunchTarget
}

// The deep link resumes the title itself; the service's own launch intent is the fallback for a link
// that does not parse or that no activity answers (03-IMPLEMENTACE.md §3.1).
internal fun launchTargetsOf(item: ContinueItem): List<LaunchTarget> = listOfNotNull(
    item.intentUri?.takeIf { it.isNotBlank() }?.let(LaunchTarget::DeepLink),
    LaunchTarget.App(item.packageName),
)

internal inline fun launchFirst(targets: List<LaunchTarget>, start: (LaunchTarget) -> Boolean): Boolean =
    targets.any { start(it) }
