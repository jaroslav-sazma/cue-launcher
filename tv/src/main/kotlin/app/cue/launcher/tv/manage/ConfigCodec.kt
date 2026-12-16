package app.cue.launcher.tv.manage

import app.cue.launcher.data.scenario.accentHexOf
import app.cue.launcher.data.scenario.parseAccentHex
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.settings.NEWS_ALL_GENRES
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.TvSettings
import app.cue.launcher.tv.settings.normalizedNewsKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

// What a phone may change on this profile. A config-put carries all of it; setKey and removeKey are
// the only parts that are not read back: the key itself never leaves the TV.
data class EditableConfig(
    val scenes: List<JsonObject>,
    val dock: List<String>?,
    val accent: Int,
    val inputsRow: Boolean,
    val genre: String?,
    val country: String?,
    val setKey: String? = null,
    val removeKey: Boolean = false,
)

data class ConfigProblem(val path: String, val detail: String)

object ConfigCodec {

    const val MAX_SCENES = 64
    const val MAX_DOCK = 40

    // The phone's key field takes no more.
    const val MAX_KEY_CHARS = 200

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val GENRE = Regex("[a-z0-9_-]{1,40}")
    private val COUNTRY = Regex("[a-z]{2}")
    private const val MAX_PACKAGE_CHARS = 255

    fun encode(settings: TvSettings, scenes: List<JsonElement>, keyStatus: NewsKeyStatus): JsonObject =
        buildJsonObject {
            put("scenes", JsonArray(scenes))
            put("dock", settings.dock?.map(::JsonPrimitive)?.let(::JsonArray) ?: JsonNull)
            put("accent", accentHexOf(settings.accent))
            putJsonObject("rows") { put("inputs", settings.inputsRow) }
            putJsonObject("news") {
                put("keyStatus", keyStatus.wire)
                put("genre", settings.newsGenre)
                put("country", settings.newsCountry)
            }
        }

    @Suppress("CyclomaticComplexMethod", "LongMethod") // one check per member of the contract
    fun decode(config: JsonObject): Pair<EditableConfig?, List<ConfigProblem>> {
        val problems = ArrayList<ConfigProblem>()
        fun problem(path: String, detail: String) = problems.add(ConfigProblem(path, detail))

        val scenes = when (val value = config["scenes"]) {
            is JsonArray -> value.mapIndexedNotNull { index, scene ->
                (scene as? JsonObject) ?: null.also { problem("scenes[$index]", "not a JSON object") }
            }.also { if (value.size > MAX_SCENES) problem("scenes", "more than $MAX_SCENES scenes") }
            else -> emptyList<JsonObject>().also { problem("scenes", "required, an array") }
        }

        val dock = when (val value = config["dock"]) {
            null, JsonNull -> null
            is JsonArray -> value.mapIndexedNotNull { index, entry ->
                val name = (entry as? JsonPrimitive)?.takeIf { it.isString }?.content
                name?.takeIf { it.length <= MAX_PACKAGE_CHARS && PACKAGE.matches(it) }
                    ?: null.also { problem("dock[$index]", "not a package name") }
            }.also { packages ->
                if (packages.size > MAX_DOCK) problem("dock", "more than $MAX_DOCK apps")
                if (packages.toSet().size != packages.size) problem("dock", "an app twice")
            }
            else -> null.also { problem("dock", "an array of package names or null") }
        }

        val accent = (config["accent"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.let(::parseAccentHex)
        if (accent == null || accent !in TvTokens.Accent.PALETTE) {
            problem("accent", "one of the accents the state lists")
        }

        val inputs = ((config["rows"] as? JsonObject)?.get("inputs") as? JsonPrimitive)
            ?.takeUnless { it.isString }?.booleanOrNull
        if (inputs == null) problem("rows.inputs", "required, a boolean")

        val news = config["news"] as? JsonObject
        if (news == null) problem("news", "required, an object")
        val genre = optionalString(news, "genre", { it == NEWS_ALL_GENRES || GENRE.matches(it) }) {
            problem("news.genre", "null, \"*\" or a genre id")
        }
        val country = optionalString(news, "country", COUNTRY::matches) {
            problem("news.country", "null or a two-letter country code")
        }
        val setKey = optionalString(news, "setKey", { it.length <= MAX_KEY_CHARS && normalizedNewsKey(it) == it }) {
            problem("news.setKey", "a key of printable ASCII without spaces, at most $MAX_KEY_CHARS characters")
        }
        val removeKey = when (val value = news?.get("removeKey")) {
            null, JsonNull -> false
            is JsonPrimitive -> value.takeUnless { it.isString }?.booleanOrNull
                ?: false.also { problem("news.removeKey", "a boolean") }
            else -> false.also { problem("news.removeKey", "a boolean") }
        }
        if (setKey != null && removeKey) problem("news", "setKey and removeKey together")

        if (problems.isNotEmpty() || accent == null || inputs == null) return null to problems
        return EditableConfig(scenes, dock, accent, inputs, genre, country, setKey, removeKey) to problems
    }

    private inline fun optionalString(
        container: JsonObject?,
        name: String,
        valid: (String) -> Boolean,
        invalid: () -> Unit,
    ): String? = when (val value = container?.get(name)) {
        null, JsonNull -> null
        is JsonPrimitive -> value.takeIf { it.isString }?.content?.takeIf(valid) ?: null.also { invalid() }
        else -> null.also { invalid() }
    }
}

val NewsKeyStatus.wire: String
    get() = when (this) {
        NewsKeyStatus.Unset -> "unset"
        NewsKeyStatus.Usable -> "usable"
        NewsKeyStatus.Rejected -> "rejected"
        NewsKeyStatus.Unreadable -> "unreadable"
    }
