package app.cue.launcher.data.tv

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.InputStream
import java.io.OutputStream

@Serializable
data class TvSealedKey(val iv: String, val data: String)

// What the last contact left behind, apart from edits still waiting: a conflict or a refusal stays
// on show until the user edits again, so it is not lost to the next quiet pull.
@Serializable
enum class TvSyncMark { SYNCED, CONFLICT, REFUSED, FORGOTTEN }

// One TV profile this phone is paired with, and the phone's copy of its configuration: base is what
// the TV last said, at baseVersion; draft is what the user made of it here and has not reached the TV
// yet. The pair key and a News key waiting to go are sealed under the Keystore; the News key is wiped
// once the TV took it.
@Serializable
data class PairedTv(
    val pairId: String,
    val key: TvSealedKey,
    val host: String,
    val port: Int,
    val tvName: String,
    val profileName: String,
    val kid: Boolean = false,
    val pairedAt: Long = 0,
    val state: String? = null,
    val baseVersion: Long? = null,
    val base: String? = null,
    val draft: String? = null,
    val newsKey: TvSealedKey? = null,
    val removeKey: Boolean = false,
    val mark: TvSyncMark = TvSyncMark.SYNCED,
    val lastContact: Long? = null,
) {
    val hasPending: Boolean get() = draft != null || newsKey != null || removeKey

    val stateOrNull: TvState? get() = state?.let(::parseObject)?.let(TvStateCodec::decode)

    val baseConfig: TvConfig? get() = base?.let(::parseObject)?.let(TvConfigCodec::decode)

    // What the editor shows: the user's edits over what the TV last said.
    val config: TvConfig? get() = draft?.let(::parseObject)?.let(TvConfigCodec::decode) ?: baseConfig

    val chip: TvChip
        get() = when {
            mark == TvSyncMark.FORGOTTEN -> TvChip.FORGOTTEN
            hasPending || base == null -> TvChip.PENDING
            mark == TvSyncMark.CONFLICT -> TvChip.CONFLICT
            mark == TvSyncMark.REFUSED -> TvChip.REFUSED
            else -> TvChip.SYNCED
        }
}

enum class TvChip { SYNCED, PENDING, CONFLICT, REFUSED, FORGOTTEN }

@Serializable
data class TvPairsFile(val tvs: List<PairedTv> = emptyList())

// The phone's side of the queue, as plain transitions: nothing here talks to a TV.
object TvSyncRules {

    // An edit that brings the configuration back to what the TV has is no edit.
    fun edited(tv: PairedTv, config: TvConfig): PairedTv {
        val encoded = TvConfigCodec.encode(config)
        val unchanged = tv.baseConfig?.let(TvConfigCodec::encode) == encoded
        return tv.copy(draft = if (unchanged) null else encoded.toString(), mark = afterEdit(tv.mark))
    }

    fun keyEntered(tv: PairedTv, sealed: TvSealedKey): PairedTv =
        tv.copy(newsKey = sealed, removeKey = false, mark = afterEdit(tv.mark))

    fun keyRemoved(tv: PairedTv): PairedTv = tv.copy(newsKey = null, removeKey = true, mark = afterEdit(tv.mark))

    fun pulled(tv: PairedTv, state: JsonObject?, version: Long, config: JsonObject, now: Long): PairedTv {
        val decoded = state?.let(TvStateCodec::decode)
        return tv.copy(
            state = state?.toString() ?: tv.state,
            baseVersion = version,
            base = config.toString(),
            tvName = decoded?.tvName?.ifEmpty { null } ?: tv.tvName,
            profileName = decoded?.profileName?.ifEmpty { null } ?: tv.profileName,
            kid = decoded?.kid ?: tv.kid,
            mark = if (tv.mark == TvSyncMark.FORGOTTEN) TvSyncMark.SYNCED else tv.mark,
            lastContact = now,
        )
    }

    fun pushed(tv: PairedTv): PairedTv = cleared(tv, TvSyncMark.SYNCED)

    // The TV wins: the phone's edits go, and what the TV holds now is read again.
    fun conflicted(tv: PairedTv): PairedTv = cleared(tv, TvSyncMark.CONFLICT)

    fun refused(tv: PairedTv): PairedTv = cleared(tv, TvSyncMark.REFUSED)

    fun forgotten(tv: PairedTv): PairedTv = tv.copy(mark = TvSyncMark.FORGOTTEN)

    private fun cleared(tv: PairedTv, mark: TvSyncMark) =
        tv.copy(draft = null, newsKey = null, removeKey = false, mark = mark)

    private fun afterEdit(mark: TvSyncMark): TvSyncMark = if (mark == TvSyncMark.FORGOTTEN) mark else TvSyncMark.SYNCED
}

internal fun parseObject(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()

object TvPairsSerializer : Serializer<TvPairsFile> {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    override val defaultValue: TvPairsFile = TvPairsFile()

    override suspend fun readFrom(input: InputStream): TvPairsFile =
        try {
            json.decodeFromString<TvPairsFile>(input.readBytes().decodeToString())
        } catch (cause: SerializationException) {
            throw CorruptionException("Could not read the paired TVs", cause)
        }

    override suspend fun writeTo(t: TvPairsFile, output: OutputStream) {
        output.write(json.encodeToString(t).encodeToByteArray())
    }
}
