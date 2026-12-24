package app.cue.launcher.feature.drawer

import app.cue.launcher.feature.drawer.search.AppSearchIndex
import app.cue.launcher.feature.drawer.vault.Vault
import app.cue.launcher.system.AppListStamp
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class DrawerMemoryTest {

    private val stamp = CatalogStamp(
        AppListStamp(changes = 1, ownSwitches = 0, sequence = 40, profiles = emptyList()),
        hidden = 2,
    )

    private val memory = DrawerMemory().apply {
        catalog = DrawerCatalog(AppSearchIndex.EMPTY, Vault.EMPTY, stamp)
    }

    @Test
    fun `a catalog whose stamp is current is shown again`() {
        assertSame(memory.catalog, memory.catalogAt(hidden = 2) { it == stamp.apps })
    }

    @Test
    fun `a catalog older than the apps starts the drawer empty`() {
        assertSame(DrawerCatalog.EMPTY, memory.catalogAt(hidden = 2) { false })
    }

    @Test
    fun `an app hidden since starts the drawer empty without asking the system`() {
        assertSame(DrawerCatalog.EMPTY, memory.catalogAt(hidden = 3) { error("not asked") })
    }

    @Test
    fun `nothing remembered asks nothing`() {
        assertSame(DrawerCatalog.EMPTY, DrawerMemory().catalogAt(hidden = 0) { error("not asked") })
    }
}
