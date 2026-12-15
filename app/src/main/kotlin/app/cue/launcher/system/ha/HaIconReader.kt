package app.cue.launcher.system.ha

import android.app.Application
import android.util.Log
import app.cue.launcher.data.ha.HaConfigRepository
import app.cue.launcher.data.ha.HaIconTable
import app.cue.launcher.engine.WallClock
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

// Home Assistant's default icons, kept on disk. They are read only while a tile on screen, or a card
// the watch asks states for, has a Home Assistant icon nobody chose, and again only for a domain the
// table was not read for or once a handshake of this instance announces another version. A failed
// read waits before the next, unless a handshake has come through since — a token put right, a
// network back.
@SingleIn(AppScope::class)
class HaIconReader internal constructor(
    private val instance: Flow<String?>,
    private val handshakes: StateFlow<HaHandshake?>,
    private val fetch: suspend (Set<String>) -> HaIconTable?,
    private val load: suspend () -> HaIconTable?,
    private val save: suspend (HaIconTable) -> Unit,
    private val clock: WallClock,
) {

    @Inject
    constructor(
        configs: HaConfigRepository,
        version: HaInstanceVersion,
        gateway: HaGateway,
        application: Application,
        clock: WallClock,
    ) : this(
        instance = configs.iconInstance,
        handshakes = version.seen,
        fetch = gateway::icons,
        load = { loadTable(application) },
        save = { saveTable(application, it) },
        clock = clock,
    )

    private val mutex = Mutex()

    private var table: HaIconTable? = null

    private var loaded = false

    private var failure: Failure? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(domains: Set<String>): Flow<HaIconTable?> {
        if (domains.isEmpty()) return flowOf(null)
        return combine(instance.distinctUntilChanged(), handshakes, ::Pair)
            .transformLatest { (instance, handshake) ->
                if (instance == null) {
                    emit(null)
                    return@transformLatest
                }
                val known = mutex.withLock { loadedTable() }?.takeIf { it.instance == instance }
                emit(known)
                if (known == null || known.isOutdated(handshake.versionOf(instance)) || !known.covers(domains)) {
                    refreshed(instance, handshake, domains)?.let { emit(it) }
                }
            }
            .distinctUntilChanged()
    }

    // For a request that cannot wait, as the watch's: the table as it is, or as read within budget.
    // Another reading under way is not waited for, and a read the budget cuts off counts as failed,
    // so the next request does not start it again.
    suspend fun tableWithin(domains: Set<String>, budget: Long): HaIconTable? {
        val instance = domains.takeIf { it.isNotEmpty() }?.let { instance.first() } ?: return null
        val handshake = handshakes.value
        return if (!mutex.tryLock()) {
            table?.takeIf { it.instance == instance }
        } else {
            try {
                val known = loadedTable()?.takeIf { it.instance == instance }
                refresh(instance, handshake, domains, budget) ?: known
            } finally {
                mutex.unlock()
            }
        }
    }

    // The table as it is on disk, for a step that must not reach Home Assistant, as a push to the watch.
    suspend fun stored(): HaIconTable? {
        val current = instance.first() ?: return null
        return mutex.withLock { loadedTable() }?.takeIf { it.instance == current }
    }

    private suspend fun loadedTable(): HaIconTable? {
        if (!loaded) {
            table = load()
            loaded = true
        }
        return table
    }

    private suspend fun refreshed(instance: String, handshake: HaHandshake?, domains: Set<String>): HaIconTable? =
        mutex.withLock { refresh(instance, handshake, domains, budget = null) }

    // A table still current for the version only lacks domains, and keeps the ones it has.
    private suspend fun refresh(
        instance: String,
        handshake: HaHandshake?,
        domains: Set<String>,
        budget: Long?,
    ): HaIconTable? {
        val current = table?.takeIf { it.instance == instance && !it.isOutdated(handshake.versionOf(instance)) }
        return when {
            current != null && current.covers(domains) -> current
            failure?.holds(instance, handshake, clock.nowMillis()) == true -> null
            else -> fetched(instance, handshake, current, domains - current?.asked.orEmpty(), budget)
        }
    }

    private suspend fun fetched(
        instance: String,
        handshake: HaHandshake?,
        current: HaIconTable?,
        missing: Set<String>,
        budget: Long?,
    ): HaIconTable? {
        val now = clock.nowMillis()
        val read = if (budget == null) Read(fetch(missing)) else withTimeoutOrNull(budget) { Read(fetch(missing)) }
        val fetched = read?.table?.takeIf { it.instance == instance }
        failure = when {
            fetched != null -> null
            read == null -> Failure(instance, handshake?.count, now, CUT_OFF_RETRY_MILLIS)
            else -> Failure(instance, handshake?.count, now, RETRY_MILLIS)
        }
        return fetched?.let { current?.with(it) ?: it }?.also {
            table = it
            save(it)
        }
    }

    private class Read(val table: HaIconTable?)

    private data class Failure(val instance: String, val handshake: Int?, val at: Long, val retry: Long) {

        fun holds(instance: String, handshake: HaHandshake?, now: Long): Boolean =
            instance == this.instance && handshake?.count == this.handshake && now - at in 0 until retry
    }

    private companion object {

        const val RETRY_MILLIS = 15 * 60_000L

        // A read cut off may only have been slow, so it is tried again sooner than a failed one.
        const val CUT_OFF_RETRY_MILLIS = 60_000L

        const val FILE = "ha_icons.json"

        const val TAG = "HaIcons"

        val json = Json { ignoreUnknownKeys = true }

        // Outside the backups: it is Home Assistant's to give, and a restored copy would only be
        // read again.
        suspend fun loadTable(application: Application): HaIconTable? = withContext(Dispatchers.IO) {
            val file = File(application.noBackupFilesDir, FILE)
            if (!file.exists()) return@withContext null
            runCatching { json.decodeFromString(HaIconTable.serializer(), file.readText()) }
                .onFailure { Log.w(TAG, "The icon table cannot be read (${it::class.java.simpleName})") }
                .getOrNull()
        }

        suspend fun saveTable(application: Application, table: HaIconTable) = withContext(Dispatchers.IO) {
            val file = File(application.noBackupFilesDir, FILE)
            val partial = File(file.path + ".tmp")
            try {
                partial.writeText(json.encodeToString(HaIconTable.serializer(), table))
                if (!partial.renameTo(file)) partial.delete()
            } catch (failure: IOException) {
                Log.w(TAG, "The icon table cannot be stored", failure)
            }
        }
    }
}

// The version a handshake of another instance announced says nothing about this one.
private fun HaHandshake?.versionOf(instance: String): String? = this?.takeIf { it.instance == instance }?.version
