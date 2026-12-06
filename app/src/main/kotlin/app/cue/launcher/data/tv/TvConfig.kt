package app.cue.launcher.data.tv

import app.cue.launcher.data.scenario.Scene
import app.cue.launcher.data.scenario.SceneDocumentRead
import app.cue.launcher.data.scenario.readSceneDocument
import app.cue.launcher.data.scenario.sceneDocumentOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

enum class TvKeyStatus(val wire: String) {
    UNSET("unset"),
    USABLE("usable"),
    REJECTED("rejected"),
    UNREADABLE("unreadable"),
    ;

    companion object {
        fun of(wire: String?): TvKeyStatus = entries.firstOrNull { it.wire == wire } ?: UNSET
    }
}

// The genre that is the profile's default on the TV, and the one that is all genres.
const val TV_GENRE_ALL = "*"

// One TV profile's configuration as config-get answers it and config-put sends it back. Scenes stay
// the documents the TV sent, so a field this phone does not know survives the round trip; only a
// scene edited here is written anew.
data class TvConfig(
    val scenes: List<JsonObject>,
    val dock: List<String>?,
    val accent: String,
    val inputsRow: Boolean,
    val genre: String?,
    val country: String?,
    val keyStatus: TvKeyStatus = TvKeyStatus.UNSET,
) {
    val sceneEntries: List<TvSceneEntry> get() = scenes.map(TvSceneEntry::of)

    fun withScene(scene: Scene): TvConfig {
        val document = sceneDocumentOf(scene)
        val at = sceneEntries.indexOfFirst { it.id == scene.id }
        return copy(scenes = if (at < 0) scenes + document else scenes.toMutableList().apply { set(at, document) })
    }

    fun withoutScene(id: String): TvConfig = copy(scenes = scenes.filterNot { TvSceneEntry.of(it).id == id })
}

// A scene document and what this phone reads in it; scene is null for one it cannot read, which is
// kept as it came and offered for deletion only.
data class TvSceneEntry(val document: JsonObject, val scene: Scene?) {
    val id: String? get() = scene?.id ?: (document["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content

    companion object {
        fun of(document: JsonObject): TvSceneEntry = TvSceneEntry(
            document,
            (readSceneDocument(document.toString()) as? SceneDocumentRead.One)?.scene,
        )
    }
}

object TvConfigCodec {

    fun decode(json: JsonObject): TvConfig? {
        val accent = (json["accent"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val news = json["news"] as? JsonObject
        return TvConfig(
            scenes = (json["scenes"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>(),
            dock = (json["dock"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.text },
            accent = accent,
            inputsRow = ((json["rows"] as? JsonObject)?.get("inputs") as? JsonPrimitive)
                ?.takeUnless { it.isString }?.booleanOrNull ?: false,
            genre = news?.string("genre"),
            country = news?.string("country"),
            keyStatus = TvKeyStatus.of(news?.string("keyStatus")),
        )
    }

    // A put carries the whole configuration; the key goes only this way, sealed on the TV on arrival,
    // and keyStatus is the TV's to say.
    fun encodePut(config: TvConfig, setKey: String? = null, removeKey: Boolean = false): JsonObject = buildJsonObject {
        put("scenes", JsonArray(config.scenes))
        put("dock", config.dock?.map(::JsonPrimitive)?.let(::JsonArray) ?: JsonNull)
        put("accent", config.accent)
        putJsonObject("rows") { put("inputs", config.inputsRow) }
        putJsonObject("news") {
            put("genre", config.genre)
            put("country", config.country)
            when {
                setKey != null -> put("setKey", setKey)
                removeKey -> put("removeKey", true)
            }
        }
    }

    fun encode(config: TvConfig): JsonObject {
        val body = encodePut(config)
        val status = "keyStatus" to JsonPrimitive(config.keyStatus.wire)
        val news = JsonObject(body.getValue("news") as JsonObject + status)
        return JsonObject(body + ("news" to news))
    }

    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.text

    private val JsonPrimitive.text: String? get() = takeIf { it.isString }?.content
}

// What the phone checks before it sends a put, so the TV's own check never has to turn one down: the
// scenes through the very reader the TV uses, the rest against what the TV's state offered.
object TvConfigChecks {

    const val MAX_SCENES = 64
    const val MAX_DOCK = 40

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    fun problems(config: TvConfig, state: TvState?): List<String> = buildList {
        if (config.scenes.size > MAX_SCENES) add("scenes")
        // A scene this phone cannot read came from the TV, whose newer reader took it; it goes back as
        // it came.
        val ids = config.sceneEntries.mapNotNull { it.id }
        if (ids.toSet().size != ids.size) add("scenes")
        config.dock?.let { dock ->
            if (dock.size > MAX_DOCK || dock.toSet().size != dock.size || !dock.all(PACKAGE::matches)) add("dock")
        }
        if (state != null && state.accents.none { it.equals(config.accent, ignoreCase = true) }) add("accent")
    }
}
