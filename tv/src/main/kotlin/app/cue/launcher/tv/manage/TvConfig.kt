package app.cue.launcher.tv.manage

import app.cue.launcher.engine.WallClock
import app.cue.launcher.tv.scenes.ManualChoice
import app.cue.launcher.tv.scenes.SceneDocument
import app.cue.launcher.tv.scenes.SceneInsert
import app.cue.launcher.tv.scenes.SceneStore
import app.cue.launcher.tv.scenes.hasManual
import app.cue.launcher.tv.scenes.manualExpiry
import app.cue.launcher.tv.settings.ManualScene
import app.cue.launcher.tv.settings.SealedSecret
import app.cue.launcher.tv.settings.TvSettings
import app.cue.launcher.tv.settings.TvSettingsRepository
import app.cue.launcher.tv.settings.newsKeyStatusOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.security.MessageDigest

// What follows a change of the News key or country: the refresh the settings page would start.
interface NewsFollowUp {
    // Before a write that changes the key or the country, so the screen's catch-up does not race it.
    fun hold()

    fun keyStored()

    fun keyRemoved()

    fun countryChanged()
}

sealed interface PutOutcome {
    data class Applied(val version: Long) : PutOutcome

    data class Conflict(val version: Long) : PutOutcome

    data class Invalid(val problems: List<ConfigProblem>) : PutOutcome

    data object KeyFailed : PutOutcome

    data object StorageFailed : PutOutcome
}

sealed interface ActivateOutcome {
    data object Done : ActivateOutcome

    data object UnknownScene : ActivateOutcome

    data object NotSwitchable : ActivateOutcome
}

class ConfigSnapshot(val version: Long, val config: JsonObject)

