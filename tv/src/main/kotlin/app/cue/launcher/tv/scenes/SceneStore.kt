package app.cue.launcher.tv.scenes

import app.cue.launcher.data.scenario.MAX_SCENE_DOCUMENT_CHARS
import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.ScenarioDefect
import app.cue.launcher.data.scenario.SCENE_TOO_LARGE
import app.cue.launcher.data.scenario.SceneDocumentRead
import app.cue.launcher.data.scenario.readSceneDocument
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// What an insert came to: the scene stored, or why the document was turned down.
sealed interface SceneInsert {
    data class Stored(val scene: Scene) : SceneInsert

    data class Refused(val defects: List<ScenarioDefect>) : SceneInsert
}

// The profile's scenes, each kept as the document it came in, one scenario per file, so what is
// stored is exactly what the format describes and reads back through its one reader. Like every app
// file it is kept per Android user, which gives each TV profile its own scenes.
@SingleIn(AppScope::class)
@Inject
class SceneStore(private val files: SceneFiles) {

    private val changes = MutableStateFlow(0)
    private val writes = Mutex()

    // Read again for every collector and after every change made here; a file written from outside,
    // as adb does, is picked up by the next collection, which the screen's next start begins. The
    // read waits for a write, whose partial file it would otherwise sweep away.
    val scenes: Flow<List<Scene>> = changes.map { writes.withLock { files.read() } }.flowOn(Dispatchers.IO)

    suspend fun insert(document: String): SceneInsert = writes.withLock {
        val outcome = withContext(Dispatchers.IO) { files.insert(document) }
        if (outcome is SceneInsert.Stored) changes.update { it + 1 }
        outcome
    }

    suspend fun delete(id: String): Boolean = writes.withLock {
        val deleted = withContext(Dispatchers.IO) { files.delete(id) }
        if (deleted) changes.update { it + 1 }
        deleted
    }

    fun check(document: String): SceneInsert = files.check(document)

    suspend fun documents(): List<SceneDocument> = writes.withLock { withContext(Dispatchers.IO) { files.documents() } }

    // The whole set at once, as a phone sends it; checked by the caller (SceneFiles.check).
    suspend fun replaceAll(scenes: List<SceneDocument>) = writes.withLock {
        try {
            withContext(Dispatchers.IO) { files.replaceAll(scenes) }
        } finally {
            changes.update { it + 1 }
        }
    }
}

// A stored scene with the document it came in.
class SceneDocument(val scene: Scene, val text: String)

// The files behind SceneStore, apart from Android so the JVM tests reach them; warn says which file
// was skipped and why.
class SceneFiles(private val dir: File, private val warn: (String) -> Unit = {}) {

    // Name order, so a duplicate id is settled the same way on every read: the first file keeps it.
    // A partial file left by a write that never finished is swept away.
    fun read(): List<Scene> = documents().map(SceneDocument::scene)

    fun documents(): List<SceneDocument> {
        dir.listFiles { file -> file.name.endsWith(PARTIAL_SUFFIX) }.orEmpty().forEach(File::delete)
        val seen = HashSet<String>()
        return files().mapNotNull { (file, document) ->
            when {
                document == null -> null
                seen.add(document.scene.id) -> document
                else -> null.also {
                    warn("Skipped ${file.name}: the id ${document.scene.id} is taken by an earlier file")
                }
            }
        }
    }

    fun insert(document: String): SceneInsert = check(document).also { checked ->
        if (checked is SceneInsert.Stored) write(checked.scene, document)
    }

    // What insert would come to, without storing anything.
    fun check(document: String): SceneInsert {
        val read = sceneOf(document)
        return when (read) {
            is SceneRead.Refused -> SceneInsert.Refused(read.defects)
            is SceneRead.One -> SceneInsert.Stored(read.scene)
        }
    }

    // Each scene is written before any other is removed, so a write cut short leaves more scenes
    // than either set, never fewer.
    fun replaceAll(scenes: List<SceneDocument>) {
        val kept = scenes.map { write(it.scene, it.text) }.toSet()
        files().filter { (file, _) -> file !in kept }.forEach { (file, _) -> file.delete() }
    }

    private fun write(scene: Scene, document: String): File {
        dir.mkdirs()
        val target = File(dir, fileNameOf(scene.id))
        val partial = File(dir, target.name + PARTIAL_SUFFIX)
        partial.writeText(document)
        if (!partial.renameTo(target)) {
            partial.delete()
            throw IOException("The scene ${scene.id} could not be stored")
        }
        files().filter { (file, other) -> other?.scene?.id == scene.id && file != target }.forEach { it.first.delete() }
        return target
    }

    fun delete(id: String): Boolean =
        files().filter { (_, document) -> document?.scene?.id == id }.map { (file, _) -> file.delete() }.any { it }

    private fun files(): List<Pair<File, SceneDocument?>> = dir.listFiles { file -> file.name.endsWith(JSON_SUFFIX) }
        .orEmpty()
        .sortedBy { it.name }
        .map { file -> file to readFile(file) }

    // A file that cannot be read, or holds no single valid scene, is as good as none.
    private fun readFile(file: File): SceneDocument? {
        val (read, text) = try {
            when {
                file.length() > MAX_SCENE_DOCUMENT_CHARS -> SceneRead.Refused(listOf(SCENE_TOO_LARGE)) to null
                else -> file.readText().let { sceneOf(it) to it }
            }
        } catch (failure: IOException) {
            SceneRead.Refused(listOf(ScenarioDefect.Malformed.Unreadable(failure.message))) to null
        }
        return when (read) {
            is SceneRead.One -> SceneDocument(read.scene, checkNotNull(text))
            is SceneRead.Refused -> {
                warn("Skipped ${file.name}: ${read.defects.joinToString()}")
                null
            }
        }
    }
}

private sealed interface SceneRead {
    data class One(val scene: Scene) : SceneRead

    data class Refused(val defects: List<ScenarioDefect>) : SceneRead
}

private fun sceneOf(document: String): SceneRead = when (val read = readSceneDocument(document)) {
    is SceneDocumentRead.One -> SceneRead.One(read.scene)
    is SceneDocumentRead.Refused -> SceneRead.Refused(read.defects)
}

// The id may hold anything; its digest gives a file name that is safe and stable.
private fun fileNameOf(id: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(id.encodeToByteArray())
    return SCENE_FILE_PREFIX + digest.take(NAME_BYTES).joinToString("") { "%02x".format(it) } + JSON_SUFFIX
}


const val SCENES_DIR = "scenes"
const val SCENES_LOG_TAG = "CueTvScenes"
private const val SCENE_FILE_PREFIX = "scene-"
private const val JSON_SUFFIX = ".json"
private const val PARTIAL_SUFFIX = ".partial"
private const val NAME_BYTES = 8
