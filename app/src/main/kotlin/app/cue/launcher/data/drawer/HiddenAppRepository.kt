package app.cue.launcher.data.drawer

import app.cue.launcher.data.layout.ComponentRef
import app.cue.launcher.data.layout.StoredPackage
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicInteger

@SingleIn(AppScope::class)
@Inject
class HiddenAppRepository(private val dao: HiddenAppDao) {

    private val writes = AtomicInteger()

    // Moves with every write, so a list kept from earlier can tell it may show an app hidden since.
    val revision: Int get() = writes.get()

    fun observeHidden(): Flow<Set<ComponentRef>> =
        dao.observeHidden().map { rows -> rows.mapTo(mutableSetOf(), HiddenAppEntity::toComponentRef) }

    suspend fun setHidden(component: ComponentRef, hidden: Boolean): Unit = bumping {
        if (hidden) {
            dao.insert(component.toHiddenAppEntity())
        } else {
            dao.delete(component.packageName, component.className, component.userSerial)
        }
    }

    suspend fun hidden(): Set<ComponentRef> =
        dao.hidden().mapTo(mutableSetOf(), HiddenAppEntity::toComponentRef)

    suspend fun replaceAll(hidden: Collection<ComponentRef>): Unit = bumping {
        dao.replaceAll(hidden.map(ComponentRef::toHiddenAppEntity))
    }

    suspend fun removePackage(packageName: String, userSerial: Long): Int =
        dao.deleteByPackage(packageName, userSerial).also(::written)

    suspend fun storedProfiles(): List<Long> = dao.profiles()

    suspend fun storedPackages(): List<StoredPackage> = dao.packages()

    suspend fun removeProfile(userSerial: Long): Int = dao.deleteByProfile(userSerial).also(::written)

    private fun written(rows: Int) {
        if (rows > 0) writes.incrementAndGet()
    }

    // A caller cancelled after Room committed the write still has to move the revision.
    private inline fun <T> bumping(write: () -> T): T =
        try {
            write()
        } finally {
            writes.incrementAndGet()
        }
}
