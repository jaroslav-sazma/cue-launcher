package app.cue.launcher.data.tv

import androidx.datastore.core.DataStore
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@SingleIn(AppScope::class)
@Inject
class TvPairsRepository(
    private val dataStore: DataStore<TvPairsFile>,
    private val sealer: TvKeySealer,
) {

    val tvs: Flow<List<PairedTv>> = dataStore.data.map { it.tvs }.distinctUntilChanged()

    suspend fun current(): List<PairedTv> = tvs.first()

    suspend fun find(pairId: String): PairedTv? = current().firstOrNull { it.pairId == pairId }

    // A pairing again with a profile that dropped this phone takes the old entry's place.
    suspend fun add(tv: PairedTv) {
        dataStore.updateData { file ->
            val kept = file.tvs.filterNot { old ->
                old.pairId == tv.pairId ||
                    old.mark == TvSyncMark.FORGOTTEN && old.tvName == tv.tvName && old.profileName == tv.profileName
            }
            file.copy(tvs = kept + tv)
        }
    }

    suspend fun update(pairId: String, transform: (PairedTv) -> PairedTv): PairedTv? {
        var updated: PairedTv? = null
        dataStore.updateData { file ->
            file.copy(
                tvs = file.tvs.map { tv -> if (tv.pairId == pairId) transform(tv).also { updated = it } else tv },
            )
        }
        return updated
    }

    suspend fun remove(pairId: String) {
        val left = dataStore.updateData { file -> file.copy(tvs = file.tvs.filterNot { it.pairId == pairId }) }.tvs
        if (left.isEmpty()) withContext(Dispatchers.IO) { sealer.destroy() }
    }
}
