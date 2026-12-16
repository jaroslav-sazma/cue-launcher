package app.cue.conventions.watchface

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

data class Crop(val left: Int, val top: Int, val right: Int, val bottom: Int, val sourceWidth: Int, val sourceHeight: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val isEmpty get() = width <= 0 || height <= 0
    val isWhole get() = left == 0 && top == 0 && right == sourceWidth && bottom == sourceHeight
}

// Every node of scene.json becomes exactly one element, so a node whose images differ per dial
// rotation is wrapped whole in a Condition on [CONFIGURATION.rotation], and one that only turns
// reads its angle from it in a Transform.
class WatchFaceXml(private val design: WatchFaceDesign, private val sources: Sources) {

    private val used = sortedSetOf<String>()
    private val cuts = sortedMapOf<String, Crop>()

    val resources: Set<String> get() = used

    val crops: Map<String, Crop> get() = cuts.filterValues { !it.isWhole }

    private data class Context(val rotation: Rotation?, val mode: Mode, val onCanvas: Boolean = true)

    fun render(): String {
        used.clear()
        cuts.clear()
        val xml = Xml()
        val size = design.size
        xml.element("WatchFace", "width" to size, "height" to size) {
            element("Metadata", "key" to "CLOCK_TYPE", "value" to "ANALOG")
            element("Metadata", "key" to "PREVIEW_TIME", "value" to PREVIEW_TIME)
            userConfigurations()
            element("Scene", "backgroundColor" to "#FF000000") {
                element("Group", "name" to "active", *full()) {
                    element("Variant", "mode" to "AMBIENT", "target" to "alpha", "value" to "0")
                    design.active.forEach { node(it, Context(null, Mode.ACTIVE)) }
                }
                element("Group", "name" to "ambient", *full(), "alpha" to 0) {
                    element("Variant", "mode" to "AMBIENT", "target" to "alpha", "value" to "255")
                    design.ambient.forEach { node(it, Context(null, Mode.AMBIENT)) }
                }
            }
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n$xml"
    }

    private fun Xml.userConfigurations() = element("UserConfigurations") {
        element(
            "ColorConfiguration",
            "id" to "accent",
            "displayName" to "cfg_accent",
            "defaultValue" to design.accentDefault,
        ) {
            design.accents.forEach { option ->
                element(
                    "ColorOption",
                    "id" to option.id,
                    "displayName" to "accent_${option.key}",
                    "colors" to option.colors.joinToString(" ") { argb(it) },
                )
            }
        }
        element(
            "ListConfiguration",
            "id" to "rotation",
            "displayName" to "cfg_rotation",
            "defaultValue" to design.rotationDefault,
        ) {
            design.rotations.forEach { element("ListOption", "id" to it.id, "displayName" to "rotation_${it.key}") }
        }
    }

    // A group branches whole only when its mask differs per rotation: a mask acts on its own group
    // alone. Any other group is written once, turned by a Transform, and its children decide.
    private fun branchesOnRotation(node: Node) = when (node) {
        is Group -> node.children.any { it is Image && it.mask && it.dependsOnRotation }
        is Digits -> false
        else -> node.dependsOnRotation
    }

    private fun Xml.node(node: Node, context: Context) {
        if (context.rotation == null && branchesOnRotation(node)) {
            condition(design.rotations.map { "rotation_${it.id}" to "[CONFIGURATION.rotation] == \"${it.id}\"" }) { index ->
                single(node, context.copy(rotation = design.rotations[index]))
            }
        } else {
            single(node, context)
        }
    }

    private fun Xml.single(node: Node, context: Context) {
        when (node) {
            is Background -> background(node)
            is RadialShade -> shade(node)
            is Image -> image(node, context)
            is Group -> group(node, context)
            is Digits -> digits(node, context)
            is Clock -> clock(node, context.mode)
            InfoReadouts -> readouts(context.mode)
            DateTexts -> date(context.mode)
        }
    }

    private fun Xml.background(node: Background) = element("PartDraw", *full()) {
        element("Rectangle", *full()) { element("Fill", "color" to argb(node.color)) }
    }

    // Trap: the runtime ignores a gradient's positions and spreads its colours evenly from the
    // centre (measured on the emulator), so the stops are sampled every SHADE_STEP px and the
    // positions written are the even ones it uses anyway.
    private fun Xml.shade(node: RadialShade) = element("PartDraw", "name" to node.name, *full()) {
        val half = design.size / 2.0
        val steps = ceil(half / SHADE_STEP).toInt()
        val samples = (0..steps).map { it.toDouble() / steps }
        element("Rectangle", *full()) {
            element("Fill", "color" to argb(node.color)) {
                element(
                    "RadialGradient",
                    "centerX" to half.format(),
                    "centerY" to half.format(),
                    "radius" to half.format(),
                    "colors" to samples.joinToString(" ") { argb(node.color, node.alphaAt(it * half)) },
                    "positions" to samples.joinToString(" ") { it.format() },
                )
            }
        }
    }

    private fun Xml.image(node: Image, context: Context) {
        val resource = node.resource(context.rotation)
        val rect = crop(resource, node.rect(context.rotation), context.onCanvas)
        partImage(
            resource = resource,
            x = rect.x,
            y = rect.y,
            w = rect.w.roundToInt(),
            h = rect.h.roundToInt(),
            alpha = node.alpha,
            tint = if (node.tinted) ACCENT else null,
            mask = node.mask,
        )
    }

    // The design's layers reach past the canvas, where they cost decoded memory and show nothing,
    // so an image on it is cut to it in whole pixels — but not under a group that moves, turns or
    // scales, which can bring the rest into view. One resource gets one cut wherever it is drawn,
    // and its rect must be the PNG's size, which GenerateWatchFace checks as it cuts.
    private fun crop(resource: String, rect: Rect, onCanvas: Boolean): Rect {
        val whole = listOf(rect.x, rect.y, rect.w, rect.h).any { it != floor(it) } || !onCanvas
        val (x, y, w, h) = listOf(rect.x, rect.y, rect.w, rect.h).map { it.roundToInt() }
        val cut = Crop(maxOf(0, -x), maxOf(0, -y), minOf(w, design.size - x), minOf(h, design.size - y), w, h)
        val crop = if (whole || cut.isEmpty) Crop(0, 0, w, h, w, h) else cut
        require(cuts.getOrPut(resource) { crop } == crop) { "$resource is drawn at two places that cut it differently" }
        if (crop.isWhole) return rect
        return Rect((x + crop.left).toDouble(), (y + crop.top).toDouble(), crop.width.toDouble(), crop.height.toDouble())
    }

    private fun Xml.partImage(
        resource: String,
        x: Double,
        y: Double,
        w: Int,
        h: Int,
        alpha: Double? = null,
        tint: String? = null,
        mask: Boolean = false,
        angle: Double? = null,
        transformX: String? = null,
    ) {
        used += resource
        element(
            "PartImage",
            "x" to floor(x).toInt(),
            "y" to floor(y).toInt(),
            "width" to w,
            "height" to h,
            "pivotX" to if (angle != null) "0.5" else null,
            "pivotY" to if (angle != null) "0.5" else null,
            "angle" to angle?.format(),
            "alpha" to alpha?.let(::alpha255),
            "tintColor" to tint,
            "renderMode" to if (mask) "MASK" else null,
        ) {
            fraction(x, y)
            if (transformX != null) element("Transform", "target" to "x", "value" to transformX)
            element("Image", "resource" to resource)
        }
    }

    private fun Xml.group(node: Group, context: Context) {
        val transformed = node.rotated || node.scale != null
        element(
            "Group",
            "name" to node.name,
            "x" to floor(node.x).toInt(),
            "y" to floor(node.y).toInt(),
            "width" to design.size,
            "height" to design.size,
            "pivotX" to if (transformed) "0.5" else null,
            "pivotY" to if (transformed) "0.5" else null,
            "angle" to staticAngle(node.rotated, context),
            "scaleX" to node.scale?.format(),
            "scaleY" to node.scale?.format(),
            "alpha" to node.alpha?.let(::alpha255),
        ) {
            fraction(node.x, node.y)
            turn(node.rotated, context)
            val inner = context.copy(onCanvas = context.onCanvas && !transformed && node.x == 0.0 && node.y == 0.0)
            node.children.forEach { node(it, inner) }
        }
    }

    private fun Xml.digits(node: Digits, context: Context) {
        val positions = Expressions.digits(design.digits, node.variant, sources)
        val first = positions.first().first()
        val fx = first.x - floor(first.x)
        val fy = first.y - floor(first.y)
        require(positions.flatten().all { abs(it.x - floor(it.x) - fx) < EPSILON && abs(it.y - floor(it.y) - fy) < EPSILON }) {
            "digit positions of ${node.variant} do not share one sub-pixel offset"
        }
        val height = requireNotNull(design.digits.variants[node.variant]).height
        element(
            "Group",
            "name" to "digits_${node.variant}",
            *full(),
            "pivotX" to if (node.rotated) "0.5" else null,
            "pivotY" to if (node.rotated) "0.5" else null,
            "angle" to staticAngle(node.rotated, context),
        ) {
            turn(node.rotated, context)
            element("Group", "name" to "digits_${node.variant}_grid", *full()) {
                fraction(fx, fy)
                positions.forEach { slot ->
                    condition(slot.map { "${it.slot}_${it.value}" to it.expression }) { index ->
                        val digit = slot[index]
                        partImage("digit_${node.variant}_${digit.value}", floor(digit.x), floor(digit.y), digit.width, height)
                    }
                }
            }
        }
    }

    private fun Xml.clock(node: Clock, mode: Mode) {
        // Ambient redraws once a minute, so its hands stand on the whole minute.
        val frozen = sources.frozenTime?.let { if (mode == Mode.AMBIENT) it.copy(second = 0) else it }
        if (frozen != null) {
            element("Group", "name" to "frozen_${node.hands.first().resource}", *full()) {
                node.hands.forEach { hand ->
                    val width = handWidth(hand)
                    val angle = when (handKind(hand)) {
                        "HourHand" -> frozen.hourAngle
                        "MinuteHand" -> frozen.minuteAngle
                        else -> frozen.secondAngle
                    }
                    partImage(
                        resource = hand.resource,
                        x = ((design.size - width) / 2).toDouble(),
                        y = 0.0,
                        w = width,
                        h = design.size,
                        tint = if (hand.tinted) ACCENT else null,
                        angle = angle,
                    )
                }
            }
            return
        }
        element("AnalogClock", *full()) {
            node.hands.forEach { hand ->
                val width = handWidth(hand)
                val kind = handKind(hand)
                used += hand.resource
                val attributes = arrayOf(
                    "resource" to hand.resource,
                    "x" to (design.size - width) / 2,
                    "y" to 0,
                    "width" to width,
                    "height" to design.size,
                    "pivotX" to "0.5",
                    "pivotY" to "0.5",
                    "tintColor" to if (hand.tinted) ACCENT else null,
                )
                // No Tick: its animation draws four or five frames every second, the plain jump one.
                element(kind, *attributes)
            }
        }
    }

    private fun handWidth(hand: Hand): Int {
        val width = requireNotNull(design.handWidths[hand.resource]) { "no width for hand ${hand.resource}" }
        require(width % 2 == 0) { "hand ${hand.resource} must have an even width to sit on the centre" }
        return width
    }

    private fun handKind(hand: Hand) = when {
        "hour" in hand.resource -> "HourHand"
        "minute" in hand.resource -> "MinuteHand"
        "second" in hand.resource -> "SecondHand"
        else -> error("unknown hand ${hand.resource}")
    }

    private fun Xml.readouts(mode: Mode) {
        val palette = requireNotNull(design.info.colors[mode])
        val texts = design.info.texts
        val icons = design.info.icons
        element("Group", "name" to "readouts_${mode.name.lowercase()}", *full()) {
            weather(palette)
            row("steps", sources.steps, palette)
            val heart = texts.getValue("heart")
            val heartIcon = icons.getValue("heart")
            val heartRate = "round(${sources.heartRate})"
            condition(listOf("heart_measured" to "(${sources.heartRate}) > 0"), default = {
                element("Group", "name" to "heart_missing", *full()) {
                    val missing = Expressions.textWidth(MISSING)
                    partImage(
                        "heart",
                        heart.right - missing - gap("heart") - heartIcon.w,
                        heartIcon.y,
                        heartIcon.w.roundToInt(),
                        heartIcon.h.roundToInt(),
                        tint = ACCENT,
                    )
                    text(heart, palette.text, MISSING)
                }
            }) { _ ->
                element("Group", "name" to "heart_measured", *full()) {
                    rowContent("heart", heartRate, ACCENT, palette)
                }
            }
            row("battery", sources.battery, palette)
        }
    }

    // Shaped like Google's Weather sample: each Compare reads one data source or one comparison, and
    // the other case is its Default. A Pixel Watch 4 drew both Defaults of the earlier form, whose
    // Compares chained && and ! (design/README.md).
    private fun Xml.weather(palette: Palette) {
        val box = design.info.icons.getValue("weather")
        val temperature = design.info.texts.getValue("temperature")
        val icon: Xml.(String) -> Unit = { name ->
            partImage(name, box.x, box.y, box.w.roundToInt(), box.h.roundToInt(), tint = argb(palette.icon))
        }
        condition(listOf("weather_available" to sources.weatherAvailable), default = {
            element("Group", "name" to "weather_missing", *full()) {
                icon(UNKNOWN_WEATHER)
                text(temperature, palette.text, "$MISSING°")
            }
        }) { _ ->
            element("Group", "name" to "weather_shown", *full()) {
                val codes = WEATHER_ICONS.map { (code, _) -> "weather_$code" to "${sources.weatherCondition} == $code" }
                condition(codes, default = { icon(UNKNOWN_WEATHER) }) { index ->
                    val (code, icons) = WEATHER_ICONS[index]
                    val (day, night) = icons
                    if (night == null) {
                        icon(day)
                    } else {
                        condition(listOf("weather_${code}_day" to sources.weatherIsDay), default = { icon(night) }) { _ ->
                            icon(day)
                        }
                    }
                }
                val fahrenheit = listOf("temperature_fahrenheit" to "${sources.temperatureUnit} == $FAHRENHEIT")
                condition(fahrenheit, default = { text(temperature, palette.text, "%d°", sources.temperature) }) { _ ->
                    text(temperature, palette.text, "%d°F", sources.temperature)
                }
            }
        }
    }

    private fun Xml.row(name: String, source: String, palette: Palette) {
        element("Group", "name" to "${name}_row", *full()) { rowContent(name, source, argb(palette.icon), palette) }
    }

    private fun Xml.rowContent(name: String, source: String, iconTint: String, palette: Palette) {
        val box = design.info.texts.getValue(name)
        val icon = design.info.icons.getValue(name)
        partImage(
            name,
            0.0,
            icon.y,
            icon.w.roundToInt(),
            icon.h.roundToInt(),
            tint = iconTint,
            transformX = Expressions.iconX(box.right, source, READOUT_DIGITS.getValue(name), gap(name), icon.w),
        )
        text(box, palette.text, "%d", source)
    }

    private fun gap(name: String): Double {
        val box = design.info.texts.getValue(name)
        val icon = design.info.icons.getValue(name)
        return box.x - icon.x - icon.w
    }

    private fun Xml.text(box: TextBox, color: String, format: String, vararg parameters: String) {
        val width = TEXT_BOX_WIDTH
        element(
            "PartText",
            "x" to (box.right - width).roundToInt(),
            "y" to box.y.roundToInt(),
            "width" to width,
            "height" to ceil(box.h).toInt(),
        ) {
            element("Text", "align" to "END") {
                val font = arrayOf(
                    "family" to fontFamily(box.fontSize),
                    "size" to box.fontSize.format(),
                    "color" to colorValue(color),
                )
                if (parameters.isEmpty()) {
                    textElement("Font", format, *font)
                } else {
                    element("Font", *font) { template(format, *parameters) }
                }
            }
        }
    }

    private fun Xml.date(mode: Mode) {
        val palette = requireNotNull(design.info.colors[mode])
        val weekday = design.info.texts.getValue("weekday")
        val date = design.info.texts.getValue("date")
        element("Group", "name" to "date_${mode.name.lowercase()}", *full()) {
            // A resource without a placeholder fails as a Template's format, so it is the parameter.
            condition((1..7).map { "weekday_$it" to "${sources.dayOfWeek} == $it" }) { index ->
                text(weekday, palette.text, "%s", "weekday_${index + 1}")
            }
            condition((1..12).map { "month_$it" to "${sources.month} == $it" }) { index ->
                text(date, DATE_ACCENT, "date_${index + 1}", sources.day)
            }
        }
    }

    private fun Xml.condition(
        expressions: List<Pair<String, String>>,
        default: (Xml.() -> Unit)? = null,
        branch: Xml.(Int) -> Unit,
    ) = element("Condition") {
        element("Expressions") {
            expressions.forEach { (name, expression) -> cdataElement("Expression", expression, "name" to name) }
        }
        expressions.forEachIndexed { index, (name, _) ->
            element("Compare", "expression" to name) { branch(index) }
        }
        if (default != null) element("Default") { default() }
    }

    private fun Xml.fraction(x: Double, y: Double) {
        val fx = x - floor(x)
        val fy = y - floor(y)
        if (fx > EPSILON) element("Transform", "target" to "x", "value" to x.format())
        if (fy > EPSILON) element("Transform", "target" to "y", "value" to y.format())
    }

    private fun staticAngle(rotated: Boolean, context: Context) = if (rotated) context.rotation?.angle else null

    private fun Xml.turn(rotated: Boolean, context: Context) {
        if (!rotated || context.rotation != null) return
        val angle = design.rotations.dropLast(1).foldRight(design.rotations.last().angle.toString()) { rotation, rest ->
            "([CONFIGURATION.rotation] == \"${rotation.id}\" ? ${rotation.angle} : $rest)"
        }
        element("Transform", "target" to "angle", "value" to angle)
    }

    private fun full() = arrayOf<Pair<String, Any?>>("x" to 0, "y" to 0, "width" to design.size, "height" to design.size)

    private fun fontFamily(size: Double) = if (size > TEXT_SIZE_LIMIT) "cuesans_temp38" else "cuesans_text25"

    private fun colorValue(color: String) = if (color.startsWith("[")) color else argb(color)

    companion object {
        const val PREVIEW_TIME = "10:10:48"
        private const val ACCENT = "[CONFIGURATION.accent.0]"
        private const val DATE_ACCENT = "[CONFIGURATION.accent.1]"
        private const val TEXT_BOX_WIDTH = 100
        private const val TEXT_SIZE_LIMIT = 30.0
        private const val EPSILON = 1e-6
        private const val SHADE_STEP = 2.0
        private const val MISSING = "--"
        private const val UNKNOWN_WEATHER = "w_unknown"

        // The most digits each readout can show: the steps have no bound, so they keep six; the
        // heart rate and the battery (0–100 %) stay below 1000.
        val READOUT_DIGITS = mapOf("steps" to 6, "heart" to 3, "battery" to 3)

        // [WEATHER.TEMPERATURE_UNIT]: 1 Celsius, 2 Fahrenheit.
        private const val FAHRENHEIT = 2

        // [WEATHER.CONDITION] → the icon by day and, where it differs, by night.
        val WEATHER_ICONS: List<Pair<Int, Pair<String, String?>>> = listOf(
            1 to ("w_clear_day" to "w_clear_night"),
            2 to ("w_cloudy" to null),
            3 to ("w_fog" to null),
            4 to ("w_heavy_rain" to null),
            5 to ("w_heavy_snow" to null),
            6 to ("w_rain" to null),
            7 to ("w_snow" to null),
            8 to ("w_sunny" to "w_clear_night"),
            9 to ("w_thunderstorm" to null),
            10 to ("w_sleet" to null),
            11 to ("w_light_snow" to null),
            12 to ("w_light_rain" to null),
            13 to ("w_mist" to null),
            14 to ("w_partly_cloudy_day" to "w_partly_cloudy_night"),
            15 to ("w_windy" to null),
        )

        fun argb(color: String): String {
            require(color.matches(Regex("#[0-9A-Fa-f]{6}"))) { "expected #RRGGBB, got $color" }
            return "#FF" + color.substring(1).uppercase()
        }

        fun argb(color: String, alpha: Double): String = "#%02X".format(alpha255(alpha)) + argb(color).substring(3)

        fun alpha255(alpha: Double) = (alpha * 255).roundToInt()
    }
}
