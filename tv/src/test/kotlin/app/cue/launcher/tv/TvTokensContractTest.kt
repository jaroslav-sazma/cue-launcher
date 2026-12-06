package app.cue.launcher.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import app.cue.launcher.designsystem.ShadowSpec
import app.cue.launcher.designsystem.TARGET_RATIO
import app.cue.launcher.designsystem.contrastRatio
import app.cue.launcher.designsystem.relativeLuminance
import app.cue.launcher.tv.TvTokens.Size
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

// The design's tokens.json (the handoff is archived; the file lives on as the test resource
// design/tokens.json) is the source of truth and TvTokens its only copy in code.
// Both are flattened to the same "path → value" map, so a value changed, added or dropped on either
// side fails here instead of drifting. The one blind spot: a TvTokens value the Collector never
// visits (today Header, Hero, ContinueRow, ContinueCard, Dock, Apps, InputsRow, Panel and Toast,
// measured off the HTML designs or composed of other tokens rather than taken from tokens.json) is
// not guarded.
// The accent family is the exception to equality: the accent is the user's, so the code derives
// that family, and the tests below feed the design's accent through the derivation instead. The
// other exception is OWNER_OVERRIDES, where the owner changed the handoff's value.
class TvTokensContractTest {

    @Test
    fun `TvTokens carries exactly the values of tokens json`() {
        val design = designTokens()
        val code = codeTokens()

        val missing = (design.keys - code.keys).sorted()
        val unknown = (code.keys - design.keys).sorted()
        val differing = design.keys.intersect(code.keys).sorted()
            .filter { design[it] != code[it] }
            .map { "$it: tokens.json ${design[it]}, TvTokens ${code[it]}" }

        assertTrue(missing.isEmpty()) { "tokens.json has values TvTokens lacks: $missing" }
        assertTrue(unknown.isEmpty()) { "TvTokens has values tokens.json does not: $unknown" }
        assertTrue(differing.isEmpty()) { "TvTokens differs from tokens.json:\n${differing.joinToString("\n")}" }
    }

    @Test
    fun `an owner's override still replaces the value tokens json has`() {
        val flat = LinkedHashMap<String, String>()
        tokens().forEach { (section, value) -> flatten(section, value, flat) }

        OWNER_OVERRIDES.forEach { (key, override) ->
            assertEquals(override.first, flat[key]) { "tokens.json changed $key; revisit the owner's override" }
        }
    }

    @Test
    fun `a focused control takes the palette entries tokens json names`() {
        val control = tokens()["focus"]!!.jsonObject["control"]!!.jsonObject

        assertEquals("focusFill", control.string("fill"))
        assertEquals("focusOnFill", control.string("content"))
        assertEquals(TvTokens.Colors.focusFill, TvTokens.Focus.Control.fill)
        assertEquals(TvTokens.Colors.focusOnFill, TvTokens.Focus.Control.content)
    }

    @Test
    fun `the design accent derives the accent family's formulas exactly`() {
        val palette = tokens()["color"]!!.jsonObject
        val roles = AccentRoles.derive(palette.rgb("accent"))

        assertEquals(normalizeColor(palette.string("accent")), argb(roles.accent.toArgb()))
        assertEquals(normalizeColor(palette.string("accentContainer")), argb(roles.container.toArgb()))
        assertEquals(normalizeColor(palette.string("accentContainerOutline")), argb(roles.containerOutline.toArgb()))
    }

    // tokens.json's eyebrow is the design accent one fit step lighter, the phone's eyebrow over its
    // glass; on the TV's darker grounds the accent already reads, so the derivation keeps it as is.
    @Test
    fun `the eyebrow derived from the design accent lands next to the design's`() {
        val palette = tokens()["color"]!!.jsonObject
        val derived = AccentRoles.derive(palette.rgb("accent")).eyebrow

        assertNear(palette.rgb("accentEyebrow"), derived.toRgb(), "eyebrow")
        assertReads(palette.rgb("accentEyebrow"), accentTextGround, "tokens.json eyebrow")
        assertReads(derived.toRgb(), accentTextGround, "derived eyebrow")
    }