// The profile's configuration as a phone edits it. The TV is the source of truth: a write names the
// version it read, and one made over anything changed since — from another phone or on the TV — is
// refused whole. Scenes go through the import's validator exactly as a file would.
class TvConfig(
    private val settings: TvSettingsRepository,
    private val scenes: SceneStore,
    private val clock: WallClock,
    private val news: NewsFollowUp,
    private val seal: (String) -> SealedSecret?,
    private val open: (SealedSecret) -> String?,
) {

    private val writes = Mutex()

    suspend fun snapshot(): ConfigSnapshot {
        val current = settings.current()
        val documents = scenes.documents().mapNotNull { parseDocument(it.text) }
        val status = withContext(Dispatchers.IO) { newsKeyStatusOf(current.newsKey, current.newsKeyRejected, open) }
        return ConfigSnapshot(current.configVersion, ConfigCodec.encode(current, documents, status))
    }

    suspend fun sceneDigest(): Pair<Int, String> {
        val documents = scenes.documents().sortedBy { it.scene.id }
        val digest = MessageDigest.getInstance("SHA-256")
        documents.forEach { digest.update(it.text.encodeToByteArray()) }
        return documents.size to digest.digest().copyOf(DIGEST_BYTES).toHexString()
    }

    suspend fun put(ifVersion: Long, body: JsonObject): PutOutcome = writes.withLock {
        // Every problem at once, the scenes' among them, so one answer says all that is wrong.
        val (config, problems) = ConfigCodec.decode(body)
        val checked = checkScenes((body["scenes"] as? JsonArray).orEmpty().map { it as? JsonObject })
        val taken = checked.filterIsInstance<CheckedScene.Taken>()
        val documents = taken.map { it.document }
        val all = problems + checked.filterIsInstance<CheckedScene.Refused>().map { it.problem } +
            listOfNotNull(duplicateId(taken))
        if (config == null || all.isNotEmpty()) return@withLock PutOutcome.Invalid(all)

        val before = settings.current()
        if (before.configVersion != ifVersion) return@withLock PutOutcome.Conflict(before.configVersion)
        val sealed = config.setKey?.let { key ->
            if (before.newsKey?.let { withContext(Dispatchers.IO) { open(it) } } == key) {
                before.newsKey
            } else {
                withContext(Dispatchers.IO) { seal(key) } ?: return@withLock PutOutcome.KeyFailed
            }
        }
        apply(ifVersion, config, sealed, documents.map { it.scene.id }.toSet(), before)?.let { return@withLock it }
        try {
            scenes.replaceAll(documents)
        } catch (_: IOException) {
            return@withLock PutOutcome.StorageFailed
        }
        PutOutcome.Applied(ifVersion + 1)
    }

    // The settings first, in one transaction that checks the version once more; then the scenes. A
    // scene write that fails after it leaves the version moved on, so the phone reads what is there.
    @Suppress("ReturnCount")
    private suspend fun apply(
        ifVersion: Long,
        config: EditableConfig,
        sealed: SealedSecret?,
        sceneIds: Set<String>,
        before: TvSettings,
    ): PutOutcome? {
        val change = NewsChange.of(before, config, sealed)
        if (change.removed || change.stored || change.country) news.hold()
        val written = try {
            settings.commitConfig(ifVersion) { current -> edited(current, config, sealed, sceneIds) }
        } catch (_: IOException) {
            return PutOutcome.StorageFailed
        } ?: return PutOutcome.Conflict(settings.current().configVersion)
        when {
            change.removed -> news.keyRemoved()
            change.stored -> news.keyStored()
            change.country && written.newsKey != null && !written.newsKeyRejected -> news.countryChanged()
        }
        return null
    }

    private fun edited(
        current: TvSettings,
        config: EditableConfig,
        sealed: SealedSecret?,
        sceneIds: Set<String>,
    ): TvSettings {
        val keyed = when {
            config.removeKey -> current.copy(newsKey = null, newsKeyRejected = false, newsCountries = null)
            sealed != null && sealed != current.newsKey ->
                current.copy(newsKey = sealed, newsKeyRejected = false, newsCountries = null)
            sealed != null -> current.copy(newsKeyRejected = false)
            else -> current
        }
        val genreChanged = config.genre != current.newsGenre
        return keyed.copy(
            dock = config.dock ?: current.dock,
            accent = config.accent,
            inputsRow = config.inputsRow,
            newsGenre = config.genre,
            newsFilter = if (genreChanged) null else current.newsFilter,
            newsCountry = config.country,
            manualScene = current.manualScene?.takeIf { it.sceneId in sceneIds },
        )
    }

    suspend fun activate(sceneId: String, choice: ManualChoice): ActivateOutcome {
        val scene = scenes.documents().firstOrNull { it.scene.id == sceneId }?.scene
        return when {
            scene == null -> ActivateOutcome.UnknownScene
            !scene.hasManual -> ActivateOutcome.NotSwitchable
            else -> {
                val now = clock.nowMillis()
                val until = manualExpiry(choice, now, clock.zone())
                settings.setManualScene(ManualScene(scene.id, since = now, until = until))
                ActivateOutcome.Done
            }
        }
    }

    suspend fun switchOff() {
        settings.current().manualScene?.let { settings.clearManualScene(it.sceneId) }
    }

    // A member that is no object at all is the codec's to report.
    private suspend fun checkScenes(documents: List<JsonObject?>): List<CheckedScene> =
        withContext(Dispatchers.Default) {
            documents.mapIndexedNotNull { index, document ->
                val text = document?.toString() ?: return@mapIndexedNotNull null
                when (val checked = scenes.check(text)) {
                    is SceneInsert.Stored -> CheckedScene.Taken(index, SceneDocument(checked.scene, text))
                    is SceneInsert.Refused -> CheckedScene.Refused(
                        ConfigProblem("scenes[$index]", checked.defects.joinToString("; ")),
                    )
                }
            }
        }

    private fun duplicateId(taken: List<CheckedScene.Taken>): ConfigProblem? {
        val seen = HashSet<String>()
        return taken.firstOrNull { !seen.add(it.document.scene.id) }
            ?.let { ConfigProblem("scenes[${it.index}]", "the id ${it.document.scene.id} is taken") }
    }

    private class NewsChange(val stored: Boolean, val removed: Boolean, val country: Boolean) {
        companion object {
            fun of(before: TvSettings, config: EditableConfig, sealed: SealedSecret?) = NewsChange(
                // The stored key sent again is no new key, unless the API had turned it down.
                stored = sealed != null && (sealed != before.newsKey || before.newsKeyRejected),
                removed = config.removeKey && before.newsKey != null,
                country = config.country != before.newsCountry,
            )
        }
    }

    private sealed interface CheckedScene {
        class Taken(val index: Int, val document: SceneDocument) : CheckedScene

        class Refused(val problem: ConfigProblem) : CheckedScene
    }

    private companion object {
        const val DIGEST_BYTES = 8
    }
}

private fun parseDocument(text: String): JsonElement? = try {
    Json.parseToJsonElement(text)
} catch (_: SerializationException) {
    null
}

// The manual activation's end in the protocol's words.
fun manualChoiceOf(wire: String): ManualChoice? = when (wire) {
    "one-hour" -> ManualChoice.OneHour
    "three-hours" -> ManualChoice.ThreeHours
    "until-midnight" -> ManualChoice.UntilMidnight
    "until-off" -> ManualChoice.UntilOff
    else -> null
}
