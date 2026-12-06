package app.cue.launcher.tv.apps

// The dock a profile starts with (03-IMPLEMENTACE.md §3.2): the services the household uses, in this
// order, as far as they are installed. The TV packages are those of the TCL probe; verify a new one
// with `pm list packages` on the TV.
val DEFAULT_DOCK: List<String> = listOf(
    "org.jellyfin.androidtv",
    "com.netflix.ninja",
    "com.skyshowtime.skyshowtime.google",
    "net.cme.voyo.cz.tvapp",
    "nl.streamgroup.skylinkcz",
    "com.google.android.youtube.tv",
    "com.disney.disneyplus",
)

fun defaultDock(installed: Set<String>): List<String> = DEFAULT_DOCK.filter { it in installed }

// The stored order, less what is no longer installed. The dropped entries are not written back on
// their own: an update removes the package and adds it again, and a read between the two must not
// cost the app its place. The next edit of the dock stores the list without them.
fun visibleDock(stored: List<String>, installed: Set<String>): List<String> =
    stored.filter { it in installed }.distinct()

fun List<String>.addedToDock(packageName: String): List<String> =
    if (packageName in this) this else this + packageName

fun List<String>.removedFromDock(packageName: String): List<String> = filterNot { it == packageName }

// One step left or right, swapping with the neighbour; at either end nothing moves.
fun List<String>.movedInDock(packageName: String, step: Int): List<String> {
    val from = indexOf(packageName)
    val to = from + step
    if (from < 0 || to !in indices) return this
    return toMutableList().apply {
        this[from] = this[to]
        this[to] = packageName
    }
}

// The moved app put at the index the move left it on, the others kept in their order; an app no
// longer in the list is not brought back.
fun List<String>.placedAt(packageName: String, index: Int): List<String> {
    if (packageName !in this) return this
    val rest = filterNot { it == packageName }
    return rest.toMutableList().apply { add(index.coerceIn(0, rest.size), packageName) }
}

// Move mode (01-UX-CHOVANI.md §5.5) shows an edited copy of the order: OK stores it, Back or leaving
// the screen drops it, which leaves the stored order as it was.
data class DockMove(val packageName: String, val current: List<String>) {
    val position: Int get() = current.indexOf(packageName)

    fun by(step: Int): DockMove = copy(current = current.movedInDock(packageName, step))

    // The dock changed under the move: what left it drops out, what came back joins at the end, and
    // the move ends when the moved app itself is gone.
    fun over(visible: List<String>): DockMove? = when (packageName) {
        !in visible -> null
        else -> copy(current = current.filter { it in visible } + (visible - current.toSet()))
    }
}

// The item that takes a removed one's place: whatever now stands at its index, clamped to the row,
// or nothing when the row is left empty (01-UX-CHOVANI.md §8).
fun neighbourAfterRemoval(keys: List<String>, removed: String): String? {
    val index = keys.indexOf(removed)
    val rest = keys.filterNot { it == removed }
    if (rest.isEmpty()) return null
    return rest[index.coerceIn(0, rest.lastIndex)]
}