    // tokens.json's onContainer is a lighter tone of the accent, not a fit of it, so no fit lands on
    // it; the contract is the rule both meet, 4.5:1 on the container over its ground.
    @Test
    fun `text on the design accent's container keeps the design's contrast rule`() {
        val palette = tokens()["color"]!!.jsonObject
        val roles = AccentRoles.derive(palette.rgb("accent"))
        val ground = roles.container.compositeOver(accentTextGround)

        assertEquals(roles.accent, roles.onContainer)
        assertReads(palette.rgb("accentOnContainer"), ground, "tokens.json onContainer")
        assertReads(roles.onContainer.toRgb(), ground, "derived onContainer")
    }

    @Test
    fun `the colours XML draws with match the tokens`() {
        val xml = COLOR_RESOURCE.findAll(repoFile("tv/src/main/res/values/colors.xml").readText())
            .associate { it.groupValues[1] to normalizeColor(it.groupValues[2]) }
        val palette = tokens()["color"]!!.jsonObject

        assertEquals(
            mapOf(
                "tv_bg" to "bg",
                "tv_icon_ground" to "textPrimary",
                "tv_mark" to "focusOnFill",
                "tv_mark_accent" to "avatar",
            )
                .mapValues { (_, token) -> normalizeColor(palette.string(token)) },
            xml,
        )
    }

    private fun designTokens(): Map<String, String> {
        val flat = LinkedHashMap<String, String>()
        tokens().forEach { (section, value) -> flatten(section, value, flat) }
        return flat.filterKeys { key ->
            (key.substringBefore('.') in SECTIONS || key.startsWith("meta.canvasDp.")) &&
                key !in NOT_VALUES && key !in ACCENT_FAMILY
        }.mapValues { (key, value) -> OWNER_OVERRIDES[key]?.second ?: value }
    }

    private fun flatten(path: String, element: JsonElement, into: MutableMap<String, String>) {
        when (element) {
            is JsonObject -> element.forEach { (key, value) -> flatten("$path.$key", value, into) }
            is JsonArray -> element.forEachIndexed { index, value -> flatten("$path.$index", value, into) }
            is JsonPrimitive -> {
                val shadow = SHADOW.matchEntire(element.content)
                when {
                    !element.isString && element.booleanOrNull != null -> into[path] = element.content
                    !element.isString -> into[path] = num(element.content.toDouble())
                    shadow != null -> {
                        val parts = shadow.groupValues
                        into["$path.x"] = num(parts[1].toDouble())
                        into["$path.y"] = num(parts[2].toDouble())
                        into["$path.blur"] = num(parts[3].toDouble())
                        into["$path.color"] = normalizeColor(parts[4])
                    }
                    COLOR.matches(element.content) -> into[path] = normalizeColor(element.content)
                    else -> into[path] = element.content
                }
            }
        }
    }

    private fun codeTokens(): Map<String, String> = Collector().apply {
        dp("meta.canvasDp.width", TvTokens.Canvas.width)
        dp("meta.canvasDp.height", TvTokens.Canvas.height)
        layout()
        palette()
        material()
        backdrop()
        type()
        size()
        focus()
        behavior()
        motion()
    }.values

    private class Collector {
        val values = LinkedHashMap<String, String>()

        fun put(key: String, value: String) {
            values[key] = value
        }

        fun dp(key: String, value: Dp) = put(key, num(value.value.toDouble()))

        fun number(key: String, value: Number) = put(key, num(value.toDouble()))

        fun color(key: String, value: Color) = put(key, argb(value.toArgb()))

        fun shadow(key: String, value: ShadowSpec) {
            number("$key.x", 0)
            dp("$key.y", value.offsetY)
            dp("$key.blur", value.blurRadius)
            color("$key.color", Color.Black.copy(alpha = value.alpha))
        }
    }

    private fun Collector.layout() {
        dp("layout.safe.horizontal", TvTokens.Layout.Safe.horizontal)
        dp("layout.safe.vertical", TvTokens.Layout.Safe.vertical)
        dp("layout.header.top", TvTokens.Layout.Header.top)
        dp("layout.header.height", TvTokens.Layout.Header.height)
        dp("layout.heroCompact.top", TvTokens.Layout.HeroCompact.top)
        dp("layout.heroCompact.height", TvTokens.Layout.HeroCompact.height)
        dp("layout.heroNews.top", TvTokens.Layout.HeroNews.top)
        dp("layout.heroNews.rowTop", TvTokens.Layout.HeroNews.rowTop)
        dp("layout.rowsTopCompact", TvTokens.Layout.rowsTopCompact)
        dp("layout.dockTop", TvTokens.Layout.dockTop)
    }

