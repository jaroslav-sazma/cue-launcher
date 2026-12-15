package app.cue.launcher.system.ha

import android.app.Application
import android.util.Log
import app.cue.launcher.data.ha.HaConfigRepository
import app.cue.launcher.data.ha.HaIconAttributes
import app.cue.launcher.engine.ScenarioSource
import app.cue.launcher.engine.haGlyphEntities
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

@Serializable
internal data class HaStoredAttributes(val instance: String, val attributes: Map<String, HaIconAttributes>)

// The device class and icon attribute of each entity an icon is drawn for: configuration, not state,
// so the right glyph can be known before the first read lands, even in a fresh process. Only what a
// reader hands over as an icon's is kept, and an entity no scenario draws an icon for any more goes
// with the next write. Kept for the instance they were read from only: another instance, or none
// after a disconnect, starts empty and the file goes.
@SingleIn(AppScope::class)
class HaIconAttributeStore internal constructor(
    private val instance: Flow<String?>,
    private val load: suspend () -> HaStoredAttributes?,
    private val save: suspend (HaStoredAttributes?) -> Unit,

    // Every entity some scenario draws a Home Assistant icon for; null keeps all.
    private val inUse: suspend () -> Set<String>? = { null },
) {

    @Inject
    constructor(configs: HaConfigRepository, application: Application, scenarios: ScenarioSource) : this(
        instance = configs.iconInstance,
        load = { loadAttributes(application) },
        save = { saveAttributes(application, it) },
        inUse = { scenarios.observeScenarios().first().flatMapTo(mutableSetOf()) { haGlyphEntities(it.content) } },
    )

    private val mutex = Mutex()

    private val known = MutableStateFlow<HaStoredAttributes?>(null)

    private var loaded = false

    fun observe(entities: Set<String>): Flow<Map<String, HaIconAttributes>> {
        if (entities.isEmpty()) return flowOf(emptyMap())
        return flow {
            mutex.withLock { loadedFor(instance.first()) }
            emitAll(
                combine(instance, known) { instance, known ->
                    known?.takeIf { it.instance == instance }?.attributes?.filterKeys(entities::contains).orEmpty()
                },
            )
        }.distinctUntilChanged()
    }

    suspend fun stored(): Map<String, HaIconAttributes> = mutex.withLock {
        loadedFor(instance.first())?.attributes.orEmpty()
    }

    // Taken before a read goes out and handed back to remember with its answer.
    suspend fun instance(): String? = instance.first()

    // Written only when something changed, which after the first reading of an entity is rare. An
    // answer read under another instance than the one set up now is dropped: a late answer of the
    // old instance never lands under the new one's digest.
    suspend fun remember(readUnder: String?, read: Map<String, HaIconAttributes>) {
        if (readUnder == null || read.isEmpty()) return
        mutex.withLock {
            if (instance.first() != readUnder) return@withLock
            val before = loadedFor(readUnder)?.attributes.orEmpty()
            if (read.all { (entity, attributes) -> before[entity] == attributes }) return@withLock
            val used = inUse()
            val after = (before + read).filterKeys { used == null || it in used || it in read }
            persist(HaStoredAttributes(readUnder, after))
        }
    }

    suspend fun clear() = mutex.withLock {
        loaded = true
        persist(null)
    }

    private suspend fun loadedFor(current: String?): HaStoredAttributes? {
        if (!loaded) {
            known.value = load()
            loaded = true
        }
        val stored = known.value
        if (stored != null && stored.instance != current) persist(null)
        return known.value
    }

    // The file and what the readers see stay one: a cancelled caller cannot leave either behind.
    private suspend fun persist(stored: HaStoredAttributes?) {
        withContext(NonCancellable) {
            save(stored)
            known.value = stored
        }
    }

    internal companion object {

        const val FILE = "ha_icon_attributes.json"

        fun inMemory(): HaIconAttributeStore = HaIconAttributeStore(flowOf(IN_MEMORY), load = { null }, save = {})

        private const val IN_MEMORY = "memory"

        private const val TAG = "HaIcons"

        private val json = Json { ignoreUnknownKeys = true }

        // Beside the icon table and outside the backups for the same reason: Home Assistant's to give.
        suspend fun loadAttributes(application: Application): HaStoredAttributes? = withContext(Dispatchers.IO) {
            val file = File(application.noBackupFilesDir, FILE)
            if (!file.exists()) return@withContext null
            runCatching { json.decodeFromString(HaStoredAttributes.serializer(), file.readText()) }
                .onFailure { Log.w(TAG, "The icon attributes cannot be read (${it::class.java.simpleName})") }
                .getOrNull()
        }

        suspend fun saveAttributes(application: Application, stored: HaStoredAttributes?) =
            withContext(Dispatchers.IO) {
                val file = File(application.noBackupFilesDir, FILE)
                if (stored == null) {
                    file.delete()
                    return@withContext
                }
                val partial = File(file.path + ".tmp")
                try {
                    partial.writeText(json.encodeToString(HaStoredAttributes.serializer(), stored))
                    if (!partial.renameTo(file)) partial.delete()
                } catch (failure: IOException) {
                    Log.w(TAG, "The icon attributes cannot be stored", failure)
                }
            }
    }
}
