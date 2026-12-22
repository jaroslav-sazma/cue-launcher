package app.cue.launcher.feature.drawer

import android.os.UserHandle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import app.cue.launcher.feature.drawer.search.AppSearchIndex
import app.cue.launcher.feature.drawer.search.ContactSearchIndex
import app.cue.launcher.feature.drawer.vault.Vault
import app.cue.launcher.system.AppListStamp
import app.cue.launcher.system.StampedApps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

internal class DrawerCatalog(val index: AppSearchIndex, val vault: Vault, val stamp: CatalogStamp? = null) {
    companion object {
        val EMPTY = DrawerCatalog(AppSearchIndex.EMPTY, Vault.EMPTY)
    }
}

// Each part read before the data it stamps.
internal data class CatalogStamp(val apps: AppListStamp<UserHandle>, val hidden: Int)

// Every read emits the list twice, the second time with English labels to search by. Where the
// system speaks English those add nothing, and the second copy would build the catalog over again.
// Filtered here and not at the source: DeviceInventory waits for exactly two emissions.
internal fun Flow<StampedApps>.withoutRepeats(): Flow<StampedApps> =
    distinctUntilChanged { old, new -> old.stamp == new.stamp && old.apps == new.apps }

// The last catalogs the drawer built, so the next opening shows them on its first frame while its
// own collection refreshes them. Plain values, not a flow: nothing is followed while the drawer is
// closed.
@Stable
class DrawerMemory internal constructor() {
    internal var catalog: DrawerCatalog = DrawerCatalog.EMPTY
    internal var contacts: ContactSearchIndex = ContactSearchIndex.EMPTY

    // A catalog older than a change of the apps, the profiles or the hidden ones could show an app
    // that is gone, so the drawer starts empty instead. Best effort: the system's package sequence
    // covers only the launcher's own profile, so an app removed in another profile, or a profile
    // paused, while home was stopped could show for a moment until the drawer's own query lands.
    internal fun catalogAt(hidden: Int, isCurrent: (AppListStamp<UserHandle>) -> Boolean): DrawerCatalog {
        val stamp = catalog.stamp ?: return DrawerCatalog.EMPTY
        return if (stamp.hidden == hidden && isCurrent(stamp.apps)) catalog else DrawerCatalog.EMPTY
    }
}

@Composable
fun rememberDrawerMemory(contactsOn: Boolean): DrawerMemory {
    val memory = remember { DrawerMemory() }
    LaunchedEffect(memory, contactsOn) {
        if (!contactsOn) memory.contacts = ContactSearchIndex.EMPTY
    }
    return memory
}