    private fun Collector.palette() = with(TvTokens.Colors) {
        listOf(
            "bg" to bg, "textPrimary" to textPrimary, "textOnBackdrop" to textOnBackdrop,
            "textSecondary" to textSecondary, "textTertiary" to textTertiary, "focusFill" to focusFill,
            "focusOnFill" to focusOnFill, "focusRing" to focusRing, "metaDot" to metaDot,
            "scrimPanel" to scrimPanel,
        ).forEach { (name, value) -> color("color.$name", value) }
    }

    private fun Collector.material() {
        val thin = TvTokens.Material.Thin
        color("material.thin.tone", thin.tone)
        dp("material.thin.blur", thin.blur)
        color("material.thin.edge", thin.edge)
        dp("material.thin.edgeWidth", thin.edgeWidth)
        shadow("material.thin.shadow", thin.shadow)
        val regular = TvTokens.Material.Regular
        color("material.regular.tone", regular.tone)
        color("material.regular.toneOnFlatBg", regular.toneOnFlatBg)
        dp("material.regular.blur", regular.blur)
        color("material.regular.edge", regular.edge)
        dp("material.regular.edgeWidth", regular.edgeWidth)
        shadow("material.regular.shadow", regular.shadow)
        val thick = TvTokens.Material.Thick
        color("material.thick.tone", thick.tone)
        dp("material.thick.blur", thick.blur)
        color("material.thick.edge", thick.edge)
        dp("material.thick.edgeWidth", thick.edgeWidth)
        number("material.saturate", TvTokens.Material.SATURATE)
        TvTokens.Material.liveBlurOnlyOn.forEachIndexed { index, surface ->
            put("material.liveBlurOnlyOn.$index", surface.name.replaceFirstChar(Char::lowercaseChar))
        }
        val reduced = TvTokens.Material.ReducedTransparency
        color("material.reducedTransparency.regular", reduced.regular)
        color("material.reducedTransparency.thick", reduced.thick)
        color("material.reducedTransparency.edge", reduced.edge)
        dp("material.reducedTransparency.blur", reduced.blur)
    }

    private fun Collector.backdrop() = with(TvTokens.Backdrop) {
        color("backdrop.dimAll", dimAll)
        mapOf("scrimLeft" to scrimLeft, "scrimBottom" to scrimBottom).forEach { (name, stops) ->
            stops.forEachIndexed { index, stop ->
                put("backdrop.$name.$index.0", "bg")
                number("backdrop.$name.$index.1", stop.alpha)
                number("backdrop.$name.$index.2", stop.position)
            }
        }
        dp("backdrop.homeHeightDp", homeHeight)
        number("backdrop.dwellMs", DWELL_MS)
        number("backdrop.fadeMs", FADE_MS)
    }

    private fun Collector.type() {
        with(TvTokens.Type) {
            mapOf(
                "displayNews" to displayNews, "displayHero" to displayHero, "clock" to clock,
                "titleRow" to titleRow, "titlePanel" to titlePanel, "bodyDesc" to bodyDesc,
                "metaHero" to metaHero, "metaNews" to metaNews, "tab" to tab, "eyebrow" to eyebrow,
                "label" to label,
            )
        }.forEach { (name, role) -> typeRole("type.$name", role) }
        number("type.minimum", TvTokens.Type.minimum.value)
    }

    // A key tokens.json leaves out means the plain value: no line height, no tracking, no limit.
    private fun Collector.typeRole(key: String, role: TvTokens.TypeRole) {
        number("$key.size", role.spec.size.value)
        number("$key.weight", role.spec.weight.weight)
        if (role.spec.lineHeight.isEm) number("$key.lineHeight", role.spec.lineHeight.value)
        if (role.spec.letterSpacing.value != 0f) number("$key.tracking", role.spec.letterSpacing.value)
        if (role.maxWidth != Dp.Unspecified) dp("$key.maxWidth", role.maxWidth)
        if (role.maxLines != Int.MAX_VALUE) number("$key.maxLines", role.maxLines)
        if (role.uppercase) put("$key.uppercase", "true")
    }

    private fun Collector.size() {
        sizes().forEach { (key, value) -> dp("size.$key", value) }
        number("size.appsGrid.columns", TvTokens.Size.AppsGrid.COLUMNS)
    }

