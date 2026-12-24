package app.cue.launcher.system

import app.cue.launcher.data.layout.StoredPackage

data class ChangedSince(val sequence: Int, val packageNames: List<String>)

// changed is null in a fresh process: without a previous mark nothing can be said about what changed
// while it was not running, so everything stored is checked.
data class PackageCatchUp(val mark: Int, val changed: List<String>?)

fun packageCatchUp(previous: Int?, changedSince: (sequence: Int) -> ChangedSince?): PackageCatchUp {
    val changes = changedSince(previous ?: 0)
    return PackageCatchUp(
        mark = changes?.sequence ?: previous ?: 0,
        changed = previous?.let { changes?.packageNames.orEmpty() },
    )
}

// Read before the list it stamps, so it can only be older than the list, never newer. changes is
// the session's own count, moved only while it runs; what happened while it was not is told by the
// package sequence and the profiles alone. ownSwitches counts the switches of the reader, the one
// component of the launcher's own that the list shows.
data class AppListStamp<P>(val changes: Int, val ownSwitches: Int, val sequence: Int, val profiles: List<P>)

// The launcher switching its own components on and off moves the sequence too, so the sequence is
// not asked about the own package: the reader's switches are counted in ownSwitches, and the other
// components say nothing about the list. Cheapest first: the last two ask the system.
fun <P> AppListStamp<P>.isCurrent(
    changes: Int,
    ownSwitches: Int,
    changedSince: (sequence: Int) -> List<String>?,
    profiles: () -> List<P>,
    ownPackage: String,
): Boolean =
    this.changes == changes &&
        this.ownSwitches == ownSwitches &&
        changedSince(sequence).orEmpty().all { it == ownPackage } &&
        this.profiles == profiles()

// getChangedPackages only reports the launcher's own profile, so a work profile or a private space
// is checked in full every time.
fun packagesToCheck(stored: List<StoredPackage>, changed: List<String>?, ownSerial: Long): List<StoredPackage> {
    if (changed == null) return stored.distinct()
    val names = changed.toSet()
    return stored.distinct().filter { it.userSerial != ownSerial || it.packageName in names }
}
