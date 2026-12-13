package app.cue.conventions.watchface

import groovy.json.JsonSlurper
import java.io.File

data class Rect(val x: Double, val y: Double, val w: Double, val h: Double)

data class Rotation(val id: String, val angle: Int, val suffix: String, val key: String)

data class Option(val id: String, val key: String)

data class AccentOption(val id: String, val key: String, val colors: List<String>)

data class DepthOption(val id: String, val key: String, val k: Double)

data class DigitVariant(val padLeft: Double, val baselineFromTop: Double, val height: Int)

data class DigitMetrics(
    val advance: Double,
    val columns: List<Double>,
    val variants: Map<String, DigitVariant>,
)

data class TextBox(val sample: String, val x: Double, val y: Double, val h: Double, val right: Double, val fontSize: Double)

data class Palette(val text: String, val icon: String)

data class InfoLayout(
    val texts: Map<String, TextBox>,
    val icons: Map<String, Rect>,
    val colors: Map<Mode, Palette>,
)

enum class Mode { ACTIVE, AMBIENT }

data class Gyro(
    val translatePerT: Double? = null,
    val lightPerT: Double? = null,
    val rotatePerT: List<Double>? = null,
    val alphaPerT: Double? = null,
)

sealed interface Node {
    val dependsOnRotation: Boolean
}

data class Background(val color: String) : Node {
    override val dependsOnRotation = false
}

data class Image(
    val name: String,
    val file: String,
    val rect: Rect?,
    val byRotation: Map<String, Rect>?,
    val centerPivot: Boolean,
    val alpha: Double?,
    val tinted: Boolean,
    val mask: Boolean,
    val gyro: Gyro?,
) : Node {
    override val dependsOnRotation = byRotation != null || "{rot}" in file

    fun resource(rotation: Rotation?): String {
        val base = file.substringAfterLast('/').removeSuffix(".png")
        if ("{rot}" !in base) return base
        return base.replace("{rot}", requireNotNull(rotation) { "$name needs a rotation" }.suffix)
    }

    fun rect(rotation: Rotation?): Rect =
        rect ?: requireNotNull(byRotation?.get(requireNotNull(rotation) { "$name needs a rotation" }.suffix)) {
            "$name has no position for ${rotation?.suffix}"
        }
}

data class Group(
    val name: String,
    val x: Double,
    val y: Double,
    val alpha: Double?,
    val scale: Double?,
    val rotated: Boolean,
    val gyro: Gyro?,
    val children: List<Node>,
) : Node {
    override val dependsOnRotation = rotated || children.any { it.dependsOnRotation }
}

data class Digits(val variant: String, val rotated: Boolean) : Node {
    override val dependsOnRotation = rotated
}

data class Hand(val resource: String, val tinted: Boolean)

data class Clock(val hands: List<Hand>) : Node {
    override val dependsOnRotation = false
}

data object InfoReadouts : Node {
    override val dependsOnRotation = false
}

data object DateTexts : Node {
    override val dependsOnRotation = false
}