    private fun sizes(): List<Pair<String, Dp>> = listOf(
        "cardContinue.w" to Size.CardContinue.w, "cardContinue.h" to Size.CardContinue.h,
        "cardContinue.gap" to Size.CardContinue.gap, "cardContinue.radius" to Size.CardContinue.radius,
        "poster.w" to Size.Poster.w, "poster.h" to Size.Poster.h, "poster.gap" to Size.Poster.gap,
        "poster.radius" to Size.Poster.radius, "filterCard.w" to Size.FilterCard.w,
        "dockIcon.size" to Size.DockIcon.size, "dockIcon.gap" to Size.DockIcon.gap,
        "dockIcon.radius" to Size.DockIcon.radius, "dockTray.paddingV" to Size.DockTray.paddingV,
        "dockTray.paddingH" to Size.DockTray.paddingH, "dockTray.radius" to Size.DockTray.radius,
        "headerButton.h" to Size.HeaderButton.h, "headerButton.tabPaddingH" to Size.HeaderButton.tabPaddingH,
        "headerButton.radius" to Size.HeaderButton.radius, "headerGroup.padding" to Size.HeaderGroup.padding,
        "headerGroup.radius" to Size.HeaderGroup.radius, "avatar" to Size.avatar,
        "sidePanel.w" to Size.SidePanel.w, "sidePanel.inset" to Size.SidePanel.inset,
        "sidePanel.radius" to Size.SidePanel.radius, "sidePanel.itemH" to Size.SidePanel.itemH,
        "sidePanel.itemRadius" to Size.SidePanel.itemRadius, "serviceBadge.h" to Size.ServiceBadge.h,
        "serviceBadge.paddingH" to Size.ServiceBadge.paddingH, "serviceBadge.inset" to Size.ServiceBadge.inset,
        "progress.h" to Size.Progress.h, "progress.inset" to Size.Progress.inset,
        "progress.bottom" to Size.Progress.bottom, "progress.radius" to Size.Progress.radius,
        "keyHint.h" to Size.KeyHint.h, "keyHint.minW" to Size.KeyHint.minW,
        "appsSearchField.h" to Size.AppsSearchField.h, "appsSearchField.radius" to Size.AppsSearchField.radius,
        "appsGrid.tile.w" to Size.AppsGrid.Tile.w, "appsGrid.tile.h" to Size.AppsGrid.Tile.h,
        "appsGrid.tile.gap" to Size.AppsGrid.Tile.gap, "appsGrid.tile.radius" to Size.AppsGrid.Tile.radius,
    )

    private fun Collector.focus() {
        number("focus.card.scale", TvTokens.Focus.Card.SCALE)
        dp("focus.card.ring", TvTokens.Focus.Card.ring)
        shadow("focus.card.shadow", TvTokens.Focus.Card.shadow)
        number("focus.control.scale", TvTokens.Focus.Control.SCALE)
        // Names, not colours; the test above holds them to the palette.
        put("focus.control.fill", "focusFill")
        put("focus.control.content", "focusOnFill")
        dp("focus.anchorGhost.dash", TvTokens.Focus.AnchorGhost.dash)
        color("focus.anchorGhost.color", TvTokens.Focus.AnchorGhost.color)
        number("focus.dimmedRowOpacity", TvTokens.Focus.DIMMED_ROW_OPACITY)
        number("focus.disabledOpacity", TvTokens.Focus.DISABLED_OPACITY)
    }

    private fun Collector.behavior() = with(TvTokens.Behavior) {
        number("behavior.longPressMs", LONG_PRESS_MS)
        number("behavior.doubleHomeMs", DOUBLE_HOME_MS)
        number("behavior.dwellMs", DWELL_MS)
        number("behavior.toastMs", TOAST_MS)
        number("behavior.shortContinueMin", SHORT_CONTINUE_MIN)
        number("behavior.newsWindowDays", NEWS_WINDOW_DAYS)
        number("behavior.posterCacheMb", POSTER_CACHE_MB)
    }

