package app.cue.launcher.data.tv

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

data class TvApp(val packageName: String, val label: String, val banner: Boolean)

data class TvGenre(val id: String, val name: String)

data class TvCountry(val chosen: String?, val tv: String?, val applied: String?, val supported: List<String>?)

// until is null while the scene stays on until it is switched off.
data class TvManualScene(val id: String, val until: Long?)

// What a TV profile answers to state (docs/tv-config-protocol.md): its inventory, and what a phone's
// editor may offer for it.
data class TvState(
    val configVersion: Long,
    val tvName: String,
    val profileName: String,
    val kid: Boolean,
    val launcherVersion: String?,
    val apps: List<TvApp>,
    val genres: List<TvGenre>,
    val accents: List<String>,
    val country: TvCountry,
    val sceneCount: Int,
    val manual: TvManualScene?,
) {
    fun labelOf(packageName: String): String? = apps.firstOrNull { it.packageName == packageName }?.label

    fun genreName(id: String): String? = genres.firstOrNull { it.id == id }?.name
}

// The TV is trusted only as far as its answers make sense: anything of the wrong shape is left out,
// never thrown, and the lists are capped so a confused TV cannot flood the phone's screens.
object TvStateCodec {

    private const val MAX_ITEMS = 1000
    private const val MAX_TEXT = 200
    private val COUNTRY = Regex("[a-z]{2}")
    private val ACCENT = Regex("#[0-9A-Fa-f]{6}")

    fun decode(json: JsonObject): TvState? {
        val version = json.long("configVersion") ?: return null
        val profile = json["profile"] as? JsonObject
        val country = json["country"] as? JsonObject
        val scenes = json["scenes"] as? JsonObject
        return TvState(
            configVersion = version,
            tvName = json.text("tv").orEmpty(),
            profileName = profile?.text("name").orEmpty(),
            kid = profile?.bool("kid") ?: false,
            launcherVersion = (json["launcher"] as? JsonObject)?.text("version"),
            apps = json.objects("apps").mapNotNull { app ->
                val packageName = app.text("package") ?: return@mapNotNull null
                TvApp(packageName, app.text("label") ?: packageName, app.bool("banner") ?: false)
            },
            genres = json.objects("genres").mapNotNull { genre ->
                val id = genre.text("id") ?: return@mapNotNull null
                TvGenre(id, genre.text("name") ?: id)
            },
            accents = json.strings("accents").filter(ACCENT::matches),
            country = TvCountry(
                chosen = country?.text("chosen")?.takeIf(COUNTRY::matches),
                tv = country?.text("tv")?.takeIf(COUNTRY::matches),
                applied = country?.text("applied")?.takeIf(COUNTRY::matches),
                supported = (country?.get("supported") as? JsonArray)?.let { country.strings("supported") }
                    ?.filter(COUNTRY::matches),
            ),
            sceneCount = scenes?.int("count") ?: 0,
            manual = (scenes?.get("manual") as? JsonObject)?.let { manual ->
                manual.text("id")?.let { TvManualScene(it, manual.long("until")) }
            },
        )
    }

    private fun JsonObject.primitive(name: String): JsonPrimitive? = this[name] as? JsonPrimitive

    private fun JsonObject.text(name: String): String? =
        primitive(name)?.takeIf { it.isString }?.content?.take(MAX_TEXT)

    private fun JsonObject.long(name: String): Long? = primitive(name)?.takeUnless { it.isString }?.longOrNull

    private fun JsonObject.int(name: String): Int? = primitive(name)?.takeUnless { it.isString }?.intOrNull

    private fun JsonObject.bool(name: String): Boolean? = primitive(name)?.takeUnless { it.isString }?.booleanOrNull

    private fun JsonObject.array(name: String): List<JsonElement> = (this[name] as? JsonArray).orEmpty().take(MAX_ITEMS)

    private fun JsonObject.objects(name: String): List<JsonObject> = array(name).filterIsInstance<JsonObject>()

    private fun JsonObject.strings(name: String): List<String> =
        array(name).mapNotNull { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content?.take(MAX_TEXT) }
}
