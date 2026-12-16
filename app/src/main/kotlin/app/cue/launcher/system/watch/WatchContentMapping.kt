package app.cue.launcher.system.watch

import app.cue.launcher.data.scenario.SemanticStyle
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileProgress
import app.cue.launcher.designsystem.glyph.mdiGlyphName
import app.cue.launcher.engine.SavedPlace
import app.cue.launcher.engine.WatchEntry
import app.cue.launcher.engine.WatchItem
import app.cue.launcher.engine.WatchProjection
import app.cue.launcher.engine.WatchRun
import app.cue.launcher.engine.placeUri
import app.cue.launcher.engine.placeWalkUri
import app.cue.launcher.engine.watchItemKey
import app.cue.launcher.engine.watchReadsPlace
import app.cue.launcher.feature.home.macLockGlyphs
import app.cue.launcher.feature.home.templateGlyphName
import app.cue.launcher.feature.home.templateIconApp
import app.cue.launcher.system.ActionRoute
import app.cue.launcher.system.actionRouteOf
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentEntry
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WatchProgress
import app.cue.launcher.wearcontract.WatchProgressMark
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.WatchSemantic

// place is the one show_place opens, the latest a running tile holds, as on the phone's own tap.
fun watchContentOf(projection: WatchProjection, place: SavedPlace?): WatchContent = WatchContent(
    generatedAt = projection.generatedAt,
    horizonEnd = projection.horizonEnd,
    entries = projection.entries.mapIndexed { order, entry -> entryOf(entry, order, place) },
)

private fun entryOf(entry: WatchEntry, order: Int, place: SavedPlace?) = WatchContentEntry(
    scenarioId = entry.scenarioId,
    order = order,
    name = entry.name,
    isStatic = entry.isStatic,
    validFrom = entry.validFrom,
    validUntil = entry.validUntil,
    layout = layoutOf(entry.layout),
    text = entry.text,
    text2 = entry.text2,
    semantic = semanticOf(entry.semantic),
    progress = entry.progress?.let(::progressOf),
    items = entry.items.mapIndexed { index, item -> itemOf(entry.scenarioId, item, index, place) },
    haLive = entry.haLive,
)

// The item's own icon first, then what its state draws, then the glyph its action stands for.
fun watchGlyphs(item: WatchItem, haGlyphs: List<String> = item.haGlyphs): List<String> {
    val template = TemplateItem(label = item.label, icon = item.icon, actions = item.actions)
    val stateGlyphs = macLockGlyphs(template, item.macLocked) ?: haGlyphs
    val glyphs = listOfNotNull(mdiGlyphName(item.icon)) + stateGlyphs +
        listOfNotNull(templateGlyphName(template.copy(icon = null)))
    return glyphs.distinct()
}

private fun itemOf(scenarioId: String, item: WatchItem, index: Int, place: SavedPlace?): WatchContentItem {
    val template = TemplateItem(label = item.label, icon = item.icon, actions = item.actions)
    return WatchContentItem(
        index = index,
        label = item.label,
        itemKey = watchItemKey(scenarioId, item),
        glyphs = watchGlyphs(item),
        appPackage = templateIconApp(template)?.packageName,
        enabled = item.enabled,
        protected = item.protected,
        run = runOf(item.run),
        open = if (item.run == WatchRun.WATCH_FIRST) openHintOf(item.actions.singleOrNull(), place) else null,
        macLocked = item.macLocked,
        readsPlace = watchReadsPlace(item.actions),
        glyphFromState = item.glyphFromState,
        showsState = item.showsState,
    )
}

// The place reaches the watch only in the content, on the items that show it, and leaves it once no
// running tile holds one. A link the phone would refuse never reaches the watch to be opened there.
private fun openHintOf(action: TapAction?, place: SavedPlace?): WatchOpenHint? = when {
    action is TapAction.App -> WatchOpenHint(packageName = action.packageName)
    action is TapAction.DeepLink && actionRouteOf(action) != ActionRoute.Malformed -> WatchOpenHint(uri = action.uri)
    action is TapAction.SystemAction && action.action == SystemActionType.SHOW_PLACE ->
        place?.let { WatchOpenHint(uri = placeUri(it), walkUri = placeWalkUri(it)) }

    else -> null
}

private fun runOf(run: WatchRun): WatchRunClass = when (run) {
    WatchRun.ON_PHONE -> WatchRunClass.PHONE
    WatchRun.PHONE_SCREEN -> WatchRunClass.PHONE_SCREEN
    WatchRun.WATCH_FIRST -> WatchRunClass.TRY_WATCH
    WatchRun.NEVER -> WatchRunClass.NEVER
}

private fun layoutOf(layout: TemplateLayout): WatchLayout = when (layout) {
    TemplateLayout.ICON_TEXT -> WatchLayout.ICON_TEXT
    TemplateLayout.TEXT_ONLY -> WatchLayout.TEXT_ONLY
    TemplateLayout.TEXT_TWO_ICONS -> WatchLayout.TEXT_TWO_ICONS
    TemplateLayout.FOUR_ICONS -> WatchLayout.FOUR_ICONS
}

private fun semanticOf(style: SemanticStyle): WatchSemantic = when (style) {
    SemanticStyle.UNSPECIFIED -> WatchSemantic.UNSPECIFIED
    SemanticStyle.INFO -> WatchSemantic.INFO
    SemanticStyle.SAFE -> WatchSemantic.SAFE
    SemanticStyle.CAUTION -> WatchSemantic.CAUTION
    SemanticStyle.DANGER -> WatchSemantic.DANGER
}

private fun progressOf(progress: TileProgress) = WatchProgress(
    value = progress.value,
    max = progress.max,
    indeterminate = progress.indeterminate,
    segments = progress.segments.map { WatchProgressMark(it.length, semanticOf(it.style)) },
    points = progress.points.map { WatchProgressMark(it.position, semanticOf(it.style)) },
)