    private fun Collector.motion() {
        with(TvTokens.Motion) {
            mapOf(
                "focusScale" to focusScale, "rowScroll" to rowScroll, "heroToNewsDetail" to heroToNewsDetail,
                "dwellReveal" to dwellReveal, "panel" to panel, "pageSwitch" to pageSwitch,
            )
        }.forEach { (name, transition) ->
            val spring = transition.spring.name.replace(CAMEL_HUMP, "-").lowercase()
            put("motion.$name", if (transition.crossfade) "$spring crossfade" else spring)
        }
        if (TvTokens.Motion.REDUCED_MOTION_CROSSFADES) put("motion.reducedMotion", "crossfade")
    }

    private fun tokens(): JsonObject =
        Json.parseToJsonElement(
            checkNotNull(javaClass.getResource("/design/tokens.json")) {
                "the design's tokens.json is not on the test classpath"
            }.readText(),
        ).jsonObject

    private fun JsonObject.string(key: String): String = (this[key] as JsonPrimitive).content

    private fun JsonObject.rgb(key: String): Int =
        normalizeColor(string(key)).removePrefix("#").toLong(16).toInt() and RGB_MASK

    private fun Color.toRgb(): Int = toArgb() and RGB_MASK

    private fun assertNear(expected: Int, actual: Int, role: String) {
        val delta = intArrayOf(16, 8, 0).maxOf { abs((expected shr it and 0xFF) - (actual shr it and 0xFF)) }
        assertTrue(delta <= NEAR_CHANNEL_DELTA) {
            "$role: derived ${"#%06X".format(actual)} is $delta off tokens.json ${"#%06X".format(expected)}"
        }
    }

    private fun assertReads(ink: Int, ground: Color, role: String) {
        val ratio = contrastRatio(relativeLuminance(ink), relativeLuminance(ground.toRgb()))
        assertTrue(ratio >= TARGET_RATIO) { "$role: ${"#%06X".format(ink)} reads only %.2f:1".format(ratio) }
    }

    private fun repoFile(path: String): File = File(REPO_ROOT, path).also {
        assertTrue(it.exists()) { "the file $path is not in the repository" }
    }

    private companion object {

        val SECTIONS = setOf("layout", "color", "material", "backdrop", "type", "size", "focus", "behavior", "motion")

        // Prose in tokens.json that describes a token rather than being one.
        val NOT_VALUES = setOf("size.appsGrid.tile.content")

        // Where the owner overrode the handoff, which stays as the design delivered it: key to the
        // design's value and the code's.
        val OWNER_OVERRIDES = mapOf("size.filterCard.w" to ("60" to "30"))

        // The header draws the profile as a plain glyph, so no role derives the design's avatar
        // colours; the avatar colour lives on only as the icon's accent, held to colors.xml below.
        val ACCENT_FAMILY = setOf(
            "color.accent", "color.accentEyebrow", "color.accentOnContainer", "color.accentContainer",
            "color.accentContainerOutline", "color.avatar", "color.onAvatar",
        )

        // Close enough to be the same colour to the eye: one fit step, or the neutral ink where the
        // design tinted its own.
        const val NEAR_CHANNEL_DELTA = 12
        const val RGB_MASK = 0xFFFFFF

        val COLOR = Regex("""#[0-9A-Fa-f]{6}|rgba\([^)]*\)""")
        val SHADOW = Regex("""(-?[\d.]+) (-?[\d.]+) (-?[\d.]+) (rgba\([^)]*\))""")
        val RGBA = Regex("""rgba\((\d+),(\d+),(\d+),([\d.]+)\)""")
        val COLOR_RESOURCE = Regex("""<color name="(\w+)">(#[0-9A-Fa-f]{6})</color>""")
        val CAMEL_HUMP = Regex("(?<=[a-z])(?=[A-Z])")

        val REPO_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "tv/src/main/res/values/colors.xml").isFile }

        fun normalizeColor(css: String): String {
            val compact = css.replace(" ", "")
            val rgba = RGBA.matchEntire(compact)
            return if (rgba == null) {
                argb(0xFF000000.toInt() or compact.removePrefix("#").toInt(16))
            } else {
                val (r, g, b) = rgba.groupValues.drop(1).take(3).map(String::toInt)
                val alpha = (rgba.groupValues[4].toFloat() * 255f + 0.5f).toInt()
                argb((alpha shl 24) or (r shl 16) or (g shl 8) or b)
            }
        }

        fun argb(value: Int): String = "#%08X".format(value)

        // Four decimals absorb the Float the code holds against the Double the JSON parses to.
        fun num(value: Double): String =
            BigDecimal(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }
}