class WatchFaceDesign(
    val size: Int,
    val accents: List<AccentOption>,
    val accentDefault: String,
    val depths: List<DepthOption>,
    val depthDefault: String,
    val rotations: List<Rotation>,
    val rotationDefault: String,
    val active: List<Node>,
    val ambient: List<Node>,
    val digits: DigitMetrics,
    val handWidths: Map<String, Int>,
    val iconSizes: Map<String, Int>,
    val info: InfoLayout,
) {

    companion object {

        fun load(directory: File): WatchFaceDesign {
            val scene = json(directory.resolve("scene.json"))
            val assets = json(directory.resolve("assets.json"))
            val layout = json(directory.resolve("layout_measured.json"))
            val canvas = scene.map("canvas")
            val accent = scene.map("accent")
            val depth = scene.map("tilt_model").map("depth")
            val frame = scene.map("tilt_frame")
            return WatchFaceDesign(
                size = canvas.int("width"),
                accents = accent.list("options").map {
                    val option = it.asMap()
                    AccentOption(option.string("id"), option.string("key"), option.list("colors").map(Any?::toString))
                },
                accentDefault = accent.string("default"),
                depths = depth.list("options").map {
                    val option = it.asMap()
                    DepthOption(option.string("id"), option.string("key"), option.double("k"))
                },
                depthDefault = depth.string("default"),
                rotations = frame.map("options").map { (id, value) ->
                    val option = value.asMap()
                    Rotation(id, option.int("angle_deg"), option.string("files"), option.string("key"))
                }.sortedBy { it.id },
                rotationDefault = frame.string("default"),
                active = nodes(scene.list("active"), "active"),
                ambient = nodes(scene.list("ambient"), "ambient"),
                digits = digits(assets.map("digits")),
                handWidths = assets.map("hands").mapValues { it.value.asMap().int("width_px") },
                iconSizes = assets.map("icons").mapValues { it.value.asMap().int("size_px") },
                info = InfoLayout(
                    texts = layout.map("texts").mapValues { (_, value) ->
                        val box = value.asMap()
                        TextBox(
                            box.string("sample"),
                            box.double("x"),
                            box.double("y"),
                            box.double("h"),
                            box.double("right"),
                            box.double("fontSize"),
                        )
                    },
                    icons = layout.map("icons").mapValues { it.value.asMap().rect() },
                    colors = layout.map("colors").entries.associate { (mode, value) ->
                        val colors = value.asMap()
                        Mode.valueOf(mode.uppercase()) to Palette(colors.string("text"), colors.string("icon"))
                    },
                ),
            )
        }

        private fun digits(digits: Map<String, Any?>): DigitMetrics {
            val advances = digits.map("advance_px").values.map { (it as Number).toDouble() }.distinct()
            require(advances.size == 1) { "the time digits must be tabular, found advances $advances" }
            return DigitMetrics(
                advance = advances.single(),
                columns = digits.list("columns_center_u_px").map { (it as Number).toDouble() },
                variants = digits.map("variants").mapValues { (_, value) ->
                    val variant = value.asMap()
                    DigitVariant(variant.double("pad_left_px"), variant.double("baseline_from_top_px"), variant.int("height_px"))
                },
            )
        }

        private fun nodes(items: List<Any?>, parent: String): List<Node> = items.flatMapIndexed { index, item ->
            when (item) {
                is List<*> -> nodes(item, parent)
                else -> listOfNotNull(node(item.asMap(), "${parent}_$index"))
            }
        }

        private fun node(item: Map<String, Any?>, fallbackName: String): Node? {
            val name = item["name"] as String? ?: fallbackName
            val rotated = item["rotate_deg"] == "ROT"
            return when (val type = item.string("type")) {
                "background" -> Background(item.string("color"))
                "image", "mask" -> Image(
                    name = name,
                    file = item.string("file"),
                    rect = if ("x" in item) item.rect() else null,
                    byRotation = (item["by_rotation"] as Map<*, *>?)?.entries?.associate { (key, value) ->
                        key.toString() to value.asMap().rect()
                    },
                    centerPivot = "pivot" in item,
                    alpha = (item["alpha"] as Number?)?.toDouble(),
                    tinted = item["tint"] == "accent",
                    mask = type == "mask",
                    gyro = gyro(item),
                )
                "group" -> Group(
                    name = name,
                    x = (item["x"] as Number?)?.toDouble() ?: 0.0,
                    y = (item["y"] as Number?)?.toDouble() ?: 0.0,
                    alpha = (item["alpha"] as Number?)?.toDouble(),
                    scale = (item["scale"] as Number?)?.toDouble(),
                    rotated = rotated,
                    gyro = gyro(item),
                    children = nodes(item.list("children"), name),
                )
                "dynamic" -> when (name) {
                    "digits" -> Digits(item.string("variant"), rotated)
                    "analog_clock" -> Clock(
                        item.list("hands").map {
                            val spec = it.toString()
                            Hand(spec.substringBefore(' '), "tint accent" in spec)
                        },
                    )
                    "info_icons_and_texts" -> InfoReadouts
                    "date_texts" -> DateTexts
                    else -> error("unknown dynamic node $name")
                }
                else -> error("unknown node type $type")
            }
        }

        private fun gyro(item: Map<String, Any?>): Gyro? {
            val gyro = item["gyro"] as Map<*, *>? ?: return null
            return Gyro(
                translatePerT = (gyro["translate_per_t"] as Number?)?.toDouble(),
                lightPerT = (gyro["light_per_t"] as Number?)?.toDouble(),
                rotatePerT = (gyro["rotate_per_t"] as List<*>?)?.map { (it as Number).toDouble() },
                alphaPerT = (gyro["alpha_per_t"] as Number?)?.toDouble(),
            )
        }

        private fun json(file: File): Map<String, Any?> = JsonSlurper().parse(file).asMap()

        @Suppress("UNCHECKED_CAST")
        private fun Any?.asMap(): Map<String, Any?> = this as Map<String, Any?>

        private fun Map<String, Any?>.map(key: String) = requireNotNull(this[key]) { "missing $key" }.asMap()

        private fun Map<String, Any?>.list(key: String) = requireNotNull(this[key] as List<*>?) { "missing $key" }

        private fun Map<String, Any?>.string(key: String) = requireNotNull(this[key]) { "missing $key" }.toString()

        private fun Map<String, Any?>.double(key: String) = (requireNotNull(this[key]) { "missing $key" } as Number).toDouble()

        private fun Map<String, Any?>.int(key: String) = (requireNotNull(this[key]) { "missing $key" } as Number).toInt()

        private fun Map<String, Any?>.rect() = Rect(double("x"), double("y"), double("w"), double("h"))
    }
}
