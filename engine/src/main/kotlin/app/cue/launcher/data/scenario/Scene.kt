package app.cue.launcher.data.scenario

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

// A scenario that carries a tv look and no tile: the TV's kind of scenario. A scenario with a tile
// and a tv look as well is a scene on the TV too, see asScene().
@Serializable
data class Scene(
    override val id: String,
    override val name: String,
    override val enabled: Boolean = true,
    override val priority: Int = 0,
    override val match: ConditionMatch = ConditionMatch.ALL,
    override val conditions: List<Condition> = emptyList(),
    override val tv: TvPayload,
) : ScenarioCore

// Every field is optional and an absent one leaves that part of the look as the user set it. Row
// names stay strings, so a row a newer version adds survives a round trip through this one.
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class TvPayload(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val dock: List<String>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val rows: List<String>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val newsGenre: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val accent: String? = null,
) {
    // A colour that does not parse leaves the accent alone, as a configuration's customAccent does.
    val accentRgb: Int? get() = accent?.let(::parseAccentHex)
}

const val TV_ROW_CONTINUE = "continue"
const val TV_ROW_NEWS = "news"
const val TV_ROW_INPUTS = "inputs"

const val TV_NEWS_ALL_GENRES = "all"

fun Scenario.asScene(): Scene? = tv?.let { look ->
    Scene(
        id = id,
        name = name,
        enabled = enabled,
        priority = priority,
        match = match,
        conditions = conditions,
        tv = look,
    )
}

fun Scene.tidied(): Scene = copy(conditions = tidiedConditions(conditions), tv = tv.tidied())

fun TvPayload.tidied(): TvPayload = copy(
    dock = dock?.let(::tidyPackages),
    rows = rows?.let(::tidyPackages),
    newsGenre = newsGenre?.trim()?.takeIf(String::isNotEmpty),
    accent = accent?.trim(),
)
