package app.cue.launcher.watch.tap

import app.cue.launcher.watch.stack.StackButton
import app.cue.launcher.watch.stack.StackCard
import app.cue.launcher.wearcontract.WatchContent
import app.cue.launcher.wearcontract.WatchContentItem
import app.cue.launcher.wearcontract.WatchOpenHint
import app.cue.launcher.wearcontract.WatchRunClass
import app.cue.launcher.wearcontract.WatchTap

// Where a tap goes, decided on the watch from the content the phone sent; the phone decides again
// from its own scenario, and refuses whatever does not match.
sealed interface TapRoute {

    // The scenario is not in the content, or the item is switched off or never runs from the watch.
    data object Nothing : TapRoute

    // The content changed since the button was drawn: the item is gone, or another one is there now.
    data object Stale : TapRoute

    data object Phone : TapRoute

    // Confirmed on the watch first; title and label name it in the question.
    data class Confirm(val title: String, val label: String?) : TapRoute

    data object PhoneScreen : TapRoute

    data class TryWatch(val hint: WatchOpenHint?) : TapRoute

    // The watch reads where it is and the phone saves it (PlaceActivity).
    data object RememberPlace : TapRoute
}

// The button's item as it was drawn, key included, which the phone checks against its own; the
// content's time of making is stamped on it as the tap is routed (TapRunner.routed).
fun StackCard.tapOn(button: StackButton): WatchTap =
    WatchTap(scenarioId = scenarioId, itemIndex = button.index, generatedAt = 0L, itemKey = button.key)

fun routeOf(content: WatchContent?, tap: WatchTap): TapRoute {
    val entry = content?.entries?.firstOrNull { entry -> entry.scenarioId == tap.scenarioId }
    val item = entry?.items?.firstOrNull { it.index == tap.itemIndex }
    return when {
        entry == null -> TapRoute.Nothing
        item == null || item.itemKey != tap.itemKey -> TapRoute.Stale
        else -> routeOf(item, entry.name)
    }
}

fun routeOf(item: WatchContentItem, title: String): TapRoute = when {
    !item.enabled || item.run == WatchRunClass.NEVER -> TapRoute.Nothing
    item.readsPlace -> TapRoute.RememberPlace
    item.run == WatchRunClass.PHONE && item.protected -> TapRoute.Confirm(title, item.label?.takeIf { it.isNotBlank() })
    item.run == WatchRunClass.PHONE -> TapRoute.Phone
    item.run == WatchRunClass.TRY_WATCH -> TapRoute.TryWatch(item.open)
    else -> TapRoute.PhoneScreen
}
