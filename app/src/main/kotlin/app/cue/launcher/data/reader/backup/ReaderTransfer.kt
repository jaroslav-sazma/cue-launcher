package app.cue.launcher.data.reader.backup

import app.cue.launcher.data.reader.ReaderConfig
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.UUID

// The backup's sources and tabs cross between the two processes as a file, not over the binder: at
// the caps they are several megabytes, past what one transaction carries. The sender writes it under
// a random name in the app's own no-backup directory and passes only the name; the receiver takes
// nothing but such a bare name, reads the file and deletes it. Both processes run as the app's uid,
// so no other app can read it.
// Contract: the receiver takes the file by renaming it before it reads, and the sender that gave up
// waiting withdraws it by deleting the name. Only one of the two succeeds, so the sender knows
// whether the receiver has it.
object ReaderTransfer {

    // Far above the caps' few megabytes.
    const val MAX_BYTES = 16L * 1024 * 1024

    private const val TAKEN = ".taken"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val NAME = Regex("""[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.json""")

    fun encode(config: ReaderConfig): String = json.encodeToString(ReaderConfig.serializer(), config)

    fun decode(text: String): ReaderConfig? = try {
        json.decodeFromString(ReaderConfig.serializer(), text)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun write(dir: File, config: ReaderConfig): String {
        dir.mkdirs()
        val name = "${UUID.randomUUID()}.json"
        File(dir, name).writeText(encode(config))
        return name
    }

    // Read once: the file is gone afterwards, whether it read or not.
    fun take(dir: File, name: String?): ReaderConfig? {
        val file = name?.takeIf(NAME::matches)?.let { File(dir, it) }
        val taken = file?.let { File(dir, it.name + TAKEN).takeIf(it::renameTo) } ?: return null
        return try {
            if (taken.length() > MAX_BYTES) null else decode(taken.readText())
        } catch (_: IOException) {
            null
        } finally {
            taken.delete()
        }
    }

    // True when the receiver never took the file, and now never will.
    fun withdraw(dir: File, name: String): Boolean = NAME.matches(name) && File(dir, name).delete()

    fun delete(dir: File, name: String) {
        if (!NAME.matches(name)) return
        File(dir, name).delete()
        File(dir, name + TAKEN).delete()
    }

    // What an earlier call left behind, a sender that gave up waiting or a process that died midway,
    // a taken file among it. Only what is older than any call's wait: a reader that answers late may
    // still be reading the file it took.
    fun clean(dir: File, now: Long = System.currentTimeMillis()) {
        dir.listFiles()?.forEach { if (now - it.lastModified() > LEFTOVER_MILLIS) it.delete() }
    }

    private const val LEFTOVER_MILLIS = 60_000L
}
