package app.cue.launcher.feature.home

import app.cue.launcher.data.scenario.ActionApp
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.actionApp
import app.cue.launcher.designsystem.glyph.MdiGlyphs
import app.cue.launcher.designsystem.glyph.mdiGlyphName
import app.cue.launcher.engine.haGlyphEntity
import app.cue.launcher.engine.haIconEntity

internal val TileContent.Template.wholeTileItem: TemplateItem?
    get() = items.firstOrNull()?.takeIf { layout == TemplateLayout.TEXT_ONLY }

val TileContent.Template.wholeTileActions: List<TapAction>
    get() = wholeTileItem?.actions.orEmpty()

fun Scenario.templateItem(): TemplateItem? =
    (content as? TileContent.Template)?.items?.firstOrNull()

fun Scenario.tileLabel(): String = templateItem()?.label ?: name

// stateGlyphs are what Home Assistant would draw for the item's entity, already narrowed to the
// glyphs the bundled font has.
fun templateGlyphName(item: TemplateItem, stateGlyphs: List<String> = emptyList()): String? =
    mdiGlyphName(item.icon) ?: stateGlyphs.firstNotNullOfOrNull(::mdiGlyphName)
        ?: item.primaryAction?.let(::derivedGlyphName)

// The font is bundled and Home Assistant's icon names move on with every release, so a name the font
// does not have yet gives way to the next one.
fun templateStateGlyphs(
    item: TemplateItem,
    haGlyphs: Map<String, List<String>>,
    font: MdiGlyphs,
    macLocked: Boolean?,
    vaultUnlocked: Boolean = false,
): List<String> = macLockGlyphs(item, macLocked)
    ?: vaultGlyphs(item, vaultUnlocked)
    ?: haIconEntity(item)?.let(haGlyphs::get).orEmpty().filter { font.codePointOf(it) != null }

fun templateIconAccented(item: TemplateItem, accented: Set<String>, vaultUnlocked: Boolean): Boolean =
    haIconEntity(item)?.let { it in accented } == true || (vaultUnlocked && onlyVaultAction(item))

// pending and unavailable as the queue entry has them (QueueEntry.haPending, haUnavailable).
fun templateGlyphPending(item: TemplateItem, pending: Set<String>): Boolean =
    haGlyphEntity(item)?.let { it in pending } == true

fun templateIconUnavailable(item: TemplateItem, unavailable: Set<String>): Boolean =
    haIconEntity(item)?.let { it in unavailable } == true

fun templateIconApp(item: TemplateItem): ActionApp? =
    if (mdiGlyphName(item.icon) != null) null else item.primaryAction?.actionApp

val SYSTEM_ACTION_GLYPHS: Map<SystemActionType, String> = mapOf(
    SystemActionType.RINGER_SILENT to "volume-off",
    SystemActionType.RINGER_VIBRATE to "vibrate",
    SystemActionType.RINGER_NORMAL to "volume-high",
    SystemActionType.DND_ON to "minus-circle",
    SystemActionType.DND_OFF to "minus-circle-off",
    SystemActionType.FLASHLIGHT to "flashlight",
    SystemActionType.TV_REMOTE to "remote-tv",
    SystemActionType.PANEL_VOLUME to "volume-medium",
    SystemActionType.PANEL_INTERNET to "signal",
    SystemActionType.PANEL_WIFI to "wifi",
    SystemActionType.PANEL_NFC to "nfc",
    SystemActionType.OPEN_SETTINGS to "cog",
    SystemActionType.OPEN_READER to "newspaper-variant-outline",
    SystemActionType.REMEMBER_PLACE to "map-marker-plus",
    SystemActionType.SHOW_PLACE to "map-marker",
    SystemActionType.MAC_LOCK to "laptop",
    SystemActionType.VAULT_UNLOCK to VAULT_UNLOCKED_GLYPH,
    SystemActionType.VAULT_LOCK to VAULT_LOCKED_GLYPH,
    SystemActionType.VAULT_TOGGLE to VAULT_LOCKED_GLYPH,
)

const val HA_GLYPH = "home-assistant"

private fun derivedGlyphName(action: TapAction): String? = when (action) {
    is TapAction.SystemAction -> SYSTEM_ACTION_GLYPHS[action.action]
    is TapAction.HaAction -> HA_GLYPH
    is TapAction.App,
    is TapAction.Shortcut,
    is TapAction.ActivityLaunch,
    is TapAction.Capability,
    is TapAction.DeepLink,
    -> null
}
